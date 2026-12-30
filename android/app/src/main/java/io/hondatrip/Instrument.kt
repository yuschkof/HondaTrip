package io.hondatrip

import androidx.compose.foundation.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun amber()=if (paper.luminance()<.45f) Color(0xFFFFCB59) else Color(0xFF895800)

@Composable internal fun ThermalCard(p: Panel, time: Long, civic: Boolean=false) {
    val w=p.warmup(time)
    val ready=w.state==Heat.READY
    val alert=w.state==Heat.CHECK || w.state==Heat.NO_DATA || w.state==Heat.OFF
    // Replace the entire disclosure on a mode change, including a direct replay seek.
    key(ready,alert) { WarmupPanel(w,ready,alert,civic) }
}

@Composable private fun WarmupPanel(w: Warmup,ready: Boolean,alert: Boolean,civic: Boolean) {
    val color=when(w.state) {
        Heat.NO_DATA,Heat.OFF -> muted
        Heat.CHECK -> accent
        Heat.COLD,Heat.IDLE,Heat.START,Heat.GENTLE -> if (paper.luminance()<.45f) Color(0xFF9BCAFF) else Color(0xFF1C609E)
        Heat.PARTIAL -> amber()
        Heat.READY -> if (paper.luminance()<.45f) Color(0xFF79E7A5) else Color(0xFF086B3D)
    }
    var info by remember { mutableStateOf(false) }
    val idle=w.state==Heat.IDLE || w.state==Heat.COLD
    var expanded by rememberSaveable { mutableStateOf(!ready) }
    val small=compactText()
    fun degrees(n: Int?)=n?.let { "$it°" } ?: "—"
    val summary=Ui.heatSummary(degrees(w.water), degrees(w.oil))
    if (civic) {
        CivicRow(Ui.warm,Ui.warmTemperatures(w.water ?: "—",w.oil ?: "—"),R.drawable.coolant,expanded) { expanded=!expanded }
        if (!expanded) return
    }
    Surface(shape=MaterialTheme.shapes.large,color=if (civic) paper else sheet) {
        val action=if (civic) Modifier else Modifier.disclosure(expanded) { expanded=!expanded }.padding(horizontal=16.dp)
        Column(Modifier.fillMaxWidth().then(action)) {
            if (civic) TextButton(onClick={info=true}) { Text(Ui.howWarmUpIsEstimated) }
            else Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(w.state.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=color)
                if (!expanded && !small && !alert) Small(summary)
                if (expanded) IconButton(onClick={ info=true }) {
                    Icon(Icons.Default.Info,Ui.howWarmUpIsEstimated,Modifier.size(20.dp),tint=muted)
                }
                Chevron(expanded)
            }
            if (!expanded) {
                if (small || alert) Text(if (alert) w.message else summary,Modifier.padding(bottom=12.dp),
                    style=MaterialTheme.typography.bodySmall,color=muted)
                return@Column
            }
            Small(if (idle) Ui.heatDetails(degrees(w.water), degrees(w.oil)) else w.message)
            Spacer(Modifier.height(10.dp))
            val first=if (idle) Ui.engineSpeed else Ui.coolant
            val second=if (idle) Ui.targetIdle else Ui.oil
            @Composable fun readings(modifier: Modifier) {
                WarmReading(first,if (idle) w.rpm else w.water,mint,if (idle) 1600 else fk2Heat.coolantReady,idle,modifier)
                WarmReading(second,if (idle) w.target else w.oil,color,if (idle) 1600 else fk2Heat.oilReady,idle,modifier)
            }
            if (small) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { readings(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) { readings(Modifier.weight(1f)) }
            Spacer(Modifier.height(14.dp))
        }
    }
    if (info) AlertDialog(onDismissRequest={info=false},title={
        Column {
            Text(Ui.howWarmUpIsEstimated)
            Small(w.message)
        }
    },
        text={Text(Ui.warmupExplanation(fk2Heat.coolantCold, fk2Heat.oilPartial, fk2Heat.oilReady, fk2Heat.coolantReady, fk2Heat.oilReadyExit),Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={ TextButton(onClick={info=false}) { Text(Ui.gotIt) } })
}

@Composable private fun WarmReading(label: String,reading: Int?,color: Color,goal: Int,rpm: Boolean,modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),color=muted,fontSize=13.sp)
            Text(when { reading==null -> "—"; rpm -> "$reading"; else -> "$reading°" },
                color=ink,fontSize=23.sp,fontWeight=FontWeight.Bold)
        }
        Box(Modifier.padding(top=5.dp).height(5.dp).fillMaxWidth().background(muted.copy(alpha=.13f),CircleShape)) {
            if (reading!=null && reading>0) Box(Modifier.fillMaxHeight().fillMaxWidth((reading/goal.toFloat()).coerceAtMost(1f))
                .background(color,CircleShape))
        }
    }
}

