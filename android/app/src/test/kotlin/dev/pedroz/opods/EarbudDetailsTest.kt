package dev.pedroz.opods

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EarbudDetailsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun showOnlyReportedDetailsInMiuix() = verify(MiuixKit)
    @Test fun showOnlyReportedDetailsInMd3e() = verify(Md3eKit)

    private fun verify(renderer: PodsKit) {
        NativeLanguage.resolve("zh", "zh")
        val vm = PodsViewModel {}
        val requests = mutableListOf<Pair<Long, Boolean>>()
        val dispatch: Dispatch = { method, args, done ->
            if (method == "earbudInfo") requests += args.getLong("id") to args.getBoolean("active")
            done(true)
        }
        fun state(details: JSONObject? = null, phase: String = "connected", busy: Boolean = false) =
            PodsState(frame = json("id" to 84L, "address" to "BB", "phase" to phase, "device" to json(
                "ready" to true, "verified" to true, "controlsReady" to true,
                "activeTask" to if (busy) "fit" else null, "earbudInfo" to details,
            )))
        val details = json(
            "identity" to json("leftSn" to "EXAMPLE12", "productDate" to "20261203", "model" to "ETC12"),
            "readings" to json(
                "left" to json("voltageMv" to 3834, "percent" to 81, "temperatureC" to 29.5),
                "right" to json("percent" to 255),
                "usb" to json("temperatureRangeC" to listOf(19, 34)),
            ),
        )
        val current = mutableStateOf(state(details, "preview"))
        val readOnly = mutableStateOf(false)
        ui.setContent {
            renderer.Theme(Appearance(false, Color(0xff006d61), "vivid", false).copy(glass = GlassMode.Off)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Screen(current.value, vm, dispatch, {}, {}, {}, readOnly.value).EarbudDetails()
                }
            }
        }
        ui.onNodeWithText("硬件信息").assertDoesNotExist()
        ui.runOnIdle { readOnly.value = true; current.value = state() }
        ui.runOnIdle { readOnly.value = false; current.value = state(busy = true) }
        ui.runOnIdle { assertEquals(0, requests.size); current.value = state() }
        ui.onNodeWithText("设备读数").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(84L to true), requests); current.value = state(details) }
        ui.onNodeWithText("2026-12-03").assertExists()
        ui.onNodeWithText("81% · 3834 mV · 29.5 °C").assertExists()
        ui.onNodeWithText("历史温度 19–34 °C").assertExists()
        ui.onNodeWithText("右耳").assertDoesNotExist()
        ui.onNodeWithText("EXAMPLE12").assertDoesNotExist()
        assertFalse(discoveryExport(current.value).contains("EXAMPLE12"))
        ui.onNodeWithText("序列号").performScrollTo().performClick()
        ui.onNodeWithText("EXAMPLE12").assertExists()
        ui.runOnIdle { current.value = state(details, "idle") }
        ui.onNodeWithText("EXAMPLE12").assertDoesNotExist()
        ui.onNodeWithText("硬件信息").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(84L to true, 84L to false), requests) }
    }
}
