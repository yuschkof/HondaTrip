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
    val brief=!compactText() && w.water!=null && w.state in listOf(Heat.READY,Heat.PARTIAL,Heat.GENTLE)
    Surface(onClick={info=true},shape=MaterialTheme.shapes.large,color=sheet) {
        Column(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=16.dp,vertical=10.dp),
            verticalArrangement=Arrangement.Center) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(w.state.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=color)
                if (brief) {
                    Small("ОЖ ${w.water}°   Масло ${w.oil?.let { "$it°" } ?: "—"}")
                    Spacer(Modifier.width(10.dp))
                }
                Icon(androidx.compose.material.icons.Icons.Default.Info,"Как оценён прогрев",Modifier.size(20.dp),tint=muted)
            }
            if (brief) return@Column
            Small(w.message)
            if (w.target!=null) Small("Цель ХХ · ${w.target} об/мин")
            Spacer(Modifier.height(12.dp))
            if (compactText()) {
                Temperature("Антифриз",w.water,color,fk2Heat.coolantReady,fk2Heat.coolantHigh)
                Spacer(Modifier.height(12.dp))
                Temperature("Масло",w.oil,color,fk2Heat.oilReady,fk2Heat.oilHigh)
            } else Row(horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                Temperature("Антифриз",w.water,color,fk2Heat.coolantReady,fk2Heat.coolantHigh,Modifier.weight(1f))
                Temperature("Масло",w.oil,color,fk2Heat.oilReady,fk2Heat.oilHigh,Modifier.weight(1f))
            }
        }
    }
    if (info) AlertDialog(onDismissRequest={info=false},title={
        Column {
            Text(w.target?.let { "Прогрев · цель ХХ $it об/мин" } ?: "Как оценён прогрев")
            Small(w.message)
        }
    },
        text={Text("Обороты ХХ здесь задаёт ЭБУ. Плавный старт отмечаем после двух стабильных замеров при антифризе от ${fk2Heat.coolantCold} °C. В мороз и после долгой стоянки Honda советует несколько минут прогрева.\n\nДля VTEC READY нужны два замера масла от ${fk2Heat.oilReady} °C и антифриз от ${fk2Heat.coolantReady} °C. При остывании масла ниже ${fk2Heat.oilReadyExit} °C статус снимается.\n\nЭто ориентиры приложения. Они не подтверждают готовность коробки или включение VTEC. Следи за штатными индикаторами.",Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={ TextButton(onClick={info=false}) { Text("Понятно") } })
}

@Composable private fun Temperature(label: String,reading: Int?,color: Color,goal: Int,high: Int,modifier: Modifier=Modifier) {
    Column(modifier) {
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
                            if (age==null) "нет данных" else if (stale) "${age/1000} с назад" else null).joinToString(" · "))
                    }
                }
                if (pair.size<columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable internal fun PaceSettings(pace: Pace,priority: Priority,honda: Boolean,active: Boolean,
    save: (Pace,Priority)->Unit,close: ()->Unit) {
    var tempo by rememberSaveable { mutableStateOf(pace) }
    var order by rememberSaveable { mutableStateOf(priority) }
    BackHandler { close() }
    Surface(color=paper,modifier=Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
            EditorHeader("Скорость опроса",close,{save(tempo,order)},true)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if (active) Small("Изменения вступят в силу при следующем подключении.")
                Sheet {
                    Heading("Темп запросов")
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
                    Small("Интервал от ${tempo.minimum} мс · пауза после ответа от ${tempo.pause} мс")
                    if (tempo==Pace.FAST) Text("Повышенная нагрузка на CAN. Сначала проверь на стоянке.",
                        style=MaterialTheme.typography.bodySmall,color=accent)
                }
                if (honda) Sheet {
                    Heading("Приоритет")
                    Column(Modifier.selectableGroup()) {
                        Priority.entries.forEachIndexed { i,item ->
                            if (i>0) HorizontalDivider()
                            RadioOption(item.title,item.hint,order==item) { order=item }
                        }
                    }
                }
                else Small("Приоритет групп доступен в профиле Honda FK2.")
                Small("Частота зависит от адаптера и блоков. При повторных ошибках опрос замедлится, при тайм-ауте соединение закроется.")
                Small("Для измерения выбери адаптер на главной и нажми «Замер скорости · 60 с».")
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
    val names=mapOf("2490" to "Передача","24D0" to "Привод","2480" to "Скольжение",
        "2610" to "Двигатель","2612" to "Дроссель","2611" to "Смесь")
    Sheet {
        Heading(if (p.testing) "Замер · ${p.testMs/1000} из 60 с" else "Результаты замера")
        if (p.testing) LinearProgressIndicator(progress={ (p.testMs/TEST_MS.toFloat()).coerceIn(0f,1f) },
            modifier=Modifier.fillMaxWidth())
        val count=p.results.sumOf { it.replies }
        val rate=if (p.testMs>0) "%.2f".format(count*1000.0/p.testMs) else "—"
        Small("$rate ответа/с · получено $count · ошибок ${p.results.sumOf { it.errors }}")
        val rows=p.results.sortedBy { if (it.group in names) 0 else 1 }
        for (r in if (expand) rows else rows.take(6)) {
            HorizontalDivider()
            val hz=r.meanInterval?.takeIf { it>0 }?.let { "%.2f Гц".format(1000.0/it) } ?: "—"
            Text("${names[r.group] ?: r.group}  ·  $hz",style=MaterialTheme.typography.titleMedium)
            Small("Ответов ${r.replies} · ошибок ${r.errors} · задержка ${r.meanDelay ?: "—"} мс\nИнтервал ${r.meanInterval ?: "—"} мс · макс. ${r.maxInterval ?: "—"} мс")
        }
        if (rows.size>6) TextButton(onClick={expand=!expand}) { Text(if (expand) "Свернуть" else "Все группы (${rows.size})") }
    }
}
