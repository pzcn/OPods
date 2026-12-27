package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

class DashboardLayoutTest {
    private val common = listOf("usage", "codec", "white")
    private val retired = listOf("wear", "lost", "fit", "gestures")

    @Test fun defaultGridUsesSupportedWideCardsAndOnlyCompleteExtraRows() {
        val priority = listOf("posture", "spatial", "game", "hires", "sound", "wind", "finder")
        for (wide in listOf(emptyList(), listOf("anc"), listOf("dual"), listOf("anc", "dual"))) {
            for (mask in 0 until (1 shl priority.size)) {
                val supported = priority.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
                val paired = supported.take(supported.size - supported.size % 2)
                val order = defaultDashboard((wide + common + supported + retired).reversed())
                assertEquals(wide + common + paired, order)
                assertEquals((wide + "usage").map { listOf(it) } + (common.drop(1) + paired).chunked(2),
                    dashboardRows(order, 2))
            }
        }
    }

    @Test fun spinRampsAndDoesNotJumpAfterAStalledFrame() {
        val speed = 1.0 / 18
        assertEquals(0.0, spinStep(0.0, .05, speed), 1e-8)
        assertEquals(Math.PI / 180.0, spinStep(.65, .05, speed), 1e-8)
        assertEquals(spinStep(1.0, .1, speed), spinStep(1.0, 5.0, speed), 1e-8)
    }

    @Test fun wideControlKeepsItsPlaceInTheGrid() {
        val cards = listOf("wind", "anc", "dual", "game", "codec")
        assertEquals(listOf(listOf("wind"), listOf("anc"), listOf("dual"), listOf("game", "codec")),
            dashboardRows(cards, 2))
        assertEquals(cards.map { listOf(it) }, dashboardRows(cards, 1))
        assertEquals(emptyList<List<String>>(), dashboardRows(emptyList(), 2))
    }

    @Test fun fourColumnsRequireEnoughRoomForEachSmallCard() {
        assertEquals(2, dashboardColumns(360.dp, 1f))
        assertEquals(2, dashboardColumns(651.dp, 1f))
        assertEquals(4, dashboardColumns(652.dp, 1f))
        assertEquals(2, dashboardColumns(720.dp, 1.2f))
        assertEquals(4, dashboardColumns(824.dp, 1.2f))
    }

    @Test fun tabletRowsUseTheEditorSpansWithoutReorderingOrStretchingTheLastCard() {
        val cards = listOf("anc", "dual", "usage", "codec", "white", "posture", "game", "spatial")
        assertEquals(listOf(listOf("anc", "dual"), listOf("usage"),
            listOf("codec", "white", "posture", "game"), listOf("spatial")), dashboardRows(cards, 4))
        assertEquals(listOf(2, 2, 4, 1, 1, 1, 1, 1), cards.map { dashboardSpan(it, 4) })
        val custom = listOf("codec", "dual", "anc", "game", "usage", "white")
        assertEquals(listOf(listOf("codec", "dual"), listOf("anc", "game"),
            listOf("usage"), listOf("white")), dashboardRows(custom, 4))
        for (columns in listOf(1, 2, 4)) {
            assertEquals(custom, dashboardRows(custom, columns).flatten())
        }
    }

    @Test fun retiredCardsLeaveCustomOrderAndIntentionalEmptyLayoutsAlone() {
        val order = listOf("listening", "batteryTrend", "white", "dual", "anc")
        assertEquals(order, resolveDashboard(retired + order, common))
        assertEquals(common, resolveDashboard(retired, common))
        assertEquals(common, resolveDashboard(null, common))
        assertEquals(emptyList<String>(), resolveDashboard(emptyList(), common))
        assertEquals(listOf(listOf("listening", "batteryTrend"), listOf("white"), listOf("dual"), listOf("anc")),
            dashboardRows(order, 2))
        val offline = PodsState(json("selectedDevice" to "AA", "savedDevices" to listOf(json("address" to "AA",
            "controlKeys" to retired + listOf("gesture.1.1.2", "cycle", "cycleRight")))))
        assertEquals(common, offline.dashboardCards())
        assertEquals(emptyList<String>(), PodsState().dashboardCards())
    }

    @Test fun historyCardsNeverDuplicateTheCombinedCard() {
        val old = listOf("white", "listening", "codec", "batteryTrend")
        for (saved in listOf(old, old - "listening", old - "batteryTrend")) {
            assertEquals(saved, resolveDashboard(saved, common))
            assertEquals(listOf("listening", "batteryTrend", "codec", "white"), dashboardOptions(common, saved))
        }
        assertEquals(listOf("usage", "white"), dashboardLayout(listOf("listening", "usage", "white", "batteryTrend")))
        assertEquals(common, dashboardOptions(common, emptyList()))
        assertEquals(common, dashboardOptions(common, common))
    }

