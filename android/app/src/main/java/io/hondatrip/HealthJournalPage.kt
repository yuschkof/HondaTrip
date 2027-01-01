package io.hondatrip

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

internal fun diaryDate(t: Long)=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("dd.MM.yy HH:mm",uiLocale))
internal fun HealthEntry.tripTitle()=diaryDate(timeMs)+" · "+replayClock(durationSec*1000L)

private val periods get()=listOf(diaryText("30 дней","30 days"),diaryText("90 дней","90 days"),
    diaryText("Год","Year"),diaryText("Всё время","All time"),diaryText("После работ","After service"),
    diaryText("Этот сезон","This season"))

internal fun DiaryState.label()=when (this) {
    DiaryState.EMPTY -> diaryText("Нет замеров","No readings")
    DiaryState.OBSERVED -> diaryText("Только замеры","Readings only")
    DiaryState.LEARNING -> diaryText("Собираем историю","Building history")
    DiaryState.USUAL -> diaryText("В обычном диапазоне","Usual range")
    DiaryState.SPIKE -> diaryText("Отклонение","Deviation")
    DiaryState.REPEATED -> diaryText("Изменение повторяется","Repeated change")
    DiaryState.CHECK -> diaryText("Проверь показания","Check readings")
}

@Composable internal fun DiaryState.tone()=when(this) {
    DiaryState.USUAL -> mint
    DiaryState.CHECK -> accent
    DiaryState.SPIKE, DiaryState.REPEATED -> if (paper.luminance()>0.5f) Color(0xFF905400) else warnAmber
    else -> muted
}


@Composable internal fun DiaryChart(m: DiaryMetric,entries: List<HealthEntry>,trend: Trend,
                                    compact: Boolean=false,service: ServiceMark?=null,select: ((HealthEntry)->Unit)?=null) {
    val rows=if (compact) entries.takeLast(16) else entries
    val points=remember(rows,m) { rows.map { m.value(it) } }
    val eligible=remember(trend) { trend.points.mapTo(hashSetOf()) { it.first.id } }
    val divider=remember(service,rows) { service?.let { mark -> rows.indexOfFirst { it.timeMs>=mark.nextDay() } } }
    val nonempty=points.filterNotNull()
    if (nonempty.isEmpty()) return
    val baseline=trend.base
    val spread=trend.radius
    val mid=baseline ?: nonempty.middle()
    val band=spread ?: m.minChange
    val low=minOf(nonempty.min(),mid-band*1.25)
    val high=maxOf(nonempty.max(),mid+band*1.25)
    val line=if (trend.state==DiaryState.REPEATED || trend.state==DiaryState.CHECK) trend.state.tone() else blue
    val fill=tint
    val axis=muted.copy(alpha=0.45f)
    val desc=m.title+" · "+m.format(nonempty.first())+" → "+m.format(nonempty.last())
    val touch=if (select==null) Modifier else Modifier.pointerInput(rows,points) {
        detectTapGestures { offset ->
            val pos=((offset.x-4.dp.toPx())/(size.width-8.dp.toPx())*rows.lastIndex).roundToInt()
            points.indices.filter { points[it]!=null }.minByOrNull { kotlin.math.abs(it-pos) }?.let { select(rows[it]) }
        }
    }
    Canvas(Modifier.fillMaxWidth().height(if(compact) 26.dp else 116.dp)
        .semantics { contentDescription=desc }.then(touch)) {
        val pad=4.dp.toPx()
        fun y(v: Double)=pad+(size.height-2*pad)*((high-v)/(high-low)).toFloat()
        if (baseline!=null && !compact) {
            val top=y(mid+band)
            drawRect(fill,Offset(0f,top),androidx.compose.ui.geometry.Size(size.width,y(mid-band)-top))
            drawLine(axis,Offset(0f,y(mid)),Offset(size.width,y(mid)),1.dp.toPx())
        }
        if (!compact && divider!=null && divider>0) {
            val x=pad+(size.width-2*pad)*(divider-0.5f)/points.lastIndex
            drawLine(axis,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
        }
        var last: Offset?=null
        for ((i,value) in points.withIndex()) {
            if (value==null) { last=null; continue }
            val x=if (points.size==1) size.width/2 else pad+(size.width-2*pad)*i/points.lastIndex
            val current=Offset(x,y(value))
            if (rows[i].id !in eligible) {
                drawCircle(axis,if(compact) 2.dp.toPx() else 3.dp.toPx(),current,style=Stroke(1.5.dp.toPx()))
                last=null
                continue
            }
            last?.let { drawLine(line,it,current,if(compact) 1.6.dp.toPx() else 2.dp.toPx(),StrokeCap.Round) }
            if (!compact || last==null || i==points.lastIndex) drawCircle(line,
                if (compact) 2.dp.toPx() else if(i==points.lastIndex) 4.dp.toPx() else 2.5.dp.toPx(),current)
            last=current
        }
    }
}

@Composable internal fun DiaryRow(title: String,description: String="",value: String="",go: (() -> Unit)?=null) {
    Row(Modifier.fillMaxWidth().then(if(go!=null) Modifier.clickable(onClick=go) else Modifier)
        .heightIn(min=48.dp).padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.titleSmall)
            if (description.isNotEmpty()) Small(description)
        }
        if (value.isNotEmpty()) Text(value,style=MaterialTheme.typography.titleSmall,color=ink,
            modifier=Modifier.widthIn(max=126.dp))
        if (go!=null) Icon(painterResource(R.drawable.diary_arrow),null,tint=muted,modifier=Modifier.size(18.dp))
    }
}

