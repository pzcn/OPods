package dev.pedroz.opods

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CardContentTest {
    private val left = LivePart(82, 7, false)
    private val right = LivePart(76, 7, false)
    private val box = LivePart(60, null, false)
    private val state = LiveReadings.read(JSONObject()).copy(
        power = LivePower(left, right, box), anc = 7, codec = 8,
    )
    private val config = NotifConfig(showCodec = true, showProgress = true)

    @Test fun codecIsOptionalAndOnlyAppearsInTheHeader() {
        val card = CardLogic.content("Enco X3", state, config)
        assertEquals("Enco X3 · 智能降噪", card.title)
        assertEquals("LHDC V5", card.subText)
        assertEquals("左 82%  右 76%  盒 60%", card.summary)
        assertEquals("左耳 82%  右耳 76%  充电盒 60%", card.body)
        assertEquals(76, card.progress)
        assertNull(CardLogic.content("Enco X3", state, NotifConfig()).subText)
        assertNull(CardLogic.content("Enco X3", state.copy(codec = 99), config).subText)
    }

    @Test fun chargingIdleBudDoesNotChangeTheActiveBudsWarningOrProgress() {
        val power = LivePower(left, LivePart(5, 0, true), box)
        val card = CardLogic.content("Enco X3", state.copy(power = power), config.copy(showWear = true))
        assertEquals("Enco X3 · 智能降噪", card.title)
        assertEquals("左82% 已戴  右5% 充电  盒 60%", card.summary)
        assertEquals("左耳 82% · 佩戴中\n右耳 5% · 充电中\n充电盒 60%", card.body)
        assertEquals(LiveIcon.BUDS, card.icon)
        assertEquals(82, card.progress)
    }

    @Test fun hiddenReadingsStayHiddenWhenCaseOrNoiseIsTheOnlyContent() {
        val missing = state.copy(power = state.power.copy(box = box.copy(percent = null)))
        val cfg = NotifConfig(showBuds = false, showWear = true, titleAnc = false)
        val history = CardLogic.content("Enco X3", missing, cfg, lastCase = 60)
        assertEquals("盒 上次 60%", history.summary)
        assertEquals("充电盒 60%（上次）", history.body)
        for ((showAnc, expected) in listOf(true to "智能降噪", false to "已连接")) {
            val card = CardLogic.content("Enco X3", missing, cfg.copy(showCase = false, showAnc = showAnc), 60)
            assertEquals("Enco X3", card.title)
            assertEquals(expected, card.summary)
            assertEquals(expected, card.body)
        }
    }

    @Test fun lowBatteryUsesTheConfiguredThresholdAndPreservesModelAndCodec() {
        val readings = state.copy(power = LivePower(left, right.copy(percent = 20), box))
        val enabled = config.copy(lowThreshold = 20)
        val card = CardLogic.content("Enco X3", readings, enabled)
        assertEquals("右耳电量不足", card.title)
        assertEquals("Enco X3 · LHDC V5", card.subText)
        assertEquals(LiveIcon.ALERT, card.icon)
        assertEquals(20, card.progress)
        assertEquals(LiveIcon.BUDS, CardLogic.content("Enco X3", readings, config).icon)
        val muted = enabled.copy(lowAlert = false)
        assertEquals(LiveIcon.BUDS, CardLogic.content("Enco X3", readings, muted).icon)
        val chip = LiveChip("右耳20%", LiveIcon.ALERT)
        assertEquals(card, CardLogic.content("Enco X3", readings, muted, chip = chip))
    }

    @Test fun caseWarningRequiresVisibleCurrentDataAndDefersToBuds() {
        val power = LivePower(left, right, box.copy(percent = 8))
        val readings = state.copy(power = power)
        assertEquals("充电盒电量不足", CardLogic.content("Enco X3", readings, config).title)
        assertEquals(LiveIcon.BUDS, CardLogic.content("Enco X3", readings, config.copy(showCase = false)).icon)
        val missing = state.copy(power = power.copy(box = box.copy(percent = null)))
        assertEquals(LiveIcon.BUDS, CardLogic.content("Enco X3", missing, config, lastCase = 8).icon)
        val both = power.copy(left = left.copy(percent = 10), right = right.copy(percent = 12))
        assertEquals("双耳电量不足", CardLogic.content("Enco X3", state.copy(power = both), config).title)
    }

    @Test fun chargingBudsKeepTheOptionalProgressWithoutLowPowerWarnings() {
        val power = LivePower(LivePart(10, 0, true), LivePart(5, 0, true), box)
        val readings = state.copy(power = power)
        val card = CardLogic.content("Enco X3", readings, config)
        assertEquals(LiveIcon.CHARGING, card.icon)
        assertEquals(5, card.progress)
        assertNull(CardLogic.content("Enco X3", readings, config.copy(showProgress = false)).progress)
        assertNull(CardLogic.content("Enco X3", LiveReadings.read(JSONObject()), config).progress)
    }

    @Test fun ringingTakesPriorityOverDropAndLowBattery() {
        val readings = state.copy(power = LivePower(left.copy(percent = 5), right, box), dropSeq = 1L)
        val chip = LiveChip.DROP
        assertEquals("耳机疑似掉落", CardLogic.content("Enco X3", readings, config, chip = chip).title)
        val battery = readings.power.lowChip(config.lowThreshold)
        assertEquals("左耳电量不足", CardLogic.content("Enco X3", readings, config, chip = battery).title)
        for ((phone, buds, title) in listOf(
            Triple(true, false, "手机正在响铃"),
            Triple(false, true, "耳机正在响铃"),
            Triple(true, true, "手机和耳机正在响铃"),
        )) {
            val ringing = readings.copy(findPhone = phone, findBuds = buds)
            val card = CardLogic.content("Enco X3", ringing, config, chip = chip)
            assertEquals(CardContent(title, "Enco X3", null, LiveIcon.RING, null), card)
        }
    }
}
