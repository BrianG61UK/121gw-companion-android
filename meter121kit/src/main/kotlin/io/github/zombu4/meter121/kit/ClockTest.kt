// Port of ClockTest.swift.  The clock test (firmware F-1.55 on, IMP-77, firmware rtc/clktest.s; companion
// meter121/clocktest.py): the meter times its clock chip (NJU6350) against its crystal-trimmed run clock and checks
// the chip's registers; the app counts the chip's seconds against the phone's clock at the same time.
//
// Meter API (CardClient.request):
//   0x1D CLKTEST, payload 1 byte: 0 start (a start while one runs starts it again), 1 stop.  Status 0 started, 3 not
//        now (logging), 0x22 a wrong payload.
//   0x1E CLKRESULT: status 0x20 no test since power-on; 0x26 running, field = steps counted so far; 0 ended, field = the
//        test's version, data = the result (ClockTestResult).
package io.github.zombu4.meter121.kit

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object ClockTest {
    const val start = 0x1D
    const val result = 0x1E
    const val stDone = 0
    const val stNotNow = 3
    const val stArg = 0x22
    const val stNone = 0x20
    const val stBusy = 0x26
    const val head = 30                     // result bytes before the intervals
    const val steps = 60                    // seconds the meter times (CT_STEPS)
    const val resultMax = head + 2 * steps  // 150 bytes
    const val timPsc1 = 261.0               // MSI cycles per TIM2 count (sys/main.s TIM2 PSC 260)
    const val normalPct = 3.0               // "normal" within 3 %: the trimmed MSI's drift over temperature
    const val busyTicks = 50                // a main loop gap above 0.5 s: run the test again
    const val appLimit = 200.0              // the meter ends after 150 s at most; the app waits this long
    const val poll = 1.0                    // the app asks for the result once a second

    val reasons: Map<Int, String> = mapOf(
        0 to "completed (60 seconds timed)",
        1 to "no new second for 5 s: the clock chip stopped or runs more than 5 times slow",
        2 to "time limit of 150 s reached",
        3 to "stopped by the app",
        4 to "interrupted: the meter switched its run clock (card access or logging)",
        5 to "interrupted: the clock was set during the test",
        6 to "interrupted: the meter went to sleep",
    )
    internal val regNames = listOf("year", "month", "date", "day of week", "hour", "minute", "second")

    /** Chip seconds per phone second from the app's own samples (phone time s, steps counted), null without two changes. */
    fun appRate(samples: List<Pair<Double, Int>>): Double? {
        if (samples.isEmpty()) return null
        // the count is 0 until the meter's second edge, so the first sample is not a change
        val ch = mutableListOf<Pair<Double, Int>>()
        var last = samples[0].second
        for (s in samples.drop(1)) if (s.second != last) { ch.add(s); last = s.second }
        if (ch.size < 2 || ch.last().first <= ch.first().first) return null
        return (ch.last().second - ch.first().second) / (ch.last().first - ch.first().first)
    }
}

