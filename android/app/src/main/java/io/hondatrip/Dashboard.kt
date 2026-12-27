@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Playback(p: Panel) {
    var preview by remember { mutableStateOf<Long?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var events by rememberSaveable { mutableStateOf(false) }
    var resumeOnCancel by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    fun editTime() {
        resumeOnCancel=!p.paused
        TripService.instance?.paused=true
        editing=true
    }
    val seekable=p.durationMs>0 && !p.recording && !p.seeking
    val elapsed=replayClock(preview ?: p.elapsedMs)
    val duration=replayClock(p.durationMs)
    val short=LocalConfiguration.current.screenHeightDp<480
    val compact=compactText()
    val timeline: @Composable (Modifier)->Unit = { modifier ->
        Slider(value=((preview ?: p.elapsedMs).toFloat()/p.durationMs.coerceAtLeast(1)).coerceIn(0f,1f),
            thumb={ Box(Modifier.size(18.dp).background(if (seekable) blue else muted,CircleShape)) },
            track={ state ->
                Box {
                    SliderDefaults.Track(sliderState=state,modifier=Modifier.height(6.dp),
                        thumbTrackGapSize=0.dp,drawStopIndicator=null)
                    val marker=ink
                    val personal=blue
                    Canvas(Modifier.matchParentSize()) {
                        var last=-10f
                        for (mark in p.marks) {
                            val x=size.width*mark.ms/p.durationMs.coerceAtLeast(1)
                            if (x-last>4.dp.toPx()) {
                                drawCircle(marker,1.5.dp.toPx(),Offset(x,center.y))
                                last=x
                            }
                        }
                        for (ms in p.notes) {
                            val x=size.width*ms/p.durationMs.coerceAtLeast(1)
                            drawLine(personal,Offset(x,-10.dp.toPx()),Offset(x,-3.dp.toPx()),3.dp.toPx(),StrokeCap.Round)
                        }
                    }
                }
            },
            onValueChange={ preview=(it.toDouble()*p.durationMs).toLong() },
            onValueChangeFinished={
                preview?.let { TripService.instance?.seek(it) }
                preview=null
            },enabled=seekable,modifier=modifier.semantics {
                contentDescription="Перемотка"
                stateDescription="$elapsed из $duration"
            })
    }
    @Composable fun playButton() {
        FilledIconButton(onClick={ TripService.instance?.paused=!p.paused },modifier=Modifier.size(50.dp)) {
            if (p.paused) Icon(Icons.Default.PlayArrow,"Продолжить",Modifier.size(30.dp))
            else {
                val fg=LocalContentColor.current
                Canvas(Modifier.size(20.dp).semantics { contentDescription="Пауза" }) {
                    for (x in listOf(.18f,.6f)) drawRect(fg,Offset(x*size.width,.1f*size.height),
                        androidx.compose.ui.geometry.Size(.22f*size.width,.8f*size.height))
                }
            }
        }
    }
    @Composable fun speedButton() {
        TextButton(onClick={ TripService.instance?.speed=when(p.speed) { 1->2; 2->3; 3->4; 4->8; else->1 } },
            modifier=Modifier.semantics { contentDescription="Скорость повтора" }) { Text("×${p.speed}") }
    }
    val wide=!short && !compact && !p.recording && LocalConfiguration.current.screenHeightDp>=690
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp)) {
        if (wide) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=::editTime,enabled=seekable) {
                    Text("$elapsed / $duration",color=ink,style=MaterialTheme.typography.titleMedium.copy(fontFeatureSettings="tnum"))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick={ TripService.instance?.paused=true; events=true },enabled=seekable) {
                    Text(if (p.notes.isEmpty()) "Метки" else "Метки · ${p.notes.size}")
                }
                Box {
                    IconButton(onClick={menu=true}) { Icon(Icons.Default.MoreVert,"Меню повтора") }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={ Text("Перейти к моменту") },enabled=seekable,onClick={menu=false;editTime()})
                        DropdownMenuItem(text={ Text("Записать фрагмент") },enabled=!p.seeking && p.count>0,
                            onClick={ menu=false; TripService.instance?.record(true) })
                    }
                }
            }
            timeline(Modifier.fillMaxWidth().padding(horizontal=8.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                MarkButton(false)
                TextButton(onClick={ TripService.instance?.seek(p.elapsedMs-5000) },enabled=seekable) { Text("−5 с") }
                playButton()
                TextButton(onClick={ TripService.instance?.seek(p.elapsedMs+5000) },enabled=seekable) { Text("+5 с") }
                speedButton()
            }
        }
        if (!wide) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            playButton()
            Column(Modifier.weight(1f).heightIn(min=48.dp).clickable(enabled=seekable,
                role=Role.Button,onClickLabel="Перейти к точному времени",onClick=::editTime)
                .padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.Center) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if (compact) "$elapsed\nиз $duration" else "$elapsed / $duration",Modifier.weight(1f,fill=false),color=ink,
                        style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
                    if (seekable && !compact) Icon(Icons.Default.Edit,null,Modifier.padding(start=6.dp).size(14.dp),tint=muted)
                }
                if (!short && !compact) Text(when {
                    p.recording -> "Перемотка после записи"
                    preview!=null -> "Перейти к моменту"
                    p.paused -> "Повтор · пауза"
                    else -> "Повтор"
                },style=MaterialTheme.typography.labelMedium,color=muted)
            }
            if (short && p.durationMs>0 && !p.recording) timeline(Modifier.weight(1.4f))
            if (!short && !compact && seekable && p.marks.isNotEmpty()) {
                TextButton(onClick={TripService.instance?.paused=true; events=true}) { Text("Метки") }
            }
            speedButton()
            if (!p.recording) Box {
                IconButton(onClick={ menu=true }) { Icon(Icons.Default.MoreVert,"Меню повтора") }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    val context=androidx.compose.ui.platform.LocalContext.current
                    DropdownMenuItem(text={Text("Поставить метку")},onClick={menu=false; addBookmark(context)})
                    DropdownMenuItem(text={Text("Мои метки · ${p.notes.size}")},onClick={
                        menu=false; TripService.instance?.paused=true; events=true
                    })
                    DropdownMenuItem(text={ Text("Перейти к моменту") },enabled=seekable,
                        onClick={ menu=false; editTime() })
                    if (p.honda) DropdownMenuItem(text={Text(when {
                        p.indexing -> "Ищем переключения…"
                        p.indexFailed -> "Метки недоступны"
                        p.marks.isEmpty() -> "Нет переключений"
                        else -> "Переключения · ${p.marks.size}"
                    })},enabled=seekable && p.marks.isNotEmpty(),onClick={
                        menu=false;TripService.instance?.paused=true;events=true
                    })
                    for (delta in listOf(-5,5)) DropdownMenuItem(text={Text(if (delta<0) "Назад на 5 с" else "Вперёд на 5 с")},
                        enabled=seekable,onClick={menu=false; TripService.instance?.seek(p.elapsedMs+delta*1000)})
                    DropdownMenuItem(text={ Text("Записать фрагмент") },enabled=!p.seeking && p.count>0,
                        onClick={ menu=false; TripService.instance?.record(true) })
                }
            }
        }
        if (!wide && !short && p.durationMs>0 && !p.recording) timeline(Modifier.fillMaxWidth().padding(horizontal=8.dp))
    }
    if (editing) SeekDialog(p.elapsedMs,p.durationMs) { target ->
        if (target!=null) TripService.instance?.seek(target)
        else if (resumeOnCancel) TripService.instance?.paused=false
        editing=false
    }
    if (events) AlertDialog(onDismissRequest={events=false},title={Text("Метки поездки")},text={
        LazyColumn(Modifier.heightIn(max=400.dp)) {
            items(p.notes) { ms ->
                TextButton(onClick={events=false; TripService.instance?.seek(ms)}) { Text("${replayClock(ms)}   Моя метка") }
            }
            item {
                if (p.notes.isEmpty()) Small("Кнопка с закладкой сохраняет момент на этом телефоне.")
                if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (p.indexFailed) Small("Не удалось разобрать переключения")
                if (p.marks.isNotEmpty()) Text("Переключения · ${p.marks.size}",style=MaterialTheme.typography.titleMedium)
            }
            items(p.marks) { mark ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(modifier=Modifier.weight(1f),onClick={events=false; TripService.instance?.seek(mark.ms)}) {
                        Text("${replayClock(mark.ms)}   ${mark.from} → ${mark.to}")
                    }
                    TextButton(onClick={events=false; TripService.instance?.seek(mark.ms-5000)}) { Text("−5 с") }
                }
            }
        }
    },confirmButton={TextButton(onClick={events=false}) { Text("Закрыть") }})
}

