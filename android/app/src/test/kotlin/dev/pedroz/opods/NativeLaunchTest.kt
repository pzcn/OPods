package dev.pedroz.opods

import android.app.Application
import androidx.activity.ComponentActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class NativeLaunchTest {
    @Test fun firstLaunchRecreateAndFinishWithoutBluetooth() {
        val app: Application = RuntimeEnvironment.getApplication()
        WhitelistStore.setAutoEnabled(app, false)
        assertFalse(app.prefs().getBoolean(ONBOARDING_COMPLETE, true))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            assertTrue(ComponentActivity::class.java.isInstance(controller.get()))
            assertNotNull(Live.sink)
            val previous = Live.sink
            controller.recreate()
            assertNotSame(previous, Live.sink)
            assertFalse(app.prefs().getBoolean(ONBOARDING_COMPLETE, true))
        } finally {
            controller.pause().stop().destroy()
        }
        assertNull(Live.sink)
        assertNull(Live.music)
        assertNull(Live.service)
    }
}
