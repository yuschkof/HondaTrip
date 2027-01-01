package io.hondatrip

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.semantics.testTagsAsResourceId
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
    DiaryState.IMPROVED -> diaryText("Улучшение","Improved")
    DiaryState.DIFFERENT -> diaryText("Изменилось","Changed")
    DiaryState.USUAL -> diaryText("В обычном диапазоне","Usual range")
    DiaryState.SPIKE -> diaryText("Отклонение","Deviation")
    DiaryState.REPEATED -> diaryText("Изменение повторяется","Repeated change")
    DiaryState.CHECK -> diaryText("Проверь показания","Check readings")
}

@Composable internal fun DiaryState.tone()=when(this) {
    DiaryState.USUAL, DiaryState.IMPROVED -> mint
    DiaryState.DIFFERENT -> blue
    DiaryState.CHECK -> accent
    DiaryState.SPIKE, DiaryState.REPEATED -> warnAmber
    else -> muted
}


@Composable internal fun DiaryChart(m: DiaryMetric,entries: List<HealthEntry>,trend: Trend,
                                    compact: Boolean=false,service: ServiceMark?=null,selected: String?=null,
                                    select: ((HealthEntry)->Unit)?=null) {
    val rows=if(compact) {
        val first=trend.points.firstOrNull()?.first?.timeMs
        entries.takeLast(18).dropWhile { first==null || it.timeMs<first }
    } else entries
    val points=remember(rows,m) { rows.map { m.value(it) } }
    val values=points.filterNotNull()
    if(values.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(27.dp),contentAlignment=Alignment.Center) {
            HorizontalDivider(color=muted.copy(alpha=.15f))
        }
        return
    }
    val eligible=remember(trend) { trend.points.mapTo(hashSetOf()) { it.first.id } }
    val mid=trend.base ?: values.middle()
    val band=trend.radius ?: m.minChange
    val low=minOf(values.min(),mid-band*1.35)
    val high=maxOf(values.max(),mid+band*1.35)
    val line=when {
        trend.state.attention || trend.state==DiaryState.IMPROVED -> trend.state.tone()
        else -> blue
    }
    val fill=blue.copy(alpha=.11f)
    val axis=muted.copy(alpha=.48f)
    val surface=sheet
    val valid=points.indices.filter { points[it]!=null }
    val divider=remember(service,rows) { service?.let { mark -> rows.indexOfFirst { it.timeMs>=mark.nextDay() } } }
    val touch=if(select==null) Modifier else Modifier.pointerInput(rows,m) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            fun pick(x: Float) {
                val index=((x-6.dp.toPx())/(size.width-12.dp.toPx())*rows.lastIndex).roundToInt()
                valid.minByOrNull { kotlin.math.abs(it-index) }?.let { select(rows[it]) }
            }
            pick(down.position.x)
            var horizontal=false
            do {
                val c=awaitPointerEvent().changes.firstOrNull { it.id==down.id } ?: break
                val diff=c.position-down.position
                if(!horizontal && kotlin.math.abs(diff.y)>viewConfiguration.touchSlop) break
                if(kotlin.math.abs(diff.x)>viewConfiguration.touchSlop) horizontal=true
                if(horizontal) { c.consume(); pick(c.position.x) }
            } while(c.pressed)
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        if(!compact) Box(Modifier.height(136.dp).padding(end=6.dp)) {
            val fraction=((high-mid)/(high-low)).toFloat()
            val gap=0.16f*LocalDensity.current.fontScale
            Text(numberText(high,m.digits),Modifier.align(Alignment.TopEnd),style=MaterialTheme.typography.labelSmall,color=muted)
            if(trend.base!=null && fraction in gap..(1f-gap))
                Text(numberText(mid,m.digits),Modifier.align(Alignment.CenterEnd).offset(y=124.dp*(fraction-.5f)),
                    style=MaterialTheme.typography.labelSmall,color=blue)
            Text(numberText(low,m.digits),Modifier.align(Alignment.BottomEnd),style=MaterialTheme.typography.labelSmall,color=muted)
        }
        Canvas(Modifier.weight(1f).height(if(compact) 27.dp else 136.dp)
            .semantics { contentDescription=m.title+" · "+m.format(values.first())+" → "+m.format(values.last()) }.then(touch)) {
            val pad=if(compact) 3.dp.toPx() else 6.dp.toPx()
            fun y(v: Double)=pad+(size.height-2*pad)*((high-v)/(high-low)).toFloat()
            fun x(i: Int)=if(points.size==1) size.width/2 else pad+(size.width-2*pad)*i/points.lastIndex
            if(trend.base!=null) {
                drawRect(fill,Offset(0f,y(mid+band)),androidx.compose.ui.geometry.Size(size.width,y(mid-band)-y(mid+band)))
                if(!compact) drawLine(fill.copy(alpha=.45f),Offset(0f,y(mid)),Offset(size.width,y(mid)),1.dp.toPx(),
                    pathEffect=androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f,9f)))
            }
            if(!compact && divider!=null && divider>0) {
                val px=(x(divider)+x(divider-1))/2
                drawLine(axis,Offset(px,0f),Offset(px,size.height),1.dp.toPx())
            }
            var last: Offset?=null
            for ((i,value) in points.withIndex()) {
                if(value==null) { last=null; continue }
                val current=Offset(x(i),y(value))
                val excluded=rows[i].id !in eligible
                val chosen=!compact && rows[i].id==selected
                if(chosen) drawLine(axis,Offset(x(i),0f),Offset(x(i),size.height),1.dp.toPx())
                if(excluded) {
                    if(!compact) drawCircle(axis,3.dp.toPx(),current,style=Stroke(1.5.dp.toPx()))
                    last=null
                } else {
                    last?.let { drawLine(line,it,current,if(compact) 1.7.dp.toPx() else 2.dp.toPx(),StrokeCap.Round) }
                    if(!compact || last==null || i==valid.last()) drawCircle(line,
                        if(i==valid.last()) 3.dp.toPx() else if(compact) 1.6.dp.toPx() else 2.5.dp.toPx(),current)
                    last=current
                }
                if(chosen) {
                    drawCircle(surface,5.dp.toPx(),current)
                    drawCircle(line,5.dp.toPx(),current,style=Stroke(2.dp.toPx()))
                }
            }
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

