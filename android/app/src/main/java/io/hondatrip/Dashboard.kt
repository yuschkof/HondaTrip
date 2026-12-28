@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import java.math.BigDecimal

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
                contentDescription=Ui.seek
                stateDescription=Ui.progress(elapsed, duration)
            })
    }
    @Composable fun playButton() {
        FilledIconButton(onClick={ TripService.instance?.paused=!p.paused },modifier=Modifier.size(50.dp)) {
            if (p.paused) Icon(Icons.Default.PlayArrow,Ui.resume,Modifier.size(30.dp))
            else {
                val fg=LocalContentColor.current
                Canvas(Modifier.size(20.dp).semantics { contentDescription=Ui.pause }) {
                    for (x in listOf(.18f,.6f)) drawRect(fg,Offset(x*size.width,.1f*size.height),
                        androidx.compose.ui.geometry.Size(.22f*size.width,.8f*size.height))
                }
            }
        }
    }
    @Composable fun speedButton() {
        TextButton(onClick={ TripService.instance?.speed=when(p.speed) { 1->2; 2->3; 3->4; 4->8; else->1 } },
            modifier=Modifier.semantics { contentDescription=Ui.playbackSpeed }) { Text("×${p.speed}") }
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
                    Text(if (p.notes.isEmpty()) Ui.markers else Ui.markersDashboard(p.notes.size))
                }
                Box {
                    IconButton(onClick={menu=true}) { Icon(Icons.Default.MoreVert,Ui.playbackMenu) }
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                        DropdownMenuItem(text={ Text(Ui.jumpToTime) },enabled=seekable,onClick={menu=false;editTime()})
                        DropdownMenuItem(text={ Text(Ui.recordClip) },enabled=!p.seeking && p.count>0,
                            onClick={ menu=false; TripService.instance?.record(true) })
                    }
                }
            }
            timeline(Modifier.fillMaxWidth().padding(horizontal=8.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                MarkButton(false)
                TextButton(onClick={ TripService.instance?.seek(p.elapsedMs-5000) },enabled=seekable) { Text(Ui.backFive) }
                playButton()
                TextButton(onClick={ TripService.instance?.seek(p.elapsedMs+5000) },enabled=seekable) { Text(Ui.forwardFive) }
                speedButton()
            }
        }
        if (!wide) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            playButton()
            Column(Modifier.weight(1f).heightIn(min=48.dp).clickable(enabled=seekable,
                role=Role.Button,onClickLabel=Ui.jumpToExactTime,onClick=::editTime)
                .padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.Center) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if (compact) Ui.progressTwoLines(elapsed, duration) else "$elapsed / $duration",Modifier.weight(1f,fill=false),color=ink,
                        style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
                    if (seekable && !compact) Icon(Icons.Default.Edit,null,Modifier.padding(start=6.dp).size(14.dp),tint=muted)
                }
                if (!short && !compact) Text(when {
                    p.recording -> Ui.seekAfterRecording
                    preview!=null -> Ui.jumpToTime
                    p.paused -> Ui.replayPaused
                    else -> Ui.replay
                },style=MaterialTheme.typography.labelMedium,color=muted)
            }
            if (short && p.durationMs>0 && !p.recording) timeline(Modifier.weight(1.4f))
            if (!short && !compact && seekable && p.marks.isNotEmpty()) {
                TextButton(onClick={TripService.instance?.paused=true; events=true}) { Text(Ui.markers) }
            }
            speedButton()
            if (!p.recording) Box {
                IconButton(onClick={ menu=true }) { Icon(Icons.Default.MoreVert,Ui.playbackMenu) }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    val context=androidx.compose.ui.platform.LocalContext.current
                    DropdownMenuItem(text={Text(Ui.addMarker)},onClick={menu=false; addBookmark(context)})
                    DropdownMenuItem(text={Text(Ui.myMarkers(p.notes.size))},onClick={
                        menu=false; TripService.instance?.paused=true; events=true
                    })
                    DropdownMenuItem(text={ Text(Ui.jumpToTime) },enabled=seekable,
                        onClick={ menu=false; editTime() })
                    if (p.honda) DropdownMenuItem(text={Text(when {
                        p.indexing -> Ui.findingShifts
                        p.indexFailed -> Ui.markersUnavailable
                        p.marks.isEmpty() -> Ui.noGearChanges
                        else -> Ui.shifts(p.marks.size)
                    })},enabled=seekable && p.marks.isNotEmpty(),onClick={
                        menu=false;TripService.instance?.paused=true;events=true
                    })
                    for (delta in listOf(-5,5)) DropdownMenuItem(text={Text(if (delta<0) Ui.back5S else Ui.forward5S)},
                        enabled=seekable,onClick={menu=false; TripService.instance?.seek(p.elapsedMs+delta*1000)})
                    DropdownMenuItem(text={ Text(Ui.recordClip) },enabled=!p.seeking && p.count>0,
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
    if (events) AlertDialog(onDismissRequest={events=false},title={Text(Ui.tripMarkers)},text={
        LazyColumn(Modifier.heightIn(max=400.dp)) {
            items(p.notes) { ms ->
                TextButton(onClick={events=false; TripService.instance?.seek(ms)}) { Text(Ui.myMarker(replayClock(ms))) }
            }
            item {
                if (p.notes.isEmpty()) Small(Ui.tapTheBookmarkToSaveThis)
                if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (p.indexFailed) Small(Ui.couldnTReadGearChanges)
                if (p.marks.isNotEmpty()) Text(Ui.shifts(p.marks.size),style=MaterialTheme.typography.titleMedium)
            }
            items(p.marks) { mark ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(modifier=Modifier.weight(1f),onClick={events=false; TripService.instance?.seek(mark.ms)}) {
                        Text("${replayClock(mark.ms)}   ${mark.from} → ${mark.to}")
                    }
                    TextButton(onClick={events=false; TripService.instance?.seek(mark.ms-5000)}) { Text(Ui.backFive) }
                }
            }
        }
    },confirmButton={TextButton(onClick={events=false}) { Text(Ui.close) }})
}

