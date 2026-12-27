package io.hondatrip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val readTime=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val reportDay=DateTimeFormatter.ofPattern("dd.MM.yyyy")

@Composable internal fun VehiclePage(p: Panel,freeze: Boolean,home: ()->Unit,history: ()->Unit) {
    val state=p.vehicle
    val id=state.identity
    val context=LocalContext.current
    val task=if (freeze) VehicleTask.FREEZE else VehicleTask.INSPECTION
    val available=p.ready && !p.replay && !p.testing
    val blocked=when {
        state.reading!=null -> state.reading.title+"…"
        p.readingCodes -> "Чтение кодов…"
        p.recording -> "Закончи запись, чтобы не прерывать опрос датчиков."
        p.moving -> "Проверка доступна после остановки."
        else -> null
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top=10.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if (!available) {
            Text(if (freeze) "Что происходило при ошибке" else "Сведения о машине",
                style=MaterialTheme.typography.titleMedium)
            Text(if (freeze) "Если блок сохранил первый стоп-кадр, здесь появятся код ошибки, обороты, скорость и другие доступные показания."
                else "При подключении приложение проверит, доступен ли VIN. Для Civic FK2 можно определить модельный год. Отдельно можно запросить самопроверки и калибровки блока.")
            if (p.active) Note(if (p.replay) "В записи поездки нет этих данных." else p.status)
            else Button(onClick=home) { Text("К подключению") }
            if (p.error.isNotBlank()) Note(p.error,true)
            TextButton(onClick=history) { Text("Открыть историю проверок") }
            return@Column
        }
        if (!freeze) {
            Surface(shape=MaterialTheme.shapes.large,color=sheet) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(id?.model ?: "Автомобиль OBD-II",style=MaterialTheme.typography.headlineSmall)
                    id?.year?.let { Text("Модельный год · $it") }
                    id?.maskedVin?.let { Text("VIN  $it") }
                    if (id?.maskedVin!=null && id.model==null) Small("VIN не соответствует профилю FK2.")
                    if (p.honda) Small("Профиль FK2 · двигатель и i-SHIFT")
                    else if (id?.model!=null) Small("Сейчас активен OBD-II. Для данных коробки при следующем подключении выбери Honda FK2. Нужна поддержка CAN 29 бит.")
                    id?.error?.let { Small(it) }
                    if (state.ecu.isNotBlank()) Small("Блок OBD-II · ${state.ecu}")
                    if (id?.maskedVin==null && state.reading!=VehicleTask.IDENTITY)
                        TextButton(enabled=blocked==null,onClick={ TripService.instance?.requestVehicle(VehicleTask.IDENTITY) }) {
                            Text("Повторить чтение VIN")
                        }
                }
            }
            Small("Полный VIN не сохраняется. Для сравнения проверок используется его цифровой отпечаток.")
            val latest by produceState<HdsReport?>(null,id?.groupHash) {
                val hash=id?.groupHash ?: return@produceState
                value=withContext(Dispatchers.IO) {
                    runCatching { hdsHistory(context).filter { it.vehicle==hash && it.source!="OBD" }
                        .maxByOrNull { it.time } }.getOrNull()
                }
            }
            latest?.takeIf { it.vehicle==id?.groupHash }?.let {
                TextButton(onClick=history) { Text("Отчёт HDS от ${it.time.format(reportDay)} · кодов ${it.count}") }
                it.mileage?.let { odo -> Small("Пробег в отчёте · $odo (единица не указана)") }
            }
        } else Small("Первый кадр OBD-II из памяти блока. Время чтения может отличаться от момента ошибки.")
        if (blocked!=null) {
            if (state.reading!=null || p.readingCodes) LinearProgressIndicator(Modifier.fillMaxWidth())
            Small(blocked)
        }
        val timestamp=if (freeze) state.captured else state.inspected
        Button(modifier=Modifier.fillMaxWidth(),enabled=blocked==null,
            onClick={ TripService.instance?.requestVehicle(task) }) {
            Text(when {
                timestamp!=null -> "Обновить данные"
                freeze -> "Прочитать стоп-кадр"
                else -> "Проверить OBD-II"
            })
        }
        timestamp?.let { Small("Прочитано в ${readTime.format(it)}") }
        if (freeze) state.freeze?.let { frame ->
            if (frame.code!=null) {
                Text(frame.code,style=MaterialTheme.typography.headlineMedium)
                val title by produceState<String?>(null,frame.code) {
                    value=withContext(Dispatchers.IO) { runCatching {
                        vehicleDictionary(context)
                        hdsTitle("OBD",frame.code)
                    }.getOrNull() }
                }
                title?.let { Text(it) }
                frame.values.forEach { (key,v) -> Detail(key,v) }
                if (frame.values.isEmpty()) Small("Блок не вернул дополнительные показания.")
            } else if (frame.issues.isEmpty()) Note("Для первого кадра нет сохранённой ошибки.")
            Issues(frame.issues)
        } else {
            state.report?.let { Inspection(it) }
            if (state.report==null) Small("На стоянке можно прочитать состояние Check Engine, результаты самопроверок и счётчики блока. Опрос датчиков ненадолго приостановится.")
        }
    }
}