@Composable private fun SeekDialog(current: Long,duration: Long,close: (Long?)->Unit) {
    val longTrip=duration>=3600000
    var hours by rememberSaveable { mutableStateOf((current/3600000).toString()) }
    var minutes by rememberSaveable { mutableStateOf((current/60000%60).toString()) }
    var seconds by rememberSaveable { mutableStateOf((current/1000%60).toString().padStart(2,'0')) }
    val target=parseReplayTime("$hours:$minutes:$seconds")?.takeIf { it<=duration }
    val numeric=KeyboardOptions(keyboardType=KeyboardType.Number)
    AlertDialog(onDismissRequest={close(null)},title={ Text("Перейти к моменту") },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Small("От начала записи · до ${replayClock(duration)}")
            if (longTrip) OutlinedTextField(hours,{ if (it.length<=4 && it.all(Char::isDigit)) hours=it },
                Modifier.fillMaxWidth(),label={ Text("Часы") },singleLine=true,keyboardOptions=numeric)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(minutes,{ if (it.length<=2 && it.all(Char::isDigit)) minutes=it },
                    Modifier.weight(1f),label={ Text("Мин") },singleLine=true,keyboardOptions=numeric)
                OutlinedTextField(seconds,{ if (it.length<=2 && it.all(Char::isDigit)) seconds=it },
                    Modifier.weight(1f),label={ Text("Сек") },singleLine=true,keyboardOptions=numeric)
            }
            if (target==null) Text("Укажи время в пределах записи. Минуты и секунды — от 0 до 59.",color=accent)
        }
    },confirmButton={ TextButton(enabled=target!=null,onClick={close(target)}) { Text("Перейти") } },
        dismissButton={ TextButton(onClick={close(null)}) { Text("Отмена") } })
}

