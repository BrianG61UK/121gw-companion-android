// Port of ClockTestTests.swift.  The clock test of firmware F-1.55 (rtc/clktest.s): the result bytes, the verdict
// and the log lines.
package io.github.zombu4.meter121.kit

import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClockTestTests {
    /** Result bytes as rtc/clktest.s ct_api_result writes them. */
    private fun result(reason: Int = 0, n: Int = 60, ms: Int = 1000, wrong: Int = 0, long: Int = 0, mismatch: Int = 0,
                       invalid: Int = 0, dc: Int = 0, hz: Long = 4_194_304, maxGap: Int = 1): ByteArray {
        val total = (n * ms / 1000.0 * hz / ClockTest.timPsc1).roundToLong()
        val d = mutableListOf<Int>()
        fun le16(v: Int) { d.add(v and 0xFF); d.add(v shr 8 and 0xFF) }
        fun le32(v: Long) { le16((v and 0xFFFF).toInt()); le16((v shr 16).toInt()) }
        d.addAll(listOf(1, reason, n, wrong, long, mismatch, invalid, dc, 0x26, 0x12, 0x29, 0x01, 0x10, 0x30, 0x05, 1))
        le32(hz); le32(total)
        le16(if (n > 0) ms else 0); le16(if (n > 0) ms else 0); le16(maxGap)
        repeat(n) { le16(ms) }
        return ByteArray(d.size) { d[it].toByte() }
    }

    private fun r(b: ByteArray) = assertNotNull(ClockTestResult.of(b))

    @Test fun decode() {
        val x = r(result(wrong = 1, dc = 1))
        assertEquals(listOf(1, 0, 60, 1, 1), listOf(x.version, x.reason, x.n, x.wrong, x.dc))
        assertEquals(listOf(0x26, 0x12, 0x29, 0x01, 0x10, 0x30, 0x05), x.regs)
        assertEquals(4_194_304L, x.hz)
        assertEquals(listOf(1000, 1000, 1), listOf(x.maxMs, x.minMs, x.maxGap))
        assertEquals(60, x.intervals.size)
        assertEquals(ClockTest.resultMax, result().size)
        assertNull(ClockTestResult.of(result().copyOf(29)))
        assertNull(ClockTestResult.of(result().copyOf(100)))
    }

    @Test fun verdicts() {
        assertTrue(r(result()).verdict.first.startsWith("normal: 1.0000 s per chip second"))
        assertTrue(r(result(ms = 1029)).verdict.first.startsWith("normal"))
        assertTrue(r(result(ms = 1031)).verdict.first.startsWith("FAULT: the clock chip runs 3.1 % slow"))
        assertTrue(r(result(ms = 960)).verdict.first.startsWith("FAULT: the clock chip runs 4.0 % fast"))
        assertTrue(r(result(ms = 250)).verdict.first.startsWith("FAULT: the clock chip runs 4.0 times fast"))
        assertTrue(r(result(reason = 2, n = 37, ms = 4000, long = 37)).verdict.first
            .contains("FAULT: the clock chip runs 4.0 times slow"))
        assertTrue(r(result(reason = 1, n = 0)).verdict.first.contains("did not count"))
        for (reason in 3..6) {
            val v = r(result(reason = reason, n = 10)).verdict.first
            assertTrue(v.startsWith("not finished: ") && v.contains("run the test again"), v)
        }
    }

    @Test fun findings() {
        val f = r(result(wrong = 2, mismatch = 1, invalid = 1, dc = 1)).verdict.second.joinToString(" ")
        for (w in listOf("skipped or repeated a second 2", "read differently twice", "outside its range", "low supply")) {
            assertTrue(f.contains(w), w)
        }
        val b = r(result(ms = 1040, wrong = 1, maxGap = 80)).verdict
        assertEquals("no verdict: the meter was busy during the test - run the test again", b.first)
        assertTrue(b.second[0].contains("the meter was busy"))
        assertFalse(b.second.any { it.contains("skipped") })
    }

    @Test fun appRate() {
        assertNull(ClockTest.appRate(emptyList()))
        assertNull(ClockTest.appRate(listOf(0.0 to 1, 1.0 to 1)))
        assertEquals(0.25, ClockTest.appRate((0..40).map { it.toDouble() to it / 4 })!!, 1e-9)
        val z = (0 until 7).map { it.toDouble() to 0 } + (0 until 59).map { 7.0 + it to 1 + it }   // 0 until the second edge
        assertEquals(1.0, ClockTest.appRate(z)!!, 1e-9)
    }

    @Test fun logLines() {
        val lines = r(result()).logLines(emptyList())
        assertTrue(lines[0].startsWith("verdict      normal"))
        assertTrue(lines.any { it.startsWith("registers    year 26, month 12") })
        assertEquals(6, lines.count { it.startsWith("ms ") })
    }
}