@Composable private fun DiaryTile(m: DiaryMetric,rows: List<HealthEntry>,trend: Trend,open: ()->Unit,
                                  modifier: Modifier) {
    val last=remember(m,rows) { rows.lastOrNull { m.value(it)!=null } }
    val state=trend.state
    val delta=if (state==DiaryState.SPIKE && trend.base!=null) trend.points.last().second-trend.base else trend.delta
    val same=last!=null && last==rows.lastOrNull()
    val caption=when {
        last==null -> DiaryState.EMPTY.label()
        !same -> diaryDate(last.timeMs).take(8)
        last.diary.partial -> diaryText("Неполная запись","Partial session")
        last.diary.revision==0 -> diaryText("Из архива","Legacy")
        state==DiaryState.CHECK -> state.label()
        last.id!=trend.points.lastOrNull()?.first?.id -> diaryText("Вне сравнения","Not compared")
        delta!=null && state==DiaryState.USUAL -> diaryText("Как обычно","Usual range")
        delta!=null -> diaryText("Сдвиг ","Change ")+m.format(delta,true)
        m.key=="mis" -> diaryText("За поездку","This trip")
        m.key=="knock" -> diaryText("Под нагрузкой и на ХХ","All modes")
        m.key=="oil" && last.oilLow!=null -> diaryText("Порог ","Threshold ")+m.format(last.oilLow)
        state==DiaryState.OBSERVED -> diaryText("За поездку","This trip")
        else -> diaryText("Для сравнения ","Eligible trips ")+trend.points.size+" / 8"
    }
    Surface(modifier=modifier,shape=MaterialTheme.shapes.medium,color=sheet,onClick=open) {
        Column(Modifier.fillMaxSize().padding(horizontal=13.dp,vertical=11.dp),
            verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(m.title,style=MaterialTheme.typography.labelMedium,color=muted)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(m.format(last?.let(m::value),m.key=="mis"),style=MaterialTheme.typography.titleLarge)
                if (trend.points.size>1 && LocalDensity.current.fontScale<=1.15f) {
                    Box(Modifier.weight(1f)) { DiaryChart(m,rows,trend,true) }
                }
            }
            Text(caption,style=MaterialTheme.typography.labelMedium,color=if (same) state.tone() else muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun DiaryTabs(tab: Int,onTab: (Int)->Unit) {
    val tabs=listOf("i-SHIFT",Ui.tabEngine,Ui.tabTrips)
    if (LocalDensity.current.fontScale>1.15f) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { i,t -> FilterChip(tab==i,{onTab(i)},{Text(t)}) }
        }
    } else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        tabs.forEachIndexed { i,t ->
            SegmentedButton(tab==i,{onTab(i)},SegmentedButtonDefaults.itemShape(i,tabs.size),
                icon={}) { Text(t,style=MaterialTheme.typography.labelMedium,
                    fontWeight=if(tab==i) FontWeight.Bold else FontWeight.Normal) }
        }
    }
}

