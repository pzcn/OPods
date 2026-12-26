package dev.pedroz.opods

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.MediaStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CameraForegroundTest {
    @Test fun acceptsOnlyOneFocusedActivityAndDiscardsTheWindowTitle() {
        val camera = "    mCurrentFocus=Window{d6a430 u0 com.oplus.camera/com.oplus.camera.Camera}"
        assertEquals("com.oplus.camera", focusedPackage(listOf(camera)))
        assertEquals("org.example.cam2", focusedPackage(listOf(
            "mCurrentFocus = Window{4DEbc6 u10 org.example.cam2/.CameraActivity}",
        )))
        assertNull(focusedPackage(emptyList()))
        assertNull(focusedPackage(listOf("mCurrentFocus=null")))
        assertNull(focusedPackage(listOf(camera, "mCurrentFocus=Window{abc u0 org.chat/.Room}")))
        assertNull(focusedPackage(listOf("mCurrentFocus=Window{abc u0 NotificationShade}")))
        assertNull(focusedPackage(listOf("mCurrentFocus=Window{abc u0 Dialog: com.oplus.camera/.Settings}")))
        assertNull(focusedPackage(listOf("mFocusedApp=ActivityRecord{abc u0 com.oplus.camera/.Camera}")))
        assertNull(focusedPackage(listOf(camera + " trailing text")))
    }

    @Test fun onlyEnabledExportedCameraLaunchersQualify() {
        val context = RuntimeEnvironment.getApplication()
        val pm = shadowOf(context.packageManager)
        fun register(pkg: String, action: String, isExported: Boolean = true) {
            val component = ComponentName(pkg, "$pkg.Launch")
            pm.addActivityIfNotPresent(component).apply {
                enabled = true
                exported = isExported
            }
            pm.addIntentFilterForActivity(component, IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        register("org.example.camera", MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        register("org.example.private", MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, isExported = false)
        register("org.example.attach", MediaStore.ACTION_IMAGE_CAPTURE)
        register("org.example.gallery", Intent.ACTION_PICK)
        assertEquals(setOf("org.example.camera"), context.cameraPackages())
    }
}
