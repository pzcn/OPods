package dev.pedroz.opods

import org.junit.Assert.*
import org.junit.Test

class CardLogicTest {
    @Test fun bodyFollowsDiyConfig() {
        val cfg = NotifConfig(
            titleAnc = true,
            showBuds = true,
            showCase = false,
            showWear = true,
            showAnc = true,
            showCodec = true,
        )
        assertEquals("Enco X3 · 智能降噪", CardLogic.title("Enco X3", 7, cfg))
        assertEquals(
            "左耳 82% · 佩戴中\n右耳 76% · 充电中\n智能降噪",
            CardLogic.body(82, 76, 60, 7, 7, false, true, false, 7, cfg),
        )
        assertEquals(
            "左82% 已戴  右76% 充电 · 智能降噪",
            CardLogic.body(82, 76, 60, 7, 7, false, true, false, 7, cfg, compact = true),
        )
    }

    @Test fun bodyFallsBackToLastCaseBatteryWithoutLidGuess() {
        val cfg = NotifConfig(showBuds = true, showCase = true, showWear = true)
        assertEquals(
            "左耳 82% · 佩戴中\n右耳 76% · 佩戴中\n充电盒 60%",
            CardLogic.body(82, 76, 60, 7, 7, false, false, false, 7, cfg, lastCasePercent = 55),
        )
        assertEquals(
            "左耳 82% · 佩戴中\n右耳 76% · 佩戴中\n充电盒 60%（上次）",
            CardLogic.body(82, 76, null, 7, 7, false, false, false, 7, cfg, lastCasePercent = 60),
        )
        assertEquals(
            "左耳 82% · 佩戴中\n右耳 76% · 佩戴中\n充电盒 —",
            CardLogic.body(82, 76, null, 7, 7, false, false, false, 7, cfg, lastCasePercent = null),
        )
    }

    @Test fun expandedStateDistinguishesAnUnwornBudFromOneInTheCase() {
        assertEquals(
            "左耳 82% · 未佩戴\n右耳 76% · 盒内\n充电盒 60% · 充电中",
            CardLogic.body(82, 76, 60, 1, 0, false, false, true, 7, NotifConfig(showWear = true)),
        )
    }

    @Test fun unrecognizedNoiseReadingsAreOmittedFromBothNotificationLayouts() {
        val config = NotifConfig(showAnc = true, showCase = false)
        for (mode in listOf(0, 9, 14, 255)) {
            assertNull(CardLogic.noise(mode))
            assertEquals("Enco X4", CardLogic.title("Enco X4", mode, config))
            for (compact in listOf(false, true)) {
                assertEquals(
                    CardLogic.body(82, 76, null, null, null, false, false, false, null, config, compact = compact),
                    CardLogic.body(82, 76, null, null, null, false, false, false, mode, config, compact = compact),
                )
            }
            assertEquals(
                "已连接",
                CardLogic.body(null, null, null, null, null, false, false, false, mode, config.copy(showBuds = false)),
            )
        }
        assertEquals("Enco X4 · 降噪开", CardLogic.title("Enco X4", 5, config))
        for (mode in 11..13) assertEquals("Enco X4 · 自适应", CardLogic.title("Enco X4", mode, config))
    }

    @Test fun noiseCycleSkipsMissingModes() {
        assertEquals(2, CardLogic.nextNoise(7, listOf(1, 2, 5, 7)))
        assertEquals(1, CardLogic.nextNoise(2, listOf(1, 2)))
        assertNull(CardLogic.nextNoise(1, listOf(1)))
    }
}
