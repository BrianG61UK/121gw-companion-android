// METER (ports Views/MeterInfoView.swift): what runs on the meter (firmware, bootloader), the link, the clock, page Ld and
// the event log (companion METER page).  Links to the Meter settings and the App settings pages.

package io.github.zombu4.meter121.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zombu4.meter121.kit.ClockTest
import io.github.zombu4.meter121.kit.Feature
import io.github.zombu4.meter121.model.AppInfo
import io.github.zombu4.meter121.model.FirmwareKind
import io.github.zombu4.meter121.model.MeterController
import io.github.zombu4.meter121.model.MeterMode
import io.github.zombu4.meter121.model.diagRead
import io.github.zombu4.meter121.model.clockTestRun
import io.github.zombu4.meter121.model.saveReport
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val EVENT_TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault())

@Composable
fun MeterInfoView(openMeterSettings: () -> Unit, openAppSettings: () -> Unit, openModule: () -> Unit) {
    val meter = LocalMeter.current
    val actions = LocalActions.current
    val link = meter.link
    val c = bench()
    val scope = rememberCoroutineScope()
    var clockBusy by remember { mutableStateOf(false) }
    var clockError by remember { mutableStateOf<String?>(null) }
    var leaveError by remember { mutableStateOf<String?>(null) }
    var reportFile by remember { mutableStateOf<File?>(null) }
    var reporting by remember { mutableStateOf(false) }
    var clockNotice by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val refresh = meter.tick            // the link counters below are plain numbers: redraw once a second

    val firmwareText = when (meter.fwKind) {
        FirmwareKind.FAST -> meter.version ?: "?"
        FirmwareKind.OTHER -> "not the fast build (no version answer)"
        FirmwareKind.UNKNOWN -> if (meter.mode == MeterMode.BOOTLOADER) "— (update mode)" else if (meter.connected) "asking…" else "—"
    }
    val bl = meter.bootloader
    val bootloaderText = if (bl == null) (if (meter.connected) "not reported" else "—") else if (bl == "EEV") "EEVblog original" else bl

    BenchPage("Meter") {
        Caption("Meter")
        Column {
            ValueRow("Firmware", firmwareText)
            ValueRow("Bootloader", bootloaderText)
            ValueRow(
                "State",
                if (meter.mode == MeterMode.BOOTLOADER) "update mode" else if (meter.desk) "page Ld (Ld-bt)" else
                    if (meter.connected) (if (meter.stale) "no readings" else "readings") else "not connected",
            )
            ValueRow("This app", AppInfo.version)
        }
        if (meter.desk) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Footnote("Page Ld is shown: the meter sends no readings.", Modifier.weight(1f))
                BenchButton("Leave page Ld", onClick = {
                    scope.launch {
                        try {
                            meter.leaveLd()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            leaveError = e.message
                        }
                    }
                }, enabled = meter.canLeaveLd)
            }
            leaveError?.let { Footnote(it, color = Bench.bad) }
        }
        Hairline()
        FirmwareSection()
        Hairline()
        LinkRow("Meter settings", "the meter's SETUP settings (page Ld)", openMeterSettings)
        if (moduleShown(meter)) LinkRow("Module", "our firmware of the Bluetooth module: state, settings, backup, install", openModule)
        LinkRow("App settings", "recordings, colours, time server, diagnosis", openAppSettings)
        Hairline()
        Caption("Clock")
        Column {
            ValueRow("Time server", meter.prefs.ntpServer)
            ValueRow("Last set to", meter.clock.last ?: "—")
            meter.clock.offset?.let { ValueRow("Phone clock offset", String.format(Locale.US, "%+.3f s", it)) }
            if (meter.clock.auto.isNotEmpty()) ValueRow("On connect", meter.clock.auto)
        }
        Row(Modifier.fillMaxWidth()) {
            BenchButton(if (clockBusy) "Setting…" else "Sync time", onClick = {
                clockBusy = true
                clockError = null
                scope.launch {
                    try {
                        meter.syncTime()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        clockError = e.message
                    }
                    clockBusy = false
                }
            }, accent = true, enabled = meter.connected && !clockBusy && !meter.desk)
        }
        clockError?.let { Footnote(it, color = Bench.bad) }
        Hairline()
        Caption("Link")
        Column {
            ValueRow("Meter", link.deviceName ?: "—")
            ValueRow("MTU", link.mtu?.toString() ?: "—")
            ValueRow("Bluetooth module", link.module?.text(link.stats.moduleVersion) ?: "—")
            ValueRow("Readings", meter.framesPerSecond?.let { String.format(Locale.US, "%.1f / s", it) } ?: "—")
            ValueRow(
                "Link 2",
                if (meter.l2c.on) String.format(Locale.US, "on, %.1f blocks / s", MeterController.blocksPerSecond(meter.l2c.pace))
                else if (meter.link2Supported) "asked for" else "not used",
            )
            if (meter.l2c.on) {
                val s = link.link2.stats
                ValueRow("Link 2 blocks", "${s.blocks}, ${s.corrected} repaired, ${s.lost} lost, ${s.partial} partial")
            }
            ValueRow("Notifications", "${link.stats.notifications}")
            ValueRow("Damaged bytes", "${link.reassembler.dropped}")
            ValueRow("Heartbeat", "${meter.hb.sent} sent, ${meter.hb.probes} checks, ${meter.hb.dead} dead links")
            ValueRow("Disconnects", "${link.stats.disconnectCount}")
        }
        Hairline()
        Caption("Transfer diagnosis (page Ld)")
        Row(Modifier.fillMaxWidth()) {
            BenchButton("Read diagnosis", onClick = { scope.launch { meter.diagRead() } }, enabled = meter.lockReason == null)
        }
        if (meter.diag.text.isNotEmpty()) {
            Text(meter.diag.text, fontSize = 12.sp)
            if (meter.diag.values.isNotEmpty()) {
                Text(
                    "STATUS 0..${meter.diag.values.size - 1}: " + meter.diag.values.joinToString(" "),
                    fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = c.dim,
                )
            }
        }
        Hairline()
        Caption("Diagnosis report")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BenchButton(if (reporting) "Collecting…" else "Make report", onClick = {
                reporting = true
                scope.launch {
                    reportFile = meter.saveReport()
                    reporting = false
                }
            }, enabled = !reporting)
            reportFile?.let { f ->
                BenchButton(onClick = { actions.share(f, "text/plain") }, accent = true) {
                    BenchIconView(BenchIcon.Share, androidx.compose.ui.graphics.Color.Black, size = 16.dp)
                    Text("Share")
                }
            }
        }
        SmallText("One anonymised text file (versions, link details, last transfer, diagnosis, settings, events) to attach to a GitHub issue.")
        Hairline()
        Caption("Clock test")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BenchButton(if (meter.clockTest.running) "Running…" else "Clock test", onClick = {
                clockNotice = true
                scope.launch { meter.clockTestRun() }
            }, enabled = !meter.clockTest.running && meter.lockReason == null)
            meter.clockTest.file?.takeIf { !meter.clockTest.running }?.let { f ->
                BenchButton(onClick = { actions.share(f, "text/plain") }, accent = true) {
                    BenchIconView(BenchIcon.Share, androidx.compose.ui.graphics.Color.Black, size = 16.dp)
                    Text("Share")
                }
            }
        }
        SmallText("The meter times its clock chip for 60 seconds (firmware F-1.55 or newer). The result is one anonymised text file to attach to a GitHub issue.")
        if (clockNotice) ClockTestNotice(meter, onShare = { actions.share(it, "text/plain") }, onClose = { clockNotice = false })
        Hairline()
        Caption("Events")
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (e in meter.events.takeLast(60).reversed()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Text(EVENT_TIME.format(e.t), fontSize = 12.sp, style = Tabular, color = c.dim)
                    Text(e.text, fontSize = 12.sp)
                }
            }
        }
    }
}

