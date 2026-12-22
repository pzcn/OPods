package dev.pedroz.opods

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A self-contained GLB, optionally wrapped with the vendor's scene and IBL. */
internal class ModelDocument private constructor(
    val glb: ByteBuffer,
    val environment: ByteBuffer?,
    val intensity: Float,
    val yawDegrees: Float,
) {
    companion object {
        private const val GLTF = 0x676C5446
        private const val JSON = 0x4E4F534A
        private const val BIN = 0x004E4942
        private const val MAX_JSON = 2 * 1024 * 1024

        // Only these two audited X3 shells have an RGB base texture mislabeled BLEND.
        private val opaqueShells = setOf(
            "6f6ab09e3b5067d3f1d4fac732243bb5fe723e3eb982d9b84e629560e5813363",
            "b2d5d94fabee06718eaf7378fe6bdbf3db2824db23656a080251df92a04a5060",
        )

        fun parse(bytes: ByteArray): ModelDocument? = try {
            require(bytes.size in 28..HeyMelodyArtwork.MAX_MODEL)
            val header = ByteBuffer.wrap(bytes)
            var start = 0
            var size = bytes.size
            var light: JSONObject? = null
            var environment: ByteBuffer? = null
            if (header.getInt(0) != GLTF) {
                // VFXMS has five big-endian (offset, length) pairs in a 40-byte header.
                require(bytes.size >= 40)
                var end = 40
                for (slot in 0..4) {
                    val offset = header.int
                    val length = header.int
                    if (length == 0) continue
                    require(offset >= end && length in 1..(bytes.size - offset))
                    end = offset + length
                    when (slot) {
                        0 -> {
                            require(length <= MAX_JSON)
                            light = JSONObject(String(bytes, offset, length, Charsets.UTF_8)).optJSONObject("light")
                        }
                        1 -> { start = offset; size = length }
                        2 -> if (validCubemap(bytes, offset, length)) {
                            environment = ByteBuffer.wrap(bytes, offset, length).slice()
                        }
                    }
                }
                require(start >= 40)
            }
            val glb = ByteBuffer.wrap(bytes, start, size).slice()
            require(size >= 28 && glb.int == GLTF)
            glb.order(ByteOrder.LITTLE_ENDIAN)
            require(glb.int == 2 && glb.int == size)
            val jsonSize = glb.int
            require(glb.int == JSON && jsonSize in 4..minOf(size - 28, MAX_JSON) && jsonSize % 4 == 0)
            val json = JSONObject(String(bytes, start + 20, jsonSize, Charsets.UTF_8))
            require(json.getJSONObject("asset").getString("version") == "2.0")
            require(json.getJSONArray("meshes").length() > 0)
            val binSize = glb.getInt(20 + jsonSize)
            require(glb.getInt(24 + jsonSize) == BIN && binSize == size - jsonSize - 28 && binSize > 0)
            val buffers = json.getJSONArray("buffers")
            require(buffers.length() == 1 && buffers.getJSONObject(0).getInt("byteLength") in 1..binSize)
            require(!buffers.getJSONObject(0).has("uri"))
            json.optJSONArray("images")?.let { images ->
                for (i in 0 until images.length()) require(!images.getJSONObject(i).has("uri"))
            }
            glb.rewind()
            val intensity = light?.optInt("iblIntensity", 30000) ?: 30000
            val yaw = light?.optJSONArray("iblAngle")?.optInt(1, 0) ?: 0
            ModelDocument(glb, environment, intensity.coerceIn(0, 100000).toFloat(), (yaw % 360).toFloat())
        } catch (_: Exception) {
            null
        }

        private fun validCubemap(bytes: ByteArray, offset: Int, size: Int): Boolean {
            if (size < 68 || String(bytes, offset + 1, 6, Charsets.US_ASCII) != "KTX 11") return false
            val ktx = ByteBuffer.wrap(bytes, offset, size).slice().order(ByteOrder.LITTLE_ENDIAN)
            val side = ktx.getInt(36)
            if (ktx.getInt(12) != 0x04030201 || side !in 1..1024 || ktx.getInt(40) != side ||
                ktx.getInt(44) != 0 || ktx.getInt(48) != 0 || ktx.getInt(52) != 6) return false
            val levels = ktx.getInt(56)
            val metadata = ktx.getInt(60)
            if (levels !in 1..11 || metadata !in 0..(size - 68)) return false
            var at = 64 + metadata
            repeat(levels) {
                if (at > size - 4) return false
                val face = ktx.getInt(at)
                if (face !in 1..((size - at - 4) / 6)) return false
                at += 4 + 6 * ((face + 3) and -4)
            }
            return at == size
        }
    }

    fun renderBuffer(): ByteBuffer {
        val raw = ByteArray(glb.remaining())
        glb.duplicate().get(raw)
        if (HeyMelodyArtwork.sha256Hex(raw) in opaqueShells) {
            // Equal-size edit in the upload copy keeps every binary offset and the cache intact.
            val n = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
            val original = String(raw, 20, n, Charsets.UTF_8)
            val fixed = original.replace("\"alphaMode\": \"BLEND\"", "\"alphaMode\":\"OPAQUE\"")
            fixed.toByteArray(Charsets.UTF_8).copyInto(raw, 20)
        }
        return ByteBuffer.wrap(raw)
    }
}