@Composable private fun SeekDialog(current: Long,duration: Long,close: (Long?)->Unit) {
    val longTrip=duration>=3600000
    var hours by rememberSaveable { mutableStateOf((current/3600000).toString()) }
    var minutes by rememberSaveable { mutableStateOf((current/60000%60).toString()) }
    var seconds by rememberSaveable { mutableStateOf((current/1000%60).toString().padStart(2,'0')) }
    val target=parseReplayTime("$hours:$minutes:$seconds")?.takeIf { it<=duration }
    val numeric=KeyboardOptions(keyboardType=KeyboardType.Number)
    AlertDialog(onDismissRequest={close(null)},title={ Text(Ui.jumpToTime) },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Small(Ui.fromStartUpTo(replayClock(duration)))
            if (longTrip) OutlinedTextField(hours,{ if (it.length<=4 && it.all(Char::isDigit)) hours=it },
                Modifier.fillMaxWidth(),label={ Text(Ui.hours) },singleLine=true,keyboardOptions=numeric)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(minutes,{ if (it.length<=2 && it.all(Char::isDigit)) minutes=it },
                    Modifier.weight(1f),label={ Text(Ui.min) },singleLine=true,keyboardOptions=numeric)
                OutlinedTextField(seconds,{ if (it.length<=2 && it.all(Char::isDigit)) seconds=it },
                    Modifier.weight(1f),label={ Text(Ui.sec) },singleLine=true,keyboardOptions=numeric)
            }
            if (target==null) Text(Ui.enterATimeWithinTheRecording,color=accent)
        }
    },confirmButton={ TextButton(enabled=target!=null,onClick={close(target)}) { Text(Ui.go) } },
        dismissButton={ TextButton(onClick={close(null)}) { Text(Ui.cancel) } })
}

private fun addBookmark(context: android.content.Context) {
    val ok=TripService.instance?.bookmark()==true
    android.widget.Toast.makeText(context,if (ok) Ui.markerSaved else Ui.waitForTheFirstSample,android.widget.Toast.LENGTH_SHORT).show()
}