    @Test fun wideCardsBreakPairsEvenAfterDragging() {
        assertEquals(listOf("anc", "dual", "usage"), wideDashboardCards)
        assertEquals(listOf(listOf("codec"), listOf("usage"), listOf("white")),
            dashboardRows(reorderDashboard(common, common, 0, 1), 2))
        val initial = listOf("white", "listening", "anc", "game", "dual", "batteryTrend")
        assertEquals(listOf(listOf("white", "listening"), listOf("anc"), listOf("game"),
            listOf("dual"), listOf("batteryTrend")), dashboardRows(initial, 2))
        val moved = reorderDashboard(initial, initial, 0, 3)
        assertEquals(listOf(listOf("listening"), listOf("anc"), listOf("game", "white"),
            listOf("dual"), listOf("batteryTrend")), dashboardRows(moved, 2))
        assertEquals(moved.map { listOf(it) }, dashboardRows(moved, 1))
    }

    @Test fun batteryOnlyDeviceAlwaysHasTwoDefaultRowsEvenWithoutFirmware() {
        fun available(firmware: String) = PodsState(frame = json(
            "id" to 12L, "address" to "AA", "phase" to "connected",
            "device" to json("verified" to true, "ready" to true, "controlsReady" to true,
                "initialReadsComplete" to true, "firmware" to firmware, "parts" to listOf(json("percent" to 75))),
        )).dashboardCards()
        for (firmware in listOf("", "1.2.3")) {
            assertEquals(common, available(firmware))
            assertEquals(common, defaultDashboard(available(firmware)))
        }
    }

    @Test fun cachedInventoryDoesNotMixInPartialLiveReports() {
        val state = PodsState(frame = json("id" to 12L, "address" to "AA", "phase" to "connected",
            "device" to json("verified" to true, "ready" to true, "controlsReady" to true,
                "initialReadsComplete" to false, "peers" to listOf(json()), "posture" to json(),
                "curves" to listOf(json()))))
        assertEquals(listOf("dual") + common + listOf("posture", "sound"), state.dashboardCards())
        assertEquals(common + "game", state.dashboardCards(setOf("game"), includeLive = false))
    }

