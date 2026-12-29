// The clock test of the controller (ports Model/MeterController+ClockTest.swift; firmware F-1.55 on, meter121kit
// ClockTest.kt): runs the meter's clock chip test, counts its seconds against the phone's clock, writes the log file
// for the share sheet.

package io.github.zombu4.meter121.model

import android.os.Build
import io.github.zombu4.meter121.kit.CardProtocol
import io.github.zombu4.meter121.kit.ClockTest
import io.github.zombu4.meter121.kit.ClockTestResult
import io.github.zombu4.meter121.kit.Feature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ClockTestState(
    val running: Boolean = false,
    val steps: Int = 0,
    val elapsed: Double = 0.0,
    val verdict: String = "",
    val findings: List<String> = emptyList(),
    val error: String? = null,
    val file: File? = null,
    val done: Boolean = false,          // a test has ended since the app started (the done notice is shown)
)

private val CT_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneId.systemDefault())
private val CT_FILE_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).withZone(ZoneId.systemDefault())

/** Why the clock test cannot run now, null when it can. */
val MeterController.clockTestRefusal: String?
    get() = when {
        !connected -> "not connected to a meter"
        !has(Feature.CLOCK_TEST) -> "the clock test needs firmware F-1.55 or newer (this meter: ${version ?: "unknown"}); update the firmware first"
        clockTest.running -> "the clock test is already running"
        else -> null
    }

suspend fun MeterController.clockTestRun() {
    clockTestRefusal?.let {
        clockTest = ClockTestState(error = it, done = true)
        return
    }
    clockTest = ClockTestState(running = true)
    val samples = mutableListOf<Pair<Double, Int>>()
    var result: ClockTestResult? = null
    var failure: String? = null
    val t0 = System.nanoTime()
    fun since() = (System.nanoTime() - t0) / 1e9
    try {
        result = ops("clock test", needDesk = false, wait = 2.5) {
            val c = cardClient()
            val (st, _, _) = c.request(ClockTest.start, byteArrayOf(0), timeout = 2.0, retries = 2, answer = CardProtocol.answerHead)
            if (st == ClockTest.stNotNow) throw OpsError("the meter cannot run the clock test now: stop logging first (or leave calibration mode, or wait for its restart)")
            if (st != 0) throw OpsError("the meter refused the clock test (status $st)")
            event("clock test started")
            var r: ClockTestResult? = null
            while (r == null) {
                val e = since()
                clockTest = clockTest.copy(elapsed = e)
                if (e > ClockTest.appLimit) throw OpsError("the meter did not finish the clock test within ${ClockTest.appLimit.toInt()} s")
                val (s, field, data) = c.request(ClockTest.result, timeout = 2.0, retries = 2,
                                                 answer = CardProtocol.answerHead + ClockTest.resultMax)
                when (s) {
                    ClockTest.stBusy -> {
                        samples.add(since() to field)
                        clockTest = clockTest.copy(steps = field)
                        delay((ClockTest.poll * 1000).toLong())
                    }
                    ClockTest.stDone -> r = ClockTestResult.of(data)
                        ?: throw OpsError("the clock test result was too short (${data.size} bytes)")
                    else -> throw OpsError("the meter answered the clock test result with status $s")
                }
            }
            r
        }
    } catch (e: CancellationException) {
        // the view's scope ended (activity recreated): the controller outlives it, so the test must not stay "running"
        clockTest = clockTest.copy(running = false, done = true, error = "the test was cancelled by the app - run it again")
        event("clock test: cancelled")
        throw e
    } catch (e: Exception) {
        failure = e.message ?: e.toString()
    }
    val (verdict, findings) = result?.verdict ?: ("" to emptyList())
    clockTest = clockTest.copy(running = false, done = true, verdict = verdict, findings = findings, error = failure,
                               file = clockTestSave(result, samples, failure))
    event("clock test: " + (failure?.let { "failed: $it" } ?: verdict))
}

/** The log written to a file in the cache folder for the share sheet; null (and an event) when it could not be written. */
private fun MeterController.clockTestSave(result: ClockTestResult?, samples: List<Pair<Double, Int>>, failure: String?): File? {
    val out = mutableListOf(
        "121GW Android app clock test",
        "written      ${CT_STAMP.format(Instant.now())}",
        "app          ${AppInfo.version}",
        "system       Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MODEL}",
        "firmware     ${version ?: fwKind.name.lowercase()}",
        "",
    )
    failure?.let { out.add("error        $it") }
    if (result != null) out.addAll(result.logLines(samples))
    else samples.lastOrNull()?.let { out.add("app          ${it.second} steps counted by the meter before the end") }
    val dir = File(app.cacheDir, "reports")
    return try {
        dir.mkdirs()
        val u = File(dir, "121GW-clocktest-${CT_FILE_STAMP.format(Instant.now())}.txt")
        u.writeBytes(anonymise(out.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8))
        u
    } catch (e: java.io.IOException) {
        event("clock test log: ${e.message}")
        null
    }
}
