package io.hondatrip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ServiceDialog(existing: ServiceMark?,close: ()->Unit,save: (ServiceMark)->Unit) {
    val fmt=DateTimeFormatter.ofPattern("dd.MM.uuuu")
    var selectedDay by rememberSaveable { mutableLongStateOf((existing?.let { dayOf(it.time) } ?: LocalDate.now()).toEpochDay()) }
    val day=LocalDate.ofEpochDay(selectedDay)
    var pick by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(existing?.kind?.takeIf { it in serviceTypes } ?: "coil") }
    var opened by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf(existing?.note.orEmpty()) }
    var km by rememberSaveable { mutableStateOf(existing?.km?.toString().orEmpty()) }
    if(pick) {
        val state=rememberDatePickerState(initialSelectedDateMillis=selectedDay*86400000L,yearRange=1971..LocalDate.now().year)
        val candidate=state.selectedDateMillis?.let { LocalDate.ofEpochDay(it/86400000L) }
        DatePickerDialog(onDismissRequest={pick=false},confirmButton={
            TextButton(enabled=candidate!=null && !candidate.isAfter(LocalDate.now()),onClick={
                candidate?.let { selectedDay=it.toEpochDay() };pick=false
            }) {Text(Ui.done)}
        },dismissButton={ TextButton(onClick={pick=false}) { Text(Ui.cancel) } }) { DatePicker(state) }
    }
    AlertDialog(onDismissRequest=close,title={Text(if(existing==null) diaryText("Новая отметка","New service note") else diaryText("Изменить отметку","Edit note"))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Box {
                val name=serviceTypes.getValue(kind)
                OutlinedButton(onClick={opened=true},modifier=Modifier.fillMaxWidth()) { Text(diaryText(name.first,name.second)+" ▾") }
                DropdownMenu(opened,{opened=false}) {
                    serviceTypes.forEach { (k,v) -> DropdownMenuItem({Text(diaryText(v.first,v.second))},onClick={kind=k;opened=false}) }
                }
            }
            DiaryRow(diaryText("Дата","Date"),value=day.format(fmt)) { pick=true }
            OutlinedTextField(km,{km=it.filter(Char::isDigit).take(7)},singleLine=true,label={Text(diaryText("Пробег, км · по желанию","Odometer, km · optional"))})
            OutlinedTextField(note,{note=it.take(300)},label={Text(diaryText("Комментарий","Note"))},maxLines=3)
            Small(diaryText("Поездки за день работ не учитываются при сравнении до и после.",
                "Trips on the service date are excluded from the before/after comparison."))
        }
    },confirmButton={
        TextButton(onClick={
            val mark=ServiceMark(day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),kind,km.toIntOrNull(),note.trim())
            save(if(existing==null) mark else mark.copy(id=existing.id))
        }) {Text(diaryText("Сохранить","Save"))}
    },dismissButton={TextButton(onClick=close) {Text(Ui.cancel)}})
}

@Composable internal fun VehicleDialog(cars: List<String>,current: String,close: ()->Unit,select: (String)->Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest=close,title={Text(diaryText("Автомобиль","Vehicle"))},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Small(diaryText("Новые подключения FK2 попадут в выбранный дневник. Имитатор всегда хранится отдельно.",
                "New FK2 sessions use the selected diary. Simulator sessions are always separate."))
            for (c in cars) DiaryRow(c,value=if (current==c) "✓" else "") {select(c)}
            OutlinedTextField(name,{name=it.take(32)},singleLine=true,label={Text(diaryText("Имя новой машины","New vehicle name"))})
        }
    },confirmButton={TextButton(enabled=name.isNotBlank() && name.trim() !in cars && name.trim()!=SIM_CAR,
        onClick={select(name.trim())}) {Text(diaryText("Добавить","Add"))}},
        dismissButton={TextButton(onClick=close) {Text(Ui.cancel)}})
}