@Composable private fun MarkButton(text: Boolean,modifier: Modifier=Modifier) {
    val context=androidx.compose.ui.platform.LocalContext.current
    @Composable fun symbol() {
        val color=LocalContentColor.current
        Canvas(Modifier.size(20.dp).semantics { if (!text) contentDescription=Ui.addMarker }) {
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
        Text(if (compactText()) Ui.marker else Ui.addMarker)
    } else IconButton(onClick={addBookmark(context)}) { symbol() }
}

@Composable fun RecordBar(p: Panel) {
    val compact=compactText()
    if (p.recording && !p.replay) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick={TripService.instance?.record(false)},modifier=Modifier.heightIn(min=52.dp),
                shape=MaterialTheme.shapes.medium) { Text(Ui.stop) }
            MarkButton(true,Modifier.weight(1f))
        }
        return
    }
    Row(Modifier.fillMaxWidth().background(sheet).padding(horizontal=16.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (p.recording) Text("%02d:%02d:%02d".format(uiLocale,p.seconds/3600,p.seconds/60%60,p.seconds%60),
                color=accent,style=MaterialTheme.typography.titleMedium)
            if (!compact || !p.recording) Small(Ui.repliesDashboard(p.count))
        }
        val action=if (p.recording) Ui.stopDashboard else Ui.record
        Button(onClick={ TripService.instance?.record(!p.recording) },enabled=!p.seeking,
            colors=if (p.recording) ButtonDefaults.buttonColors(containerColor=accent,
                contentColor=MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
            shape=MaterialTheme.shapes.medium,contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp),
            modifier=Modifier.heightIn(min=48.dp)) {
            Box(Modifier.size(12.dp).background(LocalContentColor.current,if(p.recording) RoundedCornerShape(2.dp) else CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(if (p.recording && (compact || p.replay)) Ui.stop else action)
        }
    }
}

private fun Panel.recent(t: Long,key: String)=values[key]?.takeIf {
    (if (paused) refreshed else t)-it.time in 0L until 4000L
}

internal fun Panel.value(t: Long,vararg keys: String): String {
    val s=keys.firstNotNullOfOrNull { recent(t,it)?.value } ?: return "—"
    return if (s=="transition") Ui.shifting else displayNumber(s)
}

@Composable private fun Status(name: String,ok: Boolean) {
    Row(Modifier.semantics(mergeDescendants=true) {
        stateDescription=if (ok) Ui.available else Ui.noData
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
        Small(Ui.noSamplesInTheLast20)
        return
    }
    val summary=Ui.rangeOver20STo(displayNumber(low.toString()), displayNumber(high.toString()))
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
        Small(Ui.backTwenty)
        Small(Ui.minMax(displayNumber(low.toString()), displayNumber(high.toString())))
        Small(Ui.value0S)
    }
}

@Composable internal fun Dashboard(p: Panel,time: Long, layout: List<Block>, sensors: Map<String,Sensor>, edit: ()->Unit) {
    fun v(vararg keys: String)=p.value(time,*keys)
    val robot=v("TCM_NEW","TCM_CLTPOSACT","lever")!="—"
    val engine=p.values.any { (key,m) ->
        (key.startsWith("FI_") || obd.values.any { it.key==key }) && (if (p.paused) p.refreshed else time)-m.time<4000
    }
    val rpm=p.rpmKey()
    if (layout.any { it.kind=="heat" && it.visible } && !p.testing && !compactText() &&
        LocalConfiguration.current.screenHeightDp>=650 && p.ready) ThermalCard(p,time)
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        FlowRow(Modifier.fillMaxWidth().padding(top=12.dp),
            horizontalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterHorizontally),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            if (!p.replay) Status("ELM",p.elm)
            else if (!p.recording) Text(Ui.repliesDashboard(p.count),color=muted,style=MaterialTheme.typography.labelMedium)
            Status("PGM-FI",engine)
            if (p.honda) Status("i-SHIFT",robot)
        }
        if (p.displayStatus.isNotBlank()) Small(if (p.replay && p.position.isNotEmpty()) "${p.displayStatus} · ${p.position}" else p.displayStatus)
        val id=p.vehicle.identity
        if (!p.replay && p.ready && id?.maskedVin!=null && id.model==null)
            Note(Ui.vinDoesnTMatchFk2Only)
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
            Note(Ui.onlyEngineDataIsAvailableYou)
        if (p.issues>0) Note(Ui.errors(p.issues, p.error),true)
        IShiftWarnings(p,time)
        for (block in layout.filter { it.visible }) when (block.kind) {
            "" -> CustomCard(block,sensors,p,time)
            "heat" -> if (compactText() || LocalConfiguration.current.screenHeightDp<650 || !p.ready) ThermalCard(p,time)
            "clutch" -> if (p.honda) Clutch(p,time)
            "engine" -> Engine(p,time,rpm)
            "misfires" -> if (p.honda) MisfirePanel(p,time)
        }
        TextButton(onClick=edit,modifier=Modifier.align(Alignment.CenterHorizontally)) { Text(Ui.editDashboard) }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable internal fun MisfirePanel(p: Panel,time: Long) {
    Sheet {
        Heading(Ui.misfiresCivicPanel)
        for (k in listOf("A","B")) {
            Metrics(4) {
                (1..4).forEach { n -> Metric(Ui.cylinderEvent(k, n),p.value(time,"FI_NMF${k}CYL$n")) }
            }
        }
        Metrics(2) {
            Metric(Ui.combinedField,p.value(time,"FI_CMFIRE"))
            Metric(Ui.mask,p.value(time,"FI_MFCYL"))
        }
    }
}

internal fun Modifier.disclosure(expanded: Boolean, action: ()->Unit) =
    semantics { stateDescription=if (expanded) Ui.expandedState else Ui.collapsedState }
        .clickable(role=Role.Button,onClickLabel=if (expanded) Ui.collapse else Ui.expand,onClick=action)

@Composable internal fun Chevron(expanded: Boolean?=null) {
    Icon(if (expanded==true) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
        null,Modifier.size(22.dp),tint=if (expanded==true) blue else muted)
}

@Composable internal fun Disclosure(title: String,detail: String="",content: @Composable ()->Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).disclosure(open) { open=!open },
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.weight(1f),color=muted,style=MaterialTheme.typography.bodySmall)
        if (detail.isNotEmpty()) Text(detail,style=MaterialTheme.typography.titleMedium)
        Chevron(open)
    }
    if (open) content()
}

