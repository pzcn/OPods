package dev.pedroz.opods

import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer

/** The still belongs to one model revision, independently of the artwork catalog. */
internal class ModelStill(val source: File) {
    val key = source.name.substringBefore(".model.")
    private val modified = source.lastModified()
    private val length = source.length()
    val file = File(source.parentFile, "${source.name}.$modified-$length.home.png")

    fun current() = length > 0 && source.lastModified() == modified && source.length() == length

    companion object {
        private val name = Regex("[0-9A-F]{4,12}_[0-9]{1,3}\\.model\\.(mesh|webp)")

        // Ignore empty readbacks and opaque surfaces that lost their alpha.
        fun hasSubject(rgba: ByteBuffer): Boolean {
            var clear = false
            var visible = false
            for (offset in 3 until rgba.limit() step 4) {
                if (rgba.get(offset).toInt() == 0) clear = true else visible = true
                if (clear && visible) return true
            }
            return false
        }

        fun validSource(root: File, file: File) = file.parentFile == root && name.matches(file.name)

        fun find(root: File, key: String): File? {
            for (ext in listOf("mesh", "webp")) {
                val model = File(root, "$key.model.$ext")
                if (!validSource(root, model) || !model.isFile) continue
                val still = ModelStill(model)
                if (still.current() && still.file.length() > 0) return still.file
            }
            return null
        }

        fun appendTo(root: File, index: JSONObject) {
            // A model can be available even when there was no catalog photo.
            val keys = root.list()?.asSequence()?.filter { it.endsWith(".home.png") }
                ?.map { it.substringBefore(".model.") }?.distinct() ?: return
            for (key in keys) {
                val still = find(root, key) ?: continue
                val entry = index.optJSONObject(key) ?: JSONObject()
                index.put(key, entry.put("modelPath", still.absolutePath))
            }
        }
    }
}