@Composable internal fun PinDialog(metrics: List<DiaryMetric>,current: List<DiaryMetric>,close: ()->Unit,save: (List<String>)->Unit) {
    var picked by remember { mutableStateOf(current.map { it.key }) }
    var query by rememberSaveable { mutableStateOf("") }
    val sorted=remember(metrics,query) { metrics.filter { (it.title+" "+it.code).contains(query.trim(),true) }.sortedByDescending { it in current } }
    AlertDialog(onDismissRequest=close,title={Text(diaryText("Карточки","Cards")+" · ${picked.size}/6")},text={
        LazyColumn {
            item { OutlinedTextField(query,{query=it},singleLine=true,label={Text(diaryText("Найти показатель","Find metric"))}) }
            item { Small(diaryText("Сними отметку, чтобы заменить карточку. Новые появятся в порядке выбора.",
                "Uncheck a card to replace it. New ones appear in selection order.")) }
            items(sorted,key={it.key}) { m ->
                val checked=m.key in picked
                val enabled=checked || picked.size<6
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(enabled=enabled) {
                    picked=if(checked) picked-m.key else picked+m.key
                },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Checkbox(checked,null,enabled=enabled)
                    Text(m.title,style=MaterialTheme.typography.bodyMedium,color=if(enabled) ink else muted)
                }
            }
        }
    },confirmButton={TextButton(enabled=picked.size==6,onClick={save(picked)}) {Text(Ui.done)}},
        dismissButton={TextButton(onClick=close) {Text(Ui.cancel)}})
}

internal fun serviceComparison(mark: ServiceMark,marks: List<ServiceMark>,rows: List<HealthEntry>,metric: DiaryMetric): Pair<List<Double>,List<Double>> {
    val same=marks.filter { it.applies(metric) }
    val lower=same.filter { it.time<mark.time }.maxOfOrNull { it.time } ?: 0L
    val upper=same.filter { it.time>mark.time }.minOfOrNull { it.time } ?: Long.MAX_VALUE
    val day=dayOf(mark.time)
    val groups=rows.filter { e ->
        !e.diary.partial && metric.compatible(e) && e.timeMs in lower until upper && dayOf(e.timeMs)!=day &&
            (lower==0L || dayOf(e.timeMs)!=dayOf(lower)) && (e.diary.stats[metric.key]?.count ?: 1)>=metric.minSamples
    }.partition { it.timeMs<mark.time }
    val reference=groups.second.firstOrNull { metric.value(it)!=null } ?: groups.first.lastOrNull { metric.value(it)!=null }
        ?: return emptyList<Double>() to emptyList()
    fun matching(list: List<HealthEntry>)=list.filter { metric.matchesStart(it,reference) }.mapNotNull(metric::value)
    return matching(groups.first).takeLast(10) to matching(groups.second).take(10)
}