private fun addBookmark(context: android.content.Context) {
    val ok=TripService.instance?.bookmark()==true
    android.widget.Toast.makeText(context,if (ok) "Момент отмечен" else "Подожди первый замер",android.widget.Toast.LENGTH_SHORT).show()
}

@Composable private fun MarkButton(text: Boolean,modifier: Modifier=Modifier) {
    val context=androidx.compose.ui.platform.LocalContext.current
    @Composable fun symbol() {
        val color=LocalContentColor.current
        Canvas(Modifier.size(20.dp).semantics { if (!text) contentDescription="Поставить метку" }) {
            val path=Path().apply {
                moveTo(size.width*.2f,size.height*.9f)
                lineTo(size.width*.2f,size.height*.1f)
                lineTo(size.width*.8f,size.height*.1f)
                lineTo(size.width*.8f,size.height*.9f)
                lineTo(center.x,size.height*.69f)
                close()
            }
            drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
    }
    if (text) Button(onClick={addBookmark(context)},modifier=modifier.heightIn(min=52.dp),shape=MaterialTheme.shapes.medium) {
        symbol()
        Spacer(Modifier.width(8.dp))
        Text(if (compactText()) "Метка" else "Поставить метку")
    } else IconButton(onClick={addBookmark(context)}) { symbol() }
}

@Composable fun RecordBar(p: Panel) {
    val compact=compactText()
    if (p.recording && !p.replay) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick={TripService.instance?.record(false)},modifier=Modifier.heightIn(min=52.dp),
                shape=MaterialTheme.shapes.medium) { Text("Стоп") }
            MarkButton(true,Modifier.weight(1f))
        }
        return
    }
    Row(Modifier.fillMaxWidth().background(sheet).padding(horizontal=16.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (p.recording) Text("%02d:%02d:%02d".format(p.seconds/3600,p.seconds/60%60,p.seconds%60),
                color=accent,style=MaterialTheme.typography.titleMedium)
            if (!compact || !p.recording) Small("Ответов: ${p.count}")
        }
        val action=if (p.recording) "Остановить" else "Записать"
        Button(onClick={ TripService.instance?.record(!p.recording) },enabled=!p.seeking,
            colors=if (p.recording) ButtonDefaults.buttonColors(containerColor=accent,
                contentColor=MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
            shape=MaterialTheme.shapes.medium,contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp),
            modifier=Modifier.heightIn(min=48.dp)) {
            Box(Modifier.size(12.dp).background(LocalContentColor.current,if(p.recording) RoundedCornerShape(2.dp) else CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(if (p.recording && (compact || p.replay)) "Стоп" else action)
        }
    }
}

internal fun Panel.value(t: Long,vararg keys: String): String {
    val s=keys.firstNotNullOfOrNull { values[it]?.takeIf { m -> (if (paused) refreshed else t)-m.time<4000 }?.value } ?: return "—"
    return if (s=="transition") "Смена" else displayNumber(s)
}

@Composable private fun Status(name: String,ok: Boolean) {
    Row(Modifier.semantics(mergeDescendants=true) {
        stateDescription=if (ok) "Есть данные" else "Нет данных"
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).then(if (ok) Modifier.background(mint,CircleShape)
            else Modifier.border(1.dp,muted,CircleShape)))
        Text(name,color=if (ok) mint else muted,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable private fun Metrics(count: Int,content: @Composable FlowRowScope.()->Unit) {
    val columns=if (!compactText()) count else if (count==4) 2 else 1
    FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow=columns,horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.dashes() =
    PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),5.dp.toPx()))

@Composable private fun FlowRowScope.Metric(label: String,value: String,unit: String="",color: Color=ink,
    dashed: Boolean?=null) {
    Column(Modifier.weight(1f).semantics(mergeDescendants=true) {}) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if (dashed!=null) Canvas(Modifier.size(16.dp,8.dp)) {
                drawLine(color,Offset(0f,center.y),Offset(size.width,center.y),2.dp.toPx(),
                    cap=StrokeCap.Round,pathEffect=if (dashed) dashes() else null)
            }
            Small(label)
        }
        Text(buildAnnotatedString {
            append(value)
            if (unit.isNotBlank() && value!="—") withStyle(SpanStyle(color=muted,fontSize=14.sp,fontWeight=FontWeight.Normal)) {
                append(" $unit")
            }
        },style=MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings="tnum"),color=color)
    }
}

