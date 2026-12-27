package io.hondatrip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class View(val title: String) {
    CAR("Автомобиль"), CODES("Коды ошибок"), FREEZE("Стоп-кадр"), REPORTS("История проверок"),
    LEARNING("Адаптация i-SHIFT"), GEARS("Переключения"), ENGINE("Двигатель"),
    ABS("ABS и VSA · бета"), ELECTRIC("Электрика"), CLIMATE("Климат"), CRUISE("Круиз-контроль"),
    GUIDE("Системы HDS")
}

@Composable private fun MenuGroup(title: String, entries: List<Pair<View,String>>, select: (View)->Unit) {
    Text(title,Modifier.padding(start=2.dp,top=20.dp,bottom=8.dp),
        style=MaterialTheme.typography.titleMedium,color=blue)
    Surface(shape=MaterialTheme.shapes.large,color=sheet) {
        Column {
            entries.forEachIndexed { i,(item,description) ->
                if (i>0) HorizontalDivider(Modifier.padding(horizontal=16.dp))
                Row(Modifier.fillMaxWidth().clickable { select(item) }.heightIn(min=68.dp)
                    .padding(horizontal=16.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title,style=MaterialTheme.typography.titleMedium)
                        Small(description)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
                }
            }
        }
    }
}

private val contacts=listOf("TCM_TPLONG","TCM_TPMEDIUM","TCM_TPSHORT")
private val friction=listOf("TCM_FRCOEF1A","TCM_FRCOEF2A","TCM_FRCOEF3A","TCM_FRCOEFGA")
private val wheelKeys=listOf("TCM_NWHLFL","TCM_NWHLFR","TCM_NWHLRL","TCM_NWHLRR")

