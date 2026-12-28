package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.*

@Composable internal fun TraceLine(points: List<Point>,modifier: Modifier,
                                   start: Long=points.firstOrNull()?.time ?: 0,
                                   end: Long=points.lastOrNull()?.time ?: 0,
                                   maxGap: Long=4000, centered: Boolean=false) {
    val stroke=blue
    val grid=MaterialTheme.colorScheme.outlineVariant
    val focus=muted
    Canvas(modifier) {
        val low=if (centered) min(0.0,points.minOfOrNull { it.value } ?: 0.0) else points.minOfOrNull { it.value } ?: 0.0
        val high=points.maxOfOrNull { it.value } ?: low
        val range=max(if (centered) 30.0 else 6.0,high-low)
        val mid=(low+high)/2
        if (centered) {
            for (step in 0..2) drawLine(grid,Offset(0f,step*center.y),Offset(size.width,step*center.y),1.dp.toPx())
            drawLine(focus,Offset(center.x,0f),Offset(center.x,size.height),1.dp.toPx())
        }
        var previous: Offset?=null
        var time=0L
        for (p in points) {
            val here=Offset(size.width*(p.time-start)/(end-start).coerceAtLeast(1),
                size.height*(.5f-((p.value-mid)/range).toFloat()))
            val prior=previous
            if (prior!=null && p.time-time in 1..maxGap)
                drawLine(stroke,prior,here,2.dp.toPx(),StrokeCap.Round)
            else drawCircle(stroke,1.6.dp.toPx(),here)
            previous=here
            time=p.time
        }
        if (!centered) previous?.let { drawCircle(stroke,3.dp.toPx(),it) }
    }
}

@Composable private fun Readout(label: String,value: String,unit: String,modifier: Modifier,primary: Boolean=false) {
    Column(modifier.semantics(mergeDescendants=true) {},verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Small(label)
        val size=when {
            primary -> 68
            value.length>=5 -> 29
            value.length==4 -> 34
            else -> 42
        }
        val scaled=size / LocalDensity.current.fontScale.coerceAtLeast(1f).let { kotlin.math.sqrt(it) }
        Text(value,style=MaterialTheme.typography.displayMedium.copy(fontSize=scaled.sp,
            lineHeight=(scaled+5).sp,letterSpacing=(-1).sp,fontFeatureSettings="tnum",fontWeight=FontWeight.Bold),
            color=if (value=="—") muted else if (primary) blue else ink)
        if (unit.isNotBlank()) Small(unit)
    }
}

@Composable private fun CivicHeader(p: Panel,t: Long,expanded: Boolean,open: ()->Unit) {
    val actual=gear(p.value(t,"actual_code")) ?: "—"
    val request=gear(p.value(t,"request_code"))
    val slip=if (actual=="N") "—" else p.value(t,"TCM_ECLAMT")
    val temp=p.value(t,"TCM_CLTMP")
    val trend=clutchTrend(p.plots["TCM_CLTMP"].orEmpty(),t)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .disclosure(expanded,open)
        .padding(horizontal=20.dp)) {
        if (compactText()) {
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Readout(Ui.gear,actual,"",Modifier.weight(.9f),true)
                Column(Modifier.weight(1.4f)) {
                    Readout(Ui.slip,slip,Ui.rpm,Modifier.fillMaxWidth())
                    Readout(Ui.clutch,temp,"°C",Modifier.fillMaxWidth())
                }
            }
        } else Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Readout(Ui.gear,actual,"",Modifier.weight(.85f),true)
            Readout(Ui.slip,slip,Ui.rpm,Modifier.weight(1.2f))
            Readout(Ui.clutch,temp,"°C",Modifier.weight(1f))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().heightIn(min=68.dp).padding(vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            if (trend!=null) {
                TraceLine(trend.points,Modifier.weight(1f).height(32.dp).padding(4.dp))
                Column(Modifier.weight(1.35f)) {
                    val delta=if (trend.change>0) "+${trend.change}" else trend.change.toString()
                    Text(Ui.temperatureChange(delta, (trend.duration+500)/1000),style=MaterialTheme.typography.titleMedium,
                        color=if (trend.risingFast) amber() else ink)
                    Small(if (request!=null && request!=actual) Ui.requestedGear(request) else Ui.clutchTemperature)
                }
            } else Column(Modifier.weight(1f)) {
                Text(Ui.selector(p.value(t,"lever")),style=MaterialTheme.typography.titleMedium)
                Small(if (temp=="—") Ui.noRecentTemperature else Ui.waitingForMoreSamples)
            }
            Chevron(expanded)
        }
    }
}

