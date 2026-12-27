@file:Suppress("DEPRECATION")

package dev.pedroz.opods

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Read the shared SettingsLib 16 QPR1/QPR2 and 17 wire format independently of the writer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PanelParcelTest {
    private fun <T> parcel(block: Parcel.() -> T): T {
        val data = Parcel.obtain()
        return try { data.block() } finally { data.recycle() }
    }

    private fun icon(width: Int = 1) = Bitmap.createBitmap(width, 1, Bitmap.Config.ARGB_8888)

    private fun Parcel.readIcon(width: Int = 1) {
        val icon = readParcelable<Bitmap>(Bitmap::class.java.classLoader)
        assertEquals(width, requireNotNull(icon).width)
    }

    private fun Parcel.extras() = assertTrue(requireNotNull(readBundle()).isEmpty)

    @Test fun layoutKeepsSystemProfilesAndAppRowsInOrder() = parcel {
        val rows = (2001..2006).toList()
        PanelParcel.writeLayout(this, rows)
        setDataPosition(0)
        val items = linkedMapOf<Int, String?>()
        repeat(readInt()) {
            assertEquals(1, readInt()) // non-null typed DeviceSettingItem
            val id = readInt()
            assertFalse(items.containsKey(id))
            val owner = readString()
            val service = readString()
            val action = readString()
            assertFalse(readBoolean())
            val key = readString()
            items[id] = key
            if (id in rows) {
                assertEquals(BuildConfig.APPLICATION_ID, owner)
                assertEquals(ClipSettingsProvider::class.java.name, service)
                assertEquals(BuildConfig.APPLICATION_ID + ".SETTINGS_PROVIDER", action)
                assertNull(key)
            } else {
                assertNull(owner)
                assertNull(service)
                assertNull(action)
                assertFalse(key.isNullOrBlank())
            }
            extras() // No invisible profiles, optional items or Android 17 group indexes.
        }
        assertEquals(rows, items.filterValues { it == null }.keys.toList())
        val keys = items.values.filterNotNull()
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("action_buttons", items[6])
        assertEquals("bt_extra_control", items[8])
        assertEquals("spatial_audio_group", items[13])
        assertEquals("bluetooth_profiles", items[14])
        assertEquals("game_controller_settings", items[24])
        assertTrue(items.keys.indexOf(9) < items.keys.indexOf(rows.first()))
        assertTrue(items.keys.indexOf(rows.last()) < items.keys.indexOf(14))
        assertEquals(0, readInt()) // more-settings list
        assertNull(readString()) // null help Parcelable
        extras()
        assertEquals(0, dataAvail())
    }

    @Test fun switchAndLinkAreDistinctAdjacentActionPreferences() = parcel {
        val app = RuntimeEnvironment.getApplication()
        val intent = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        PanelParcel.writeSwitch(this, 2001, "Latency", icon(), checked = true, enabled = false)
        PanelParcel.writeLink(this, 2006, "More", icon(), intent)
        setDataPosition(0)
        assertEquals(2001, readInt())
        extras()
        assertEquals(1, readInt())
        assertEquals("Latency", readString())
        assertNull(readString())
        readIcon()
        assertEquals(0, readInt()) // no launch action on switch
        assertTrue(readBoolean())
        assertTrue(readBoolean())
        assertFalse(readBoolean())
        extras()

        assertEquals(2006, readInt())
        extras()
        assertEquals(1, readInt())
        assertEquals("More", readString())
        assertEquals("OPods", readString())
        readIcon()
        assertEquals(2, readInt()) // DeviceSettingPendingIntentAction
        assertEquals(intent, readParcelable<PendingIntent>(PendingIntent::class.java.classLoader))
        extras()
        assertFalse(readBoolean())
        assertFalse(readBoolean())
        assertTrue(readBoolean())
        extras()
        assertEquals(0, dataAvail())
    }

    @Test fun segmentsHaveTypedLabelsIconsAndIndependentSelectionAndEnabledFlags() {
        for (size in 2..4) parcel {
            val labels = listOf("ANC", "Off", "Transparency", "Adaptive").take(size)
            val icons = List(size) { icon(it + 1) }
            PanelParcel.writeMulti(this, 2002, "Modes", labels, icons, size - 1, enabled = false)
            setDataPosition(0)
            assertEquals(2002, readInt())
            extras()
            assertEquals(2, readInt())
            assertEquals("Modes", readString())
            assertEquals(size, readInt())
            labels.forEachIndexed { i, label ->
                assertEquals(1, readInt())
                assertEquals(label, readString())
                readIcon(i + 1)
                extras()
            }
            assertEquals(size - 1, readInt())
            assertTrue(readBoolean())
            assertFalse(readBoolean())
            extras()
            assertEquals(0, dataAvail())
        }
    }

    private fun update(
        type: Int, index: Int, id: Int = 2001, present: Int = 1, truncated: Boolean = false,
        trailing: Boolean = false,
    ) = parcel {
        writeInt(present)
        writeInt(id)
        writeBundle(Bundle.EMPTY)
        writeInt(type)
        writeInt(index)
        if (!truncated) writeBundle(Bundle.EMPTY)
        if (trailing) writeInt(0)
        setDataPosition(0)
        PanelParcel.readUpdate(this)
    }

    @Test fun typedUpdatesKeepSwitchAndSegmentSemantics() {
        for (i in 0..1) assertEquals(PanelParcel.Update(2001, i, true), update(1, i))
        for (i in 0..3) assertEquals(PanelParcel.Update(2001, i, false), update(2, i))
    }

    @Test fun malformedUpdatesCannotChangeTheEarbuds() {
        assertNull(parcel { PanelParcel.readUpdate(this) })
        assertNull(update(1, 0, present = 0))
        assertNull(update(1, 0, id = 0))
        assertNull(update(1, 2))
        assertNull(update(2, -1))
        assertNull(update(2, 4))
        assertNull(update(3, 0))
        assertNull(update(1, 0, truncated = true))
        assertNull(update(2, 1, trailing = true))
    }
}
