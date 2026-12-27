package io.hondatrip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun Sensors(decoder: Decoder, p: Panel, time: Long, fk2: Boolean) {
    val honda = if (p.active) p.honda else fk2
    val catalog = remember(decoder) { sensorCatalog(decoder.fields) }
    var box by rememberSaveable(honda) { mutableStateOf(false) }
    // Keep each tab's filter and scroll position independent.
    val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        if (!keyboardVisible()) {
            if (honda) {
                TabRow(selectedTabIndex = if (box) 1 else 0, containerColor = paper, contentColor = blue) {
                    listOf(if (compactText()) "Мотор" else "Двигатель", "Коробка").forEachIndexed { i, title ->
                        Tab(selected = box == (i == 1), onClick = { box = i == 1 },
                            unselectedContentColor = muted) {
                            Text(title,Modifier.padding(vertical=14.dp),style=MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            } else Heading("Двигатель · OBD-II")
        }
        state.SaveableStateProvider(if (!honda) "obd" else if (box) "box" else "engine") {
            SensorList(catalog, decoder, p, time, honda, honda && box)
        }
    }
}

@Composable private fun SensorList(catalog: List<Sensor>, decoder: Decoder, p: Panel, time: Long, honda: Boolean, box: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    var opened by rememberSaveable { mutableStateOf(listOf(Section.MAIN.name, Section.CLUTCH.name, Section.OBD.name)) }
    var detail by rememberSaveable { mutableStateOf("") }
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    if (detail.isNotEmpty()) catalog.find { it.field.key==detail }?.let {
        ParameterSheet(it,decoder.help[detail],p,time) { detail="" }
    }
    val groups = catalog.filter {
        val f = it.field
        it.section.gearbox == box && (honda || f.group in obd) && it.matches(query) &&
            (!p.active || f.key in p.values || f.group in p.failures || f.group in p.rates)
    }.groupBy { it.section }.toSortedMap()
    OutlinedTextField(value = query, onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics { contentDescription="Поиск датчика" },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Очистить поиск") }
        }),
        placeholder = { Text(if (compactText()) "Поиск" else "Название или код") },
        singleLine = true, shape = RoundedCornerShape(16.dp))
    val searching = query.isNotBlank()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(query) {
        listState.scrollToItem(0)
    }
    LazyColumn(state = listState, modifier=Modifier.imePadding(),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        if (!p.active && !searching) item {
            Small("Для показаний подключись к машине или запусти повтор на панели.")
        }
        if (groups.isEmpty()) item {
            if (!p.ready && p.active && !searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            Note(when {
                searching -> "В этом разделе ничего не найдено. Проверь название или код датчика."
                box -> "Пока нет данных от i-SHIFT."
                else -> "Пока нет данных двигателя."
            })
            if (searching) TextButton(onClick={ query="" }) { Text("Сбросить поиск") }
        }
        groups.forEach { (section, rows) ->
            val expanded = searching || section.name in opened
            item(key = section.name) {
                val received = rows.count { it.field.key in p.values }
                val errors = rows.mapNotNull { p.failures[it.field.group] }.distinct()
                Column {
                    Row(Modifier.fillMaxWidth().clickable(enabled = !searching) {
                        opened = if (expanded) opened - section.name else opened + section.name
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(section.title, Modifier.weight(1f), color = blue, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Small(if (p.active) "$received из ${rows.size}" else rows.size.toString())
                        if (!searching) Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            if (expanded) "Свернуть" else "Развернуть", tint = blue)
                    }
                    if (errors.isNotEmpty()) Note(errors.joinToString(" · "), true)
                }
            }
            if (expanded) items(rows, key = { it.field.key }) { sensor ->
                val key = sensor.field.key
                SensorRow(sensor, p, time, searching) {
                    focus.clearFocus()
                    detail = key
                }
            }
        }
    }
}

@Composable private fun SensorRow(sensor: Sensor, p: Panel, time: Long, details: Boolean, toggle: () -> Unit) {
    val f = sensor.field
    val meter = p.values[f.key]
    val age = meter?.let { ((if (p.paused) p.refreshed else time) - it.time).coerceAtLeast(0) }
    val stale = age == null || age >= 4000
    val reading = meter?.let { sensorValue(it.value) }.orEmpty()
    val unit = if (sensor.unit.isBlank()) "" else " ${sensor.unit}"
    val value = if (meter == null) "—" else reading + unit
    val stacked = compactText() || value.length > 14
    Column(Modifier.fillMaxWidth().background(sheet).clickable(
        onClickLabel="Открыть карточку параметра",onClick=toggle
    ).padding(horizontal=14.dp).heightIn(min=56.dp),verticalArrangement=Arrangement.Center) {
        Row(Modifier.fillMaxWidth().padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(sensor.title, Modifier.weight(1f), style=MaterialTheme.typography.bodyLarge,color=ink)
            if (!stacked) Text(value,style=MaterialTheme.typography.titleMedium,color=if (stale) muted else ink)
            Icon(Icons.Default.Info,null,Modifier.size(18.dp),tint=muted)
        }
        if (stacked) Text(value,Modifier.padding(bottom=10.dp),style=MaterialTheme.typography.titleMedium,
            color=if (stale) muted else ink)
        if (age!=null && (stale || details)) {
            Text(if (age<1000) "Только что" else "${age/1000} с назад",
                Modifier.padding(bottom=8.dp),style=MaterialTheme.typography.labelMedium,color=if (stale) muted else mint)
        }
        if (details || f.group in p.failures) {
            val rate = p.rates[f.group]?.takeUnless { it == "—" }?.let { " · $it Гц" }.orEmpty()
            Small("${f.key} · ${f.group}$rate")
            p.intervals[f.group]?.let { Small("Последний интервал · $it мс") }
            p.failures[f.group]?.let { Text(it,color=accent,style=MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(12.dp))
        }
        HorizontalDivider()
    }
}