@Composable internal fun ServiceHistory(marks: List<ServiceMark>,rows: List<HealthEntry>,edit: (String)->Unit,remove: (String)->Unit,
                                       chart: (ServiceMark,DiaryMetric)->Unit,add: ()->Unit) {
    var selected by rememberSaveable { mutableStateOf("") }
    val current=marks.find { it.id==selected } ?: marks.firstOrNull()
    LazyColumn(contentPadding=PaddingValues(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { FilledTonalButton(onClick={selected="";add()},modifier=Modifier.fillMaxWidth()) {
            Text(diaryText("Отметить обслуживание или заправку","Add service or refuelling"))
        } }
        if(current==null) item {
            Sheet { Small(diaryText("Добавь дату обслуживания. Дневник сопоставит поездки до и после работ.",
                "Add a service date to compare trips before and after the work.")) }
        } else item {
            Sheet {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(current.title()+" · "+diaryDate(current.time).take(8),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    Box {
                        var menu by remember(current.id) { mutableStateOf(false) }
                        IconButton(onClick={menu=true}) { Icon(Icons.Default.MoreVert,diaryText("Действия с отметкой","Service actions")) }
                        DropdownMenu(menu,{menu=false}) {
                            DropdownMenuItem({Text(diaryText("Изменить","Edit"))},{menu=false; edit(current.id)})
                            DropdownMenuItem({Text(diaryText("Удалить","Remove"),color=accent)},{menu=false; remove(current.id)})
                        }
                    }
                }
                if(current.note.isNotEmpty()) Small(current.note)
                Small(diaryText("До → после · медианы до 10 поездок с каждой стороны. В скобках число поездок.",
                    "Before → after · medians of up to 10 trips each side. Counts in brackets."))
                val keys=listOf("shift12","shift23","shift34","shift45","shift56","tp","ga","drive","slip","temp","power",
                    "misRate","perRev","idle.fuel","road.fuel","load.fuel","retard.low","retard.high","maf.670","maf.710",
                    "angle.670","angle.710","rpmError","oilIdle","oilMargin","vb","charging","warmup","ectCruise","voltageDiff")
                val pairs=remember(current,rows,marks) {
                    keys.map(diaryMetrics::getValue).filter { current.applies(it) }.map { m ->
                        m to serviceComparison(current,marks,rows,m)
                    }.filter { it.second.first.isNotEmpty() || it.second.second.isNotEmpty() }
                        .sortedByDescending { (m,p) -> if(p.first.isEmpty() || p.second.isEmpty()) -1.0
                            else kotlin.math.abs(p.first.middle()-p.second.middle())/m.minChange }
                }
                if(pairs.isEmpty()) Small(diaryText("Пока нет подходящих замеров","No eligible readings yet"))
                for ((m,values) in pairs) {
                    fun show(a: List<Double>)=if(a.isEmpty()) "—" else m.format(a.middle())+" (${a.size})"
                    Column(Modifier.fillMaxWidth().clickable { chart(current,m) }.padding(vertical=6.dp)) {
                        Text(m.title+"  ›",style=MaterialTheme.typography.titleSmall,color=blue)
                        Small(show(values.first)+" → "+show(values.second))
                        if(minOf(values.first.size,values.second.size)>=3) Difference(m,values.first.middle(),values.second.middle())
                    }
                }
                if(pairs.any { minOf(it.second.first.size,it.second.second.size)<3 }) {
                    Small(diaryText("Меньше трёх поездок с одной стороны. Вывод о результате пока преждевременный.",
                        "Fewer than three trips on one side. Too early to judge the outcome."))
                }
            }
        }
        items(marks,key={it.id}) { mark ->
            Surface(color=if(mark==current) tint else sheet,shape=MaterialTheme.shapes.medium) {
                Box(Modifier.padding(horizontal=14.dp)) {
                    DiaryRow(mark.title(),diaryDate(mark.time).take(8)+mark.km?.let { " · $it "+diaryText("км","km") }.orEmpty()) {selected=mark.id}
                }
            }
        }
    }
}

internal fun diaryReport(rows: List<HealthEntry>,metrics: List<DiaryMetric>,marks: List<ServiceMark>)=buildString {
    appendLine("H-Shift · "+if (metrics.first().engine) "R18A2" else "i-SHIFT")
    appendLine(Ui.healthEntriesCount(rows.size))
    appendLine(diaryText("Последний замер · медианы до и после сдвига окна · число подходящих поездок",
        "Latest reading · baseline and recent medians · eligible trips"))
    for (m in metrics) {
        val t=m.trend(rows,marks.firstOrNull { it.applies(m) }?.nextDay() ?: 0)
        val last=rows.asReversed().firstNotNullOfOrNull(m::value) ?: continue
        val pair=if (t.base!=null) m.format(t.base)+" → "+m.format(t.current) else "—"
        appendLine("${m.title} [${m.code}] · ${m.format(last)} · $pair · ${t.points.size}")
    }
}
