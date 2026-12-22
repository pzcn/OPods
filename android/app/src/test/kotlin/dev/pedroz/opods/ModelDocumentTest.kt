package dev.pedroz.opods

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ModelDocumentTest {
    // A minimal container for testing the transport parser, independent of the GPU.
    private fun glb(image: String = ""): ByteArray {
        val json = """{"asset":{"version":"2.0"},"meshes":[{}],"buffers":[{"byteLength":4}]$image}"""
        val padded = json.padEnd((json.length + 3) and -4).toByteArray()
        val size = 32 + padded.size
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            .put("glTF".toByteArray()).putInt(2).putInt(size)
            .putInt(padded.size).put("JSON".toByteArray()).put(padded)
            .putInt(4).put("BIN\u0000".toByteArray()).putInt(0).array()
    }

    private fun vfxms(model: ByteArray): ByteArray {
        val config = """{"light":{"iblIntensity":33000,"iblAngle":[0,-110,0]}}""".toByteArray()
        return ByteBuffer.allocate(40 + config.size + model.size).apply {
            putInt(40).putInt(config.size).putInt(40 + config.size).putInt(model.size)
            position(40)
            put(config).put(model)
        }.array()
    }

    @Test fun readsStandaloneAndWrappedGlbWithoutChangingOtherMaterials() {
        val glb = glb()
        val scene = checkNotNull(ModelDocument.parse(vfxms(glb)))
        assertArrayEquals(glb, scene.renderBuffer().array())
        assertEquals(33000f, scene.intensity, 0f)
        assertEquals(-110f, scene.yawDegrees, 0f)
        assertNull(scene.environment)
        assertArrayEquals(glb, ModelDocument.parse(glb)?.renderBuffer()?.array())
    }

    @Test fun malformedRangesHeadersAndExternalImagesAreRejected() {
        val glb = glb()
        for (bad in listOf(
            glb.copyOf(16),
            glb.copyOf(glb.size - 1),
            glb().apply { this[4] = 1 },
            glb().apply { this[16] = 0 },
            glb(""","images":[{"uri":"https://example.invalid/x.png"}]"""),
            vfxms(glb).apply { ByteBuffer.wrap(this).putInt(8, 39) },
            vfxms(glb).apply { ByteBuffer.wrap(this).putInt(12, Int.MAX_VALUE) },
            vfxms(glb).apply { ByteBuffer.wrap(this).putInt(20, -1) },
        )) assertNull(ModelDocument.parse(bad))
    }

    @Test fun modelArchiveUsesDeclaredRoleOrderAndCanSkipInvalidMesh() {
        val webp = ByteArray(30)
        "RIFF".toByteArray().copyInto(webp)
        "WEBPVP8X".toByteArray().copyInto(webp, 8)
        webp[20] = 18
        val config = """{"modelWebp":{"path":"m.webp"},"model3D":{"path":"mesh.vfxms"}}"""
        fun load(mesh: ByteArray): List<String> {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for ((path, data) in listOf("m.webp" to webp, "config.json" to config.toByteArray(),
                    "unused.glb" to glb(), "mesh.vfxms" to mesh)) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(data)
                    zip.closeEntry()
                }
            }
            val bytes = out.toByteArray()
            val meta = HeyMelodyArtwork.ControlMeta(
                "https://iot-earbuds-cn.heytapimage.com/example.zip", HeyMelodyArtwork.sha256Hex(bytes))
            return HeyMelodyArtwork.downloadModel(meta) { _, _ ->
                HeyMelodyArtwork.HttpReply("HTTP 200", bytes)
            }.map { it.role }
        }
        assertEquals(listOf("model3D", "modelWebp"), load(vfxms(glb())))
        assertEquals(listOf("modelWebp"), load(ByteArray(50)))
    }
}