@Composable internal fun AnalysisPage(decoder: Decoder,p: Panel,time: Long,sensors: Map<String,Sensor>,home: ()->Unit) {
    var view by rememberSaveable { mutableStateOf<View?>(null) }
    var key by rememberSaveable { mutableStateOf("") }
    val current=view
    BackHandler(current!=null) { view=null }
    sensors[key]?.let { ParameterSheet(it,decoder.help[key],p,time) { key="" } }
    val states=contacts.indices.map { p.values["TCM_AMTCLTP${it+1}"]?.value }
    val count=states.count { it=="Learnt" }
    val trained=if (states.all { it!=null }) "Обучено точек · $count из 3" else "Точки контакта и трение"
    val pages=rememberSaveableStateHolder()
    if (current==null) {
        pages.SaveableStateProvider("overview") {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=24.dp)) {
                Heading("Диагностика")
                Spacer(Modifier.height(6.dp))
                Small(when {
                    p.replay -> "Повтор поездки · ${replayClock(p.elapsedMs)}"
                    p.ready -> "Текущий сеанс · только чтение"
                    p.active -> p.status
                    else -> "Справочник доступен без подключения"
                })
                val vehicle=p.vehicle
                val identity=vehicle.identity
                val car=when {
                    vehicle.reading==VehicleTask.IDENTITY -> "Читаю VIN…"
                    identity?.maskedVin!=null -> listOfNotNull(identity.model,identity.year,identity.maskedVin).joinToString(" · ")
                    else -> "VIN, готовность систем и калибровки"
                }
                val codes=when {
                    p.readingCodes -> "Идёт чтение…"
                    p.faults==null -> "Чтение OBD-II и справочник"
                    p.faults.error.isNotEmpty() -> "Не удалось прочитать коды"
                    else -> "Сохранено в OBD-II · ${p.faults.codes.size}"
                }
                val powertrain=listOf(
                    View.ENGINE to "Смесь, пропуски и нагрузка",
                    View.LEARNING to trained,
                    View.GEARS to if (p.shifts.isEmpty()) "Время по парам передач" else "Замеры времени · ${p.shifts.size}",
                    View.ABS to "Обороты колёс по данным коробки"
                )
                val equipment=listOf(
                    View.ELECTRIC to "Питание, нагрузка и усилитель руля",
                    View.CLIMATE to "Кондиционер и вентиляторы",
                    View.CRUISE to "Управление и причины отключения",
                    View.GUIDE to "Кузов, приборы, датчик дождя и света"
                )
                if (!p.replay) MenuGroup("Проверка автомобиля",listOf(
                    View.CAR to car,
                    View.CODES to codes,
                    View.FREEZE to (vehicle.freeze?.code ?: "Условия в момент ошибки"),
                    View.REPORTS to "Отчёты HDS и результаты OBD-II"
                )) { view=it }
                MenuGroup("Двигатель и ходовая",powertrain) { view=it }
                MenuGroup("Оборудование",equipment) { view=it }
                if (p.replay) MenuGroup("Справочная информация",listOf(
                    View.CODES to "Поиск по коду или описанию",
                    View.REPORTS to "Проверки вне записи поездки"
                )) { view=it }
                if (!p.active) {
                    Spacer(Modifier.height(16.dp))
                    Small("Для показаний подключи адаптер или открой запись FK2 в «Поездках».")
                    TextButton(onClick=home) { Text("К подключению") }
                }
            }
        }
        return
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick={ view=null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"К разделам диагностики") }
        Heading(current.title)
    }
    pages.SaveableStateProvider(current.name) {
        when (current) {
            View.CODES -> FaultPage(p)
            View.GEARS -> ShiftPage(p)
            View.CAR,View.FREEZE -> VehiclePage(p,current==View.FREEZE,home) { view=View.REPORTS }
            View.REPORTS -> HdsReportsPage()
            else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (current==View.GUIDE) {
                    EquipmentIndex()
                    return@Column
                }
                if (!p.ready) Small(if (p.active) p.status else "Нет показаний. Подключись или запусти повтор поездки.")
                else Small(if (p.replay) "В записи · ${replayClock(p.elapsedMs)}" else "Текущий сеанс")
                @Composable fun readings(keys: List<String>) {
                    keys.forEach { id ->
                        val sensor=sensors.getValue(id)
                        Measurement(sensor.title,p,time,id,sensor.unit) { key=id }
                    }
                }
                when(current) {
                    View.ELECTRIC,View.CLIMATE,View.CRUISE ->
                        EquipmentPage(current.name.lowercase(),p,time) { key=it }
                    View.LEARNING -> {
                        Text(trained,style=MaterialTheme.typography.titleMedium,color=blue)
                        contacts.forEachIndexed { i,id ->
                            val status=states[i]?.let(::sensorValue) ?: "Нет статуса"
                            Measurement("Точка ${i+1} · ${listOf("долгосрочная","средняя","краткосрочная")[i]}",
                                p,time,id,"мм",status) { key=id }
                        }
                        Small("Ориентир HDS · 7–14 мм для каждой точки")
                        SectionTitle("Коэффициенты трения")
                        readings(friction)
                        Small("Ориентир HDS · 200–700. По коэффициентам нельзя вычислить процент износа.")
                        SectionTitle("Как проходит обучение")
                        Text("Блок запоминает положения привода и синхронизаторов, затем уточняет момент схватывания. В динамическом режиме перед третьей точкой отдельно обучается трение.")
                        Small("Здесь показаны сохранённые значения. Запуск адаптации не предусмотрен.")
                    }
                    View.ENGINE -> {
                        SectionTitle("Смесь и коррекции")
                        if (p.active && !p.honda) readings(listOf("STFT_pct","LTFT_pct","load_pct","timing_deg"))
                        else {
                            readings(listOf("FI_FSS","FI_LAMBDA","FI_KLAF","FI_KLAFAVE","FI_FC","FI_KNRTD"))
                            Small("λ ниже 1 — богаче, выше 1 — беднее стехиометрии. Учитывай отсечку, прогрев и режим подачи топлива.")
                            SectionTitle("Пропуски")
                            readings(listOf("FI_CMFIRE","FI_MFCYL"))
                            p.values["FI_MFCYL"]?.value?.let { mask ->
                                val cylinders=(1..4).filter { mask.reversed().getOrNull(it-1)=='1' }
                                if (cylinders.isNotEmpty()) Small("Цилиндры в последней маске · ${cylinders.joinToString()}")
                            }
                            SectionTitle("Электрическая нагрузка")
                            readings(listOf("FI_VB","FI_ELOAD"))
                            Measurement("Ток электроусилителя",p,time,"FI_IEPSLD","А")
                            Measurement("Команда вентилятора",p,time,"FI_FANC","")
                            SectionTitle("Масло")
                            readings(listOf("FI_OILT","FI_CNDOLVL"))
                            Measurement("Средний уровень",p,time,"FI_LOILREF","мм")
                            Small("Ток ЭУР, команда вентилятора и средний уровень — экспериментальные поля. Для уровня нет подтверждённого пересчёта в литры.")
                        }
                    }
                    View.ABS -> {
                        Text("Данные через i-SHIFT",style=MaterialTheme.typography.titleMedium,color=blue)
                        Small("Прямого опроса ABS нет. Это сигналы, которые получает коробка. Они не подтверждают исправность тормозов.")
                        WheelGrid(p,time)
                        readings(listOf("TCM_ABSACT","TCM_VSAACT","TCM_AMTFTBRK","TCM_HNDBRK"))
                        TextButton(onClick={ view=View.CODES }) { Text("Справочник кодов") }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable private fun SectionTitle(title: String) {
    Text(title,Modifier.padding(top=10.dp),style=MaterialTheme.typography.titleMedium,color=blue)
}

@Composable private fun Measurement(title: String,p: Panel,time: Long,key: String,unit: String,
                                    caption: String?=null,open: (()->Unit)?=null) {
    val value=p.values[key]
    val age=value?.let { (time-it.time).coerceAtLeast(0) }
    val stale=age!=null && age>=4000
    val label=value?.let { sensorValue(it.value)+(if (unit.isBlank()) "" else " $unit") } ?: "—"
    Column(Modifier.fillMaxWidth().then(if (open!=null) Modifier.clickable(onClick=open) else Modifier)
        .heightIn(min=48.dp),verticalArrangement=Arrangement.Center) {
        val stacked=compactText() || label.length>13
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,Modifier.weight(1f))
            if (!stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=if (stale) muted else ink)
        }
        if (stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=if (stale) muted else ink)
        if (caption!=null) Small(caption)
        if (stale) Small("Замер ${age!!/1000} с назад")
        HorizontalDivider(Modifier.padding(top=9.dp))
    }
}

@Composable internal fun WheelGrid(p: Panel,time: Long,selected: String?=null) {
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Small("Обороты колёс · об/мин")
            listOf("Переднее","Заднее").forEachIndexed { axle,title ->
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    listOf("левое","правое").forEachIndexed { side,label ->
                        val k=wheelKeys[2*axle+side]
                        val v=p.values[k]
                        Column(Modifier.weight(1f)) {
                            Text("$title $label",color=if (k==selected) blue else muted,style=MaterialTheme.typography.bodySmall)
                            Text(v?.let { sensorValue(it.value) } ?: "—",style=MaterialTheme.typography.titleLarge)
                            if (v!=null && time-v.time>=4000) Small("${(time-v.time)/1000} с назад")
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ShiftPage(p: Panel) {
    val events=p.shifts
    val grouped=remember(events) { events.groupBy { it.from } }
    var pair by rememberSaveable { mutableIntStateOf(0) }
    val entries=if (pair==0) events else grouped[pair].orEmpty()
    val seekable=p.replay && !p.recording && !p.seeking
    val list=androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(state=list,contentPadding=PaddingValues(bottom=20.dp)) {
        item {
            Small(if (p.replay) "Вся запись · время по данным 24D5" else "Текущий сеанс · время по данным 24D5")
            if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (p.indexFailed) Note("Не удалось разобрать запись. Попробуй другой файл.",true)
            Row(Modifier.padding(vertical=12.dp)) {
                SmallCell("Пара",Modifier.weight(1f))
                SmallCell("Медиана",Modifier.weight(1.2f))
                SmallCell("Замеры",Modifier.weight(1f))
            }
        }
        items(5) { index ->
            val from=index+1
            val readings=grouped[from].orEmpty()
            val seconds=remember(readings) { medianSeconds(readings) }
            val selected=pair==from
            Row(Modifier.fillMaxWidth().background(if (selected) tint else sheet)
                .clickable(enabled=seconds!=null,onClickLabel="Фильтр по передаче") { pair=if (selected) 0 else from }
                .heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("$from → ${from+1}",Modifier.weight(1f).padding(start=10.dp),fontWeight=FontWeight.Bold)
                Text(seconds?.let { numberText(it)+" с" } ?: "—",Modifier.weight(1.2f),color=blue)
                Text(if (seconds==null) "—" else readings.size.toString(),Modifier.weight(1f))
            }
            HorizontalDivider()
        }
        item {
            Spacer(Modifier.height(14.dp))
            Small("Предполагаемая длительность переключений. Учитываются изменения ненулевого времени. Одинаковые значения подряд неразличимы.")
            if (!p.indexing && events.isEmpty()) Note("Нет изменений времени. Для анализа нужна запись FK2 с группой 24D5 и переключениями вверх.")
            if (events.isNotEmpty()) {
                SectionTitle(if (pair==0) "Обновления времени" else "Обновления · $pair → ${pair+1}")
                if (seekable) Small("Нажми на строку, чтобы остановить повтор на этом замере.")
                if (pair!=0) TextButton(onClick={ pair=0 }) { Text("Все передачи") }
            }
        }
        items(entries.asReversed()) { event ->
            Row(Modifier.fillMaxWidth().clickable(enabled=seekable) {
                TripService.instance?.apply { paused=true; seek(event.ms) }
            }.heightIn(min=54.dp),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Text(replayClock(event.ms),color=if (seekable) blue else muted)
                Text(event.pair)
                Text(numberText(event.seconds)+" с",style=MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider()
        }
    }
}

@Composable private fun SmallCell(text: String,modifier: Modifier) {
    Text(text,modifier,style=MaterialTheme.typography.bodySmall,color=muted)
}

@Composable private fun FaultPage(p: Panel) {
    val context=LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    val dictionary by produceState<Result<List<Fault>>?>(null,retry) {
        value=withContext(Dispatchers.IO) { runCatching { vehicleDictionary(context) } }
    }
    val catalog=dictionary?.getOrNull()
    var query by rememberSaveable { mutableStateOf("") }
    val matches=remember(query,catalog) {
        val text=query.trim()
        if (text.isEmpty()) return@remember catalog.orEmpty().filter { it.system=="i-SHIFT" }
        catalog.orEmpty().filter { it.code.contains(text,true) || it.title.contains(text,true) ||
            it.system.contains(text,true) }.sortedBy { if (it.code.equals(text,true)) 0 else if (it.code.startsWith(text,true)) 1 else 2 }
    }
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val list=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    val keyboard=keyboardVisible()
    val result=p.faults
    val canRead=p.ready && !p.replay && !p.testing
    LazyColumn(state=list,modifier=Modifier.imePadding(),contentPadding=PaddingValues(bottom=26.dp)) {
        if (!keyboard && query.isBlank()) item(key="obd") {
            Surface(shape=MaterialTheme.shapes.large,color=sheet) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    Text("Сохранённые коды OBD-II",style=MaterialTheme.typography.titleMedium)
                    when {
                        p.replay -> Small("В повторе доступен только справочник. Чтение возможно при подключении к машине.")
                        !canRead -> {
                            Small("Для чтения подключи ELM327 на панели. Запрашивается только выбранный блок OBD-II.")
                            if (p.error.isNotBlank()) Note(p.error,true)
                        }
                        p.readingCodes -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Small("Ожидание ответа блока…")
                        }
                        else -> {
                            Small("Только сохранённые коды выбранного блока. Отдельная память i-SHIFT и ABS не опрашивается.")
                            if (result!=null) {
                                val clock=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
                                Small("Последняя попытка · ${clock.format(result.received)}  ${result.ecu}")
                                if (result.error.isNotBlank()) Note("Нет результата · ${result.error}",true)
                                else if (result.codes.isEmpty()) Text("Блок вернул 0 кодов",color=mint)
                                else result.codes.forEach { code ->
                                    val desc=catalog?.find { it.system=="OBD-II" && it.code==code }
                                    TextButton(onClick={ query=code }) { Text("$code  ·  "+(desc?.title ?: "Открыть справочник")) }
                                }
                            }
                            if (result!=null && result.error.isBlank()) SaveReading(p,result)
                            if (p.vehicle.reading!=null) Small(p.vehicle.reading.title+"…")
                            Button(onClick={ TripService.instance?.readCodes() },enabled=p.vehicle.reading==null,
                                modifier=Modifier.fillMaxWidth()) {
                                Text(if (result==null) "Прочитать коды" else "Прочитать ещё раз")
                            }
                        }
                    }
                }
            }
        }
        item(key="search") {
            OutlinedTextField(query,{ query=it.take(80) },singleLine=true,
                modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),
                placeholder={ Text("Код или описание") },label={ Text("Поиск по справочнику") },
                leadingIcon={ Icon(Icons.Default.Search,null) },trailingIcon=if (query.isEmpty()) null else ({
                    IconButton(onClick={query=""; focus.clearFocus()}) { Icon(Icons.Default.Close,"Очистить поиск") }
                }),shape=MaterialTheme.shapes.medium)
            when {
                dictionary==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                catalog==null -> TextButton(onClick={ retry++ }) { Text("Загрузить справочник ещё раз") }
                query.isBlank() -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf("i-SHIFT","OBD-II","ABS","MICU","Приборы","Климат","RLS").forEach { s ->
                            FilterChip(false,{query=s},{Text(s)})
                        }
                    }
                    Small("Например, P19FF, P0301 или 11-01. У ABS Bosch и NK12 коды различаются. Сверь тип блока.")
                    SectionTitle("Справочник i-SHIFT")
                }
                matches.isEmpty() -> Note("Совпадений нет. Проверь код и обозначение блока.")
                else -> Small("В справочнике · ${matches.size}")
            }
        }
        items(matches) { entry ->
            Column(Modifier.fillMaxWidth().padding(vertical=13.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(entry.code,style=MaterialTheme.typography.titleMedium,color=blue)
                    Small(entry.system)
                }
                Text(entry.title)
                if (entry.system=="i-SHIFT") when (entry.code) {
                    "P19FF" -> Small("HDS · коэффициенты трения 200–700")
                    "P19FE" -> Small("HDS · точки контакта 1–3 в пределах 7–14 мм")
                    "P19E7" -> Small("Проверь статус третьей точки в разделе адаптации.")
                    "P0919" -> Small("Речь о нейтрали механизма переключения, N-Ref.")
                    "P19E6","P2787" -> Small("Оценивается расчётная температура сцепления.")
                    else -> Unit
                }
            }
            HorizontalDivider()
        }
    }
}