internal fun Panel.rpmKey()=listOf("FI_NE","ECM_rpm","TCM_NEW").maxBy { values[it]?.time ?: Long.MIN_VALUE }

private fun Panel.actuatorDelta(t: Long): BigDecimal? {
    val cmd=recent(t,"TCM_CLTPOSRQ") ?: return null
    val actual=values["TCM_CLTPOSACT"] ?: return null
    if (cmd.time!=actual.time) return null
    val a=cmd.value.toBigDecimalOrNull() ?: return null
    val b=actual.value.toBigDecimalOrNull() ?: return null
    return (a-b).abs()
}

internal fun Panel.delta(t: Long)=actuatorDelta(t)?.let { Ui.millimetres.format(uiLocale,it) } ?: "—"

internal fun Panel.iShiftWarnings(t: Long): List<String> = buildList {
    recent(t,"TCM_CLTMP")?.value?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { temp ->
        when {
            temp>=400 -> add(Ui.criticalClutchOverheat)
            temp>=300 -> add(Ui.clutchOverheat)
            temp>=250 -> add(Ui.adaptationPaused)
            temp>=240 -> add(Ui.hotFade)
        }
    }
    val delta=actuatorDelta(t)
    if (delta!=null && delta>BigDecimal("0.50")) add(Ui.actuatorMismatch)
    val supply=recent(t,"TCM_VBAMT") ?: return@buildList
    val volts=supply.value.toBigDecimalOrNull() ?: return@buildList
    val rpm=recent(t,rpmKey())?.value?.toDoubleOrNull()
    if (volts<12.toBigDecimal() && rpm!=null && rpm.isFinite() && rpm>=fk2Heat.runningRpm) add(Ui.lowTcmSupply)
    val engine=recent(t,"FI_VB") ?: return@buildList
    if (kotlin.math.abs(engine.time-supply.time)>500L) return@buildList
    val engineVolts=engine.value.toBigDecimalOrNull() ?: return@buildList
    if (engineVolts-volts>BigDecimal.ONE) add(Ui.tcmVoltageDrop)
}

