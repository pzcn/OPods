package dev.pedroz.opods

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LauncherIconsTest {
    private val choices = LauncherIcons.choices
    private val main by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "android/app/src/main") }.first { it.isDirectory }
    }

    @Test fun catalogHasDistinctIconsInPickerOrder() {
        val groups = choices.groupingBy { it.group }.eachCount()
        assertEquals(listOf("classic", "tech", "music", "art", "holiday", "color", "gradient"), groups.keys.toList())
        assertEquals(listOf(4, 6, 4, 7, 7, 8, 8), groups.values.toList())
        assertEquals(choices.size, choices.distinctBy { it.resource }.size)
        assertEquals(choices.size, choices.distinctBy { it.alias }.size)
        assertEquals(choices.size, choices.distinctBy { it.zh }.size)
        assertEquals(choices.size, choices.distinctBy { it.en }.size)
    }

    @Test fun eachIllustratedIconHasItsOwnAdaptiveLayers() {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val illustrated = setOf("tech", "music", "art", "holiday")
        for (item in choices.filter { it.group in illustrated }) {
            val xml = parser.parse(File(main, "res/mipmap-anydpi/launcher_${item.id}.xml"))
            assertEquals("adaptive-icon", xml.documentElement.tagName)
            fun layer(tag: String) = (xml.getElementsByTagName(tag).item(0) as Element)
                .getAttribute("android:drawable")
            assertEquals("@drawable/art_bg_${item.id}", layer("background"))
            assertEquals("@drawable/art_fg_${item.id}", layer("foreground"))
        }
    }

    @Test fun launchActionsOnlyOpenKnownPages() {
        val tiles = "android.service.quicksettings.action.QS_TILE_PREFERENCES"
        for (id in listOf("devices", "anc", "find")) {
            assertEquals(id, SystemShortcuts.destination(SystemShortcuts.OPEN, id, null))
        }
        assertEquals(null, SystemShortcuts.destination(SystemShortcuts.OPEN, "ring", null))
        assertEquals(null, SystemShortcuts.destination("android.intent.action.MAIN", "find", null))
        assertEquals("devices", SystemShortcuts.destination(tiles, "find", null))
        for ((component, id) in mapOf("NoiseTile" to "anc", "LatencyTile" to "game",
            "SpatialTile" to "spatial", "WindTile" to "wind")) {
            assertEquals(id, SystemShortcuts.destination(tiles, null, "dev.pedroz.opods.$component"))
        }
    }

    @Test fun everySwitchKeepsAnEntryPointAndEndsWithExactlyOneIcon() {
        for (current in choices) for (target in choices) {
            val active = mutableSetOf(current)
            val changes = LauncherIcons.changes(active.toList(), target)
            assertEquals(current == target, changes.isEmpty())
            for ((choice, enable) in changes) {
                if (enable) active.add(choice) else active.remove(choice)
                assertTrue(active.isNotEmpty())
            }
            assertEquals(setOf(target), active)
        }
    }

    @Test fun selectingOneOfTwoExistingIconsRemovesOnlyTheExtraEntry() {
        val (default, other) = choices
        assertEquals(listOf(default to false), LauncherIcons.changes(listOf(default, other), other))
        assertEquals(listOf(default to true), LauncherIcons.changes(emptyList(), default))
    }

    @Test fun aFailedLegacySwitchLeavesThePreviousIconEnabled() {
        val (current, target) = choices
        for (failure in listOf(current, target)) {
            val active = mutableSetOf(current)
            assertThrows(SecurityException::class.java) {
                LauncherIcons.applyLegacy(LauncherIcons.changes(active.toList(), target)) { item, enabled ->
                    if (item == failure) throw SecurityException()
                    if (enabled) active.add(item) else active.remove(item)
                }
            }
            assertEquals(setOf(current), active)
        }
    }

    @Test fun aliasesMatchTheCatalogWithOneDefaultAndAnAlwaysEnabledMainActivity() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(main, "AndroidManifest.xml"))
        val app = doc.getElementsByTagName("application").item(0) as Element
        assertEquals("@mipmap/launcher_default", app.getAttribute("android:icon"))
        val activity = doc.getElementsByTagName("activity").item(0) as Element
        assertEquals(".MainActivity", activity.getAttribute("android:name"))
        assertTrue(activity.getAttribute("android:enabled") != "false")
        val entry = activity.getElementsByTagName("action")
        assertEquals(setOf("android.service.quicksettings.action.QS_TILE_PREFERENCES", SystemShortcuts.OPEN),
            (0 until entry.length).map { (entry.item(it) as Element).getAttribute("android:name") }.toSet())
        val aliases = doc.getElementsByTagName("activity-alias")
        assertEquals(choices.size, aliases.length)
        assertEquals(choices.size, choices.distinctBy { it.id }.size)
        val byName = List(aliases.length) { aliases.item(it) as Element }
            .associateBy { it.getAttribute("android:name") }
        for (item in choices) {
            val alias = byName.getValue(item.alias)
            assertEquals(".MainActivity", alias.getAttribute("android:targetActivity"))
            assertEquals("true", alias.getAttribute("android:exported"))
            assertEquals(item.id == "default", alias.getAttribute("android:enabled").toBoolean())
            assertEquals("@mipmap/launcher_${item.id}", alias.getAttribute("android:icon"))
            assertTrue(File(main, "res/mipmap-anydpi/launcher_${item.id}.xml").isFile)
            val category = alias.getElementsByTagName("category").item(0) as Element
            val action = alias.getElementsByTagName("action").item(0) as Element
            assertEquals("android.intent.category.LAUNCHER", category.getAttribute("android:name"))
            assertEquals("android.intent.action.MAIN", action.getAttribute("android:name"))
        }
        assertEquals("default", choices.first().id)
        val services = doc.getElementsByTagName("service")
        val tiles = (0 until services.length).map { services.item(it) as Element }
            .filter { it.getAttribute("android:permission") == "android.permission.BIND_QUICK_SETTINGS_TILE" }
        assertEquals(setOf(".NoiseTile", ".LatencyTile", ".SpatialTile", ".WindTile"),
            tiles.map { it.getAttribute("android:name") }.toSet())
        assertEquals(4, tiles.map { it.getAttribute("android:icon") }.toSet().size)
        for (tile in tiles) {
            val action = tile.getElementsByTagName("action").item(0) as Element
            assertEquals("android.service.quicksettings.action.QS_TILE", action.getAttribute("android:name"))
        }
    }
}