@Composable private fun TileGrid(metrics: List<DiaryMetric>,rows: List<HealthEntry>,trends: Map<String,Trend>,
                                 open: (String)->Unit) {
    val columns=if (LocalDensity.current.fontScale>1.35f) 1 else 2
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        metrics.chunked(columns).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for (m in pair) DiaryTile(m,rows,trends.getValue(m.key),{open(m.key)},Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun Changes(rows: List<HealthEntry>,metrics: List<DiaryMetric>,trends: Map<String,Trend>,
                                open: (String)->Unit) {
    val alerts=metrics.filter { trends.getValue(it.key).state in listOf(DiaryState.REPEATED,DiaryState.CHECK,DiaryState.SPIKE) &&
        trends.getValue(it.key).points.lastOrNull()?.first?.id==rows.lastOrNull()?.id }
        .sortedByDescending { trends.getValue(it.key).state }
    val count=trends.values.count { it.state==DiaryState.USUAL && it.points.lastOrNull()?.first?.id==rows.lastOrNull()?.id }
    if (alerts.isEmpty()) {
        Sheet {
            Text(if (count==0) diaryText("Собираем историю","Building history") else
                diaryText("Без заметных изменений","No clear changes"),style=MaterialTheme.typography.titleMedium)
            Small(if(count>0) diaryText("В привычном диапазоне: $count","Within the usual range: $count")
                else diaryText("Для сравнения нужны 5 прежних и 3 новые поездки в похожих условиях.",
                    "Comparison needs 5 earlier and 3 recent trips in similar conditions."))
        }
    } else {
        Sheet {
            for (m in alerts.take(4)) {
                val t=trends.getValue(m.key)
                val value=if (t.state==DiaryState.SPIKE) t.points.last().second else t.current
                val text=if (t.base==null) m.format(value) else m.format(t.base)+" → "+m.format(value)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    M3IconBox(warnContainer,t.state.tone()) { Icon(Icons.Default.Info,null,Modifier.size(20.dp)) }
                    Box(Modifier.weight(1f)) { DiaryRow(m.title,t.state.label()+" · "+text) { open(m.key) } }
                }
            }
            val first=alerts.first()
            if (trends.getValue(first.key).base!=null) DiaryChart(first,rows,trends.getValue(first.key))
        }
    }
}

@Composable private fun DiaryCatalog(metrics: List<DiaryMetric>,rows: List<HealthEntry>,trends: Map<String,Trend>,
                                     open: (String)->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val visible=remember(metrics,query,rows,english) {
        metrics.filter { (it.title+" "+it.code).contains(query.trim(),ignoreCase=true) }
            .sortedByDescending { m -> rows.any { m.value(it)!=null } }
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
            label={Text(diaryText("Показатель или код","Metric or code"))})
        LazyColumn(verticalArrangement=Arrangement.spacedBy(3.dp)) {
            items(visible,key={it.key}) { m ->
                val last=rows.lastOrNull { m.value(it)!=null }
                Surface(color=sheet,shape=MaterialTheme.shapes.small) {
                    Box(Modifier.padding(horizontal=14.dp)) {
                        DiaryRow(m.title,if(last==null) m.code else diaryDate(last.timeMs).take(8)+" · "+trends.getValue(m.key).state.label(),
                            m.format(last?.let { m.value(it) })) { open(m.key) }
                    }
                }
            }
        }
    }
}

