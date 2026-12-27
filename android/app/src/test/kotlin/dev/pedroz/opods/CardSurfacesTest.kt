package dev.pedroz.opods

import android.app.Application
import android.app.Notification
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAppWidgetManager
import org.robolectric.shadow.api.Shadow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [CardSurfacesTest.WidgetManager::class])
class CardSurfacesTest {
    // Robolectric implements the ID overloads only. Capture the same RemoteViews
    // the platform receives for a provider and inflate them in the test host.
    @Implements(AppWidgetManager::class)
    class WidgetManager : ShadowAppWidgetManager() {
        lateinit var views: RemoteViews
        var updates = 0

        @Implementation
        protected fun updateAppWidget(provider: ComponentName, remoteViews: RemoteViews) {
            assertEquals(BatteryWidget::class.java.name, provider.className)
            views = remoteViews
            updates++
        }
    }

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val anc = json("value" to 1, "options" to JSONArray(listOf(1, 5, 2)))
    private val ring = json("value" to 0, "options" to listOf(0, 1))

    @Before fun connect() {
        Live.status = "connected"
        Live.session = 42L
        Live.snapshot = json("ready" to true, "verified" to true, "controlsReady" to true,
            "model" to "Enco X3", "controls" to json("anc" to anc, "ring" to ring))
    }

    @After fun disconnect() {
        WidgetHistory.clear()
        Live.address = null
        Live.status = "idle"
        Live.session = 0L
        Live.snapshot = JSONObject()
    }

    @Test fun notificationPublishesEarbudFinderAndRestoresControlsWhenItStops() {
        val original = Cards.monitor(app).actions.single().actionIntent
        ring.put("value", 1)
        val notification = Cards.monitor(app)
        val stop = shadowOf(notification.actions.single().actionIntent).savedIntent
        assertEquals("quick.ring.1.0", stop.action)
        assertEquals(42L, stop.getLongExtra("id", -1))
        assertEquals("耳机响铃中", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        ring.put("value", 0)
        assertEquals(original, Cards.monitor(app).actions.single().actionIntent)
        Live.session++
        assertNotEquals(original, Cards.monitor(app).actions.single().actionIntent)
        assertEquals(42L, shadowOf(original).savedIntent.getLongExtra("id", -1))
    }

    @Test fun widgetSkipsDuplicateUpdatesButRefreshesForNewHostsAndSessions() {
        Live.address = "AA"
        DeviceStore.upsertDevice(app, "AA", "Enco X3")
        val platform = AppWidgetManager.getInstance(app)
        val manager = Shadow.extract<WidgetManager>(platform)
        fun label(): String {
            val data = BatteryWidget.snapshot(app, QuickActions.available(Live.snapshot), false)
            val view = WidgetLayout(app, data).views(WidgetSize.Wide).apply(app, FrameLayout(app))
            return if (view.findViewById<android.view.View>(R.id.adjust).visibility != android.view.View.VISIBLE) ""
                else view.findViewById<TextView>(R.id.widgetAction0).text.toString()
        }
        BatteryWidget().onUpdate(app, platform, intArrayOf(1))
        assertEquals("Enco X3", manager.views.apply(app, FrameLayout(app)).findViewById<TextView>(R.id.model).text)
        assertEquals(CardLogic.noise(1), label())
        Live.snapshot.put("unrelated", 1)
        Cards.surfaces(app)
        assertEquals(1, manager.updates)
        BatteryWidget().onUpdate(app, platform, intArrayOf(2))
        assertEquals(2, manager.updates)
        Live.session++
        Cards.surfaces(app)
        assertEquals(3, manager.updates)
        Live.snapshot.put("busy", "anc")
        Cards.surfaces(app)
        assertTrue(label().contains("切换中"))
        Live.snapshot.remove("busy")
        anc.put("value", 5)
        Cards.surfaces(app)
        assertEquals("降噪", label())
        ring.put("value", 1)
        Cards.surfaces(app)
        assertEquals("", label())
    }
}
