package dev.pedroz.opods

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SmartLiveTest {
    private val display = SmartLive()
    private var settings = LiveOptions()
    private var threshold = 15
    private val data = JSONObject()
    private val controls = JSONObject()
    private val left = JSONObject().put("wear", 7).put("percent", 82)
    private val right = JSONObject().put("wear", 7).put("percent", 76)
    private val box = JSONObject()

    init {
        data.put("parts", JSONArray().put(left).put(right).put(box))
        data.put("controls", controls)
    }

    private fun chipAt(time: Long, phase: String = "connected", visible: Boolean = true) =
        display.update(time, phase, data, settings, threshold, visible)

    private fun at(time: Long, phase: String = "connected", visible: Boolean = true) =
        chipAt(time, phase, visible)?.text

    private fun settledChip(time: Long): LiveChip? {
        chipAt(time)
        return chipAt(time + 800)
    }

    private fun settle(time: Long) = settledChip(time)?.text

    private fun value(key: String, v: Int) {
        controls.put(key, JSONObject().put("value", v))
    }

    private fun quiet(step: Int = 10, pin: String = "off") {
        settings = LiveOptions(step = step, pin = pin, flags = mapOf("connect" to false, "caseBattery" to false))
    }

    @Test fun hidingEarbudRingingKeepsPhoneRingingVisible() {
        quiet()
        settle(0)
        settings = LiveOptions(flags = mapOf("findBuds" to false))
        value("ring", 1)
        assertNull(chipAt(1000))
        data.put("findPhone", true)
        assertEquals(LiveChip("手机响铃", LiveIcon.RING), chipAt(1100))
    }

    @Test fun initialReadingsMergeAndOnlyRealCaseBatteryFollowsConnection() {
        assertNull(at(0))
        box.put("percent", 60)
        assertNull(at(350))
        assertEquals(1150L, display.nextUpdateAt)
        assertEquals("76%", at(1150))
        assertEquals("76%", at(6149))
        assertEquals(LiveChip("60%", LiveIcon.CASE), chipAt(6150))
        assertNull(at(11150))
        assertNull(display.nextUpdateAt)
        assertNull(at(20000))
    }

    @Test fun activeConnectionHintTracksTheWornSideWithoutExtendingItsExpiry() {
        assertEquals("76%", settle(0))
        right.put("wear", 0).put("charging", true)
        assertEquals(LiveChip("82%", LiveIcon.LEFT), settledChip(1000))
        assertEquals(5800L, display.nextUpdateAt)
        assertNull(at(5800))
    }

    @Test fun chargeAndFullRequireEvidenceFromTheSameBud() {
        quiet(0)
        left.put("wear", 1).put("percent", 95)
        right.put("wear", 1).put("percent", 93)
        assertNull(settle(0))
        left.put("charging", true).put("wear", 0)
        right.put("charging", true).put("wear", 0)
        assertEquals(LiveChip("双耳充电", LiveIcon.CHARGING), settledChip(1000))
        left.put("percent", 100)
        assertEquals(LiveChip("左耳充满", LiveIcon.CHARGING), settledChip(7000))
        right.remove("percent")
        assertNull(settle(13000))
        right.put("percent", 100)
        assertNull(settle(15000))
    }

    @Test fun lowCaseCanBeEnabledWithoutTheNormalCaseHint() {
        quiet()
        box.put("percent", 10)
        assertEquals(LiveChip("盒10%", LiveIcon.ALERT), settledChip(0))
        box.put("percent", 9)
        assertEquals(LiveChip("盒9%", LiveIcon.ALERT), settledChip(1000))
        box.remove("percent")
        assertNull(settle(2000))
        box.put("percent", 10)
        assertNull(settle(3000))
    }

    @Test fun thresholdChangesInvalidateOnlyObsoleteLowBatteryAlertsWithoutAnotherPacket() {
        quiet(0)
        right.put("percent", 12)
        assertEquals("右耳12%", settle(0))
        threshold = 10
        assertNull(at(1000))
        right.put("percent", 10)
        assertEquals("右耳10%", settle(1100))
        threshold = 15
        assertEquals("右耳10%", at(2000))
        assertEquals(6900L, display.nextUpdateAt)
        box.put("percent", 13)
        assertEquals("盒13%", settle(7000))
        threshold = 10
        assertNull(at(7900))
        box.put("percent", 10)
        assertEquals("盒10%", settle(8000))
    }

    @Test fun aControlPreemptsTheConnectionSequenceWithoutReplayingTheCase() {
        box.put("percent", 60)
        value("anc", 1)
        assertEquals("76%", settle(0))
        value("anc", 7)
        assertEquals("智能降噪", at(900))
        assertNull(at(5900))
        assertNull(display.nextUpdateAt)
    }

    @Test fun changingPeerPlaybackOrItsNameDoesNotSignalAConnection() {
        settings = LiveOptions(flags = mapOf("connect" to false, "peers" to true))
        val other = JSONObject().put("connected", false)
        data.put("peers", JSONArray().put(JSONObject().put("local", true)).put(other))
        assertNull(settle(0))
        other.put("name", "Computer").put("playing", true)
        assertNull(at(1000))
        other.put("connected", true)
        assertEquals("设备接入", at(1500))
        other.put("connected", false)
        assertEquals("设备断开", at(2000))
    }

    @Test fun aQuickRecoveryClearsTheLossMessageEvenWithRetryFeedbackDisabled() {
        settings = LiveOptions(flags = mapOf("reconnect" to false, "connect" to false))
        settle(0)
        assertEquals("连接中断", at(1000, "reconnecting"))
        assertNull(at(1200))
        assertNull(at(2000))
    }

    @Test fun closedCaseIsNotAnnouncedFromCache() {
        box.put("percent", 60)
        assertEquals("76%", settle(0))
        box.remove("percent")
        settle(1000)
        assertNull(at(5800))
    }

    @Test fun unknownZeroAndOutsideValuesNeverBecomeLiveBattery() {
        quiet(pin = "connected")
        left.put("percent", 0)
        right.put("percent", 127)
        assertNull(settle(0))
        left.put("percent", 100)
        assertEquals(LiveChip("100%", LiveIcon.LEFT), settledChip(1000))
        right.put("percent", 100)
        assertEquals("100%", settle(2000))
        right.put("percent", 87)
        assertEquals("100·87", settle(3000))
    }

    @Test fun onlyTheWornBudCountsEvenWhenTheOtherIsLowAndCharging() {
        quiet(1, "worn")
        left.put("percent", 12).put("wear", 0).put("charging", true)
        assertEquals(LiveChip("76%", LiveIcon.RIGHT), settledChip(0))
        left.put("percent", 100)
        assertEquals(LiveChip("76%", LiveIcon.RIGHT), settledChip(1000))
        assertNull(display.nextUpdateAt)
        right.remove("percent")
        assertNull(settle(2000))
        assertNull(display.nextUpdateAt)
    }

    @Test fun aggregateOnlySignalsChargingWhenBothBudsAreCharging() {
        quiet(0, "connected")
        settings = settings.copy(flags = mapOf("connect" to false, "chargeStart" to false))
        left.put("wear", 0).put("charging", true)
        right.put("wear", 0)
        assertEquals(LiveChip("76%", LiveIcon.BUDS), settledChip(0))
        right.put("charging", true)
        assertEquals(LiveChip("76%", LiveIcon.CHARGING), settledChip(1000))
    }

    @Test fun splitBatteryLayoutHasItsOwnHysteresisEvenWithGapRemindersOff() {
        quiet(0, "connected")
        settings = settings.copy(gap = 0)
        assertEquals("76%", settle(0))
        right.put("percent", 72)
        assertEquals("82·72", settle(1000))
        right.put("percent", 73)
        assertEquals("82·73", settle(2000))
        assertNull(at(3000, visible = false))
        right.put("percent", 74)
        assertEquals("82·74", at(3100))
        right.put("percent", 75)
        assertEquals("75%", settle(3300))
        right.put("percent", 73)
        assertEquals("73%", settle(4200))
        assertNull(display.nextUpdateAt)
    }

    @Test fun twoBatteryPacketsProduceOneNotificationAtTheChosenInterval() {
        quiet()
        assertNull(settle(0))
        left.put("percent", 73)
        right.put("percent", 67)
        assertNull(settle(2000))
        left.put("percent", 72)
        assertNull(at(3000))
        right.put("percent", 66)
        assertNull(at(3550))
        assertNull(at(3800))
        assertEquals("66%", at(4350))
        assertEquals(9350L, display.nextUpdateAt)
        assertNull(at(9350))
        assertNull(settle(10000))
        assertNull(display.nextUpdateAt)
    }

    @Test fun singleStepAndDisabledStepDoNotChangeTheLowThreshold() {
        quiet(1)
        settle(0)
        right.put("percent", 75)
        assertEquals("75%", settle(1000))
        quiet(0)
        assertNull(at(2100))
        right.put("percent", 74)
        assertNull(settle(3000))
        right.put("percent", 15)
        assertEquals(LiveChip("右耳15%", LiveIcon.ALERT), settledChip(4000))
        assertNull(at(9800))
        right.put("percent", 16)
        settle(10000)
        right.put("percent", 15)
        assertNull(settle(11000))
    }

    @Test fun gapAlertsRearmOnlyAfterTheDifferenceCloses() {
        quiet(0)
        settle(0)
        right.put("percent", 62)
        assertEquals("82·62", settle(1000))
        right.put("percent", 61)
        assertNull(settle(7000))
        right.put("percent", 70)
        assertNull(settle(9000))
        right.put("percent", 60)
        assertEquals("82·60", settle(11000))
    }

    @Test fun hiddenChangesAreNotReplayedWhenScreenWakesOrAppCloses() {
        assertEquals("76%", settle(0))
        assertNull(at(1000, visible = false))
        value("anc", 1)
        right.put("percent", 55)
        assertNull(at(2000, visible = false))
        value("anc", 2)
        assertNull(at(3000))
        assertNull(at(6000))
        value("anc", 7)
        assertEquals("智能降噪", at(6100))
        assertNull(at(11100))
    }

    @Test fun lockingTheScreenDoesNotRestartTheBatteryInterval() {
        quiet()
        settle(0)
        left.put("percent", 78)
        right.put("percent", 72)
        assertNull(at(1000, visible = false))
        assertNull(at(2000))
        left.put("percent", 72)
        right.put("percent", 66)
        assertEquals("66%", settle(3000))
        right.put("percent", 56)
        assertNull(at(4000, visible = false))
        assertNull(at(5000))
        right.put("percent", 55)
        assertNull(settle(6000))
    }

    @Test fun pinIsRestoredAfterControlsAndOnlyWhileWorn() {
        quiet(pin = "worn")
        settings = settings.copy(duration = 3)
        assertEquals("76%", settle(0))
        value("anc", 4)
        value("game", 0)
        assertEquals("76%", at(900))
        value("anc", 2)
        assertEquals("通透", at(950))
        value("game", 1)
        assertEquals("低延迟开", at(1200))
        assertEquals("76%", at(4200))
        left.put("wear", 1)
        right.put("wear", 1)
        assertNull(settle(4300))
    }

    @Test fun onlyConfirmedChangesAreAnnouncedAndStrengthIsIndependent() {
        settings = LiveOptions(flags = mapOf("connect" to false, "strength" to false, "codec" to true))
        settle(0)
        value("anc", 4)
        value("eq", 0)
        value("codec", 2)
        value("spatial", 0)
        assertNull(at(900))
        value("anc", 3)
        assertNull(at(1100))
        value("anc", 1)
        assertEquals("降噪关", at(1200))
        data.put("eqModes", JSONObject().put("4", 22))
        value("eq", 4)
        assertEquals("纯粹原音", at(1300))
        value("codec", 8)
        assertEquals("LHDC V5", at(1400))
        value("spatial", 2)
        assertEquals("头部追踪", at(1500))
        value("spatial", 0)
        assertEquals("空间关", at(1600))
    }

    @Test fun unknownControlReadingsDoNotAnnounceFalseSwitches() {
        quiet()
        for ((key, initial, next) in listOf(
            Triple("anc", 1, 12), Triple("game", 0, 1), Triple("wind", 0, 1),
            Triple("spatial", 1, 2), Triple("surround", 1, 0),
        )) {
            value(key, initial)
            val before = LiveReadings.read(data)
            value(key, 99)
            val unknown = LiveReadings.read(data)
            assertNull(key, unknown.change(before, data, settings))
            value(key, next)
            val after = LiveReadings.read(data)
            assertNull(key, after.change(unknown, data, settings))
            assertNotNull(key, after.change(before, data, settings))
            controls.remove(key)
        }
    }

    @Test fun adaptiveChangesDistinguishModeAndRange() {
        quiet()
        value("anc", 1)
        assertNull(settle(0))
        value("anc", 11)
        assertEquals("自适应", at(1000))
        value("anc", 12)
        assertEquals("标准", at(1100))
        value("anc", 13)
        assertEquals("更多噪音", at(1200))
        value("anc", 1)
        assertEquals("自适应关", at(1300))
    }

    @Test fun confirmedChangesNameTheModeBeingDisabled() {
        quiet()
        value("anc", 2)
        value("game", 1)
        value("surround", 0)
        assertNull(settle(0))
        value("anc", 1)
        assertEquals("通透关", at(1000))
        value("anc", 10)
        assertEquals("自适应", at(1100))
        value("anc", 1)
        assertEquals("自适应关", at(1200))
        value("game", 0)
        assertEquals("低延迟关", at(1300))
        value("surround", 1)
        assertEquals("空间开", at(1400))
        value("surround", 0)
        assertEquals("空间关", at(1500))
    }

    @Test fun windFeedbackWaitsForConfirmationAndCanBeDisabled() {
        quiet()
        value("wind", 0)
        assertNull(settle(0))
        data.put("busy", "wind")
        assertNull(at(1000))
        data.put("busy", JSONObject.NULL)
        value("wind", 1)
        assertEquals("抗风噪开", at(1200))
        value("wind", 0)
        assertEquals("抗风噪关", at(1250))
        settings = settings.copy(flags = mapOf("wind" to false))
        assertNull(at(1300))
        value("wind", 1)
        assertNull(at(1500))
    }

    @Test fun customAndPresetEqLabelsFitTheCompactChineseCopyBudget() {
        value("eq", 0)
        val initial = LiveReadings.read(data)
        value("eq", 1)
        val changed = LiveReadings.read(data)
        for (mode in 1..46) {
            data.put("eqModes", JSONObject().put("1", mode))
            val text = requireNotNull(changed.change(initial, data, settings))
            assertTrue(text, text.length in 1..4)
            if (mode == 19) assertEquals("汉斯季默", text)
        }
        data.remove("eqModes")
        data.put("curves", JSONArray().put(JSONObject().put("id", 1)))
        assertEquals("自定义", changed.change(initial, data, settings))
    }

    @Test fun findStatusFollowsReportsAndDropDoesNotRepeat() {
        quiet()
        settle(0)
        value("ring", 1)
        assertEquals(LiveChip("耳机响铃", LiveIcon.RING), chipAt(900))
        data.put("findPhone", true)
        assertEquals(LiveChip("双端响铃", LiveIcon.RING), chipAt(925))
        value("ring", 0)
        assertEquals(LiveChip("手机响铃", LiveIcon.RING), chipAt(950))
        data.put("findPhone", false)
        assertNull(at(1000))
        data.put("result", "dropped")
        assertNull(at(1050))
        data.put("dropSeq", 1L)
        assertEquals("疑似掉落", at(1100))
        data.put("result", "confirmed")
        assertEquals("疑似掉落", at(1400))
        assertNull(at(6100))
        assertNull(at(6200))
    }

    @Test fun onlyAnotherDropCanRenewTheAlertAndHiddenDropsAreNeverReplayed() {
        quiet()
        settle(0)
        data.put("dropSeq", 1L)
        assertEquals(LiveChip.DROP, chipAt(1000))
        data.put("revision", 21)
        assertEquals(LiveChip.DROP, chipAt(1600))
        assertEquals(6000L, display.nextUpdateAt)
        data.put("dropSeq", 2L)
        assertEquals(LiveChip.DROP, chipAt(2200))
        threshold = 20
        assertEquals(LiveChip.DROP, chipAt(6000))
        assertNull(at(7200))
        data.put("dropSeq", 3L)
        assertNull(at(7300, visible = false))
        assertNull(at(7400))
        settings = settings.copy(flags = mapOf("drop" to false))
        assertNull(at(7500))
        data.put("dropSeq", 4L)
        assertNull(at(7600))
    }

    @Test fun pinContentAndVisibilityAreIndependentFromEvents() {
        quiet(pin = "connected")
        settings = settings.copy(content = "icon")
        assertEquals("", settle(0))
        value("anc", 3)
        settings = settings.copy(content = "anc")
        assertEquals("轻度降噪", at(1000))
        assertNull(at(1100, visible = false))
        assertEquals("轻度降噪", at(1200))
        assertNull(display.nextUpdateAt)
    }

    @Test fun dockingDoesNotTriggerAConnectionLoss() {
        quiet()
        settle(0)
        left.put("wear", 0)
        right.put("wear", 0)
        assertEquals("已入盒", settle(900))
        assertNull(at(2000, "reconnecting"))
        assertNull(at(3000, "connecting"))
    }

    @Test fun connectionLossRetryAndRecoveryAreDistinctFromInitialHandshake() {
        assertNull(at(0, "connecting"))
        assertNull(at(100, "identifying"))
        assertEquals("76%", settle(200))
        assertEquals("连接中断", at(1500, "reconnecting"))
        assertEquals("重连中", at(3500, "connecting"))
        assertEquals("已重连", settle(3900))
        assertNull(at(9700))
    }
}