@Composable internal fun IShiftWarnings(p: Panel,time: Long) {
    val warnings=p.iShiftWarnings(time)
    if (warnings.isNotEmpty()) Note(warnings.joinToString("\n"),problem=true)
}

@Composable internal fun Clutch(p: Panel,time: Long) {
    fun v(key: String)=p.value(time,key)
    val actual=gear(v("actual_code")) ?: "—"
    val request=gear(v("request_code")) ?: "—"
    val peak=p.plots["TCM_ECLAMT"]?.filter { time-it.time in 0..10000L }
        ?.maxOfOrNull { kotlin.math.abs(it.value) }?.toInt()
    Sheet {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Heading(Ui.clutch)
            Text(when {
                actual=="—" -> Ui.selector(v("lever"))
                request!="—" && request!=actual -> Ui.requested(request)
                else -> Ui.selector(v("lever"))
            },color=mint,style=MaterialTheme.typography.titleMedium)
        }
        Metrics(3) {
            Metric(Ui.gear,actual,color=blue)
            Metric(Ui.slip,if (actual=="N") "—" else v("TCM_ECLAMT"),Ui.rpm)
            Metric(Ui.temperature,v("TCM_CLTMP"),"°C")
        }
        val temperature=v("TCM_CLTMP")
        val trend=clutchTrend(p.plots["TCM_CLTMP"].orEmpty(),time)
        when {
            temperature=="—" -> Small(Ui.noRecentTemperatureData)
            trend==null -> Small(Ui.waitingForMoreTemperatureSamples)
            else -> TemperatureTrend(trend)
        }
        if (actual=="N") Small(Ui.slipIsnTEvaluatedInNeutral)
        else if (peak!=null) Small(Ui.peakSlipOver10SRpm(peak))
        HorizontalDivider()
        Disclosure(Ui.actuatorDeviation,p.delta(time)) {
            ActuatorDetails(p,time)
        }
    }
}

@Composable internal fun ActuatorDetails(p: Panel,time: Long) {
    fun v(key: String)=p.value(time,key)
    val actual=gear(v("actual_code")) ?: "—"
    val request=gear(v("request_code")) ?: "—"
    Metrics(2) {
        Metric(Ui.command,v("TCM_CLTPOSRQ"),Ui.mm,blue,false)
        Metric(Ui.position,v("TCM_CLTPOSACT"),Ui.mm,mint,true)
    }
    Chart(p,time,"TCM_CLTPOSRQ","TCM_CLTPOSACT")
    if (!p.replay && p.pairMs!=null) Small(Ui.timeBetween2480And2610Replies(p.pairMs))
    Small(Ui.value24D0HzSelectorEstimate(p.rate("24D0") ?: "—", v("lever"), v("gear_estimate")))
    Small(Ui.requestedActualCodes(request, actual, v("request_code"), v("actual_code")))
    Metrics(2) {
        Metric(Ui.torque,v("TCM_TRQACT"),Ui.nM)
        Metric(Ui.tcmSupply,v("TCM_VBAMT"),Ui.v)
    }
    MetricLine(Ui.pedalViaTcm,v("TCM_APSAMT"),"%")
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
            Small(Ui.temperatureOverS(seconds))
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
        Text(if (number==null) "—" else "%.1f°".format(uiLocale,number),color=color,style=MaterialTheme.typography.titleLarge)
        if (number!=null) Box(Modifier.fillMaxWidth().height(5.dp).background(muted.copy(alpha=.15f),CircleShape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((number/90f).coerceIn(0f,1f)).background(color,CircleShape))
        }
    }
}

@Composable private fun MixtureReading(p: Panel,time: Long) {
    fun v(key: String)=p.value(time,key)
    val age=p.values["FI_LAMBDA"]?.let { time-it.time }
    val lambda=v("FI_LAMBDA").replace(',','.').toDoubleOrNull()
    val loop=when (v("FI_FSS")) {
        "CLOSED" -> Ui.closedLoop
        "OL COND","OL DRV","OL DTC" -> Ui.openLoop
        else -> Ui.loopStatusUnknown
    }
    val mixture=when {
        v("FI_FC")=="ON" || v("FI_FCDEC")=="ON" -> Ui.fuelCutDashboard
        lambda==null || lambda<=0 -> Ui.mixtureDashboard
        else -> "λ %.2f   ·   ".format(uiLocale,lambda)+when {
            lambda<.98 -> Ui.richVs1
            lambda>1.02 -> Ui.leanVs1
            else -> Ui.near1
        }
    }
    Column {
        Text(mixture,style=MaterialTheme.typography.titleMedium)
        Small(if (age==null) Ui.noReading else if (age>=4000) Ui.lastLambda(displayNumber(p.values.getValue("FI_LAMBDA").value), age/1000)
            else Ui.agedValue(loop, age/1000))
    }
}