@Composable internal fun HealthJournalPage(decoder: Decoder,active: Boolean,close: ()->Unit,replay: (String,Long)->Unit) {
    val ctx=LocalContext.current
    val prefs=remember { ctx.getSharedPreferences("diary",Context.MODE_PRIVATE) }
    val scope=rememberCoroutineScope()
    var car by rememberSaveable { mutableStateOf(ctx.diaryCar()) }
    var book by remember { mutableStateOf<DiaryBook?>(null) }
    var cars by remember { mutableStateOf(listOf(car)) }
    var tab by rememberSaveable { mutableIntStateOf(-1) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    var banner by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var choosePeriod by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var restored by remember { mutableStateOf<DiaryBook?>(null) }
    var stack by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val screen=stack.lastOrNull().orEmpty()
    var version by remember { mutableIntStateOf(0) }
    val error=diaryText("Не удалось открыть или сохранить дневник. Проверь файл и свободное место.",
        "Could not open or save the diary. Check the file and free space.")
    fun open(id: String) { stack=stack+id }
    fun back() { if (stack.isEmpty()) close() else stack=stack.dropLast(1) }
    BackHandler { back() }
    fun runJob(work: () -> String) {
        if (busy) return
        busy=true
        banner=""
        scope.launch {
            try {
                banner=withContext(Dispatchers.IO) { work() }
                refresh++
            } catch (e: Exception) { banner=error }
            finally { busy=false }
        }
    }
    fun scan() {
        val selected=car
        runJob {
            val (added,skipped)=DiaryStore.scan(ctx,selected,decoder)
            diaryText("Обновлено: $added · не прочитано: $skipped","Updated: $added · unreadable: $skipped")
        }
    }
    LaunchedEffect(car,active,refresh) {
        try {
            val current=withContext(Dispatchers.IO) {
                var loaded=DiaryStore.read(ctx,car)
                val names=DiaryStore.cars(ctx)
                if (loaded.entries.isEmpty() && names.size==1 && car==DEFAULT_CAR && !active && refresh==0) {
                    DiaryStore.scan(ctx,car,decoder)
                    loaded=DiaryStore.read(ctx,car)
                }
                loaded to names
            }
            book=current.first
            cars=current.second
            if (tab<0 && current.first.entries.isNotEmpty()) tab=if (current.first.entries.last().hasGearboxData) 0 else 1
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { banner=error }
    }
    val selectedBook=book ?: DiaryBook(emptyList())
    val all=selectedBook.entries
    val marks=selectedBook.marks
    val currentTab=tab.coerceAtLeast(0)
    val engine=currentTab==1
    val metrics=if(engine) engineMetrics else gearboxMetrics
    val pinKey="pins.$car.$engine"
    val pins=remember(pinKey,version,all) {
        val pinned=prefs.getString(pinKey,null)?.split(",").orEmpty().mapNotNull { diaryMetrics[it] }.filter { it.engine==engine }
        if(pinned.size==6) pinned else defaultTiles[if(engine) 1 else 0].map { k ->
            val key=if (k=="shift23" && all.none { it.diary.stats.containsKey(k) }) "shift23.all" else k
            diaryMetrics.getValue(key)
        }
    }
    val rows=remember(all,period,marks,currentTab) {
        val end=all.lastOrNull()?.let { dayOf(it.timeMs) }
        val cutoff=listOf(30,90,365).getOrNull(period)?.let { end?.minusDays(it-1L) }
        val mark=marks.firstOrNull { mark -> currentTab==2 || metrics.any(mark::applies) }?.nextDay()
        all.filter { e -> when {
            cutoff!=null -> !dayOf(e.timeMs).isBefore(cutoff)
            period==4 -> mark!=null && e.timeMs>=mark
            period==5 && end!=null -> dayOf(e.timeMs).monthValue%12/3==end.monthValue%12/3
            else -> true
        } }
    }
    fun threshold(m: DiaryMetric)=prefs.getString("step.$car.${m.key}",null)?.toDoubleOrNull() ?: m.minChange
    val trends=remember(metrics,rows,marks,version,car) {
        metrics.associate { m -> m.key to m.trend(rows,marks.firstOrNull { it.applies(m) }?.nextDay() ?: 0,threshold(m)) }
    }
    var exportMode by rememberSaveable { mutableStateOf("") }
    val output=rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri!=null) {
            val mode=exportMode
            val snapshot=selectedBook
            val chosen=rows
            val selectedMetrics=metrics
            runJob {
                checkNotNull(ctx.contentResolver.openOutputStream(uri)).use { stream ->
                    when(mode) {
                        "backup" -> snapshot.backup(stream)
                        "report" -> stream.bufferedWriter().use { it.write(diaryReport(chosen,selectedMetrics,snapshot.marks)) }
                        else -> stream.bufferedWriter().use { it.write(exportHealthCsv(snapshot.entries)) }
                    }
                }
                diaryText("Файл сохранён","File saved")
            }
        }
    }
    val input=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri!=null) scope.launch {
            busy=true
            try {
                restored=withContext(Dispatchers.IO) { readDiaryBackup(checkNotNull(ctx.contentResolver.openInputStream(uri))) }
            } catch (e: Exception) { banner=error }
            finally { busy=false }
        }
    }
    restored?.let { incoming ->
        AlertDialog(onDismissRequest={restored=null},title={Text(diaryText("Добавить в $car?","Merge into $car?"))},
            text={Text(Ui.healthEntriesCount(incoming.entries.size)+" · "+diaryText("отметок: ","notes: ")+incoming.marks.size)},
            confirmButton={TextButton(onClick={
                restored=null
                val selected=car
                runJob {
                    val n=DiaryStore.merge(ctx,selected,incoming)
                    diaryText("Добавлено поездок: $n","Trips added: $n")
                }
            }) {Text(diaryText("Добавить","Merge"))}},
            dismissButton={TextButton(onClick={restored=null}) {Text(Ui.cancel)}})
    }
    when(dialog) {
        "service" -> ServiceDialog({dialog=""}) { mark ->
            dialog=""
            val selected=car
            runJob { DiaryStore.mark(ctx,selected,mark); diaryText("Отметка сохранена","Note saved") }
        }
        "vehicle" -> VehicleDialog(cars,car,{dialog=""}) { next ->
            dialog=""
            if (next!=SIM_CAR) ctx.getSharedPreferences("display",Context.MODE_PRIVATE).edit { putString("diaryVehicle",next) }
            car=next; book=null; stack=emptyList(); tab=-1; banner=""; period=0
        }
        "pins" -> PinDialog(metrics,pins,{dialog=""}) { keys ->
            prefs.edit { putString(pinKey,keys.joinToString(",")) }
            version++; dialog=""
        }
        "scan" -> AlertDialog(onDismissRequest={dialog=""},title={Text(Ui.scanSavedTrips)},
            text={Text(diaryText("Добавить незакреплённые записи FK2 в «$car»? Проверь, что они относятся к этой машине.",
                "Add unassigned FK2 trips to $car? Check that the files belong to this vehicle."))},
            confirmButton={TextButton(onClick={dialog="";scan()}) {Text(Ui.scanSavedTrips)}},
            dismissButton={TextButton(onClick={dialog=""}) {Text(Ui.cancel)}})
    }
    val selectedMetric=diaryMetrics[screen]
    val top=when {
        selectedMetric!=null -> selectedMetric.title
        screen=="catalog" -> diaryText("Все показатели","All metrics")
        screen=="service" -> diaryText("Обслуживание","Service")
        screen.startsWith("trip:") -> diaryText("Поездка","Trip")
        else -> Ui.healthJournal
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,Ui.back) }
            Box(Modifier.weight(1f)) { Heading(top) }
            Box {
                IconButton(onClick={menu=true},enabled=!busy) { Icon(Icons.Default.MoreVert,Ui.settings) }
                DropdownMenu(menu,{menu=false}) {
                    @Composable fun option(t: String,enabled: Boolean=true,click: ()->Unit) {
                        DropdownMenuItem({Text(t)},onClick={menu=false; click()},enabled=enabled)
                    }
                    option(diaryText("Автомобиль · ","Vehicle · ")+car,!active) { dialog="vehicle" }
                    option(diaryText("Карточки сводки","Summary cards"),currentTab!=2) {dialog="pins"}
                    option(diaryText("Обслуживание","Service"),screen!="service") {open("service")}
                    val notify=prefs.getBoolean("notify",false)
                    option(diaryText("После поездки · ","Trip alerts · ")+if(notify) diaryText("вкл.","on") else diaryText("выкл.","off")) {
                        prefs.edit { putBoolean("notify",!notify) }
                        if (!notify && !ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
                            banner=diaryText("Разреши уведомления H-Shift в настройках Android.","Allow H-Shift notifications in Android settings.")
                    }
                    option(Ui.scanSavedTrips,!active && car!=SIM_CAR) {dialog="scan"}
                    option(Ui.exportJournalCsv,all.isNotEmpty()) {exportMode="csv";output.launch("H-Shift-health.csv")}
                    option(diaryText("Отчёт для сервиса","Service report"),rows.isNotEmpty() && currentTab!=2) {
                        exportMode="report";output.launch("H-Shift-report.txt")
                    }
                    option(diaryText("Резервная копия","Back up diary"),book!=null) {
                        exportMode="backup";output.launch("H-Shift.diary")
                    }
                    option(diaryText("Восстановить из копии","Restore backup"),!active) {input.launch(arrayOf("*/*"))}
                }
            }
        }
        if (busy || book==null && banner.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (banner.isNotBlank()) DiaryRow(banner,go={banner="";refresh++})
        val states=rememberSaveableStateHolder()
        states.SaveableStateProvider("$car/$screen") {
            when {
                screen.startsWith("trip:") -> all.find { it.id==screen.removePrefix("trip:") }?.let { trip ->
                    DiaryTrip(trip,all,active,replay)
                }
                screen=="service" -> ServiceHistory(marks,all) {dialog="service"}
                selectedMetric!=null -> {
                    val m=selectedMetric
                    DiaryDetail(m,rows,marks,trends[m.key] ?: Trend(emptyList()),threshold(m),{ step ->
                        prefs.edit { putString("step.$car.${m.key}",step.toString()) }
                        version++
                    }) { open("trip:"+it.id) }
                }
                screen=="catalog" -> DiaryCatalog(metrics,rows,trends,::open)
                book!=null -> {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Small(car+" · "+Ui.healthEntriesCount(rows.size))
                            rows.lastOrNull()?.let { Small(diaryText("До ","Through ")+diaryDate(it.timeMs).take(8)) }
                        }
                        Box {
                            TextButton(onClick={choosePeriod=true}) {
                                Text(periods[period])
                                Icon(Icons.Default.ArrowDropDown,null)
                            }
                            DropdownMenu(choosePeriod,{choosePeriod=false}) {
                                periods.forEachIndexed { i,t ->
                                    DropdownMenuItem({Text(t)},onClick={period=i;choosePeriod=false})
                                }
                            }
                        }
                    }
                    DiaryTabs(currentTab) { tab=it }
                    Spacer(Modifier.height(8.dp))
                    if (all.isEmpty()) {
                        Sheet {
                            Text(Ui.noHealthEntries,style=MaterialTheme.typography.titleMedium)
                            Small(Ui.noHealthEntriesHint)
                            if (cars.size>1) Button(onClick={dialog="vehicle"},enabled=!active) {
                                Text(diaryText("Выбрать автомобиль","Choose vehicle"))
                            }
                            OutlinedButton(onClick={dialog="scan"},enabled=!active && !busy && car!=SIM_CAR) { Text(Ui.scanSavedTrips) }
                        }
                    } else if (currentTab==2) {
                        LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(bottom=18.dp)) {
                            item { FilledTonalButton(onClick={open("service")},modifier=Modifier.fillMaxWidth()) {
                                Text(diaryText("До и после обслуживания","Before and after service"))
                            } }
                            if (rows.isEmpty()) item { Small(diaryText("Нет поездок за этот период","No trips in this period")) }
                            items(rows.asReversed(),key={it.id}) { e ->
                                Surface(color=sheet,shape=MaterialTheme.shapes.medium) {
                                    Box(Modifier.padding(horizontal=14.dp)) {
                                        DiaryRow(e.tripTitle(),tripSummary(e)) {open("trip:"+e.id)}
                                    }
                                }
                            }
                        }
                    } else key(currentTab,period) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            if(rows.isEmpty() || rows.none { e -> metrics.any { it.value(e)!=null } }) {
                                Sheet { Small(if(rows.isEmpty()) diaryText("Нет поездок за этот период","No trips in this period")
                                    else if (engine) diaryText("Выбери «Гибрид · Чекап» или «Только двигатель».","Choose Hybrid or Engine only.")
                                    else diaryText("Коробка не опрашивалась. Выбери «Гибрид · Чекап» или «Только i-SHIFT».","No gearbox readings. Choose Hybrid or i-SHIFT only.")) }
                            }
                            TileGrid(pins,rows,trends,::open)
                            Text(diaryText("Изменения","Changes"),style=MaterialTheme.typography.titleSmall,color=muted)
                            Changes(rows,metrics,trends,::open)
                            Sheet {
                                DiaryRow(diaryText("Все показатели","All metrics"),if(engine) "R18A2" else "i-SHIFT") {open("catalog")}
                                HorizontalDivider()
                                DiaryRow(diaryText("До и после обслуживания","Before and after service"),marks.firstOrNull()?.title().orEmpty()) {open("service")}
                            }
                            TextButton(onClick={dialog="pins"}) {Text(diaryText("Выбрать карточки","Choose cards"))}
                        }
                    }
                }
            }
        }
    }
}