/** The clock test's notices: "leave it alone" while it runs, then the verdict and the log to share. */
@Composable
fun ClockTestNotice(meter: MeterController, onShare: (File) -> Unit, onClose: () -> Unit) {
    val t = meter.clockTest
    val dark = LocalDark.current
    val panel = if (dark) Color(0.17f, 0.17f, 0.18f) else Color(0.97f, 0.97f, 0.97f)
    val c = bench()
    Dialog(onDismissRequest = { if (!t.running) onClose() },
           properties = DialogProperties(dismissOnBackPress = !t.running, dismissOnClickOutside = !t.running)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(panel).padding(20.dp),
               verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (t.running) "Clock test running" else "Clock test done", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            if (t.running) {
                Text("Leave the meter on and connected, and do not touch the meter or this app until it is done (up to 3 minutes).",
                     fontSize = 14.sp, color = c.ink)
                Text("${t.steps} of ${ClockTest.steps} seconds timed, ${t.elapsed.toInt()} s gone.", fontSize = 14.sp, style = Tabular, color = c.ink)
            } else {
                t.error?.let { Text("The test did not finish: $it", fontSize = 14.sp, color = c.ink) }
                if (t.verdict.isNotEmpty()) Text(t.verdict, fontSize = 14.sp, color = c.ink)
                for (f in t.findings) Text(f, fontSize = 14.sp, color = c.ink)
                t.file?.let { f ->
                    Text("Share the log file and attach it to the GitHub issue.", fontSize = 14.sp, color = c.ink)
                    BenchButton(onClick = { onShare(f) }, accent = true) {
                        BenchIconView(BenchIcon.Share, Color.Black, size = 16.dp)
                        Text("Share log")
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                BenchButton("OK", onClick = onClose, enabled = !t.running)
            }
        }
    }
}

/** A row that opens another page: title, a line of explanation and a chevron. */
@Composable
fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    val c = bench()
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            SmallText(detail)
        }
        Spacer(Modifier.width(8.dp))
        BenchIconView(BenchIcon.Chevron, c.dim, Modifier.size(16.dp), size = 16.dp)
    }
}