data class ClockTestResult(
    val version: Int, val reason: Int, val n: Int, val wrong: Int, val long: Int, val mismatch: Int, val invalid: Int,
    val dc: Int, val regs: List<Int>, val ckStatus: Int, val hz: Long, val total: Long, val maxMs: Int, val minMs: Int,
    val maxGap: Int, val intervals: List<Int>,
) {
    companion object {
        /** null when the bytes are too few for the steps they name. */
        fun of(d: ByteArray): ClockTestResult? {
            if (d.size < ClockTest.head) return null
            fun b(i: Int) = d[i].toInt() and 0xFF
            val n = b(2)
            if (d.size < ClockTest.head + 2 * n) return null
            fun u16(i: Int) = b(i) or (b(i + 1) shl 8)
            fun u32(i: Int) = u16(i).toLong() or (u16(i + 2).toLong() shl 16)
            return ClockTestResult(
                b(0), b(1), n, b(3), b(4), b(5), b(6), b(7), (8 until 15).map(::b), b(15), u32(16), u32(20),
                u16(24), u16(26), u16(28), (0 until n).map { u16(ClockTest.head + 2 * it) },
            )
        }
    }

    /** Run-clock seconds per chip second (1.0 = right), null without a timed step. */
    val secondsPerStep: Double?
        get() = if (n > 0 && hz > 0) total * ClockTest.timPsc1 / hz / n else null

    private fun f(fmt: String, vararg a: Any) = String.format(Locale.ROOT, fmt, *a)

    /** "4.0 times slow", "3.5 % fast" and the like for k run-clock seconds per chip second. */
    private fun howFar(k: Double): String = when {
        k >= 1.5 -> f("%.1f times slow", k)
        k <= 1 / 1.5 -> f("%.1f times fast", 1 / k)
        else -> f("%.1f %% ", abs(k - 1.0) * 100.0) + if (k > 1) "slow" else "fast"
    }

    /** (short verdict, findings). */
    val verdict: Pair<String, List<String>>
        get() {
            val found = mutableListOf<String>()
            val busy = maxGap > ClockTest.busyTicks
            if (reason in 3..6) return "not finished: " + (ClockTest.reasons[reason] ?: "") + " - run the test again" to found
            if (busy) {
                found.add(f("the meter was busy for %.1f s during the test, so seconds can have passed unseen: run the " +
                            "test again with the meter left alone", maxGap * 0.01002))
            }
            val k = secondsPerStep
            var head = when {
                busy && !(reason == 1 && n == 0) -> "no verdict: the meter was busy during the test - run the test again"
                reason == 1 && n == 0 -> "FAULT: the clock chip did not count (stopped, or more than 5 times slow)"
                k == null -> "no second was timed"
                abs((k - 1.0) * 100.0) <= ClockTest.normalPct ->
                    f("normal: %.4f s per chip second (%+.2f %%, within the %.0f %% the meter can tell)", k, (k - 1.0) * 100.0,
                      ClockTest.normalPct)
                else -> "FAULT: the clock chip runs " + howFar(k) + f(" (%.3f s per chip second)", k)
            }
            if (reason == 1 && k != null && !busy) head += "; then it stopped counting"
            if (wrong > 0 && !busy) found.add("the clock chip skipped or repeated a second $wrong time(s)")
            if (mismatch > 0) found.add("$mismatch register(s) read differently twice in a row (faulty readings)")
            if (invalid > 0) found.add("$invalid register(s) held a value outside its range (faulty readings)")
            if (dc > 0) {
                found.add("the clock chip has flagged a low supply since its last power-up or clock setting (its backup " +
                          "cell CR1220 or the supply was low)")
            }
            return head to found
        }

    /** The clock test's part of the log file. */
    fun logLines(samples: List<Pair<Double, Int>>): List<String> {
        val out = mutableListOf<String>()
        val (head, found) = verdict
        out.add("verdict      $head")
        for (x in found) out.add("             $x")
        out.add("end          ${ClockTest.reasons[reason] ?: "reason $reason"}")
        out.add("steps        $n timed, $wrong not the next second, $long longer than 1.5 s")
        out.add("meter        " + (secondsPerStep?.let { f("%.5f run-clock seconds per chip second", it) } ?: "-"))
        out.add("app          " + (ClockTest.appRate(samples)?.let {
            f("%.3f chip seconds per phone second (counted by the app, about 1 s of uncertainty over the run)", it)
        } ?: "-"))
        out.add("run clock    $hz Hz used (${Frames.mclockStatus[ckStatus] ?: "status $ckStatus"})")
        out.add("intervals    shortest $minMs ms, longest $maxMs ms; largest meter busy gap ${(maxGap * 10.02).roundToInt()} ms")
        val regText = ClockTest.regNames.zip(regs).joinToString(", ") { it.first + " " + f("%02X", it.second) }
        out.add("registers    $regText (BCD as read at the start); $mismatch read twice differently, $invalid out of range; " +
                "low-supply flag $dc")
        var i = 0
        while (i < intervals.size) {
            val end = minOf(i + 10, intervals.size)
            out.add(f("ms %2d..%2d    ", i + 1, end) + intervals.subList(i, end).joinToString(" ") { f("%5d", it) })
            i += 10
        }
        return out
    }
}
