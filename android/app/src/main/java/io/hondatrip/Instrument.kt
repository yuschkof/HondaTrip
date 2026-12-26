package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun ThermalCard(p: Panel, time: Long) {
    val w=p.warmup(time)
    val color=when(w.state) {
        Heat.NO_DATA,Heat.OFF -> muted
        Heat.COLD,Heat.CHECK -> accent
        Heat.GENTLE,Heat.PARTIAL -> if (paper.luminance()<.45f) Color(0xFFFFCB59) else Color(0xFF895800)
        Heat.READY -> if (paper.luminance()<.45f) Color(0xFF79E7A5) else Color(0xFF086B3D)
    }
    var info by remember { mutableStateOf(false) }
    Surface(onClick={info=true},shape=RoundedCornerShape(24.dp),color=sheet) {
        Column(Modifier.padding(horizontal=18.dp,vertical=15.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                val lamp=if (w.state==Heat.GENTLE || w.state==Heat.PARTIAL) Color(0xFFE7A406) else color
                Box(Modifier.size(20.dp).background(lamp.copy(alpha=.15f),CircleShape),contentAlignment=Alignment.Center) {
                    Box(Modifier.size(10.dp).background(lamp,CircleShape))
                }
                Text(w.state.title,Modifier.padding(start=7.dp).weight(1f),fontSize=19.sp,
                    fontWeight=FontWeight.Bold,color=color)
                Text(if (w.target!=null) "Цель ХХ  ${w.target} об/мин" else "ПРОГРЕВ",fontSize=11.sp,letterSpacing=1.sp,color=muted,fontWeight=FontWeight.SemiBold)
            }
            Text(w.message,Modifier.padding(top=3.dp,bottom=12.dp),color=muted,fontSize=13.sp,lineHeight=17.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                Temperature("Антифриз",w.water,color,fk2Heat.coolantReady,fk2Heat.coolantHigh)
                Temperature("Масло",w.oil,color,fk2Heat.oilReady,fk2Heat.oilHigh)
            }
        }
    }
    if (info) AlertDialog(onDismissRequest={info=false},title={Text("Как оценён прогрев")},
        text={Text("Обороты ХХ здесь задаёт ЭБУ. Плавный старт отмечаем после двух стабильных замеров при антифризе от ${fk2Heat.coolantCold} °C. В мороз и после долгой стоянки Honda советует несколько минут прогрева.\n\nДля VTEC READY нужны два замера масла от ${fk2Heat.oilReady} °C и антифриз от ${fk2Heat.coolantReady} °C. При остывании масла ниже ${fk2Heat.oilReadyExit} °C статус снимается.\n\nЭто ориентиры приложения. Они не подтверждают готовность коробки или включение VTEC. Следи за штатными индикаторами.")},
        confirmButton={ TextButton(onClick={info=false}) { Text("Понятно") } })
}

@Composable private fun RowScope.Temperature(label: String,reading: Int?,color: Color,goal: Int,high: Int) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f),color=muted,fontSize=13.sp)
            Text(if (reading==null) "—" else "$reading°",color=ink,fontSize=20.sp,fontWeight=FontWeight.Bold)
        }
        Box(Modifier.padding(top=5.dp).height(5.dp).fillMaxWidth().background(muted.copy(alpha=.13f),CircleShape)) {
            if (reading!=null) Box(Modifier.fillMaxHeight().fillMaxWidth((reading/goal.toFloat()).coerceIn(.02f,1f))
                .background(if (reading in goal..high) mint else color,CircleShape))
        }
    }
}

@Composable internal fun CustomCard(b: Block, sensors: Map<String,Sensor>, p: Panel, time: Long) {
    val entries=b.keys.mapNotNull { sensors[it] }.filter { p.honda || it.field.group in obd }
    if (entries.isEmpty()) return
    Sheet {
        Heading(b.title)
        entries.chunked(2).forEachIndexed { index,pair ->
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
                            if (age==null) "нет данных" else if (stale) "${age/1000} с назад" else null).joinToString(" · "))
                    }
                }
                if (pair.size==1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable internal fun PaceDialog(pace: Pace, active: Boolean, change: (Pace)->Unit, close: ()->Unit) {
    var selected by remember { mutableStateOf(pace) }
    AlertDialog(onDismissRequest=close,title={Text("Скорость опроса")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(selected.title,fontWeight=FontWeight.Bold,color=blue,fontSize=18.sp)
            Slider(value=selected.ordinal.toFloat(),onValueChange={selected=Pace.entries[kotlin.math.round(it).toInt()]},
                valueRange=0f..2f,steps=1)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Small("Реже")
                Small("Чаще")
            }
            Text("Между запросами от ${selected.minimum} мс. Пауза после ответа от ${selected.pause} мс.")
            Small("За один запрос читается группа датчиков. Скорость зависит от адаптера и блоков автомобиля.")
            if (selected==Pace.FAST) Note("Частые запросы повышают нагрузку на CAN и ЭБУ. Возможны обрывы и пропуски. Проверь на стоянке.",true)
            Small("При повторных ошибках включится бережный режим. Тайм-аут завершит подключение.")
            if (active) Text("Изменение вступит в силу при следующем подключении.",color=blue)
        }
    },confirmButton={TextButton(onClick={change(selected);close()}) { Text("Сохранить") }},
        dismissButton={TextButton(onClick=close) { Text("Отмена") }})
}
