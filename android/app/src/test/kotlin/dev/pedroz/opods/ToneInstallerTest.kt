package dev.pedroz.opods

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ToneInstallerTest {
    private val name = "067410"
    private val address = "AA:BB:CC:DD:EE:FF"
    private val sample = OfficialTones.Tone(name, 3, "zh-CN", 12, "猫",
        OfficialTones.Asset("unused", 4, "unused"), null)
    private fun state(session: Long = 5L, phase: String = "connected", product: String? = name,
                      color: Int? = 3, theme: Int = 1, status: String? = null): PodsState {
        val env = json("selectedDevice" to address,
            "savedDevices" to listOf(json("address" to address, "product" to name, "color" to 3)))
        val device = json("product" to product, "color" to color, "ready" to true, "controlsReady" to true,
            "verified" to true, "controls" to json("toneTheme" to json("value" to theme)))
        if (status != null) device.put("toneInstall", json("id" to 12, "percent" to 77, "status" to status))
        return PodsState(env, json("address" to address, "id" to session, "phase" to phase, "device" to device))
    }

    private var device = state()
    private val messages = mutableListOf<String>()
    private val cache = File(".")
    private var submitted = 0
    private val opkg = "OPKG".toByteArray()
    private fun installer(fetch: () -> ByteArray = { opkg }) = ToneInstaller({ device }, { messages.add(it) },
        download = { _, _ -> fetch() },
        submit = { s, t, bytes, sync ->
            assertEquals(device, s)
            assertSame(sample, t)
            assertArrayEquals(opkg, bytes)
            assertEquals(listOf(0,0,0,0), sync)
            submitted++
            true
        })

    @Test fun cachedMetadataPreviewAndWrongDeviceCannotStartADownload() {
        var downloads = 0
        val job = installer { downloads++; opkg }
        for (bad in listOf(state(color = null), state(product = null), state(product = "06E010"),
            state(color = 1), state(phase = "preview"), state(phase = "idle"), state(theme = 12))) {
            device = bad
            runBlocking { job.start(this, cache, bad, sample) }
        }
        assertEquals(0, downloads)
        assertEquals(0, submitted)
    }

    @Test fun reconnectDuringDownloadCannotSendBytesToTheNewSession() {
        val started = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val job = installer { started.countDown(); check(proceed.await(3, TimeUnit.SECONDS)); opkg }
        runBlocking {
            job.start(this, cache, device, sample)
            kotlinx.coroutines.yield()
            assertTrue(started.await(3, TimeUnit.SECONDS))
            device = state(session = 6)
            job.observe(device)
            proceed.countDown()
        }
        assertNull(job.progress.value)
        assertEquals(0, submitted)
        assertEquals(1, messages.size)
    }

    @Test fun downloadFailureStopsBeforeBluetooth() {
        val job = installer { throw java.io.IOException() }
        runBlocking { job.start(this, cache, device, sample) }
        assertEquals(0, submitted)
        assertNull(job.progress.value)
        assertEquals(1, messages.size)
    }

    @Test fun progressAndSuccessRequireNativeConfirmation() {
        val job = installer()
        runBlocking {
            job.start(this, cache, device, sample)
            job.start(this, cache, device, sample)
        }
        assertEquals(1, submitted)
        assertEquals(0, job.progress.value?.percent)
        val writing = state(status = "writing")
        assertFalse(writing.canEdit("toneTheme"))
        job.observe(writing)
        assertEquals(77, job.progress.value?.percent)
        assertTrue(messages.isEmpty())
        val done = state(theme = 12, status = "confirmed")
        job.observe(done)
        job.observe(done)
        assertNull(job.progress.value)
        assertEquals(listOf(tr("提示音已应用", "Prompt tones applied")), messages)
    }
}
