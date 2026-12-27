package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
        Text(value,style=MaterialTheme.typography.displayMedium.copy(fontSize=size.sp,
            lineHeight=(size+5).sp,letterSpacing=(-1).sp,fontFeatureSettings="tnum",fontWeight=FontWeight.Bold),
            color=if (value=="—") muted else if (primary) blue else ink)
        if (unit.isNotBlank()) Small(unit)
    }
}

@Composable private fun CivicHeader(p: Panel,t: Long,open: ()->Unit) {
    val actual=gear(p.value(t,"actual_code")) ?: "—"
    val request=gear(p.value(t,"request_code"))
    val slip=if (actual=="N") "—" else p.value(t,"TCM_ECLAMT")
    val temp=p.value(t,"TCM_CLTMP")
    val trend=clutchTrend(p.plots["TCM_CLTMP"].orEmpty(),t)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(role=Role.Button,onClickLabel="Показать привод сцепления",onClick=open)
        .padding(horizontal=20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Readout("Передача",actual,"",Modifier.weight(.85f),true)
            Readout("Скольжение",slip,"об/мин",Modifier.weight(1.2f))
            Readout("Сцепление",temp,"°C",Modifier.weight(1f))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().heightIn(min=68.dp).padding(vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            if (trend!=null) {
                TraceLine(trend.points,Modifier.weight(1f).height(32.dp).padding(4.dp))
                Column(Modifier.weight(1.35f)) {
                    val delta=if (trend.change>0) "+${trend.change}" else trend.change.toString()
                    Text("$delta °C за ${(trend.duration+500)/1000} с",style=MaterialTheme.typography.titleMedium,
                        color=if (trend.risingFast) amber() else ink)
                    Small(if (request!=null && request!=actual) "Запрос передачи · $request" else "Нагрев сцепления")
                }
            } else Column(Modifier.weight(1f)) {
                Text("Рычаг · ${p.value(t,"lever")}",style=MaterialTheme.typography.titleMedium)
                Small(if (temp=="—") "Нет свежей температуры" else "Ждём следующие замеры")
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
        }
    }
}

@Composable private fun CivicRow(title: String,value: String,open: ()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=open).heightIn(min=56.dp)
        .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(title,Modifier.weight(1f))
        Text(value,style=MaterialTheme.typography.titleMedium)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,Modifier.size(20.dp),tint=muted)
    }
    HorizontalDivider()
}

@Composable private fun RpmGauge(value: String,pedal: String) {
    val fg=blue
    val bg=MaterialTheme.colorScheme.outlineVariant
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(value,style=MaterialTheme.typography.headlineLarge.copy(fontWeight=FontWeight.Bold,fontFeatureSettings="tnum"))
        Small("  об/мин")
        Spacer(Modifier.weight(1f))
        Small("Педаль  ")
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
        Heading(if (gear(p.value(p.refreshed,"actual_code"))=="N") "Разность оборотов" else "Скольжение")
        Small("об/мин")
    }
    if (samples.isNotEmpty()) {
        val lo=samples.minOf { it.value }.toInt()
        val hi=samples.maxOf { it.value }.toInt()
        if (gear(p.value(p.refreshed,"actual_code"))=="N") Small("На нейтрали скольжение не оценивается")
        else Small("От $lo до $hi об/мин за выбранный отрезок")
        TraceLine(samples,Modifier.fillMaxWidth().height(114.dp).padding(vertical=10.dp),ms-10000,ms+10000,centered=true)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Small(if (ms>=10000) replayClock(ms-10000) else "−10 с")
            Text(replayClock(ms),style=MaterialTheme.typography.labelLarge)
            Small(if (ms+10000<=p.durationMs) replayClock(ms+10000) else "+10 с")
        }
    } else if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Small(if (p.indexFailed) "Не удалось построить график" else "В этом отрезке нет замеров скольжения")
    val closest=p.marks.minByOrNull { abs(it.ms-ms) }
    if (closest!=null && abs(closest.ms-ms)<=10000 && !p.recording) CivicRow("Переключение · ${replayClock(closest.ms)}","${closest.from} → ${closest.to}") {
        TripService.instance?.apply { paused=true; seek(closest.ms) }
    }
}

@Composable internal fun CivicPanel(p: Panel,time: Long,layout: List<Block>,sensors: Map<String,Sensor>,edit: ()->Unit) {
    var clutch by rememberSaveable { mutableStateOf(false) }
    var chart by rememberSaveable(p.source) { mutableStateOf(true) }
    var engine by rememberSaveable { mutableStateOf(false) }
    var heat by rememberSaveable { mutableStateOf(false) }
    var power by rememberSaveable { mutableStateOf(false) }
    val warm=p.warmup(time)
    val showHeat=layout.any { it.visible && it.kind=="heat" }
    val rpm=listOf("FI_NE","ECM_rpm","TCM_NEW").maxByOrNull { p.values[it]?.time ?: Long.MIN_VALUE } ?: "ECM_rpm"
    val scroll=rememberScrollState()
    Column(Modifier.verticalScroll(scroll)) {
        if (showHeat && warm.state!=Heat.READY) Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp)) {
            ThermalCard(p,time)
        }
        if (p.issues>0) Note("Ошибок обмена · ${p.issues}  ${p.error}",true)
        CivicHeader(p,time) { clutch=!clutch }
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp)) details@ {
            if (clutch) Clutch(p,time)
            if (p.replay && chart) {
                SlipReview(p)
                TextButton(onClick={chart=false}) { Text("Свернуть график") }
                return@details
            }
            if (p.replay) TextButton(onClick={chart=true}) { Text("График скольжения") }
            if (layout.any { it.kind=="engine" && it.visible }) {
                Row(Modifier.fillMaxWidth().padding(top=12.dp).clickable { engine=!engine }.heightIn(min=46.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                    Heading("Двигатель")
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,"Подробно",tint=muted)
                }
                RpmGauge(p.value(time,rpm),p.value(time,"FI_APP"))
                val lambda=p.value(time,"FI_LAMBDA").replace(',','.').toDoubleOrNull()
                val mixture=when {
                    p.value(time,"FI_FC")=="ON" || p.value(time,"FI_FCDEC")=="ON" -> "Отсечка"
                    lambda==null || !lambda.isFinite() || lambda<=0 -> "—"
                    else -> "λ %.2f".format(java.util.Locale.forLanguageTag("ru"),lambda)
                }
                CivicRow("Смесь",mixture) { engine=!engine }
                if (engine) Engine(p,time,rpm)
            }
            if (showHeat && warm.state==Heat.READY) {
                CivicRow("Прогрет","ОЖ ${warm.water ?: "—"}°  Масло ${warm.oil ?: "—"}°") { heat=!heat }
                if (heat) ThermalCard(p,time)
            }
            val volts=p.value(time,"FI_VB")
            CivicRow("Питание",if (volts=="—") volts else "$volts В") { power=!power }
            if (power) {
                Small("По данным блока двигателя")
                Small("Питание i-SHIFT · ${p.value(time,"TCM_VBAMT")} В")
            }
            layout.filter { it.visible && it.kind=="" }.forEach { CustomCard(it,sensors,p,time) }
            if (layout.any { it.visible && it.kind=="misfires" })
                Disclosure("Пропуски зажигания",p.value(time,"FI_CMFIRE")) { MisfirePanel(p,time) }
            Disclosure("Источник данных",if (p.replay) "Повтор" else "ELM327") {
                Small(p.status)
                Small("Ответов · ${p.count}")
                if (p.position.isNotBlank()) Small(p.position)
            }
            TextButton(onClick=edit,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Настроить панель") }
        }
    }
}
