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

@Composable internal fun ThermalCard(p: Panel, time: Long) {
    val w=p.warmup(time)
    val ready=w.state==Heat.READY
    val alert=w.state==Heat.CHECK || w.state==Heat.NO_DATA || w.state==Heat.OFF
    // Replace the entire disclosure on a mode change, including a direct replay seek.
    key(ready,alert) { WarmupPanel(w,ready,alert) }
}

@Composable private fun WarmupPanel(w: Warmup,ready: Boolean,alert: Boolean) {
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
    val summary="ОЖ ${degrees(w.water)}   Масло ${degrees(w.oil)}"
    Surface(shape=MaterialTheme.shapes.large,color=sheet) {
        Column(Modifier.fillMaxWidth().clickable(role=Role.Button,
            onClickLabel=if (expanded) "Свернуть прогрев" else "Развернуть прогрев") { expanded=!expanded }
            .padding(horizontal=16.dp)) {
            Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(w.state.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=color)
                if (!expanded && !small && !alert) Small(summary)
                if (expanded) IconButton(onClick={ info=true }) {
                    Icon(Icons.Default.Info,"Как оценён прогрев",Modifier.size(20.dp),tint=muted)
                }
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,null,tint=muted)
            }
            if (!expanded) {
                if (small || alert) Text(if (alert) w.message else summary,Modifier.padding(bottom=12.dp),
                    style=MaterialTheme.typography.bodySmall,color=muted)
                return@Column
            }
            Small(if (idle) "Антифриз ${degrees(w.water)}   ·   Масло ${degrees(w.oil)}" else w.message)
            Spacer(Modifier.height(10.dp))
            val first=if (idle) "Обороты" else "Антифриз"
            val second=if (idle) "Цель ХХ" else "Масло"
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
            Text("Как оценён прогрев")
            Small(w.message)
        }
    },
        text={Text("Цель холостого хода задаёт ЭБУ. Стабильность отмечаем после двух замеров при антифризе от ${fk2Heat.coolantCold} °C. В мороз и после долгой стоянки Honda советует несколько минут прогрева.\n\nЧастичный прогрев отмечаем после двух замеров масла от ${fk2Heat.oilPartial} °C. Для статуса «Прогрет» нужны два замера масла от ${fk2Heat.oilReady} °C при антифризе от ${fk2Heat.coolantReady} °C. При остывании масла ниже ${fk2Heat.oilReadyExit} °C статус снимается.\n\nЭто ориентиры приложения. Они не подтверждают готовность коробки или включение VTEC. Следи за штатными индикаторами.",Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={ TextButton(onClick={info=false}) { Text("Понятно") } })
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
