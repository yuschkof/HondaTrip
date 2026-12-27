package io.hondatrip

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

private val stamp=DateTimeFormatter.ofPattern("dd.MM.uuuu · HH:mm:ss")
private val equipment=mapOf(
    "CANFI" to "Двигатель", "ABB" to "ABS Bosch", "IPS" to "Усилитель руля", "MICU" to "Кузов",
    "METER" to "Приборная панель", "AC" to "Климат", "RLS" to "Датчик дождя и света",
    "SRS06" to "Подушки безопасности", "IMO" to "Иммобилайзер"
)

@Composable internal fun HdsReportsPage() {
    val context=LocalContext.current
    var reports by remember { mutableStateOf<List<HdsReport>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val list=rememberLazyListState()
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) {
            files=it
            retry++
        }
    }
    LaunchedEffect(retry) {
        busy=true
        failed=false
        message=""
        val importing=files.isNotEmpty()
        var invalid=0
        var added=0
        val result=withContext(Dispatchers.IO) {
            runCatching { vehicleDictionary(context) }
            runCatching {
                val collected=mutableListOf<HdsReport>()
                files.take(40).forEach { uri ->
                    ensureActive()
                    val batch=runCatching {
                        require(uri.scheme=="content")
                        requireNotNull(context.contentResolver.openInputStream(uri)).use(::readHdsReports)
                    }.getOrNull()
                    if (batch==null) invalid++ else collected.addAll(batch)
                }
                val next=hdsHistory(context,collected)
                added=(next.size-reports.size).coerceAtLeast(0)
                next
            }
        }
        failed=result.isFailure
        result.getOrNull()?.let { reports=it }
        message=when {
            failed -> "Не удалось открыть историю или сохранить отчёты. Проверь свободное место."
            importing -> buildString {
                append(if (added>0) "Добавлено записей · $added" else if (invalid==0) "Эти отчёты уже в истории" else "Новых записей нет")
                if (invalid>0) append("\nНе прочитано файлов · $invalid. Выбери исходные AHC или DTC v1.5 для FK2.")
                if (files.size>40) append("\nОбработаны первые 40 файлов. Остальные выбери отдельно.")
            }
            else -> ""
        }
        busy=false
        if (importing && !failed) {
            selected=0
            files=emptyList()
            list.scrollToItem(0)
        }
    }
    val vehicles=remember(reports) { reports.asReversed().map { it.vehicle }.filter { it.isNotBlank() }.distinct() }
    LazyColumn(state=list,contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            if (reports.isEmpty() && !busy) {
                Text("Общая проверка AHC или коды блока DTC",style=MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Small("Выбери один или несколько файлов HDS. Для сравнения нужны два отчёта одной машины с теми же блоками.")
            }
            Button(onClick={
                runCatching { picker.launch(arrayOf("*/*")) }
                    .onFailure { message="Не удалось открыть выбор файлов. Проверь системное приложение «Файлы»." }
            },enabled=!busy,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                Text("Выбрать отчёты HDS")
            }
            if (reports.isEmpty()) Small("История остаётся на телефоне. Для сравнения сохраняется отпечаток VIN.")
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=12.dp))
                Small(if (files.isEmpty()) "Загружаем историю…" else "Читаем отчёты…")
            }
            if (message.isNotBlank()) Column(Modifier.semantics { liveRegion=LiveRegionMode.Polite }) {
                Note(message,failed)
                if (failed) TextButton(onClick={ retry++ }) { Text("Повторить") }
            }
            if (reports.isNotEmpty()) Spacer(Modifier.height(6.dp))
        }
        itemsIndexed(reports) { index,report ->
            val expanded=selected==index
            val vehicle=vehicles.indexOf(report.vehicle)+1
            Row(Modifier.fillMaxWidth().clickable(onClickLabel=if (expanded) "Свернуть" else "Показать коды") {
                selected=if (expanded) -1 else index
            }.heightIn(min=56.dp).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(stamp.format(report.time),style=MaterialTheme.typography.titleMedium)
                    val title=when(report.source) {
                        "AHC" -> "AHC · блоков ${report.systems.size}"
                        "OBD" -> "OBD-II · приложение"
                        else -> "DTC · "+if (report.systems.size>1) "B-CAN" else report.systems.first()
                    }
                    val identity=when {
                        vehicle==0 -> " · без привязки"
                        vehicles.size>1 -> " · авто $vehicle"
                        else -> ""
                    }
                    val model=report.fk2Year?.let { "FK2 $it · " }.orEmpty()
                    Small("$model$title$identity · кодов ${report.count}")
                }
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,null,tint=blue)
            }
            if (expanded) HdsDetail(report,remember(report,reports) { report.previous(reports) })
            HorizontalDivider()
        }
    }
}

@Composable private fun HdsDetail(report: HdsReport, previous: HdsReport?) {
    Column(Modifier.fillMaxWidth().padding(bottom=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        val odo=report.mileage?.let { "%,d".format(Locale.forLanguageTag("ru"),it) }
        Small(when {
            odo==null -> "Пробег не указан"
            report.source=="OBD" -> "Пробег при чтении OBD · $odo км"
            else -> "Пробег из ${report.source} · $odo · единица не указана"
        })
        Small(when {
            report.vehicle.isEmpty() -> "Машина не определена. Запись сохранена отдельно."
            previous==null -> "Нет подходящей проверки для сравнения."
            else -> "Сравнение с ${stamp.format(previous.time)} по тем же блокам и статусам."
        })
        val systems=report.groups.groupBy { it.system }.entries.sortedByDescending { (_,groups) ->
            groups.any { it.codes.isNotEmpty() }
        }
        systems.forEach { (system,groups) ->
            val before=previous?.groups.orEmpty().filter { it.system==system }
            Text(equipment[system]?.let { "$it · $system" } ?: system,
                Modifier.padding(top=10.dp),style=MaterialTheme.typography.titleMedium,color=blue)
            if (groups.all { it.codes.isEmpty() }) Small("В отчёте нет кодов")
            groups.forEach { group ->
                val old=before.find { it.kind==group.kind }?.codes
                val kind=when (group.kind) {
                    "PendDTCs" -> "ожидающий"
                    "PermDTCs" -> "постоянный"
                    else -> "сохранённый"
                }
                val gone=old.orEmpty()-group.codes.toSet()
                group.codes.forEach { code ->
                    val label=when {
                        old==null -> code
                        code in old -> "$code · повторно"
                        else -> "$code · новый"
                    }
                    Text("$label  ·  $kind",style=MaterialTheme.typography.titleSmall)
                    Text(hdsTitle(system,code) ?: "Нет расшифровки для этого блока",style=MaterialTheme.typography.bodyMedium)
                }
                if (gone.isNotEmpty()) Small("Больше нет в статусе «$kind» · "+gone.joinToString())
            }
            if (before.any { old -> groups.none { it.kind==old.kind } && old.codes.isNotEmpty() })
                Small("Часть прежних статусов в этом отчёте отсутствует.")
            if (system in setOf("RLS","MICU","IPS","METER","AC","SRS06")) EquipmentGuide(system)
        }
    }
}
