package dev.pedroz.opods

import android.content.ComponentName
import android.graphics.Color
import android.os.Looper
import android.view.WindowManager.LayoutParams
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = App::class)
class SystemBarsTest {
    @Test @Config(qualifiers = "notnight")
    fun lightLaunchDrawsBehindBothBars() = checkLaunchTheme(light = true)

    @Test @Config(qualifiers = "night")
    fun darkLaunchDrawsBehindBothBars() = checkLaunchTheme(light = false)

    private fun checkLaunchTheme(light: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        val theme = app.resources.newTheme().apply { applyStyle(info.themeResource, true) }
        val attrs = theme.obtainStyledAttributes(intArrayOf(
            android.R.attr.windowDrawsSystemBarBackgrounds,
            android.R.attr.statusBarColor, android.R.attr.navigationBarColor,
            android.R.attr.windowLightStatusBar, android.R.attr.windowLightNavigationBar,
        ))
        try {
            assertTrue(attrs.getBoolean(0, false))
            assertEquals(Color.TRANSPARENT, attrs.getColor(1, Color.BLACK))
            assertEquals(Color.TRANSPARENT, attrs.getColor(2, Color.BLACK))
            assertEquals(light, attrs.getBoolean(3, !light))
            assertEquals(light, attrs.getBoolean(4, !light))
        } finally {
            attrs.recycle()
        }
    }

    @Suppress("DEPRECATION")
    @Test fun mainWindowKeepsBothBarsTransparent() {
        WhitelistStore.setAutoEnabled(RuntimeEnvironment.getApplication(), false)
        // The welcome screen keeps scheduling frames. Bound the clock during setup on API 30.
        ShadowChoreographer.setPaused(true)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            shadowOf(Looper.getMainLooper()).idleFor(ShadowChoreographer.getFrameDelay().multipliedBy(2))
            val window = controller.get().window
            val flags = window.attributes.flags
            assertTrue(flags and LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0)
            assertEquals(0, flags and (LayoutParams.FLAG_TRANSLUCENT_STATUS or LayoutParams.FLAG_TRANSLUCENT_NAVIGATION))
            assertEquals(Color.TRANSPARENT, window.statusBarColor)
            assertEquals(Color.TRANSPARENT, window.navigationBarColor)
            assertFalse(window.isStatusBarContrastEnforced)
            assertFalse(window.isNavigationBarContrastEnforced)
            assertEquals(LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, window.attributes.layoutInDisplayCutoutMode)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