@Composable internal fun FuelDetails(p: Panel,time: Long) {
    MixtureReading(p,time)
    Metrics(2) {
        FuelTrims(p,time)
    }
    Small(Ui.comparisonWith1IgnoresTheEcu)
}

// FK2 reports multipliers. Only standard OBD reports trim percentages.
@Composable private fun FlowRowScope.FuelTrims(p: Panel,time: Long) {
    fun trim(factor: String, percent: String): String {
        val value=p.value(time,factor)
        if (value!="—") return "× $value"
        val fallback=p.value(time,percent)
        return if (fallback=="—") fallback else "$fallback %"
    }
    Metric(Ui.shortTermTrim,trim("FI_KLAF","STFT_pct"))
    Metric(Ui.longTermTrim,trim("FI_KLAFAVE","LTFT_pct"))
}

@Composable internal fun EngineDetails(p: Panel,time: Long,rpm: String) {
    fun v(vararg keys: String)=p.value(time,*keys)
    Metrics(2) {
        Throttle(Ui.throttleTarget,v("FI_THO"),blue)
        Throttle(Ui.actual,v("FI_RELTHW"),mint)
        Metric(Ui.speed,v("FI_VSP","speed_kmh"),Ui.kmH)
        Metric(Ui.ignition,v("FI_IG","timing_deg"),"°")
        Metric(Ui.intake,v("FI_IAT","IAT_C"),"°C")
        Metric(Ui.injection,v("FI_TOUT"),Ui.ms)
    }
    Chart(p,time,rpm,"TCM_ECLAMT")
    Small(Ui.engineSpeedAndSlipRpm)
}

@Composable internal fun Engine(p: Panel,time: Long,rpm: String) {
    fun v(vararg keys: String)=p.value(time,*keys)
    Sheet {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Heading(Ui.engine)
            if (p.honda) MetricLine(Ui.injection,v("FI_TOUT").replace(',','.').toDoubleOrNull()?.let { "%.2f".format(uiLocale,it) } ?: "—",Ui.ms)
        }
        Metrics(2) {
            Metric(Ui.engineSpeed,v(rpm),Ui.rpm)
            if (p.honda) Metric(Ui.pedal,v("FI_APP"),"%")
            else Metric(Ui.speed,v("speed_kmh"),Ui.kmH)
        }
        if (p.honda) {
            Metrics(2) {
                Throttle(Ui.throttleTarget,v("FI_THO"),blue)
                Throttle(Ui.actual,v("FI_RELTHW"),mint)
            }
            HorizontalDivider()
            MixtureReading(p,time)
            Disclosure(Ui.graphAndFuelTrims) {
                Chart(p,time,rpm,"TCM_ECLAMT")
                Small(Ui.engineSpeedAndSlipRpm)
                Metrics(2) {
                    FuelTrims(p,time)
                    Metric(Ui.speed,v("FI_VSP","speed_kmh"),Ui.kmH)
                    Metric(Ui.coolant,v("FI_ECT","ECT_C","TCM_TWAMT"),"°C")
                    Metric(Ui.intake,v("FI_IAT","IAT_C"),"°C")
                    Metric(Ui.ignition,v("FI_IG","timing_deg"),"°")
                }
                Small(Ui.comparisonWith1IgnoresTheEcu)
            }
        } else {
            Chart(p,time,rpm)
            Metrics(3) {
                Metric(Ui.ect,v("ECT_C"),"°C")
                Metric(Ui.throttle,v("throttle_pct"),"%")
                Metric(Ui.load,v("load_pct"),"%")
            }
        }
    }
}
