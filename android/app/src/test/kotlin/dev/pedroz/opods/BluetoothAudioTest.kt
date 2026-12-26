package dev.pedroz.opods

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BluetoothAudioTest {
    private val ready = PrivilegeState(status = AccessStatus.READY)
    private val shizuku = AudioPanelState(access = AudioAccess.SHIZUKU, canWrite = true)
    private val companion = AudioPanelState(access = AudioAccess.COMPANION, canWrite = true)
    private val passive = AudioPanelState()

    @Test fun authorizedShizukuIsFirstAndStopsFurtherQueries() = runBlocking {
        val result = readAudioParameters(ready) {
            assertEquals(AudioAccess.SHIZUKU, it)
            shizuku
        }
        assertSame(shizuku, result)
    }

    @Test fun unavailableOrReadOnlyShizukuFallsBackToCompanion() = runBlocking {
        for (limited in listOf(null, shizuku.copy(canWrite = false))) {
            val order = mutableListOf<AudioAccess>()
            val result = readAudioParameters(ready) {
                order.add(it)
                if (it == AudioAccess.SHIZUKU) limited else companion
            }
            assertSame(companion, result)
            assertEquals(listOf(AudioAccess.SHIZUKU, AudioAccess.COMPANION), order)
        }
    }

    @Test fun noGrantOrRootNeverInvokesShizukuAndFallsBackToPassiveWithoutAssociation() = runBlocking {
        for (state in listOf(PrivilegeState(), ready.copy(method = PrivilegeMethod.ROOT),
            ready.copy(status = AccessStatus.DENIED), ready.copy(status = AccessStatus.UNAVAILABLE))) {
            val order = mutableListOf<AudioAccess>()
            assertSame(passive, readAudioParameters(state) {
                order.add(it)
                if (it == AudioAccess.BASIC) passive else null
            })
            assertEquals(listOf(AudioAccess.COMPANION, AudioAccess.BASIC), order)
        }
    }

    @Test fun onlyAReadbackWithTheRequestedFieldsCanConfirmAnApply() {
        val pref = AudioPreference("ldac", rate = 8, quality = 1001)
        val observed = AudioFormatInfo("ldac", "LDAC", rate = 8, quality = 1001, ldac = true)
        assertEquals(AudioResult.UNCONFIRMED, negotiatedResult(null, pref))
        assertEquals(AudioResult.UNCONFIRMED, negotiatedResult(observed.copy(quality = 0), pref))
        assertEquals(AudioResult.FALLBACK, negotiatedResult(observed.copy(rate = 2), pref))
        assertEquals(AudioResult.FALLBACK, negotiatedResult(AudioFormatInfo("aac", "AAC"), pref))
        assertEquals(AudioResult.APPLIED, negotiatedResult(observed, pref))
    }
}