    @Test fun partialDeviceReportDoesNotDiscardHiddenCards() {
        val layout = dashboardLayout(listOf("device", "wear", "wind", "posture", "peers", "battery", "dual", "game"))
        assertEquals(listOf("wind", "posture", "dual", "game"), layout)
        assertEquals(listOf("game", "posture", "wind", "dual"),
            reorderDashboard(layout, listOf("wind", "game", "dual"), 2, 0))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h900dp-xhdpi")
class DashboardEditorWidthTest {
    @get:Rule val ui = createComposeRule()

    private fun editorScreen(): Screen {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
            "ready" to true, "verified" to true, "controlsReady" to true,
            "controls" to json("anc" to json("value" to 1, "options" to listOf(1, 5, 2))))))
        return Screen(vm.state.value, vm, { _, _, _ -> }, {}, {}, {})
    }

    @Config(qualifiers = "w800dp-h1100dp-xhdpi")
    @Test fun tabletEditorReservesTheSameSpansOnBothSidesOfTheDivider() {
        val shown = listOf("anc", "dual", "usage", "white")
        val screen = editorScreen()
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                screen.DashboardEditor(shown, shown + "codec", shown, 4)
            }
        }
        fun visible(id: String) = ui.onNodeWithContentDescription("长按拖动排序 · " + cardTitle(id))
        visible("anc").assertWidthIsEqualTo(378.dp)
        visible("dual").assertWidthIsEqualTo(378.dp)
        visible("usage").assertWidthIsEqualTo(768.dp)
        visible("white").assertWidthIsEqualTo(183.dp)
        ui.onNodeWithContentDescription("长按拖动显示 · " + cardTitle("codec")).assertWidthIsEqualTo(183.dp)
    }

    @Test fun onlyMeasuredCardsCountTowardTheOverlayAndGapsBlockTheModel() {
        // 900 dp window, 100 dp reserved for the dock, 600 dp of cards meets the 75% threshold.
        val scroll = ScrollState(300)
        val cardHeight = mutableStateOf(600.dp)
        var taps = 0
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                DashboardFeed(scroll, 100.dp, overview = {
                    Box(Modifier.fillMaxWidth().height(320.dp).testTag("overview").clickable { taps++ })
                }) {
                    Box(Modifier.fillMaxWidth().height(cardHeight.value).testTag("stack"))
                }
            }
        }
        fun y(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y
        val density = ui.density.density
        assertEquals(0f, y("overview"), 1f)
        assertEquals(332 * density - 300, y("stack"), 1f)
        ui.runOnIdle { assertEquals((320 * density).toInt(), scroll.maxValue) }
        ui.onRoot().performTouchInput {
            click(androidx.compose.ui.geometry.Offset(8f * density, 250f * density))
            click(androidx.compose.ui.geometry.Offset(8f * density, 100f * density))
        }
        ui.runOnIdle {
            assertEquals(1, taps)
            cardHeight.value = 590.dp
        }
        // The same layout with a shorter stack moves as one, without extra scrolling space.
        assertEquals(-122 * density, y("overview"), 1f)
        assertEquals((122 * density).toInt(), scroll.maxValue)
        ui.runOnIdle { cardHeight.value = 200.dp }
        assertEquals(0f, y("overview"), 1f)
        assertEquals(0, scroll.maxValue)
    }

    @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    @Test fun shortLandscapeWindowScrollsTheOverviewWithTheCards() {
        val scroll = ScrollState(240)
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                DashboardFeed(scroll, 100.dp, overview = {
                    Box(Modifier.fillMaxWidth().height(320.dp).testTag("overview"))
                }) {
                    Box(Modifier.fillMaxWidth().height(900.dp).testTag("stack"))
                }
            }
        }
        fun y(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y
        assertEquals(-240f, y("overview"), 1f)
        assertEquals(332 * ui.density.density - 240, y("stack"), 1f)
    }

    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    @Test fun verticalCreaseAppearingAndDisappearingKeepsBothPanesAndScrollInPlace() {
        val crease = PodsHinge(true, 420.dp, 420.dp)
        val hinge = mutableStateOf<PodsHinge?>(null)
        val scroll = ScrollState(240)
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                val active = rememberBookCrease(840.dp, 900.dp, hinge.value)
                CompositionLocalProvider(LocalPodsLayout provides podsLayout(840.dp, 900.dp, active)) {
                    DashboardFeed(scroll, 20.dp, overview = {
                        Box(Modifier.fillMaxWidth().height(300.dp).testTag("overview"))
                    }) {
                        Box(Modifier.fillMaxWidth().height(1500.dp).testTag("stack"))
                    }
                }
            }
        }
        fun geometry(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().let { it.positionInRoot to it.size }
        val overview = geometry("overview")
        val cards = geometry("stack")
        for (next in listOf(crease, null, crease)) {
            ui.runOnIdle { hinge.value = next }
            assertEquals(overview, geometry("overview"))
            assertEquals(cards, geometry("stack"))
            ui.runOnIdle { assertEquals(240, scroll.value) }
        }
    }

    @Test fun missingFoldReportRetainsOnlyTheVerticalCreaseWithinTheSameWindow() {
        val crease = PodsHinge(true, 397.dp, 397.dp)
        val hinge = mutableStateOf<PodsHinge?>(crease)
        val width = mutableStateOf(800.dp)
        var active: PodsHinge? = null
        ui.setContent { active = rememberBookCrease(width.value, 900.dp, hinge.value) }
        ui.runOnIdle { hinge.value = null }
        ui.runOnIdle {
            assertEquals(crease, active)
            width.value = 390.dp
        }
        ui.runOnIdle {
            assertEquals(null, active)
            width.value = 800.dp
        }
        for (other in listOf(PodsHinge(false, 450.dp, 450.dp), PodsHinge(true, 390.dp, 410.dp))) {
            ui.runOnIdle { hinge.value = crease }
            ui.runOnIdle { hinge.value = other }
            ui.runOnIdle {
                assertEquals(other, active)
                hinge.value = null
            }
            ui.runOnIdle { assertEquals(null, active) }
        }
    }

    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    @Test fun foldRepositionsTheSameModelAndScrollsOnlyTheCardsBeyondTheHinge() {
        val panes = mutableStateOf(PodsLayout(tablet = true))
        val scroll = ScrollState(0)
        val positions = DashboardPosition()
        var mounts = 0
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                CompositionLocalProvider(LocalPodsLayout provides panes.value) {
                    DashboardFeed(scroll, 20.dp, position = positions, overview = {
                        remember { mounts++ }
                        Box(Modifier.fillMaxWidth().height(300.dp).testTag("overview"))
                    }) {
                        Box(positions.row(listOf("anc")).fillMaxWidth().height(1500.dp).testTag("stack"))
                    }
                }
            }
        }
        fun position(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot
        val density = ui.density.density
        assertEquals(312 * density, position("stack").y, 1f)
        ui.runOnIdle { scroll.dispatchRawDelta(positions.header + 120f) }
        ui.runOnIdle { panes.value = podsLayout(840.dp, 900.dp, PodsHinge(true, 400.dp, 440.dp)) }
        ui.onNodeWithTag("overview").assertWidthIsEqualTo(394.dp)
        ui.onNodeWithTag("stack").assertWidthIsEqualTo(362.dp)
        assertEquals(462 * density, position("stack").x, 1f)
        ui.runOnIdle {
            assertEquals(120, scroll.value)
            scroll.dispatchRawDelta(-120f)
        }
        val initialY = position("stack").y
        ui.runOnIdle { scroll.dispatchRawDelta(100f) }
        assertEquals(initialY - 100f, position("stack").y, 1f)
        assertEquals(0f, position("overview").y, 1f)

        ui.runOnIdle {
            scroll.dispatchRawDelta(-100f)
            panes.value = podsLayout(840.dp, 900.dp, PodsHinge(false, 420.dp, 460.dp))
        }
        ui.onNodeWithTag("overview").assertWidthIsEqualTo(840.dp)
        assertEquals(478 * density, position("stack").y, 1f)
        ui.runOnIdle { scroll.dispatchRawDelta(120f) }
        assertEquals(478 * density - 120f, position("stack").y, 1f)
        assertEquals(0f, position("overview").y, 1f)
        ui.runOnIdle { assertEquals(1, mounts) }
    }

    @Test fun resetOnlyClearsTheCurrentDevicesLayoutOverride() {
        val app = RuntimeEnvironment.getApplication()
        DeviceStore.saveDashboard(app, "AA", org.json.JSONArray().put("game"))
        DeviceStore.saveDashboard(app, "BB", org.json.JSONArray())
        DeviceStore.saveDashboard(app, "AA", null)
        val stored = DeviceStore.dashboards(app)
        assertEquals(false, stored.has("AA"))
        assertEquals(emptyList<String>(), stored.getJSONArray("BB").strings())
    }

    @Test fun unpairedCardsKeepOneCellOnEitherSideOfTheDivider() {
        val shown = listOf("white", "anc", "batteryTrend")
        val screen = editorScreen()
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                screen.DashboardEditor(shown, shown + "listening", shown, 2)
            }
        }
        fun visible(id: String) = ui.onNodeWithContentDescription("长按拖动排序 · " + cardTitle(id))
        fun hidden(id: String) = ui.onNodeWithContentDescription("长按拖动显示 · " + cardTitle(id))
        visible("white").assertWidthIsEqualTo(158.dp)
        visible("anc").assertWidthIsEqualTo(328.dp)
        visible("batteryTrend").assertWidthIsEqualTo(158.dp)
        hidden("listening").assertWidthIsEqualTo(158.dp)
        ui.onNodeWithContentDescription("移除 " + cardTitle("white")).performClick()
        hidden("white").assertWidthIsEqualTo(158.dp)
        ui.onNodeWithContentDescription("添加 " + cardTitle("white")).performClick()
        visible("white").assertWidthIsEqualTo(158.dp)
    }

    @Test fun lastSeparateHistoryCardCanBeAddedBackBeforeResettingToTheWideCard() {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        vm.accept(json("phase" to "preview", "id" to 12L, "device" to json(
            "ready" to true, "verified" to true, "controlsReady" to true)))
        val defaults = listOf("usage", "codec", "white")
        val screen = Screen(vm.state.value, vm, { _, _, _ -> }, {}, {}, {})
        ui.setContent {
            MiuixKit.Theme(Appearance(false, Color(0xff006d61), "", false, GlassMode.Off)) {
                screen.DashboardEditor(listOf("listening"), defaults, defaults, 2)
            }
        }
        fun action(label: String) = ui.onNodeWithContentDescription(label)
        action("移除 今日听音").performClick()
        action("添加 今日听音").performClick()
        action("长按拖动排序 · 今日听音").assertWidthIsEqualTo(158.dp)
        action("恢复默认").performClick()
        action("长按拖动排序 · 听音与电量").assertWidthIsEqualTo(328.dp)
        action("添加 电量变化").assertDoesNotExist()
        action("添加 今日听音").assertDoesNotExist()
    }
}