@Composable internal fun CivicRow(title: String,value: String,icon: Int?=null,expanded: Boolean?=null,open: ()->Unit) {
    val action=if (expanded==null) Modifier.clickable(role=Role.Button,onClick=open)
        else Modifier.disclosure(expanded,open)
    Row(Modifier.fillMaxWidth().then(action).heightIn(min=56.dp)
        .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if (icon!=null) Icon(painterResource(icon),null,Modifier.size(22.dp),tint=muted)
        if (compactText()) Column(Modifier.weight(1f)) {
            Small(title)
            Text(value,style=MaterialTheme.typography.titleMedium)
        } else {
            Text(title,Modifier.weight(1f))
            Text(value,style=MaterialTheme.typography.titleMedium)
        }
        Chevron(expanded)
    }
    HorizontalDivider()
}

@Composable private fun RpmGauge(value: String,pedal: String) {
    val fg=blue
    val bg=MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        val grouped=if (value.length>3 && value.all(Char::isDigit))
            value.dropLast(3)+"\u202f"+value.takeLast(3) else value
        Text(grouped,style=MaterialTheme.typography.headlineLarge.copy(
            fontWeight=FontWeight.Bold,fontFeatureSettings="tnum"))
        Small(Ui.rpmSpaced)
        Spacer(Modifier.weight(1f))
        Small(Ui.pedalSpaced)
        val percent=pedal.replace(',','.').toDoubleOrNull()?.takeIf { it.isFinite() }
        Text(percent?.let { "${it.roundToInt()} %" } ?: "—",style=MaterialTheme.typography.titleMedium)
    }
    val rpm=value.replace(',','.').toDoubleOrNull()
    Canvas(Modifier.fillMaxWidth().padding(horizontal=5.dp).height(20.dp)) {
        for (n in 0..40) {
            val x=size.width*n/40
            drawLine(if (rpm!=null && n*200<rpm) fg else bg,
                Offset(x,if (n%5==0) 0f else size.height*.4f),Offset(x,size.height),4.dp.toPx())
        }
    }
    Row(Modifier.fillMaxWidth().padding(top=4.dp,bottom=8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        repeat(9) { Small(it.toString()) }
    }
}

