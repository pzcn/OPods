package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class NotificationMotionTest {
    @get:Rule val ui = createComposeRule()
    private val changes = mutableListOf<List<String>>()
    private val ringing = mutableStateOf(false)

    private fun show(renderer: PodsKit) {
        val env = json("notifActions" to listOf("anc", "game", "spatial", "wind"))
        val vm = PodsViewModel {}
        val dispatch: Dispatch = { method, args, done ->
            if (method == "notification") changes += args.getJSONArray("notifActions").strings()
            done(true)
        }
        ui.setContent {
            val frame = json("id" to 1L, "phase" to "preview")
            if (ringing.value) {
                val ring = json("value" to 1, "options" to listOf(0, 1))
                frame.put("device", json("ready" to true, "verified" to true, "controlsReady" to true,
                    "controls" to json("ring" to ring)))
            }
            val screen = Screen(PodsState(env, frame), vm, dispatch, {}, {}, {})
            renderer.Theme(Appearance(false, Color(DEFAULT_SEED_COLOR), "", false, GlassMode.Off)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    screen.Notifications(Page.Actions)
                }
            }
        }
        ui.waitForIdle()
    }

    @Test fun cancellingDragRestoresOrderAndPreviewWithoutWriting() {
        show(MiuixKit)
        fun handle(id: String) = ui.onNodeWithContentDescription(
            tr("拖动排序 · ", "Drag to reorder ") + controlName(id), useUnmergedTree = true,
        )
        val first = handle("anc")
        val second = handle("game")
        val preview = ui.onNodeWithText(tr("低延迟开", "Low latency on"))
        val start = first.fetchSemanticsNode().positionInRoot.y
        val step = second.fetchSemanticsNode().positionInRoot.y - start
        val initialX = preview.fetchSemanticsNode().positionInRoot.x
        first.performTouchInput { down(center); moveBy(Offset(0f, step)) }
        ui.mainClock.advanceTimeBy(350)
        assertTrue(second.fetchSemanticsNode().positionInRoot.y < start + step / 2)
        assertTrue(preview.fetchSemanticsNode().positionInRoot.x < initialX)
        first.performTouchInput { cancel() }
        ui.waitForIdle()
        assertEquals(start, first.fetchSemanticsNode().positionInRoot.y, 1f)
        assertEquals(initialX, preview.fetchSemanticsNode().positionInRoot.x, 1f)
        ui.runOnIdle { assertTrue(changes.isEmpty()) }
    }

    @Test fun standbyMovesIntoPreviewAndRingingImmediatelyReplacesIt() {
        show(Md3eKit)
        val row = ui.onNode(hasText(controlName("wind")) and isToggleable())
        val action = row.fetchSemanticsNode().config[SemanticsActions.CustomActions]
            .single { it.label == tr("上移", "Move up") }
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread {
                assertTrue(action.action())
                assertEquals(listOf(listOf("anc", "game", "wind", "spatial")), changes)
                Snapshot.sendApplyNotifications()
            }
            ui.mainClock.advanceTimeBy(80)
            val promoted = ui.onNodeWithText(tr("抗风噪开", "Wind on"))
            promoted.assertExists()
            ui.runOnUiThread {
                ringing.value = true
                Snapshot.sendApplyNotifications()
            }
            ui.mainClock.advanceTimeByFrame()
            ui.onNodeWithText(tr("停止响铃", "Stop ringing")).assertIsDisplayed()
            promoted.assertDoesNotExist()
            ui.runOnIdle { assertEquals(listOf(listOf("anc", "game", "wind", "spatial")), changes) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }
}
