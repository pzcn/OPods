package dev.pedroz.opods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagicOsCompatTest {
    @Test fun refreshIsLimitedToHonorOnAndroid16And17() {
        assertTrue(MagicOsCompat.needsBackLayoutRefresh("HONOR", 36))
        assertTrue(MagicOsCompat.needsBackLayoutRefresh("Honor", 37))
        assertFalse(MagicOsCompat.needsBackLayoutRefresh("HONOR", 35))
        assertFalse(MagicOsCompat.needsBackLayoutRefresh("HONOR", 38))
        assertFalse(MagicOsCompat.needsBackLayoutRefresh("HUAWEI", 36))
        assertFalse(MagicOsCompat.needsBackLayoutRefresh("HONOR Mobile", 37))
    }

    @Test fun readsVendorScaleAlongsideStandardAdjustment() {
        val config = "{hwt:1 suim:4 fontWeightScale:100 changeUserFlag:0 fontWeightAdjustment=0}"
        assertEquals(100, MagicOsCompat.fontWeightScale(config))
        assertEquals(125, MagicOsCompat.fontWeightScale("{fontWeightScale = 125}"))
        assertEquals(0, MagicOsCompat.fontWeightScale("fontWeightScale:0"))
    }

    @Test fun missingScaleDoesNotFallBackToSimilarFields() {
        assertNull(MagicOsCompat.fontWeightScale("{fontWeightAdjustment=300}"))
        assertNull(MagicOsCompat.fontWeightScale("oldfontWeightScale:120 fontWeightScaleMax:130"))
    }

    @Test fun rejectsPartialAndOutOfRangeIntegers() {
        for (value in listOf("", "100.5", "90%", "invalid", "2147483648")) {
            assertNull(MagicOsCompat.fontWeightScale("{fontWeightScale:$value}"))
        }
    }
}
