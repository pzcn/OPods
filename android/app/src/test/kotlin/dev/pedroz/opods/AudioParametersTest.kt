package dev.pedroz.opods

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AudioParametersTest {
    private val aac = AudioFormatInfo("aac", "AAC", rate = 3, bits = 1, channel = 3)
    private val ldac = AudioFormatInfo("ldac", "LDAC", rate = 8, bits = 2, channel = 2, ldac = true)
    private val choices = listOf(aac, ldac, ldac.copy(rate = 3, bits = 1, channel = 1))
    private val first = "AA:BB:CC:DD:EE:FF"
    private val second = "AA:BB:CC:DD:EE:11"

    @Test fun defaultPanelLeavesTheCodecToAndroid() {
        val initial = AudioPanelState()
        assertEquals(AudioAccess.BASIC, initial.access)
        assertFalse(initial.canWrite)
        assertFalse(initial.preference.auto)
        assertFalse(AudioParameters.supports(choices, initial.preference))
        assertFalse(AudioParameters.matches(ldac, initial.preference))
        assertTrue(AudioParameters.rates(choices, initial.preference).isEmpty())
    }

    @Test fun optionsRespectTheOtherFieldsInTheSameRecord() {
        val pref = AudioPreference("ldac")
        assertEquals(listOf(1, 2, 8), AudioParameters.rates(choices, pref))
        assertEquals(listOf(8), AudioParameters.rates(choices, pref.copy(bits = 2)))
        assertEquals(listOf(1), AudioParameters.depths(choices, pref.copy(rate = 2)))
        assertEquals(listOf(2), AudioParameters.channels(choices, pref.copy(bits = 2)))
        assertTrue(AudioParameters.supports(choices, pref.copy(rate = 8, bits = 2, channel = 2)))
        assertFalse(AudioParameters.supports(choices, pref.copy(rate = 8, bits = 1)))
        assertFalse(AudioParameters.supports(choices, pref.copy(rate = 1, channel = 2)))
        assertFalse(AudioParameters.supports(choices, pref.copy(codec = "id-1234")))
    }

    @Test fun masksUnknownValuesAndOtherCodecsCannotBeSubmittedAsLdacOptions() {
        val pref = AudioPreference("ldac", quality = 1003)
        for (quality in 1000..1003) {
            assertTrue(AudioParameters.supports(choices, pref.copy(quality = quality)))
        }
        assertFalse(AudioParameters.supports(choices, pref.copy(codec = "aac")))
        assertFalse(AudioParameters.supports(choices, pref.copy(quality = 1004)))
        val unknown = listOf(aac.copy(rate = 0x43, bits = 3))
        assertFalse(AudioParameters.supports(unknown, AudioPreference("aac", rate = 3)))
        assertFalse(AudioParameters.supports(unknown, AudioPreference("aac", bits = 3)))
        assertFalse(AudioParameters.supports(unknown, AudioPreference("aac", channel = 3)))
        assertFalse(AudioParameters.supports(unknown, AudioPreference("aac", rate = 64)))
        assertEquals(listOf(1, 2), AudioParameters.rates(unknown, AudioPreference("aac")))
    }

    @Test fun readbackMustMatchAllRequestedValuesExactly() {
        val pref = AudioPreference("ldac", rate = 8, quality = 1001)
        assertFalse(AudioParameters.matches(null, pref))
        assertFalse(AudioParameters.matches(ldac, pref))
        assertFalse(AudioParameters.matches(ldac.copy(quality = 1000), pref))
        assertFalse(AudioParameters.matches(ldac.copy(rate = 10, quality = 1001), pref))
        assertFalse(AudioParameters.matches(ldac.copy(rate = 0, quality = 1001), pref))
        assertTrue(AudioParameters.matches(ldac.copy(quality = 1001), pref))
        assertTrue(AudioParameters.matches(ldac, AudioPreference("ldac", auto = true)))
        assertFalse(AudioParameters.matches(ldac, AudioPreference("aac")))
    }

    @Test fun unknownAndCombinedValuesAreNotShownAsNegotiatedFields() {
        assertEquals("44.1 kHz", AudioParameters.rateLabel(1))
        assertEquals("96 kHz", AudioParameters.rateLabel(8))
        assertEquals("192 kHz", AudioParameters.rateLabel(32))
        assertEquals(tr("24 位", "24 bit"), AudioParameters.bitsLabel(2))
        assertEquals(tr("立体声", "Stereo"), AudioParameters.channelLabel(2))
        assertEquals(tr("自适应", "Adaptive"), AudioParameters.qualityLabel(1003))
        for (value in listOf(0, 3, 999)) {
            assertEquals("—", AudioParameters.rateLabel(value))
            assertEquals("—", AudioParameters.bitsLabel(value))
            assertEquals("—", AudioParameters.channelLabel(value))
            assertEquals("—", AudioParameters.qualityLabel(value))
        }
    }

    @Test fun storageIsLocalToOneAddressAndResetDisablesReapplication() {
        val app = RuntimeEnvironment.getApplication()
        val pref = AudioPreference("ldac", rate = 8, bits = 2, channel = 2, quality = 1002, auto = true)
        val other = AudioPreference("id-327307049727")
        AudioPreferenceStore.save(app, first.lowercase(), pref)
        AudioPreferenceStore.save(app, second, other)
        AudioPreferenceStore.save(app, "preview:x3", pref)
        assertEquals(AudioPreference(), AudioPreferenceStore.load(app, "preview:x3"))
        assertEquals(pref, AudioPreferenceStore.load(app, first))
        AudioPreferenceStore.save(app, first, AudioPreference())
        assertEquals(AudioPreference(), AudioPreferenceStore.load(app, first))
        assertEquals(other, AudioPreferenceStore.load(app, second))
        AudioPreferenceStore.clear(app, second)
        assertEquals(AudioPreference(), AudioPreferenceStore.load(app, second))
    }

    @Test fun invalidStoredPreferencesNeverEnableAutomaticWrites() {
        val app = RuntimeEnvironment.getApplication()
        AudioPreferenceStore.save(app, first, AudioPreference("aptx-hd", rate = 3, auto = true))
        assertEquals(AudioPreference(), AudioPreferenceStore.load(app, first))
        val storage = app.getSharedPreferences("opods_audio", Context.MODE_PRIVATE)
        for (value in listOf(
            "{", """{"codec":"aac","auto":true}""",
            """{"codec":"aac","rate":0,"bits":0,"channel":0,"quality":1000,"auto":true}""",
            """{"codec":"aac","rate":0,"bits":0,"channel":0,"quality":0,"auto":"true"}""",
            """{"codec":"aac","rate":-1,"bits":0,"channel":0,"quality":0,"auto":true}""",
        )) {
            storage.edit().putString(first, value).apply()
            assertEquals(AudioPreference(), AudioPreferenceStore.load(app, first))
        }
    }
}
