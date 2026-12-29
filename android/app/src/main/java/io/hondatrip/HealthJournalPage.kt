package io.hondatrip

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val entryDateFmt = DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault())
private val shiftPairs = listOf("1→2", "2→3", "3→4", "4→5", "5→6")

private fun fmtNum(v: Double?, digits: Int = 2): String =
    v?.let { String.format(Locale.ROOT, "%.${digits}f", it).replace('.', decimalSeparator) } ?: "—"

private fun fmtSigned(v: Double?, digits: Int = 2, unit: String = ""): String {
    if (v == null) return "—"
    val sign = if (v > 0.0001) "+" else ""
    val s = "$sign${fmtNum(v, digits)}"
    return if (unit.isEmpty()) s else "$s $unit"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun HealthJournalPage(decoder: Decoder) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tripsDir = remember { File(context.filesDir, "trips") }
    var entries by remember { mutableStateOf<List<HealthEntry>?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) } // 0 = i-SHIFT, 1 = Engine, 2 = Trips
    var shiftPair by rememberSaveable { mutableIntStateOf(0) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val exportCsv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        val list = entries.orEmpty()
        if (uri != null && list.isNotEmpty()) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(exportHealthCsv(list))
                    }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) Ui.journalExported else Ui.exportFailed, Toast.LENGTH_LONG).show()
        }
    }

    fun scan(silent: Boolean) {
        if (scanning) return
        scanning = true
        scope.launch {
            val (added, all) = withContext(Dispatchers.IO) {
                val existing = runCatching { healthJournal(context) }.getOrDefault(emptyList())
                val found = scanSavedFk2Trips(tripsDir, decoder, existing.map { it.id }.toSet())
                val merged = if (found.isNotEmpty()) runCatching { healthJournal(context, found) }.getOrDefault(existing) else existing
                (merged.size - existing.size).coerceAtLeast(0) to merged
            }
            entries = all
            scanning = false
            if (!silent) banner = if (added > 0) Ui.scannedNewTrips(added) else Ui.noNewTripsFound
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { runCatching { healthJournal(context) }.getOrDefault(emptyList()) }
        entries = loaded
        if (loaded.isEmpty()) scan(silent = true)
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val list = entries
        if (list == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        if (list.isEmpty()) {
            Sheet {
                Text(Ui.noHealthEntries, style = MaterialTheme.typography.titleMedium)
                Small(Ui.noHealthEntriesHint)
                OutlinedButton(enabled = !scanning, onClick = { scan(silent = false) }) {
                    if (scanning) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(Ui.scanSavedTrips)
                }
            }
            return@Column
        }

        // Top 2x3 traffic-light summary grid
        SummaryGrid(list) { targetTab -> tab = targetTab }

        // 3 tabs: i-SHIFT / Engine / Trips
        val tabs = listOf("i-SHIFT", Ui.tabEngine, Ui.tabTrips)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { i, title ->
                SegmentedButton(selected = tab == i, onClick = { tab = i },
                    shape = SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(title) }
            }
        }

        if (banner.isNotEmpty()) Note(banner)

        when (tab) {
            0 -> GearboxTab(list, shiftPair) { shiftPair = it }
            1 -> EngineTab(list)
            else -> TripsTab(list, scanning, expandedId,
                onExpand = { expandedId = if (expandedId == it) null else it },
                onScan = { scan(silent = false) },
                onExport = { exportCsv.launch("H-Shift-health.csv") })
        }
    }
}