@Composable internal fun CustomCard(b: Block, sensors: Map<String,Sensor>, p: Panel, time: Long) {
    val entries=b.keys.mapNotNull { sensors[it] }.filter { p.honda || it.field.group in obd }
    if (entries.isEmpty()) return
    Sheet {
        Heading(b.title)
        val columns=if (compactText()) 1 else 2
        entries.chunked(columns).forEachIndexed { index,pair ->
            if (index!=0) HorizontalDivider()
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                pair.forEach { sensor ->
                    val m=p.values[sensor.field.key]
                    val age=m?.let { ((if (p.paused) p.refreshed else time)-it.time).coerceAtLeast(0) }
                    val stale=age==null || age>=4000
                    val value=m?.let { sensorValue(it.value) } ?: "—"
                    Column(Modifier.weight(1f)) {
                        Small(sensor.title)
                        Text(value, color=if (stale) muted else ink,fontWeight=FontWeight.Bold,
                            fontSize=if (value.length>8) 16.sp else 25.sp)
                        Small(listOfNotNull(sensor.unit.takeIf { it.isNotEmpty() },
                            if (age==null) Ui.noDataInstrument else if (stale) Ui.secondsAgo(age/1000) else null).joinToString(" · "))
                    }
                }
                if (pair.size<columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable internal fun PaceSettings(
    pace: Pace,
    priority: Priority,
    customGroups: Set<PollGroup>,
    honda: Boolean,
    active: Boolean,
    save: (Pace, Priority, Set<PollGroup>) -> Unit,
    close: () -> Unit
) {
    var tempo by rememberSaveable { mutableStateOf(pace) }
    var order by rememberSaveable { mutableStateOf(priority) }
    var selectedGroups by rememberSaveable { mutableStateOf(encodeCustomGroups(customGroups)) }
    val groupSet = remember(selectedGroups) { decodeCustomGroups(selectedGroups) }
    val estimate = remember(order, groupSet) { estimatePollProfile(order, groupSet) }
    val hzText = remember(estimate.coreHz, english) { "%.1f".format(uiLocale, estimate.coreHz) }
    BackHandler { close() }
    Surface(color=paper,modifier=Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
            EditorHeader(Ui.pollPresetTitle,close,{ save(tempo, order, groupSet) },true)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=24.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if (active) Note(Ui.changesApplyTheNextTimeYou)

                if (honda) {
                    Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh,shape=MaterialTheme.shapes.large,
                        modifier=Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.SpaceBetween) {
                                Text(order.title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                                M3Pill(Ui.shortHzPill(hzText), mintContainer, mint)
                            }
                            Text(Ui.estimatedRateLine(hzText, estimate.activeBlocks, estimate.syncPair),
                                style=MaterialTheme.typography.bodySmall,color=ink)
                            Small(Ui.duplicateObdRemovedNote)
                        }
                    }

                    Sheet {
                        Heading(Ui.pollPresetTitle)
                        Column(Modifier.selectableGroup()) {
                            Priority.entries.forEachIndexed { i,item ->
                                if (i>0) HorizontalDivider()
                                val itemEst = estimatePollProfile(item, groupSet)
                                val itemHz = "%.1f".format(uiLocale, itemEst.coreHz)
                                Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                                    .selectable(order==item,role=Role.RadioButton,onClick={ order=item })
                                    .padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
                                    RadioButton(order==item,onClick=null)
                                    Column(Modifier.padding(start=12.dp).weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                                        Row(verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Text(item.title,style=MaterialTheme.typography.titleSmall,
                                                color=if (order==item) blue else ink)
                                            if (item==Priority.DAILY) M3Pill(Ui.recommendedBadge, tint, MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                        Small(item.hint)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(Ui.shortHzPill(itemHz),style=MaterialTheme.typography.labelMedium,
                                        color=if (order==item) blue else muted)
                                }
                            }
                        }
                    }

                    if (order==Priority.CUSTOM) {
                        Sheet {
                            Heading(Ui.customGroupsHeading)
                            Small(Ui.selectAtLeastOneGroup)
                            PollGroup.entries.forEachIndexed { i,grp ->
                                if (i>0) HorizontalDivider()
                                val checked = grp in groupSet
                                val canUncheck = groupSet.size > 1
                                Row(Modifier.fillMaxWidth().heightIn(min=54.dp)
                                    .clickable(role=Role.Switch) {
                                        val next = if (checked) {
                                            if (canUncheck) groupSet - grp else groupSet
                                        } else groupSet + grp
                                        selectedGroups = encodeCustomGroups(next)
                                    }.padding(vertical=8.dp),
                                    verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                        Text(grp.title,style=MaterialTheme.typography.titleSmall,
                                            color=if (checked) ink else muted)
                                        Small(grp.detail)
                                    }
                                    Switch(checked=checked,onCheckedChange={ on ->
                                        val next = if (on) groupSet + grp else if (canUncheck) groupSet - grp else groupSet
                                        selectedGroups = encodeCustomGroups(next)
                                    })
                                }
                            }
                        }
                    }
                } else Small(Ui.groupPriorityIsAvailableInThe)

                Sheet {
                    Heading(Ui.requestRate)
                    if (compactText()) Column(Modifier.selectableGroup()) {
                        Pace.entries.forEach { item ->
                            RadioOption(item.title,"",tempo==item) { tempo=item }
                        }
                    } else Row(Modifier.fillMaxWidth().selectableGroup().background(paper,MaterialTheme.shapes.medium)
                        .padding(3.dp)) {
                        Pace.entries.forEach { item ->
                            val selected=tempo==item
                            Box(Modifier.weight(1f).heightIn(min=48.dp)
                                .background(if (selected) tint else paper,MaterialTheme.shapes.medium)
                                .selectable(selected,role=Role.RadioButton) { tempo=item },
                                contentAlignment=Alignment.Center) {
                                Text(item.title,style=MaterialTheme.typography.labelLarge,
                                    color=if (selected) MaterialTheme.colorScheme.onSecondaryContainer else muted)
                            }
                        }
                    }
                    Small(Ui.minimumIntervalMsPauseAfterReply(tempo.minimum, tempo.pause))
                    if (tempo==Pace.FAST) Text(Ui.higherCanLoadTestWhileParked,
                        style=MaterialTheme.typography.bodySmall,color=accent)
                }
                Small(Ui.theRateDependsOnTheAdapter)
                Small(Ui.chooseAnAdapterOnTheDashboard)
            }
        }
    }
}

@Composable private fun RadioOption(title: String,detail: String,selected: Boolean,choose: ()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(selected,role=Role.RadioButton,onClick=choose)
        .padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically) {
        RadioButton(selected,onClick=null)
        Column(Modifier.padding(start=14.dp).weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleMedium,color=if (selected) blue else ink)
            if (detail.isNotBlank()) Small(detail)
        }
    }
}