@Composable private fun Chart(p: Panel,t: Long,first: String,second: String?=null) {
    val primary=blue
    val secondary=mint
    val grid=MaterialTheme.colorScheme.outlineVariant
    val end=if (p.replay) p.refreshed else t
    val series=listOfNotNull(first,second).map { key -> p.plots[key].orEmpty().filter { it.time>=end-20000 } }
    val points=series.flatten()
    val low=points.minOfOrNull { it.value } ?: 0.0
    val high=points.maxOfOrNull { it.value } ?: 1.0
    val range=maxOf(high-low,if (first.startsWith("TCM_CL")) 0.5 else 100.0)
    val mid=(low+high)/2
    if (points.isEmpty()) {
        Small("Нет замеров за последние 20 с")
        return
    }
    val summary="За 20 секунд от ${displayNumber(low.toString())} до ${displayNumber(high.toString())}"
    Canvas(Modifier.fillMaxWidth().height(88.dp).padding(horizontal=4.dp).semantics { contentDescription=summary }) {
        repeat(4) { i ->
            val y=size.height*i/3
            drawLine(grid,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
        }
        series.forEachIndexed { index,line ->
            val color=if (index==0) primary else secondary
            fun xy(a: Point)=Offset(size.width*(1-(end-a.time)/20000f),
                size.height*(.5f-((a.value-mid)/range*.8).toFloat()))
            val path=Path()
            line.forEachIndexed { i,point ->
                val pos=xy(point)
                if (i==0 || point.time-line[i-1].time>=4000) path.moveTo(pos.x,pos.y)
                else path.lineTo(pos.x,pos.y)
            }
            drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(
                width=if (index==0) 3.dp.toPx() else 2.dp.toPx(),cap=StrokeCap.Round,
                pathEffect=if (index==0) null else dashes()))
            line.lastOrNull()?.let { drawCircle(color,4.dp.toPx(),xy(it)) }
        }
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Small("−20 с")
        Small("мин ${displayNumber(low.toString())}  ·  макс ${displayNumber(high.toString())}")
        Small("0 с")
    }
}

