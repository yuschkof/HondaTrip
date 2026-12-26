package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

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
    Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal=16.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (p.recording) "%02d:%02d:%02d".format(p.seconds/3600,p.seconds/60%60,p.seconds%60)
                else "Мониторинг",color=if (p.recording) accent else ink,fontWeight=FontWeight.Bold,fontSize=17.sp)
            Small("Ответов  ${p.count}")
        }
        Button(onClick={ TripService.instance?.record(!p.recording) },
            colors=ButtonDefaults.buttonColors(containerColor=if (p.recording) accent else blue),
            modifier=Modifier.height(54.dp)) {
            Box(Modifier.size(12.dp).background(Color.White,if(p.recording) RoundedCornerShape(2.dp) else CircleShape))
            Spacer(Modifier.width(9.dp))
            Text(if (p.recording) "Остановить" else "Записать",fontSize=17.sp)
        }
    }
}

private fun Panel.value(t: Long,vararg keys: String): String {
    val s=keys.firstNotNullOfOrNull { values[it]?.takeIf { m -> (if (paused) refreshed else t)-m.time<4000 }?.value } ?: return "—"
    return if (s=="transition") "Смена" else s.replace('.',',')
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
            drawLine(Color(0xFFE3E9F3),Offset(0f,y),Offset(size.width,y),1.dp.toPx())
        }
        series.forEachIndexed { index,line ->
            val color=if (index==0) blue else mint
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
        if (points.isNotEmpty()) Small("мин %.2f   ·   макс %.2f".format(low,high))
        Small("0 с")
    }
}

@Composable fun Dashboard(p: Panel,time: Long) {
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
        if (!p.ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!p.replay && p.honda && p.ready && !robot && engine) Note("Пока доступны только данные двигателя. Можно записывать их отдельно.")
        if (p.issues>0) Note("Ошибок: ${p.issues}  ·  ${p.error}",true)
        if (p.honda) {
            Sheet {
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
        }
        Sheet {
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
                    Metric("Педаль",v("TCM_APSAMT","FI_APP"),"%")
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
        if (p.honda) Sheet {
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
        Spacer(Modifier.height(6.dp))
    }
}

@Composable fun Sensors(decoder: Decoder,p: Panel,time: Long) {
    var query by rememberSaveable { mutableStateOf("") }
    val groups=decoder.fields.filter { f ->
        (if (f.group in obd) f.key in p.values || f.group in p.rates || f.group in p.failures else p.honda) &&
            "${f.key} ${f.group} ${f.label}".contains(query.trim(),true)
    }.groupBy { it.group }
    Column {
        OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),
            placeholder={ Text("Датчик, код или DID") },singleLine=true,shape=RoundedCornerShape(18.dp))
        Spacer(Modifier.height(10.dp))
        if (groups.isEmpty()) Note(if (p.active) "Нет подходящих датчиков" else "Подключись или запусти воспроизведение на панели.")
        LazyColumn(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            groups.forEach { (id,fields) ->
                item {
                    val failure=p.failures[id]
                    Text("$id   ·   "+(failure ?: p.rates[id]?.let { "$it Гц" } ?: "нет ответа"),
                        Modifier.padding(vertical=6.dp),color=if (failure!=null) accent else blue,fontWeight=FontWeight.Bold)
                }
                items(fields,key={it.key}) { f ->
                    val m=p.values[f.key]
                    Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(14.dp)).padding(12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.label,fontSize=14.sp,color=ink)
                            Small(f.key)
                        }
                        Column(horizontalAlignment=Alignment.End) {
                            Text(if (m==null) "—" else m.value+" "+f.unit,fontWeight=FontWeight.Bold,
                                color=if (m==null || time-m.time>4000) muted else ink)
                            if (m!=null) Small("%.1f с назад".format(Locale.getDefault(),(time-m.time)/1000f))
                        }
                    }
                }
            }
        }
    }
}
