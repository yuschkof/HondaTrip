package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun Playback(p: Panel) {
    Row(Modifier.fillMaxWidth().background(tint,RoundedCornerShape(16.dp)).padding(start=12.dp,end=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Воспроизведение",color=blue,fontSize=14.sp,fontWeight=FontWeight.Bold)
            Small(p.position)
        }
        TextButton(onClick={ TripService.instance?.paused=!p.paused }) { Text(if (p.paused) "Дальше" else "Пауза") }
        TextButton(onClick={ TripService.instance?.speed=if (p.speed>=8) 1 else p.speed*2 }) { Text("×${p.speed}") }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable fun RecordBar(p: Panel) {
    Row(Modifier.fillMaxWidth().background(sheet).padding(horizontal=16.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (p.recording) "%02d:%02d:%02d".format(p.seconds/3600,p.seconds/60%60,p.seconds%60)
                else "Мониторинг",color=if (p.recording) accent else ink,fontWeight=FontWeight.Bold,fontSize=17.sp)
            Small("Ответов  ${p.count}")
        }
        Button(onClick={ TripService.instance?.record(!p.recording) },
            colors=ButtonDefaults.buttonColors(containerColor=if (p.recording) accent else blue),
            modifier=Modifier.height(54.dp)) {
            Box(Modifier.size(12.dp).background(LocalContentColor.current,if(p.recording) RoundedCornerShape(2.dp) else CircleShape))
            Spacer(Modifier.width(9.dp))
            Text(if (p.recording) "Остановить" else "Записать",fontSize=17.sp)
        }
    }
}

private fun Panel.value(t: Long,vararg keys: String): String {
    val s=keys.firstNotNullOfOrNull { values[it]?.takeIf { m -> (if (paused) refreshed else t)-m.time<4000 }?.value } ?: return "—"
    return if (s=="transition") "Смена" else displayNumber(s)
}

@Composable private fun Status(name: String,ok: Boolean) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(if (ok) mint else Color(0xFFAFBACB),CircleShape))
        Text("  $name",color=if (ok) mint else muted,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
    }
}

@Composable private fun RowScope.Metric(label: String,value: String,unit: String="",color: Color=ink) {
    Column(Modifier.weight(1f)) {
        Small(label)
        Row(verticalAlignment=Alignment.Bottom) {
            Text(value,fontSize=23.sp,fontWeight=FontWeight.Bold,color=color,letterSpacing=(-.5).sp)
            if (unit!="") Text(" $unit",color=muted,fontSize=12.sp,modifier=Modifier.padding(bottom=2.dp))
        }
    }
}