@Composable internal fun Dashboard(p: Panel,time: Long, layout: List<Block>, sensors: Map<String,Sensor>, edit: ()->Unit) {
    fun v(vararg keys: String)=p.value(time,*keys)
    val robot=v("TCM_NEW","TCM_CLTPOSACT","lever")!="—"
    val engine=p.values.any { (key,m) ->
        (key.startsWith("FI_") || obd.values.any { it.key==key }) && (if (p.paused) p.refreshed else time)-m.time<4000
    }
    val rpm=listOf("FI_NE","ECM_rpm","TCM_NEW").maxByOrNull { p.values[it]?.time ?: Long.MIN_VALUE } ?: "ECM_rpm"
    if (layout.any { it.kind=="heat" && it.visible } && !p.testing && !compactText() &&
        LocalConfiguration.current.screenHeightDp>=650 && p.ready) ThermalCard(p,time)
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth().padding(top=12.dp),
            horizontalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            if (!p.replay) Status("ELM",p.elm)
            else if (!p.recording) Text("Ответов: ${p.count}",color=muted,style=MaterialTheme.typography.labelMedium)
            Status("PGM-FI",engine)
            if (p.honda) Status("i-SHIFT",robot)
        }
        if (p.status.isNotBlank()) Small(if (p.replay && p.position.isNotEmpty()) "${p.status} · ${p.position}" else p.status)
        val id=p.vehicle.identity
        if (!p.replay && p.ready && id?.maskedVin!=null && id.model==null)
            Note("VIN не соответствует FK2. Доступен только стандартный OBD-II.")
        if (p.testing) {
            TestResults(p)
            return@Column
        }
        if (!p.ready) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (p.values.isEmpty()) {
                if (p.error.isNotEmpty()) Note(p.error,true)
                return@Column
            }
        }
        if (!p.replay && p.honda && p.ready && !robot && engine && p.values.keys.none { it.startsWith("TCM_") })
            Note("Пока доступны только данные двигателя. Можно записывать их отдельно.")
        if (p.issues>0) Note("Ошибок: ${p.issues}  ·  ${p.error}",true)
        for (block in layout.filter { it.visible }) when (block.kind) {
            "" -> CustomCard(block,sensors,p,time)
            "heat" -> if (compactText() || LocalConfiguration.current.screenHeightDp<650 || !p.ready) ThermalCard(p,time)
            "clutch" -> if (p.honda) Clutch(p,time)
            "engine" -> Engine(p,time,rpm)
            "misfires" -> if (p.honda) MisfirePanel(p,time)
        }
        TextButton(onClick=edit,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Настроить панель") }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable internal fun MisfirePanel(p: Panel,time: Long) {
    Sheet {
        Heading("Пропуски зажигания")
        for (k in listOf("A","B")) {
            Metrics(4) {
                (1..4).forEach { n -> Metric("$k · цил. $n",p.value(time,"FI_NMF${k}CYL$n")) }
            }
        }
        Metrics(2) {
            Metric("Общее поле",p.value(time,"FI_CMFIRE"))
            Metric("Маска",p.value(time,"FI_MFCYL"))
        }
    }
}

@Composable internal fun Disclosure(title: String,detail: String="",content: @Composable ()->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.Button) { open=!open },
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.weight(1f),color=muted,style=MaterialTheme.typography.bodySmall)
        if (detail.isNotEmpty()) Text(detail,style=MaterialTheme.typography.titleMedium)
        Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            if (open) "Свернуть" else "Подробнее",tint=muted)
    }
    if (open) content()
}

