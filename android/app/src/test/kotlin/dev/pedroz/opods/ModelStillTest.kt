package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer

class ModelStillTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun ignoresBlankReadbacksWithoutConsumingPixels() {
        val rgba = ByteBuffer.allocateDirect(8)
        assertFalse(ModelStill.hasSubject(rgba))
        rgba.put(7, -1)
        assertTrue(ModelStill.hasSubject(rgba))
        assertEquals(0, rgba.position())
        rgba.put(3, -1)
        assertFalse(ModelStill.hasSubject(rgba))
    }

    @Test fun usesExactColorAndKeepsCatalogMetadata() {
        val root = temp.newFolder("artwork")
        val key = "067410_2"
        val source = root.resolve("$key.model.mesh").apply { writeText("model") }
        val still = ModelStill(source).file.apply { writeText("png") }
        val meta = JSONObject().put(key, JSONObject().put("path", "catalog.img").put("status", "choose"))
        ModelStill.appendTo(root, meta)
        val entry = meta.getJSONObject(key)
        assertEquals("choose", entry.getString("status"))
        assertEquals("catalog.img", entry.getString("path"))
        assertEquals(still.absolutePath, entry.getString("modelPath"))
        assertEquals(still, NotificationArtwork.file(root, meta, key))
        assertNull(ModelStill.find(root, "067410_20"))
        assertNull(ModelStill.find(root, "../artwork/$key"))
        assertFalse(ModelStill.validSource(root, temp.newFile("$key.model.mesh")))
    }

    @Test fun ignoresStaleEmptyAndClearedStillsEvenWithoutACatalogEntry() {
        val root = temp.newFolder("artwork")
        val key = "06E010_0"
        val model = root.resolve("$key.model.webp").apply { writeText("webp") }
        val saved = ModelStill(model)
        saved.file.createNewFile()
        assertNull(ModelStill.find(root, key))
        saved.file.writeText("png")
        val meta = JSONObject()
        ModelStill.appendTo(root, meta)
        assertEquals(saved.file.absolutePath, meta.getJSONObject(key).getString("modelPath"))
        model.writeText("new webp")
        assertFalse(saved.current())
        assertNull(ModelStill.find(root, key))
        val updated = ModelStill(model)
        updated.file.writeText("new png")
        assertEquals(updated.file, ModelStill.find(root, key))
        model.delete()
        assertFalse(updated.current())
        assertNull(ModelStill.find(root, key))
    }
}