@Composable private fun Chart(p: Panel,t: Long,first: String,second: String?=null) {
    val primary=blue
    val secondary=mint
    val grid=MaterialTheme.colorScheme.outlineVariant
    val end=if (p.paused) p.plots.values.mapNotNull { it.lastOrNull()?.time }.maxOrNull() ?: t else t
    val series=listOfNotNull(first,second).map { key -> p.plots[key].orEmpty().filter { it.time>=end-20000 } }
    val points=series.flatten()
    val low=points.minOfOrNull { it.value } ?: 0.0
    val high=points.maxOfOrNull { it.value } ?: 1.0
    val range=maxOf(high-low,if (first.startsWith("TCM_CL")) 0.5 else 100.0)
    val mid=(low+high)/2
    Canvas(Modifier.fillMaxWidth().height(84.dp)) {
        repeat(4) { i ->
            val y=size.height*i/3
            drawLine(grid,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
        }
        series.forEachIndexed { index,line ->
            val color=if (index==0) primary else secondary
            fun xy(a: Point)=Offset(size.width*(1-(end-a.time)/20000f),
                size.height*(.5f-((a.value-mid)/range*.8).toFloat()))
            for ((a,b) in line.zipWithNext()) {
                if (b.time-a.time<4000) drawLine(color,xy(a),xy(b),2.5.dp.toPx(),StrokeCap.Round)
            }
            line.lastOrNull()?.let { drawCircle(color,4.dp.toPx(),xy(it)) }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Small("−20 с")
        if (points.isNotEmpty()) Small("мин ${displayNumber(low.toString())}   ·   макс ${displayNumber(high.toString())}")
        Small("0 с")
    }
}

@Composable internal fun Dashboard(p: Panel,time: Long, layout: List<Block>, sensors: Map<String,Sensor>, edit: ()->Unit) {
    fun v(vararg keys: String)=p.value(time,*keys)
    val robot=v("TCM_NEW","TCM_CLTPOSACT","lever")!="—"
    val engine=p.values.any { (key,m) ->
        (key.startsWith("FI_") || obd.values.any { it.key==key }) && (if (p.paused) p.refreshed else time)-m.time<4000
    }
    val rpm=listOf("ECM_rpm","FI_NE","TCM_NEW").firstOrNull { v(it)!="—" } ?: "ECM_rpm"
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=3.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
            Status(if (p.replay) "Архив" else "ELM",p.elm || p.replay)
            Status("PGM-FI",engine)
            if (p.honda) Status("i-SHIFT",robot)
        }
        Small(p.status)
        if (!p.replay && p.pairMs!=null) Small("Последняя пара 2480 → 2610  ·  ${p.pairMs} мс")
        if (!p.ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!p.replay && p.honda && p.ready && !robot && engine) Note("Пока доступны только данные двигателя. Можно записывать их отдельно.")
        if (p.issues>0) Note("Ошибок: ${p.issues}  ·  ${p.error}",true)
        for (block in layout.filter { it.visible }) when (block.kind) {
            "" -> CustomCard(block,sensors,p,time)
            "heat" -> ThermalCard(p,time)
            "clutch" -> if (p.honda) Sheet {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Heading("Сцепление")
                    Small("24D0  ·  ${p.rates["24D0"] ?: "—"} Гц")
                }
                Row {
                    Metric("Команда",v("TCM_CLTPOSRQ"),"мм",blue)
                    Metric("Положение",v("TCM_CLTPOSACT"),"мм",mint)
                }
                Chart(p,time,"TCM_CLTPOSRQ","TCM_CLTPOSACT")
                HorizontalDivider()
                Row {
                    Metric("Рычаг",v("lever"))
                    Metric("Запрос",v("TCM_TMGRREQ"))
                    Metric("Факт",v("TCM_TMGRACT"))
                    Metric("Оценка",v("gear_estimate"))
                }
                Small("Коды запроса / факта   ${v("request_code")} / ${v("actual_code")}")
            }
            "engine" -> Sheet {
            Heading("Двигатель")
            Row {
                Metric("Обороты",v(rpm),"об/мин",blue)
                if (p.honda) Metric("Проскальзывание",v("TCM_ECLAMT"),"об/мин",mint)
                else Metric("Скорость",v("speed_kmh"),"км/ч")
            }
            Chart(p,time,rpm,if (p.honda) "TCM_ECLAMT" else null)
            if (p.honda) {
                Row {
                    Metric("Момент",v("TCM_TRQACT"),"Н·м")
                    if (v("TCM_APSAMT")!="—") Metric("Педаль",v("TCM_APSAMT"),"°")
                    else Metric("Педаль",v("FI_APP"),"%")
                    Metric("Скорость",v("speed_kmh","FI_VSP"),"км/ч")
                }
                Row {
                    Metric("TCM",v("TCM_VBAMT"),"В")
                    Metric("Сцепление",v("TCM_CLTMP"),"°C")
                    Metric("ОЖ",v("ECT_C","FI_ECT","TCM_TWAMT"),"°C")
                }
            } else {
                Row {
                    Metric("ОЖ",v("ECT_C"),"°C")
                    Metric("Дроссель",v("throttle_pct"),"%")
                    Metric("Нагрузка",v("load_pct"),"%")
                }
            }
        }
            "misfires" -> if (p.honda) Sheet {
            Heading("Пропуски зажигания")
            for (k in listOf("A","B")) {
                Row {
                    (1..4).forEach { n -> Metric("$k · цил. $n",v("FI_NMF${k}CYL$n")) }
                }
            }
            Row {
                Metric("Общее поле",v("FI_CMFIRE"))
                Metric("Маска",v("FI_MFCYL"))
            }
        }
        }
        TextButton(onClick=edit,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Настроить панель") }
        Spacer(Modifier.height(6.dp))
    }
}
