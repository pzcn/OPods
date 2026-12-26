package dev.pedroz.opods

import android.app.Application
import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PrivilegeControllerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val opened = mutableListOf<Pair<PrivilegeMethod, Boolean>>()
    private var presses = 0
    private var access = AccessStatus.READY
    private var screenOn = true
    private var focused: String? = "org.example.camera"
    private var lookupDelay = 0L
    private lateinit var changed: () -> Unit

    @Before fun clear() {
        app.getSharedPreferences("privileges", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun TestScope.controller() = PrivilegeController(app, this,
        open = { method, prompt, refresh ->
            opened.add(method to prompt)
            changed = refresh
            object : ShutterTransport {
                var closed = false
                override suspend fun authorize() = access
                override fun current() = if (closed) AccessStatus.INACTIVE else access
                override suspend fun foregroundPackage(): String? {
                    delay(lookupDelay)
                    return focused
                }
                override suspend fun send(): ShutterResult {
                    check(!closed && screenOn && access == AccessStatus.READY)
                    presses++
                    return ShutterResult.SENT
                }
                override fun close() { closed = true }
            }
        },
        screenUnlocked = { screenOn },
    )

    private fun TestScope.ready() = controller().also {
        it.perform(PrivilegeAction.AUTHORIZE)
        runCurrent()
        assertEquals(AccessStatus.READY, it.state.value.status)
    }

    @Test fun rootActivatesOnGrantButNeverOpensAShellOnRestart() = runTest {
        val first = controller()
        first.perform(PrivilegeAction.SELECT_ROOT)
        first.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertTrue(opened.isEmpty())
        first.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(AccessStatus.READY, first.state.value.status)
        assertEquals(0, presses)
        assertEquals(ShutterResult.SENT, first.pressShutter())
        first.close()
        val next = controller()
        next.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(listOf(PrivilegeMethod.ROOT to true), opened)
        assertEquals(PrivilegeState(method = PrivilegeMethod.ROOT), next.state.value)
        assertEquals(ShutterResult.UNAVAILABLE, next.pressShutter())
        assertEquals(1, presses)
    }

    @Test fun previousTestSwitchDoesNotOverrideTheLiveGrant() = runTest {
        val prefs = app.getSharedPreferences("privileges", Context.MODE_PRIVATE)
        for (oldValue in listOf(false, true)) {
            prefs.edit().putBoolean("shutter", oldValue).commit()
            val c = controller()
            assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
            c.perform(PrivilegeAction.AUTHORIZE)
            advanceUntilIdle()
            assertEquals(AccessStatus.READY, c.state.value.status)
            c.perform(PrivilegeAction.DISCONNECT)
            assertEquals(AccessStatus.INACTIVE, c.state.value.status)
            assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
            c.close()
        }
        assertEquals(0, presses)
    }

    @Test fun silentShizukuRestoreReactivatesWithoutSendingAKey() = runTest {
        ready().close()
        val restored = controller()
        restored.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(AccessStatus.READY, restored.state.value.status)
        assertEquals(listOf(PrivilegeMethod.SHIZUKU to true, PrivilegeMethod.SHIZUKU to false), opened)
        restored.perform(PrivilegeAction.DISCONNECT)
        restored.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(2, opened.size)
        assertEquals(AccessStatus.INACTIVE, restored.state.value.status)
        assertEquals(0, presses)
    }

    @Test fun lockedScreenAndSwitchingProvidersPreventDispatch() = runTest {
        val c = ready()
        screenOn = false
        assertEquals(ShutterResult.LOCKED, c.pressShutter())
        screenOn = true
        c.perform(PrivilegeAction.SELECT_ROOT)
        assertEquals(AccessStatus.INACTIVE, c.state.value.status)
        assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
        assertEquals(0, presses)
    }

    @Test fun lossAndRecoveryOfAccessToggleShutterWithoutSending() = runTest {
        val c = ready()
        access = AccessStatus.UNAVAILABLE
        changed()
        assertEquals(AccessStatus.UNAVAILABLE, c.state.value.status)
        assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
        access = AccessStatus.READY
        c.perform(PrivilegeAction.REFRESH)
        advanceUntilIdle()
        assertEquals(AccessStatus.READY, c.state.value.status)
        assertEquals(0, presses)
        assertEquals(ShutterResult.SENT, c.pressShutter())
        access = AccessStatus.DENIED
        assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
        assertEquals(AccessStatus.UNAVAILABLE, c.state.value.status)
        assertEquals(1, presses)
    }

    @Test fun missingShizukuCannotAuthorizeAndDoesNotFallBackToRoot() = runTest {
        val c = PrivilegeController(app, this)
        c.perform(PrivilegeAction.AUTHORIZE)
        advanceUntilIdle()
        assertEquals(AccessStatus.UNAVAILABLE, c.state.value.status)
        assertEquals(ShutterResult.UNAVAILABLE, c.pressShutter())
        assertFalse(c.state.value.busy)
        c.close()
    }

    @Test fun cameraGestureChecksFocusOnEveryShotAndNeverShootsOnAvailability() = runTest {
        val controller = ready()
        val status = mutableListOf<Boolean>()
        val shutter = EarbudShutter(this, controller, { setOf("org.example.camera") },
            { true }, { status += it }, { testScheduler.currentTime })
        shutter.trigger(0)
        shutter.availability(true)
        advanceUntilIdle()
        assertEquals(listOf(true), status)
        assertEquals(0, presses)
        shutter.trigger(testScheduler.currentTime)
        shutter.trigger(testScheduler.currentTime)
        advanceUntilIdle()
        assertEquals(1, presses)
        focused = "org.example.chat"
        shutter.trigger(testScheduler.currentTime)
        advanceUntilIdle()
        assertEquals(listOf(true, false), status)
        assertEquals(1, presses)
        focused = "org.example.camera"
        shutter.requestStatus()
        advanceUntilIdle()
        assertEquals(listOf(true, false, true), status)
        screenOn = false
        shutter.trigger(testScheduler.currentTime)
        advanceUntilIdle()
        assertEquals(1, presses)
        controller.close()
    }

    @Test fun lateGestureCannotCrossCameraLinkOrAuthorizationChanges() = runTest {
        val controller = ready()
        var current = true
        val shutter = EarbudShutter(this, controller, { setOf("org.example.camera") },
            { current }, {}, { testScheduler.currentTime })
        shutter.availability(true)
        advanceUntilIdle()
        lookupDelay = 1_300
        shutter.trigger(testScheduler.currentTime)
        advanceUntilIdle()
        lookupDelay = 25
        shutter.trigger(testScheduler.currentTime)
        runCurrent()
        current = false
        advanceUntilIdle()
        current = true
        shutter.trigger(testScheduler.currentTime)
        runCurrent()
        shutter.availability(false)
        advanceUntilIdle()
        shutter.availability(true)
        advanceUntilIdle()
        shutter.trigger(testScheduler.currentTime)
        runCurrent()
        controller.perform(PrivilegeAction.DISCONNECT)
        advanceUntilIdle()
        assertEquals(0, presses)
        controller.close()
    }
}
