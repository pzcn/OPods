package dev.pedroz.opods

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.PI
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w740dp-h820dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelInspectorMotionTest {
    @get:Rule val ui = createComposeRule()

    @Test fun returnTakesTheShortArcAndSettlesFasterAfterAFling() {
        val yaw = 4 * PI - .25
        assertEquals(yaw, modelReturnYaw(yaw, .25, 1f), 1e-6)
        assertEquals(4 * PI, modelReturnYaw(yaw, .25, .5f), 1e-6)
        assertEquals(4 * PI + .25, modelReturnYaw(yaw, .25, 0f), 1e-6)
        assertTrue(modelCloseMillis(.65f, 4f) < modelCloseMillis(.65f, 0f))
        assertTrue(modelCloseMillis(.65f, 0f) < modelCloseMillis(1f, 0f))
    }

    @Test fun unfoldingMovesTheReturnTargetAndCancellationPreservesTheViewer() {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        vm.environment(json(ONBOARDING_COMPLETE to true))
        val demo = JSONArray(File(requireNotNull(System.getProperty("opods.demo"))).readText())
        vm.accept(json("id" to 13L, "phase" to "preview", "device" to demo.getJSONObject(0)))
        val width = mutableStateOf(390.dp)
        lateinit var dispatcher: OnBackPressedDispatcher
        var exits = 0
        var fetches = 0
        val dispatch: Dispatch = { method, _, done ->
            if (method == "modelFetch") fetches++
            done(true)
        }
        ui.setContent {
            dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { exits++ }
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.width(width.value).fillMaxHeight()) {
                    OPodsApp(vm, dispatch, MiuixKit)
                }
            }
        }
        val model = "OPPO Enco X3"
        val viewer = "耳机模型预览"
        ui.onNodeWithContentDescription(model).performClick()
        // A resize can rebuild the photo's semantics node inside BoxWithConstraints.
        fun photoBounds() = ui.onNode(hasContentDescription(model) and
            hasAnyAncestor(hasContentDescription(viewer)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val folded = photoBounds()
        val initialFetches = fetches
        ui.runOnIdle { width.value = 740.dp }
        val expanded = photoBounds()
        assertTrue(expanded.center.x > folded.center.x)
        val back = BackEventCompat(Float.NaN, Float.NaN, .8f, BackEventCompat.EDGE_NONE)
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(back)
            dispatcher.dispatchOnBackProgressed(back)
        }
        ui.mainClock.advanceTimeBy(100)
        val partial = photoBounds()
        assertTrue(partial.width < expanded.width)
        // The enlarged viewer remains centered. Its return target moves to the left pane on unfold.
        val modelCenter = with(ui.density) { podsLayout(740.dp, 820.dp).leadingWidth.toPx() / 2f }
        assertTrue(modelCenter < folded.center.x)
        assertEquals(expanded.center.x + (modelCenter - expanded.center.x) * .8f * .45f, partial.center.x, 2f)
        ui.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        ui.mainClock.advanceTimeBy(650)
        assertEquals(expanded.width, photoBounds().width, 2f)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(64)
            ui.runOnUiThread { dispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(400)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithContentDescription(viewer).assertDoesNotExist()
        assertEquals(0, exits)
        assertEquals(initialFetches, fetches)
    }
}
