package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NotificationArtworkTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun waitsForBothAnExactProductAndAnActualFinish() {
        val state = JSONObject().put("product", " 06e010 ")
        assertNull(NotificationArtwork.key(state))
        for (bad in listOf(JSONObject.NULL, -1, 256)) {
            assertNull(NotificationArtwork.key(state.put("color", bad)))
        }
        assertEquals("06E010_0", NotificationArtwork.key(state.put("color", 0)))
        assertEquals("06E010_1", NotificationArtwork.key(state.put("color", 1)))
        assertNull(NotificationArtwork.key(state.put("product", "../06E010")))
    }

    @Test fun onlyUsesAnExactNonemptyLocalCacheFile() {
        val root = temp.newFolder("artwork")
        val key = "06E010_1"
        val image = root.resolve("${key}_123.img").apply { writeText("cached") }
        val entry = JSONObject().put("path", image.path).put("defaultImage", false)
        val index = JSONObject().put("06E010", entry).put("06E010_0", entry)
        fun lookup() = NotificationArtwork.file(root, index, key)
        assertNull(lookup())
        index.put(key, entry)
        assertEquals(image.canonicalFile, lookup())
        entry.put("defaultImage", true)
        assertNull(lookup())
        entry.put("defaultImage", false)
        image.writeText("")
        assertNull(lookup())
        image.delete()
        assertNull(lookup())
    }

    @Test fun rejectsMismatchedFinishPathsAndFilesOutsideTheCache() {
        val root = temp.newFolder("artwork")
        val key = "067410_1"
        val entry = JSONObject().put("defaultImage", false)
        val index = JSONObject().put(key, entry)
        for (candidate in listOf(root.resolve("067410_12_123.img"), root.resolve("$key.model.webp"),
            temp.newFile("${key}_123.img"))) {
            candidate.writeText("other")
            entry.put("path", candidate.path)
            assertNull(NotificationArtwork.file(root, index, key))
        }
    }
}
