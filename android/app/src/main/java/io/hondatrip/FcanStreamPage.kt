package io.hondatrip

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable internal fun FcanStreamPage(
    state: FcanState,
    hasAdapter: Boolean,
    onStart: (FcanChannel) -> Unit,
    onChannel: (FcanChannel) -> Unit,
    onRecord: (Boolean) -> Unit,
    onStop: () -> Unit,
    onExport: (String) -> Unit
) {
    var picked by rememberSaveable { mutableStateOf(state.channel) }
    LaunchedEffect(state.active, state.channel) {
        if (state.active) picked = state.channel
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Small(Ui.fcanSubtitle)

        // 2x2 Channel cards
        val channels = FcanChannel.entries
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            channels.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { ch ->
                        val selected = picked == ch
                        Surface(
                            color = if (selected) tint else sheet,
                            shape = MaterialTheme.shapes.medium,
                            border = if (selected) BorderStroke(1.5.dp, blue) else null,
                            modifier = Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable {
                                picked = ch
                                if (state.active) onChannel(ch)
                            }
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("0x${ch.id}", style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else muted)
                                    Text("~${ch.expectedHz} Hz", style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else muted)
                                }
                                Text(ch.title, style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else ink)
                                Small(ch.source)
                            }
                        }
                    }
                }
            }
        }

        if (state.active) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).background(if (state.totalFrames > 0) mint else warnAmber, CircleShape))
                            Text("0x${state.channel.id}", style = MaterialTheme.typography.titleMedium)
                        }
                        M3Pill(Ui.fcanRateBadge(state.hz.roundToInt(), state.bufferFulls),
                            if (state.bufferFulls == 0) mintContainer else warnContainer,
                            if (state.bufferFulls == 0) mint else warnAmber)
                    }
                    state.latest?.let { d ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FcanMetric(d.primaryLabel, d.primaryValue, Modifier.weight(1f))
                            FcanMetric(d.secondaryLabel, d.secondaryValue, Modifier.weight(1f), highlight = true)
                            FcanMetric(d.tertiaryLabel, d.tertiaryValue, Modifier.weight(1f))
                        }
                    }
                    FcanWaveform(state.trace)
                    val hex = state.latest?.rawHex?.chunked(2)?.joinToString(" ").orEmpty()
                    Text("${state.channel.id} $hex · ${Ui.fcanFramesCount(state.totalFrames)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = muted)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onStop, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).heightIn(min = 50.dp)) {
                    Text(Ui.stop)
                }
                Button(onClick = { onRecord(!state.recording) }, shape = MaterialTheme.shapes.medium,
                    colors = if (state.recording) ButtonDefaults.buttonColors(containerColor = accent) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.weight(1.5f).heightIn(min = 50.dp)) {
                    Text(if (state.recording) Ui.fcanRecordingCsv else Ui.fcanSaveCsv)
                }
            }
        } else {
            if (!hasAdapter) Note(Ui.selectAdapterFirst)
            Button(onClick = { onStart(picked) }, enabled = hasAdapter, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text("${Ui.fcanStart} · 0x${picked.id}")
            }
        }

        if (state.savedFile.isNotEmpty()) {
            Sheet {
                Text(Ui.fcanSavedNotice(state.savedFile), style = MaterialTheme.typography.titleSmall)
                OutlinedButton(onClick = { onExport(state.savedFile) }, modifier = Modifier.fillMaxWidth()) {
                    Text(Ui.exportJournalCsv)
                }
            }
        }
        if (state.error.isNotEmpty()) Note(state.error, true)
    }
}

@Composable private fun FcanMetric(label: String, value: String, modifier: Modifier, highlight: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Small(label)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = if (highlight) blue else ink)
    }
}

@Composable private fun FcanWaveform(points: List<Point>) {
    val lineColor = blue
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Canvas(Modifier.fillMaxWidth().height(84.dp)) {
        drawLine(gridColor, Offset(0f, size.height * 0.25f), Offset(size.width, size.height * 0.25f), 1.dp.toPx())
        drawLine(gridColor, Offset(0f, size.height * 0.5f), Offset(size.width, size.height * 0.5f), 1.dp.toPx())
        drawLine(gridColor, Offset(0f, size.height * 0.75f), Offset(size.width, size.height * 0.75f), 1.dp.toPx())
        if (points.size < 2) return@Canvas
        val t0 = points.first().time
        val tSpan = (points.last().time - t0).coerceAtLeast(1L)
        val lo = points.minOf { it.value }
        val hi = points.maxOf { it.value }
        val vSpan = (hi - lo).takeIf { it > 0.5 } ?: 10.0
        val mid = (lo + hi) / 2.0
        val path = Path()
        points.forEachIndexed { idx, pt ->
            val x = size.width * ((pt.time - t0).toFloat() / tSpan.toFloat()).coerceIn(0f, 1f)
            val y = size.height * (0.5f - ((pt.value - mid) / (vSpan * 1.15)).toFloat()).coerceIn(0.05f, 0.95f)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, lineColor, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