internal fun Panel.delta(t: Long): String {
    val cmd=values["TCM_CLTPOSRQ"] ?: return "—"
    val actual=values["TCM_CLTPOSACT"] ?: return "—"
    if (cmd.time!=actual.time || t-cmd.time !in 0L until 4000L) return "—"
    val a=cmd.value.toDoubleOrNull() ?: return "—"
    val b=actual.value.toDoubleOrNull() ?: return "—"
    return "%.2f мм".format(kotlin.math.abs(a-b))
}

@Composable internal fun Clutch(p: Panel,time: Long) {
    fun v(key: String)=p.value(time,key)
    val actual=gear(v("actual_code")) ?: "—"
    val request=gear(v("request_code")) ?: "—"
    val peak=p.plots["TCM_ECLAMT"]?.filter { time-it.time in 0..10000L }
        ?.maxOfOrNull { kotlin.math.abs(it.value) }?.toInt()
    Sheet {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Heading("Сцепление")
            Text(when {
                actual=="—" -> "Рычаг · ${v("lever")}"
                request!="—" && request!=actual -> "Запрос $request"
                else -> "Рычаг · ${v("lever")}"
            },color=mint,style=MaterialTheme.typography.titleMedium)
        }
        Metrics(3) {
            Metric("Передача",actual,color=blue)
            Metric("Скольжение",if (actual=="N") "—" else v("TCM_ECLAMT"),"об/мин")
            Metric("Температура",v("TCM_CLTMP"),"°C")
        }
        val temperature=v("TCM_CLTMP")
        val trend=clutchTrend(p.plots["TCM_CLTMP"].orEmpty(),time)
        when {
            temperature=="—" -> Small("Нет свежих данных о температуре")
            trend==null -> Small("Ждём следующие замеры температуры")
            else -> TemperatureTrend(trend)
        }
        if (actual=="N") Small("На нейтрали скольжение не оценивается")
        else if (peak!=null) Small("Пик скольжения за 10 с · $peak об/мин")
        HorizontalDivider()
        Disclosure("Отклонение привода",p.delta(time)) {
            Metrics(2) {
                Metric("Команда",v("TCM_CLTPOSRQ"),"мм",blue,false)
                Metric("Положение",v("TCM_CLTPOSACT"),"мм",mint,true)
            }
            Chart(p,time,"TCM_CLTPOSRQ","TCM_CLTPOSACT")
            if (!p.replay && p.pairMs!=null) Small("Между ответами 2480 и 2610 · ${p.pairMs} мс")
            Small("24D0 · ${p.rates["24D0"] ?: "—"} Гц · рычаг ${v("lever")} · оценка ${v("gear_estimate")}")
            Small("Запрос $request · факт $actual · коды ${v("request_code")} / ${v("actual_code")}")
            Metrics(2) {
                Metric("Момент",v("TCM_TRQACT"),"Н·м")
                Metric("Питание TCM",v("TCM_VBAMT"),"В")
            }
            MetricLine("Педаль по TCM",v("TCM_APSAMT"),"°")
        }
    }
}

@Composable private fun TemperatureTrend(trend: ClutchTrend) {
    val delta=trend.change
    val seconds=(trend.duration+500)/1000
    val text=when {
        delta>0 -> "↗ +$delta °C"
        delta<0 -> "↘ −${-delta} °C"
        else -> "→ 0 °C"
    }
    val line=when {
        trend.risingFast -> amber()
        delta<0 -> mint
        else -> muted
    }
    val points=trend.points
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1.45f)) {
            Small("Температура за $seconds с")
            Text(text,color=if (trend.risingFast) line else ink,style=MaterialTheme.typography.titleMedium)
        }
        if (points.size>=4) Canvas(Modifier.weight(1f).height(34.dp).padding(4.dp)) {
            val low=points.minOf { it.value }
            val high=points.maxOf { it.value }
            val range=maxOf(28.0,high-low)
            fun xy(point: Point)=Offset(size.width*(point.time-points.first().time)/trend.duration,
                size.height*(.5f-((point.value-(low+high)/2)/range).toFloat()))
            val path=Path()
            points.forEachIndexed { i,point ->
                val pos=xy(point)
                if (i==0) path.moveTo(pos.x,pos.y) else path.lineTo(pos.x,pos.y)
            }
            drawPath(path,line,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),cap=StrokeCap.Round))
            drawCircle(line,3.dp.toPx(),xy(points.last()))
        }
    }
}