@Composable private fun SlipReview(p: Panel) {
    val ms=p.elapsedMs
    val samples=slipWindow(p.slipTrace,ms)
    Row(Modifier.fillMaxWidth().padding(top=20.dp,bottom=12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        Heading(if (gear(p.value(p.refreshed,"actual_code"))=="N") Ui.speedDifference else Ui.slip)
        Small(Ui.rpm)
    }
    if (samples.isNotEmpty()) {
        val lo=samples.minOf { it.value }.toInt()
        val hi=samples.maxOf { it.value }.toInt()
        if (gear(p.value(p.refreshed,"actual_code"))=="N") Small(Ui.slipIsnTEvaluatedInNeutral)
        else Small(Ui.toRpmInThisWindow(lo, hi))
        TraceLine(samples,Modifier.fillMaxWidth().height(114.dp).padding(vertical=10.dp),ms-10000,ms+10000,centered=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Small(if (ms>=10000) replayClock(ms-10000) else Ui.backTen)
            Text(replayClock(ms),style=MaterialTheme.typography.labelLarge)
            Small(if (ms+10000<=p.durationMs) replayClock(ms+10000) else Ui.forwardTen)
        }
    } else if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Small(if (p.indexFailed) Ui.couldnTPlotTheGraph else Ui.noSlipSamplesInThisWindow)
    val closest=p.marks.minByOrNull { abs(it.ms-ms) }
    if (closest!=null && abs(closest.ms-ms)<=10000 && !p.recording) CivicRow(Ui.shift(replayClock(closest.ms)),"${closest.from} → ${closest.to}") {
        TripService.instance?.apply { paused=true; seek(closest.ms) }
    }
}

@Composable private fun Details(content: @Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    HorizontalDivider()
}

@Composable internal fun CivicPanel(p: Panel,time: Long,layout: List<Block>,sensors: Map<String,Sensor>,edit: ()->Unit) {
    var clutch by rememberSaveable { mutableStateOf(false) }
    var chart by rememberSaveable(p.source) { mutableStateOf(false) }
    var engine by rememberSaveable { mutableStateOf(false) }
    var fuel by rememberSaveable { mutableStateOf(false) }
    var power by rememberSaveable { mutableStateOf(false) }
    var misfires by rememberSaveable { mutableStateOf(false) }
    val warm=p.warmup(time)
    val showHeat=layout.any { it.visible && it.kind=="heat" }
    val rpm=p.rpmKey()
    @Composable fun Summary() {
        if (showHeat && warm.state==Heat.READY) ThermalCard(p,time,civic=true)
        val volts=p.recent(time,"FI_VB")?.let { Ui.voltageValue(measurementValue("FI_VB",it.value)) }
        CivicRow(Ui.voltage,volts ?: "—",R.drawable.battery,power) { power=!power }
        if (power) {
            Small(Ui.fromTheEngineControlUnit)
            Small(Ui.iShiftSupplyV(p.value(time,"TCM_VBAMT")))
        }
    }
    val scroll=rememberScrollState()
    Column(Modifier.verticalScroll(scroll)) {
        if (showHeat && warm.state!=Heat.READY) Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp)) {
            ThermalCard(p,time)
        }
        if (p.issues>0) Note(Ui.communicationErrors(p.issues, p.error),true)
        IShiftWarnings(p,time)
        val blocks=layout.filter { it.visible && it.kind!="heat" }
        val summaryAfter=blocks.indexOfFirst { it.kind=="engine" }.coerceAtLeast(0)
        for ((index,block) in blocks.withIndex()) {
            if (block.kind=="clutch") CivicHeader(p,time,clutch) { clutch=!clutch }
            Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
                if (block.kind=="clutch") {
                    if (clutch) Details {
                        Text(Ui.actuatorDeviation+" · "+p.delta(time),style=MaterialTheme.typography.titleMedium)
                        ActuatorDetails(p,time)
                    }
                    if (p.replay && chart) SlipReview(p)
                    if (p.replay && (chart || blocks.getOrNull(index+1)?.kind!="engine"))
                        TextButton(onClick={chart=!chart}) { Text(if (chart) Ui.hideGraph else Ui.slipGraph) }
                }
                if (block.kind=="engine") {
                    val showGraph=p.replay && !chart && blocks.getOrNull(index-1)?.kind=="clutch"
                    Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).disclosure(engine) { engine=!engine }.heightIn(min=48.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f,fill=false)) { Heading(Ui.engine) }
                            Chevron(engine)
                        }
                        if (showGraph && !compactText()) TextButton(onClick={chart=true}) { Text(Ui.slipGraph) }
                    }
                    if (showGraph && compactText()) TextButton(onClick={chart=true}) { Text(Ui.slipGraph) }
                    RpmGauge(p.value(time,rpm),p.value(time,"FI_APP"))
                    if (engine) Details { EngineDetails(p,time,rpm) }
                    val lambda=p.value(time,"FI_LAMBDA").replace(',','.').toDoubleOrNull()
                    val mixture=when {
                        p.value(time,"FI_FC")=="ON" || p.value(time,"FI_FCDEC")=="ON" -> Ui.fuelCut
                        lambda==null || !lambda.isFinite() || lambda<=0 -> "—"
                        else -> "λ %.2f".format(uiLocale,lambda)
                    }
                    CivicRow(Ui.mixture,mixture,R.drawable.engine,fuel) { fuel=!fuel }
                    if (fuel) Details { FuelDetails(p,time) }
                }
                if (block.kind=="") CustomCard(block,sensors,p,time)
                if (index==summaryAfter) Summary()
                if (block.kind=="misfires") {
                    CivicRow(Ui.misfiresCivicPanel,p.value(time,"FI_CMFIRE"),R.drawable.signal,misfires) { misfires=!misfires }
                    if (misfires) MisfirePanel(p,time)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) {
            if (blocks.isEmpty()) Summary()
            Disclosure(Ui.dataSource,if (p.replay) Ui.replay else "ELM327") {
                Small(p.displayStatus)
                Small(Ui.replies(p.count))
                if (p.position.isNotBlank()) Small(p.position)
            }
            TextButton(onClick=edit,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text(Ui.editDashboard) }
        }
    }
}