@Composable private fun Issues(issues: List<String>) {
    if (issues.isNotEmpty()) Note("Не получены данные\n"+issues.joinToString("\n"),true)
}

@Composable private fun Detail(label: String,value: String) {
    if (compactText() || value.length>16) Column { Small(label); Text(value) }
    else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Text(value,style=MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider()
}

@Composable private fun Inspection(r: VehicleReport) {
    r.mil?.let { Detail("Check Engine",if (it) "Включён" else "Выключен") }
    r.dtcCount?.let { Detail("Кодов по данным блока",it.toString()) }
    if (r.monitors.isNotEmpty() || r.cycleMonitors.isNotEmpty())
        Small("Готовность означает, что блок выполнил проверку. Результат ищи в кодах ошибок.")
    listOf("После сброса ошибок" to r.monitors,"Текущий цикл" to r.cycleMonitors).forEach { (label,items) ->
        if (items.isNotEmpty()) {
            Text("$label · ${items.count { it.ready }} из ${items.size}",style=MaterialTheme.typography.titleMedium,color=blue)
            items.forEach { Detail(it.name,if (it.ready) "Готово" else "Не завершено") }
        }
    }
    r.warmups?.let { Detail("Прогревов после сброса",it.toString()) }
    r.kmSinceClear?.let { Detail("Путь после сброса","$it км") }
    r.minutesSinceClear?.let { Detail("Время после сброса","$it мин") }
    r.kmWithMil?.let { Detail("Путь с Check Engine","$it км") }
    r.minutesWithMil?.let { Detail("Время с Check Engine","$it мин") }
    r.calibrations.forEach { Detail("Калибровка",it) }
    r.cvns.forEach { Detail("Контрольное число CVN",it) }
    if (r==VehicleReport()) Note("Блок не указал поддерживаемых параметров проверки.")
    Issues(r.issues)
}

@Composable internal fun SaveReading(p: Panel,result: FaultRead) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val vehicle=p.vehicle.identity?.groupHash.orEmpty()
    var dialog by rememberSaveable(result.received) { mutableStateOf(false) }
    var mileage by rememberSaveable(result.received) { mutableStateOf("") }
    var saving by remember(result) { mutableStateOf(false) }
    var saved by remember(result) { mutableStateOf(false) }
    var failed by remember(result) { mutableStateOf(false) }
    if (saved) Small("Сохранено в истории проверок")
    else TextButton(onClick={ dialog=true }) { Text("Сохранить проверку") }
    if (dialog) AlertDialog(onDismissRequest={ if (!saving) dialog=false },title={ Text("Сохранить проверку") },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Small(if (vehicle.isBlank()) "VIN не получен. Сравнение с предыдущими проверками недоступно."
                    else "Для сравнения с этой машиной сохранится отпечаток VIN.")
                OutlinedTextField(mileage,{ input -> mileage=input.filter { it in '0'..'9' }.take(7) },
                    label={ Text("Пробег, км") },supportingText={ Text("Можно пропустить") },
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                if (failed) Note("Проверка не сохранена. Проверь свободное место и повтори.",true)
            }
        },confirmButton={
            TextButton(enabled=!saving,onClick={
                saving=true
                val km=mileage.toIntOrNull()
                scope.launch {
                    saved=withContext(Dispatchers.IO) {
                        saveHdsReading(context,"OBD",result.codes,result.received,vehicle,km)
                    }
                    failed=!saved
                    saving=false
                    dialog=!saved
                }
            }) { Text("Сохранить") }
        },dismissButton={ TextButton(enabled=!saving,onClick={ dialog=false }) { Text("Отмена") } })
}