@Composable private fun MetricLine(title: String,value: String,unit: String) {
    Small(if (value=="—") "$title · —" else "$title · $value $unit")
}

@Composable private fun FlowRowScope.Throttle(title: String,value: String,color: Color) {
    val number=value.replace(',','.').toFloatOrNull()
    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Small(title)
        Text(if (number==null) "—" else "%.1f°".format(number),color=color,style=MaterialTheme.typography.titleLarge)
        if (number!=null) Box(Modifier.fillMaxWidth().height(5.dp).background(muted.copy(alpha=.15f),CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((number/90f).coerceIn(0f,1f)).background(color,CircleShape))
        }
    }
}

@Composable internal fun Engine(p: Panel,time: Long,rpm: String) {
    fun v(vararg keys: String)=p.value(time,*keys)
    Sheet {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Heading("Двигатель")
            if (p.honda) MetricLine("Впрыск",v("FI_TOUT").replace(',','.').toDoubleOrNull()?.let { "%.2f".format(it) } ?: "—","мс")
        }
        Metrics(2) {
            Metric("Обороты",v(rpm),"об/мин")
            if (p.honda) Metric("Педаль",v("FI_APP"),"%")
            else Metric("Скорость",v("speed_kmh"),"км/ч")
        }
        if (p.honda) {
            Metrics(2) {
                Throttle("Дроссель · запрос",v("FI_THO"),blue)
                Throttle("Факт",v("FI_RELTHW"),mint)
            }
            HorizontalDivider()
            val age=p.values["FI_LAMBDA"]?.let { time-it.time }
            val lambda=v("FI_LAMBDA").replace(',','.').toDoubleOrNull()
            val loop=when (v("FI_FSS")) {
                "CLOSED" -> "Замкнутый контур"
                "OL COND","OL DRV","OL DTC" -> "Открытый контур"
                else -> "Контур неизвестен"
            }
            val mixture=when {
                v("FI_FC")=="ON" || v("FI_FCDEC")=="ON" -> "Отсечка топлива"
                lambda==null || lambda<=0 -> "Смесь · —"
                else -> "λ %.2f   ·   ".format(lambda)+when {
                    lambda<.98 -> "Богаче λ 1"
                    lambda>1.02 -> "Беднее λ 1"
                    else -> "Около λ 1"
                }
            }
            Column {
                Text(mixture,style=MaterialTheme.typography.titleMedium)
                Small(if (age==null) "Нет замера λ" else if (age>=4000) "Было λ ${displayNumber(p.values.getValue("FI_LAMBDA").value)} · ${age/1000} с назад"
                    else "$loop · ${age/1000} с назад")
            }
            Disclosure("График и коррекции") {
                Chart(p,time,rpm,"TCM_ECLAMT")
                Small("Обороты и скольжение · об/мин")
                Metrics(2) {
                    Metric("STFT",v("STFT_pct"),"%")
                    Metric("LTFT",v("LTFT_pct"),"%")
                    Metric("Скорость",v("FI_VSP","speed_kmh"),"км/ч")
                    Metric("Антифриз",v("FI_ECT","ECT_C","TCM_TWAMT"),"°C")
                    Metric("Впуск",v("FI_IAT","IAT_C"),"°C")
                    Metric("Зажигание",v("FI_IG","timing_deg"),"°")
                }
                Small("Сравнение с λ 1 не учитывает цель ЭБУ. При разгоне обогащение может быть штатным.")
            }
        } else {
            Chart(p,time,rpm)
            Metrics(3) {
                Metric("ОЖ",v("ECT_C"),"°C")
                Metric("Дроссель",v("throttle_pct"),"%")
                Metric("Нагрузка",v("load_pct"),"%")
            }
        }
    }
}