@Composable private fun DiaryCatalog(metrics: List<DiaryMetric>,rows: List<HealthEntry>,trends: Map<String,Trend>,
                                     open: (String)->Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val visible=remember(metrics,query,rows,english) {
        metrics.filter { (it.title+" "+it.code+" "+it.key+" "+if(it.engine) "R18A2" else "i-SHIFT").contains(query.trim(),ignoreCase=true) }
            .sortedByDescending { m -> rows.any { m.value(it)!=null } }
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
            label={Text(diaryText("Показатель или код","Metric or code"))})
        LazyColumn(verticalArrangement=Arrangement.spacedBy(3.dp)) {
            if(visible.isEmpty()) item { Small(diaryText("Показатель не найден","No matching metric")) }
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

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class,androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable internal fun HealthJournalPage(decoder: Decoder,active: Boolean,close: ()->Unit,replay: (String,Long)->Unit,detail:(Boolean)->Unit) {
    val ctx=LocalContext.current
    val prefs=remember { ctx.getSharedPreferences("diary",Context.MODE_PRIVATE) }
    val scope=rememberCoroutineScope()
    var car by rememberSaveable { mutableStateOf(ctx.diaryCar()) }
    var book by remember { mutableStateOf<DiaryBook?>(null) }
    var cars by remember { mutableStateOf(listOf(car)) }
    var tab by rememberSaveable { mutableIntStateOf(3) }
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
    var editing by rememberSaveable { mutableStateOf("") }
    DisposableEffect(screen.isNotEmpty()) {
        detail(screen.isNotEmpty())
        onDispose { detail(false) }
    }
    var version by remember { mutableIntStateOf(0) }
    val error=diaryText("Не удалось открыть или сохранить дневник. Проверь файл и свободное место.",
        "Could not open or save the diary. Check the file and free space.")
    fun open(id: String) {
        if(id=="add") { editing="";dialog="service" }
        else if(screen!=id) stack=stack+id
    }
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
                if (!active) loaded=DiaryStore.upgrade(ctx,car,loaded,decoder)
                val names=DiaryStore.cars(ctx)
                if (loaded.entries.isEmpty() && names.size==1 && car==DEFAULT_CAR && !active && refresh==0) {
                    DiaryStore.scan(ctx,car,decoder)
                    loaded=DiaryStore.read(ctx,car)
                }
                loaded to names
            }
            book=current.first
            cars=current.second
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
    val byNode=remember(car,version,all) {
        listOf(false,true).map { node ->
            resolvedPins(node,prefs.getString("pins.$car.$node",null)?.split(",").orEmpty(),all)
        }
    }
    val pins=byNode[if(engine) 1 else 0]
    val serviceRoute=stack.lastOrNull { it.startsWith("history:") }
    val serviceId=serviceRoute?.substringAfter(':')?.substringBeforeLast(':')
    val serviceMetric=serviceRoute?.let { diaryMetrics[it.substringAfterLast(':')] }
    val serviceFocus=marks.find { it.id==serviceId }
    val selectedMetric=diaryMetrics[if(screen.startsWith("history:")) screen.substringAfterLast(':') else screen]
    val filterTab=if(selectedMetric!=null) (if(selectedMetric.engine) 1 else 0) else currentTab
    val rows=remember(all,period,marks,filterTab,serviceFocus,serviceMetric) {
        if(serviceFocus!=null && serviceMetric!=null) {
            val next=marks.filter { it.time>serviceFocus.time && it.applies(serviceMetric) }.minOfOrNull { it.time }
            return@remember if(next==null) all else all.filter { it.timeMs<next }
        }
        if(period==0) return@remember all.lastMonth()
        val end=all.lastOrNull()?.let { dayOf(it.timeMs) }
        val cutoff=when(period) { 1 -> end?.minusDays(89); 2 -> end?.minusDays(364); else -> null }
        val mark=if(period==4) afterServiceStart(marks,filterTab) else 0L
        all.filter { e -> when {
            cutoff!=null -> !dayOf(e.timeMs).isBefore(cutoff)
            period==4 -> e.timeMs>=mark
            period==5 && end!=null -> dayOf(e.timeMs).monthValue%12/3==end.monthValue%12/3
            else -> true
        } }
    }
    fun threshold(m: DiaryMetric)=prefs.getString("step.$car.${m.key}",null)?.toDoubleOrNull() ?: m.minChange
    val nodes=remember(period,rows,filterTab,marks,serviceFocus) {
        if(period==4 && filterTab==3 && serviceFocus==null) listOf(0,1).map { tab ->
            val start=afterServiceStart(marks,tab)
            rows.filter { it.timeMs>=start }
        } else null
    }
    val trends=remember(all,rows,marks,version,car,period,nodes,serviceFocus) {
        diaryMetrics.values.associate { m ->
            val subset=nodes?.get(if(m.engine) 1 else 0) ?: rows
            val mark=serviceFocus?.takeIf { it.applies(m) } ?: marks.firstOrNull { it.applies(m) }
            m.key to m.trend(subset,mark?.nextDay() ?: 0,threshold(m),if(period==5 || serviceFocus!=null) rows else all)
        }
    }
    val alerts=remember(rows,trends) { changesFor(rows,trends) }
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
        "service" -> ServiceDialog(marks.find { it.id==editing },{dialog=""}) { mark ->
            dialog=""
            val selected=car
            runJob { DiaryStore.mark(ctx,selected,mark); diaryText("Отметка сохранена","Note saved") }
        }
        "remove" -> AlertDialog(onDismissRequest={dialog=""},title={Text(diaryText("Удалить отметку?","Remove note?"))},
            text={Text(diaryText("Поездки сохранятся. Сравнение будет пересчитано.","Trips will remain. Comparisons will be recalculated."))},
            confirmButton={TextButton(onClick={
                val id=editing
                val vehicle=car
                dialog=""
                runJob { DiaryStore.removeMark(ctx,vehicle,id); diaryText("Отметка удалена","Note removed") }
            }) { Text(diaryText("Удалить","Remove"),color=accent) }},
            dismissButton={TextButton(onClick={dialog=""}) {Text(Ui.cancel)}})
        "vehicle" -> VehicleDialog(cars,car,{dialog=""}) { next ->
            dialog=""
            if (next!=SIM_CAR) ctx.getSharedPreferences("display",Context.MODE_PRIVATE).edit { putString("diaryVehicle",next) }
            car=next; book=null; stack=emptyList(); tab=3; banner=""; period=0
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
    val narrow=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp<390 || LocalDensity.current.fontScale>1.1f
    val top=when {
        selectedMetric!=null -> selectedMetric.title
        screen=="catalog" -> diaryText("Все показатели","All metrics")
        screen=="service" -> diaryText("Обслуживание","Service")
        screen.startsWith("compare") -> diaryText("Сравнение поездок","Compare trips")
        screen.startsWith("trip:") -> diaryText("Поездка","Trip")
        else -> if(narrow) diaryText("Дневник","Diary") else Ui.healthJournal
    }
    Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId=true }) {
        Row(Modifier.fillMaxWidth().heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,Ui.back) }
            Column(Modifier.weight(1f)) {
                Text(top,style=MaterialTheme.typography.titleMedium.copy(fontSize=19.sp),fontWeight=FontWeight.Bold)
                Text(if(selectedMetric!=null) (if(selectedMetric.engine) "R18A2" else "i-SHIFT")+diaryText(" · личная история"," · personal history")
                    else (if (narrow) "" else "$car · ")+diaryText("поездок ","trips ")+rows.size+rows.lastOrNull()?.let { " · "+diaryDate(it.timeMs).take(5) }.orEmpty(),
                    style=MaterialTheme.typography.labelMedium,color=muted)
            }
            if(screen.isEmpty()) IconButton(onClick={open("catalog")}) { Icon(Icons.Default.Search,diaryText("Поиск","Search")) }
            Box {
                IconButton(onClick={menu=true},enabled=!busy) { Icon(Icons.Default.MoreVert,Ui.settings) }
                if(menu) ModalBottomSheet(onDismissRequest={menu=false},containerColor=sheet) {
                    Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=12.dp)) {
                        @Composable fun option(t: String,enabled: Boolean=true,click: ()->Unit) {
                            DropdownMenuItem({Text(t)},onClick={menu=false; click()},enabled=enabled)
                        }
                        Text(diaryText("Дневник","Diary"),style=MaterialTheme.typography.titleMedium)
                        option(diaryText("Автомобиль · ","Vehicle · ")+car,!active) { dialog="vehicle" }
                        option(diaryText("Карточки сводки","Summary cards"),currentTab<2) {dialog="pins"}
                        option(diaryText("Обслуживание","Service"),screen!="service") {open("service")}
                        val notify=prefs.getBoolean("notify",false)
                        option(diaryText("После поездки · ","Trip alerts · ")+if(notify) diaryText("вкл.","on") else diaryText("выкл.","off")) {
                            prefs.edit { putBoolean("notify",!notify) }
                            if (!notify && !ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
                                banner=diaryText("Разреши уведомления H-Shift в настройках Android.","Allow H-Shift notifications in Android settings.")
                        }
                        option(Ui.scanSavedTrips,!active && car!=SIM_CAR) {dialog="scan"}
                        HorizontalDivider()
                        Text(diaryText("Экспорт и копии","Export and backup"),style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(top=14.dp))
                        option(Ui.exportJournalCsv,all.isNotEmpty()) {exportMode="csv";output.launch("H-Shift-health.csv")}
                        option(diaryText("Отчёт для сервиса","Service report"),rows.isNotEmpty() && currentTab<2) {
                            exportMode="report";output.launch("H-Shift-report.txt")
                        }
                        option(diaryText("Резервная копия","Back up diary"),book!=null) {
                            exportMode="backup";output.launch("H-Shift.diary")
                        }
                        option(diaryText("Восстановить из копии","Restore backup"),!active) {input.launch(arrayOf("*/*"))}
                    }
                }
            }
        }
        if (busy || book==null && banner.isBlank()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if(book==null) Small(diaryText("Открываем дневник и пересчитываем сохранённые поездки…","Opening diary and updating trip summaries…"))
        }
        if (banner.isNotBlank()) DiaryRow(banner,go={banner="";refresh++})
        val states=rememberSaveableStateHolder()
        states.SaveableStateProvider("$car/$screen") {
            when {
                screen.startsWith("trip:") -> all.find { it.id==screen.removePrefix("trip:") }?.let { trip ->
                    DiaryTrip(trip,all,active,replay)
                }
                screen.startsWith("compare") -> (rows.find { it.id==screen.substringAfter(':',"") } ?: rows.lastOrNull())?.let {
                    DiaryTrip(it,rows,active,replay,true)
                }
                screen=="service" -> ServiceHistory(marks,all,{editing=it;dialog="service"},{editing=it;dialog="remove"},
                    { mark,m -> open("history:${mark.id}:${m.key}") }) {open("add")}
                selectedMetric!=null -> {
                    val m=selectedMetric
                    DiaryDetail(m,rows,serviceFocus?.let { listOf(it) } ?: marks,trends.getValue(m.key),threshold(m),
                        if(period==5 || serviceFocus!=null) rows else all,{open("compare:"+it.id)},{ step ->
                        prefs.edit { putString("step.$car.${m.key}",step.toString()) }
                        version++
                    }) { open("trip:"+it.id) }
                }
                screen=="catalog" -> DiaryCatalog(diaryMetrics.values.toList(),rows,trends,::open)
                book!=null -> {
                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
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
                        TextButton(onClick={dialog="vehicle"},enabled=!active) { Text(car,color=ink) }
                        FilledTonalButton(onClick={open("service")}) {
                            Text(marks.firstOrNull()?.let { diaryText("ТО · ","Service · ")+diaryDate(it.time).take(5) } ?: diaryText("Обслуживание","Service"))
                        }
                    }
                    DiaryTabs(currentTab,alerts.size) { tab=it }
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
                    } else if (currentTab==3) {
                        val overviewPins=byNode.flatMap { it.take(3) }
                        DiaryOverview(rows,trends,alerts,marks,overviewPins,periods[period],{tab=it},::open,nodes,all)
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
                            val issues=alerts.filter { it.engine==engine }
                            issues.firstOrNull()?.let { m ->
                                val tr=trends.getValue(m.key)
                                Surface(onClick={open(m.key)},shape=RoundedCornerShape(16.dp),color=warnContainer) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Box(Modifier.weight(1f)) { DiaryRow(m.changeText(tr),tr.state.label()) }
                                        Icon(painterResource(R.drawable.diary_arrow),null,tint=warnAmber)
                                    }
                                }
                            }
                            TileGrid(pins,rows,trends,open=::open)
                            if(issues.isEmpty() && rows.isNotEmpty()) {
                                val n=metrics.count { m -> trends.getValue(m.key).let { it.state==DiaryState.USUAL && it.lastId==rows.last().id } }
                                if(n>0) Small(diaryText("В личном диапазоне · $n показателей","Within personal range · $n metrics"))
                            }
                            if(issues.size>1) Sheet {
                                for(m in issues.drop(1)) DiaryRow(m.changeText(trends.getValue(m.key)),trends.getValue(m.key).state.label()) {open(m.key)}
                            }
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
