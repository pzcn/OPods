package dev.pedroz.opods

import org.junit.Assert.*
import org.junit.Test

class EqShareTest {
    private val six = listOf(62, 250, 1000, 4000, 8000, 16000)
    private val ten = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

    @Test fun fixedWidthCodesPreserveGainOrderAndLeadingZeroes() {
        fun verify(bands: List<Int>, gains: List<Int>, code: String) {
            assertEquals(code, EqShare.encode(bands, gains))
            assertEquals(gains, EqShare.decode(bands, code))
        }
        verify(six, List(6) { -6 }, "000000")
        verify(six, listOf(-6, -2, -1, 0, 2, 6), "03VCQT")
        verify(ten, List(10) { 0 }, "20681MQ4J")
        verify(ten, List(10) { 6 }, "40CG39E8F")
        verify(ten, listOf(4, -3, -2, -1, 0, 1, 2, 3, 4, 5), "359JXNN1T")
    }

    @Test fun manuallyTypedCodesAllowWhitespaceAndCommonLetterAliases() {
        assertEquals(List(10) { 0 }, EqShare.decode(ten, " 2O68 iMq4j\n"))
        assertEquals(List(10) { 0 }, EqShare.decode(ten, "2o68lMQ4J"))
    }

    @Test fun rejectCorruptTruncatedOversizedAndWrongGridCodes() {
        for (code in listOf("20681MQ4K", "20681MQ4", "20681MQ4JX", "2068#MQ4J", "4K9NRH",
            "40CG39E9Q", " ".repeat(65) + "20681MQ4J")) {
            assertNull(code, EqShare.decode(ten, code))
        }
        // 13^6 is one higher than the largest valid packed gain and has a correct check digit here.
        assertNull(EqShare.decode(six, "4K9NSP"))
        assertNull(EqShare.decode(six, "20681MQ4J"))
        assertNull(EqShare.decode(six.reversed(), "03VCQT"))
        assertNull(EqShare.encode(ten.drop(1), List(9) { 0 }))
        assertNull(EqShare.encode(ten, List(6) { 0 }))
        assertNull(EqShare.encode(six, List(6) { 7 }))
        assertNull(EqShare.encode(six, List(6) { -7 }))
    }
}