@Composable private fun SummaryGrid(list: List<HealthEntry>, openTab: (Int) -> Unit) {
    val lastTp = list.lastOrNull { it.tpLong != null }
    val lastFr = list.lastOrNull { it.frGa != null || it.frSpread != null }
    val minVb = list.mapNotNull { it.minVbAmt }.minOrNull()
    val dips12 = list.sumOf { it.vbDips12 }
    val lastS12 = list.lastOrNull { it.shift12 != null }
    val lastMf = list.lastOrNull { it.misfireMax != null }
    val lastOilActive = list.lastOrNull { it.oilActive && it.oilRef != null }

    val tiles = listOf(
        TileData(Ui.tileTp, lastTp?.tpLong?.let { "${fmtNum(it)} ${Ui.mm}" } ?: "—",
            ok = lastTp?.tpLong?.let { it in 7.5..14.0 } ?: true, tab = 0),
        TileData(Ui.tileFriction, lastFr?.let { "GA ${it.frGa ?: "—"} · Δ${it.frSpread ?: "—"}" } ?: "—",
            ok = lastFr?.let { (it.frSpread ?: 0) < 80 && (it.frGa ?: 300) in 200..700 } ?: true, tab = 0),
        TileData(Ui.tilePower, minVb?.let { "${fmtNum(it)} V" } ?: "—",
            ok = (minVb ?: 14.0) >= 12.0 && dips12 == 0, tab = 0),
        TileData(Ui.tileShifts, lastS12?.shift12?.let { "${fmtNum(it)}s" + if (lastS12.shiftCold) " *" else "" } ?: "—",
            ok = (lastS12?.shift12 ?: 0.0) <= 1.15, tab = 0),
        TileData(Ui.tileMisfires, lastMf?.let { "+${it.misfireDelta}" } ?: "—",
            ok = (lastMf?.misfireDelta ?: 0) <= 5, tab = 1),
        TileData(Ui.tileOil, lastOilActive?.let {
            val m = if (it.oilLow != null) fmtSigned(it.oilRef!! - it.oilLow, 1) else ""
            "${fmtNum(it.oilRef, 1)} $m".trim()
        } ?: "—",
            ok = lastOilActive?.let { it.oilLow == null || (it.oilRef!! - it.oilLow) > 3.0 } ?: true, tab = 1)
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Surface(shape = MaterialTheme.shapes.medium, color = sheet,
                        modifier = Modifier.weight(1f).clickable { openTab(t.tab) }) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).background(if (t.ok) mint else accent, CircleShape))
                            Column(Modifier.weight(1f)) {
                                Small(t.label)
                                Text(t.value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class TileData(val label: String, val value: String, val ok: Boolean, val tab: Int)

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun GearboxTab(list: List<HealthEntry>, shiftPair: Int, onShiftPair: (Int) -> Unit) {
    // 1. Contact point TPLONG
    val tpList = list.filter { it.tpLong != null }
    if (tpList.isNotEmpty()) {
        val pts = tpList.map { it.tpLong!! }
        val last = tpList.last()
        val diverged = (last.tpMedium != null && kotlin.math.abs(last.tpMedium - last.tpLong!!) >= 0.05) ||
            (last.tpShort != null && kotlin.math.abs(last.tpShort - last.tpLong!!) >= 0.05)
        TrendCard(
            title = Ui.trendContactPoints,
            headline = "${fmtNum(pts.last())} ${Ui.mm}",
            subtitle = buildString {
                if (pts.size > 1) append("${Ui.deltaFromFirst(fmtSigned(pts.last() - pts.first(), 2, Ui.mm))} · ")
                append(if (english) "HDS 7–14 · TCM 7.5–15.0" else "HDS 7–14 · TCM 7,5–15,0")
            },
            statusOk = pts.last() in 7.5..14.0 && !diverged,
            values = pts,
            refLow = 7.0,
            refHigh = 14.0,
            lineColor = blue,
            extraNote = if (diverged) Ui.tpDivergedNote else null
        )
    }

    // 2. Friction FRCOEFGA + spread bar
    val frList = list.filter { it.frGa != null || it.frSpread != null }
    if (frList.isNotEmpty()) {
        val last = frList.last()
        val gaVals = frList.mapNotNull { it.frGa?.toDouble() }
        val spread = last.frSpread
        val spreadOk = (spread ?: 0) < 80 && (last.frGa ?: 300) in 200..700
        Sheet {
            CardHeader(Ui.trendFriction, spreadOk)
            Text("GA ${last.frGa ?: "—"}  ·  ${Ui.frictionSpread(spread)}", style = MaterialTheme.typography.titleSmall)
            Small(if (last.fr1 != null) "${last.fr1} / ${last.fr2} / ${last.fr3} (${Ui.frictionSum(last.frSum)}) · HDS 200–700" else "HDS 200–700")
            if (gaVals.size >= 2) Sparkline(gaVals, 200.0, 700.0, mint)
            if (spread != null) CorridorRow(Ui.frictionSpread(spread), "$spread / 90", spread.toDouble(), 0.0, 90.0, "TCM limit ≤ 90", warnHigh = 80.0)
        }
    }

    // 3. Shift durations 24D5 with gear-pair selector and cold marker
    val shiftEntries = list.filter { it.shiftFor(shiftPair) != null }
    val anyShifts = list.any { e -> (0..4).any { e.shiftFor(it) != null } }
    if (anyShifts) {
        Sheet {
            val latest = shiftEntries.lastOrNull()
            val vals = shiftEntries.map { it.shiftFor(shiftPair)!! }
            val coldFlags = shiftEntries.map { it.shiftCold }
            CardHeader(Ui.trendShiftTimes, (latest?.shiftFor(shiftPair) ?: 0.0) <= 1.15)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shiftPairs.forEachIndexed { idx, label ->
                    val has = list.any { it.shiftFor(idx) != null }
                    FilterChip(selected = shiftPair == idx, onClick = { onShiftPair(idx) }, enabled = has, label = { Text(label) })
                }
            }
            if (vals.isNotEmpty()) {
                val suffix = if (latest?.shiftCold == true) " · ${Ui.coldTag}" else ""
                Text("${shiftPairs[shiftPair]}  ${fmtNum(vals.last())} s$suffix", style = MaterialTheme.typography.titleSmall)
                if (vals.size > 1) Small(Ui.deltaFromFirst(fmtSigned(vals.last() - vals.first(), 2, "s")))
                if (vals.size >= 2) Sparkline(vals, 0.4, 1.2, blue, hollowFlags = coldFlags)
                if (coldFlags.any { it }) Small(Ui.coldShiftLegend)
            } else Small("—")
        }
    }

    // 4. TCM Power (VBAMT vs FI_VB)
    val vbList = list.filter { it.minVbAmt != null }
    if (vbList.isNotEmpty()) {
        val vbs = vbList.map { it.minVbAmt!! }
        val worst = vbs.min()
        val d13 = list.sumOf { it.vbDips13 }
        val d12 = list.sumOf { it.vbDips12 }
        val minFi = list.mapNotNull { it.minFiVb }.minOrNull()
        TrendCard(
            title = Ui.trendTcmPower,
            headline = Ui.vbDipsSummary(fmtNum(worst), d13, d12),
            subtitle = Ui.tcmVsEngineVb(fmtNum(minFi, 1)),
            statusOk = worst >= 12.0 && d12 == 0,
            values = vbs,
            refLow = 12.0,
            refHigh = 15.0,
            lineColor = accent
        )
    }

    // 5. Clutch thermal peaks (BarChart per trip)
    val heatList = list.mapNotNull { it.maxClTmp }
    if (heatList.isNotEmpty()) {
        val peak = heatList.max()
        val ge200 = heatList.count { it >= 200.0 }
        val ge240 = heatList.count { it >= 240.0 }
        Sheet {
            CardHeader(Ui.trendClutchHeat, peak < 240.0)
            Text("${fmtNum(peak, 0)} °C max  ·  ${fmtNum(heatList.last(), 0)} °C", style = MaterialTheme.typography.titleSmall)
            Small(Ui.hotTripsCount(ge200, ge240))
            BarChart(heatList, maxRef = maxOf(260.0, peak + 20.0), warnAt = 240.0, normalColor = blue, warnColor = accent)
        }
    }

    // 6. Gearbox mechanics (24D1)
    val firstMech = list.firstOrNull { it.neutralWidth != null }
    val mech = list.lastOrNull { it.neutralWidth != null || it.forkOddMin != null }
    if (mech != null) {
        Sheet {
            Text(Ui.trendMechanics, style = MaterialTheme.typography.titleMedium)
            mech.neutralWidth?.let { w ->
                val d = firstMech?.neutralWidth?.let { w - it }?.takeIf { kotlin.math.abs(it) >= 0.05 }
                val note = "P0909: 15.5–21.0" + (d?.let { " · ${Ui.deltaFromFirst(fmtSigned(it, 2, Ui.mm))}" } ?: "")
                CorridorRow(Ui.neutralWidthLabel, "${fmtNum(w)} ${Ui.mm}", w, 15.5, 21.0, note)
            }
            if (mech.forkOddMin != null && mech.forkOddMax != null) {
                val mid = (mech.forkOddMin + mech.forkOddMax) / 2.0
                CorridorRow(Ui.forksOddLabel, "${fmtNum(mech.forkOddMin)}..${fmtNum(mech.forkOddMax)} ${Ui.mm}",
                    mid, 7.5, 11.5, "P19FD: +7.5..+11.5")
            }
            if (mech.forkEvenMin != null && mech.forkEvenMax != null) {
                val mid = (mech.forkEvenMin + mech.forkEvenMax) / 2.0
                CorridorRow(Ui.forksEvenLabel, "${fmtNum(mech.forkEvenMin)}..${fmtNum(mech.forkEvenMax)} ${Ui.mm}",
                    mid, -11.5, -7.5, "P19FD: −11.5..−7.5")
            }
        }
    }
}

@Composable private fun EngineTab(list: List<HealthEntry>) {
    // 1. Dedicated Misfires card (BarChart of +delta per trip + cylinder tally)
    val mfEntries = list.filter { it.misfireMax != null }
    if (mfEntries.isNotEmpty()) {
        val last = mfEntries.last()
        val deltas = mfEntries.map { it.misfireDelta.toDouble() }
        val cylTrips = IntArray(4)
        for (e in mfEntries) {
            val fromMask = decodeMisfireCylinders(e.misfireMask).toSet()
            for (c in 1..4) {
                if (c in fromMask || e.cylCount(c) > 0) cylTrips[c - 1]++
            }
        }
        val cyls = decodeMisfireCylinders(last.misfireMask).joinToString(",")
        val anyCold = mfEntries.any { it.misfireCold }
        Sheet {
            CardHeader(Ui.trendMisfires, last.misfireDelta <= 5)
            Text(Ui.misfireTripSummary(last.misfireMax!!, last.misfireDelta, cyls), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..4).forEach { c ->
                    val hits = cylTrips[c - 1]
                    val hi = hits > 0 && hits == cylTrips.max()
                    Surface(color = if (hi) warnContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f)) {
                        Column(Modifier.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("#$c", style = MaterialTheme.typography.labelSmall, color = if (hi) warnAmber else muted)
                            Text("$hits", style = MaterialTheme.typography.titleSmall,
                                color = if (hi) warnAmber else ink, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (anyCold) Small(Ui.coldMisfireNote)
            BarChart(deltas, maxRef = maxOf(10.0, (deltas.maxOrNull() ?: 0.0) * 1.15), warnAt = 5.0,
                normalColor = mint, warnColor = accent)
        }
    }

    // 2. Dedicated Oil Level card (ONLY warmed-up ACTIVE readings plotted!)
    val activeOil = list.filter { it.oilActive && it.oilRef != null }
    Sheet {
        val latest = activeOil.lastOrNull()
        val low = latest?.oilLow ?: list.lastOrNull { it.oilLow != null }?.oilLow ?: 47.0
        val margin = latest?.let { it.oilRef!! - low }
        CardHeader(Ui.trendOilLevel, margin == null || margin > 3.0)
        if (latest != null) {
            val refs = activeOil.map { it.oilRef!! }
            Text(Ui.oilMarginSummary(fmtNum(latest.oilRef, 1), fmtNum(low, 1), fmtSigned(margin, 1)),
                style = MaterialTheme.typography.titleSmall)
            latest.oilIdleMedian?.let { Small(Ui.oilDipstickSummary(fmtNum(it, 1))) }
            if (!list.last().oilActive) Small(Ui.oilNotActiveInLatest)
            if (refs.size >= 2) Sparkline(refs, low, maxOf(low + 25.0, refs.max() + 2.0), mint, alertFloor = low)
        } else {
            Small(Ui.oilNotWarmedYet)
        }
    }

    // 3. Long-term fuel trim (LTFT)
    val ltftVals = list.mapNotNull { it.ltftMedian }
    if (ltftVals.isNotEmpty()) {
        val last = ltftVals.last()
        TrendCard(
            title = Ui.trendFuelTrim,
            headline = fmtSigned(last, 1, "%"),
            subtitle = Ui.ltftRangeNote,
            statusOk = kotlin.math.abs(last) <= 10.0,
            values = ltftVals,
            refLow = -10.0,
            refHigh = 10.0,
            lineColor = blue
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun TripsTab(
    list: List<HealthEntry>, scanning: Boolean, expandedId: String?,
    onExpand: (String) -> Unit, onScan: () -> Unit, onExport: () -> Unit
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !scanning, onClick = onScan) {
            if (scanning) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(Ui.scanSavedTrips)
        }
        OutlinedButton(onClick = onExport) { Text(Ui.exportJournalCsv) }
    }
    Small(Ui.healthEntriesCount(list.size))
    Surface(shape = MaterialTheme.shapes.large, color = sheet) {
        Column {
            list.asReversed().forEachIndexed { idx, e ->
                if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                val expanded = expandedId == e.id
                Column(Modifier.fillMaxWidth().clickable { onExpand(e.id) }
                    .padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${entryDateFmt.format(Instant.ofEpochMilli(e.timeMs))}  ·  ${replayClock(e.durationSec * 1000L)}",
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                            Small(listOfNotNull(
                                e.tpLong?.let { "TP ${fmtNum(it)}" },
                                e.frGa?.let { "GA $it" },
                                e.maxClTmp?.let { "CL ${fmtNum(it, 0)}°" },
                                e.minVbAmt?.let { "VB ${fmtNum(it)}V" },
                                e.misfireDelta.takeIf { it > 0 }?.let { "MF +$it" }
                            ).joinToString(" · "))
                        }
                        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = muted)
                    }
                    if (expanded) {
                        Spacer(Modifier.height(8.dp))
                        val details = buildList {
                            if (e.tpLong != null) add("TP: ${fmtNum(e.tpLong)} / ${fmtNum(e.tpMedium)} / ${fmtNum(e.tpShort)} ${Ui.mm}")
                            if (e.fr1 != null) add("FRCOEF: ${e.fr1}/${e.fr2}/${e.fr3} (Σ${e.frSum}, Δ${e.frSpread}) · GA ${e.frGa ?: "—"}")
                            val sList = shiftPairs.mapIndexedNotNull { i, k -> e.shiftFor(i)?.let { "$k ${fmtNum(it)}s" } }
                            if (sList.isNotEmpty()) add("24D5${if (e.shiftCold) " (${Ui.coldTag})" else ""}: ${sList.joinToString(" · ")}")
                            e.neutralWidth?.let { add("${Ui.neutralWidthLabel}: ${fmtNum(it)} ${Ui.mm}") }
                            e.minVbAmt?.let { add("VBAMT: ${Ui.vbDipsSummary(fmtNum(it), e.vbDips13, e.vbDips12)} · FI_VB ${fmtNum(e.minFiVb, 1)}V") }
                            if (e.maxClTmp != null) add("CLTMP max ${fmtNum(e.maxClTmp, 0)}° · CLM ${fmtNum(e.maxClmTmp, 0)}° · PCB ${fmtNum(e.maxPcbTmp, 0)}°")
                            if (e.misfireMax != null) {
                                val c = decodeMisfireCylinders(e.misfireMask).joinToString(",")
                                add("${Ui.misfiresPrefix}: ${Ui.misfireTripSummary(e.misfireMax, e.misfireDelta, c)}")
                            }
                            if (e.oilActive && e.oilRef != null) {
                                val low = e.oilLow ?: 47.0
                                add("${Ui.oilPrefix} (ACTIVE): ${Ui.oilMarginSummary(fmtNum(e.oilRef, 1), fmtNum(low, 1), fmtSigned(e.oilRef - low, 1))}")
                            } else if (e.minOilLevel != null) {
                                add("${Ui.oilPrefix}: ${Ui.oilNotActiveInLatest}")
                            }
                            e.ltftMedian?.let { add("LTFT: ${fmtSigned(it, 1, "%")}") }
                            if (e.maxEct != null) add("ECT max ${fmtNum(e.maxEct, 0)}° · ${Ui.oilPrefix} max ${fmtNum(e.maxOilTmp, 0)}° · DTC ${e.dtcCount ?: "—"}")
                        }
                        details.forEach { Small(it) }
                    }
                }
            }
        }
    }
}

@Composable private fun CardHeader(title: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        M3Pill(if (ok) Ui.statusNormal else Ui.statusCheck,
            if (ok) mintContainer else warnContainer,
            if (ok) mint else warnAmber)
    }
}

@Composable private fun TrendCard(
    title: String, headline: String, subtitle: String, statusOk: Boolean,
    values: List<Double>, refLow: Double, refHigh: Double, lineColor: Color,
    extraNote: String? = null
) {
    Sheet {
        CardHeader(title, statusOk)
        Text(headline, style = MaterialTheme.typography.titleSmall, color = ink)
        Small(subtitle)
        if (extraNote != null) Small(extraNote)
        if (values.size >= 2) Sparkline(values, refLow, refHigh, lineColor)
    }
}

@Composable private fun Sparkline(
    values: List<Double>, refLow: Double, refHigh: Double, lineColor: Color,
    hollowFlags: List<Boolean> = emptyList(), alertFloor: Double? = null
) {
    val bandColor = mint.copy(alpha = 0.12f)
    val gridColor = muted.copy(alpha = 0.25f)
    val bgColor = sheet
    val floorColor = accent
    Canvas(Modifier.fillMaxWidth().height(58.dp).padding(vertical = 4.dp)) {
        val lo = minOf(values.min(), refLow)
        val hi = maxOf(values.max(), refHigh)
        val span = (hi - lo).takeIf { it > 0.001 } ?: 1.0
        fun y(v: Double) = size.height * (1f - ((v - lo) / span).toFloat()).coerceIn(0f, 1f)

        val topY = y(refHigh)
        val botY = y(refLow)
        drawRect(bandColor, topLeft = Offset(0f, topY), size = Size(size.width, (botY - topY).coerceAtLeast(1f)))
        drawLine(gridColor, Offset(0f, topY), Offset(size.width, topY), strokeWidth = 1.dp.toPx())
        drawLine(if (alertFloor != null) floorColor else gridColor, Offset(0f, botY), Offset(size.width, botY),
            strokeWidth = (if (alertFloor != null) 1.5f else 1f).dp.toPx())

        val stepX = size.width / (values.size - 1).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val pt = Offset(i * stepX, y(v))
            if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        drawPath(path, lineColor, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        values.forEachIndexed { i, v ->
            val center = Offset(i * stepX, y(v))
            val hollow = hollowFlags.getOrNull(i) == true
            if (hollow) {
                drawCircle(bgColor, radius = 3.5.dp.toPx(), center = center)
                drawCircle(lineColor, radius = 3.5.dp.toPx(), center = center, style = Stroke(1.8.dp.toPx()))
            } else {
                drawCircle(lineColor, radius = 3.dp.toPx(), center = center)
            }
        }
    }
}

@Composable private fun BarChart(
    values: List<Double>, maxRef: Double, warnAt: Double, normalColor: Color, warnColor: Color
) {
    val gridColor = accent.copy(alpha = 0.55f)
    val baseColor = muted.copy(alpha = 0.25f)
    Canvas(Modifier.fillMaxWidth().height(58.dp).padding(vertical = 4.dp)) {
        val hi = maxOf(maxRef, values.maxOrNull() ?: 1.0, 1.0)
        fun y(v: Double) = size.height * (1f - (v / hi).toFloat()).coerceIn(0f, 1f)

        val warnY = y(warnAt)
        drawLine(gridColor, Offset(0f, warnY), Offset(size.width, warnY), strokeWidth = 1.dp.toPx())
        drawLine(baseColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())

        val n = values.size.coerceAtLeast(1)
        val slot = size.width / n
        val barW = (slot * 0.6f).coerceIn(4.dp.toPx(), 24.dp.toPx())
        values.forEachIndexed { i, v ->
            val top = y(v)
            val h = (size.height - top).coerceAtLeast(2.dp.toPx())
            val x = i * slot + (slot - barW) / 2f
            drawRoundRect(if (v >= warnAt) warnColor else normalColor,
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(3.dp.toPx()))
        }
    }
}

@Composable private fun CorridorRow(
    label: String, valueText: String, value: Double, lo: Double, hi: Double,
    refText: String, warnHigh: Double? = null
) {
    val ok = value in lo..hi && (warnHigh == null || value < warnHigh)
    val frac = ((value - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
    val trackColor = muted.copy(alpha = 0.2f)
    val dotColor = if (ok) mint else accent
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.titleSmall, color = if (ok) ink else accent)
        }
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val h = size.height
            drawRoundRect(trackColor, size = size, cornerRadius = CornerRadius(h / 2))
            drawCircle(dotColor, radius = h / 2, center = Offset(frac * size.width, h / 2))
        }
        Small("$refText · ${if (ok) Ui.withinFactoryLimits else Ui.nearOrOutsideLimits}")
    }
}