@Composable internal fun TestResults(p: Panel) {
    var expand by remember { mutableStateOf(false) }
    val names=mapOf("2490" to Ui.gear,"24D0" to Ui.actuator,"2480" to Ui.slip,
        "2610" to Ui.engine,"2612" to Ui.throttle,"2611" to Ui.mixture)
    Sheet {
        Heading(if (p.testing) Ui.testingOf60S(p.testMs/1000) else Ui.testResults)
        if (p.testing) LinearProgressIndicator(progress={ (p.testMs/TEST_MS.toFloat()).coerceIn(0f,1f) },
            modifier=Modifier.fillMaxWidth())
        val count=p.results.sumOf { it.replies }
        val rate=if (p.testMs>0) "%.2f".format(uiLocale,count*1000.0/p.testMs) else "—"
        Small(Ui.repliesSReceivedErrors(rate, count, p.results.sumOf { it.errors }))
        val rows=p.results.sortedBy { if (it.group in names) 0 else 1 }
        for (r in if (expand) rows else rows.take(6)) {
            HorizontalDivider()
            val hz=r.meanInterval?.takeIf { it>0 }?.let { Ui.rateFormat.format(uiLocale,1000.0/it) } ?: "—"
            Text("${names[r.group] ?: r.group}  ·  $hz",style=MaterialTheme.typography.titleMedium)
            Small(Ui.rateSummary(r.replies, r.errors, r.meanDelay ?: "—", r.meanInterval ?: "—", r.maxInterval ?: "—"))
        }
        if (rows.size>6) TextButton(onClick={expand=!expand}) { Text(if (expand) Ui.collapse else Ui.allGroups(rows.size)) }
    }
}
