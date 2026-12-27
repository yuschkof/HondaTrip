package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun numberText(value: Double) = displayNumber(value.toString()).removeSuffix(",0")

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ParameterSheet(sensor: Sensor, help: ParameterHelp?, p: Panel, time: Long, close: ()->Unit) {
    val f=sensor.field
    val meter=p.values[f.key]
    val age=meter?.let { (time-it.time).coerceAtLeast(0) }
    val unit=sensor.unit.takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
    ModalBottomSheet(onDismissRequest=close,containerColor=sheet,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp)
            .padding(bottom=26.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(sensor.title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                IconButton(onClick=close) { Icon(Icons.Default.Close,"Закрыть карточку") }
            }
            if (meter!=null) {
                Column {
                    Text(sensorValue(meter.value)+unit,style=MaterialTheme.typography.headlineMedium,
                        color=if (age!!>=4000) muted else blue,fontWeight=FontWeight.Bold)
                    Small((if (p.replay) "В записи" else "Измерение")+
                        if (age<1000) " · только что" else " · ${age/1000} с назад")
                }
            } else Small(if (p.active) "Нет показания" else "Справка без подключения")
            p.failures[f.group]?.let { Note(it,true) }
            Text(help?.text ?: f.label,style=MaterialTheme.typography.bodyLarge)
            val related=when(f.key) {
                "TCM_CLTMP" -> "P19E6 · выше 300 °C     P2787 · выше 400 °C"
                "TCM_TPLONG","TCM_TPMEDIUM","TCM_TPSHORT" -> "P19FE · выход точки контакта за диапазон"
                "TCM_FRCOEFGA","TCM_FRCOEF1A","TCM_FRCOEF2A","TCM_FRCOEF3A" -> "P19FF · выход коэффициента за диапазон"
                else -> null
            }
            if (related!=null) Small("Связанные коды по справке HDS\n$related")
            if (help!=null && (help.min!=null || help.max!=null))
                ReferenceRange(help,meter?.value?.toDoubleOrNull(),unit)
            if (listOf("TCM_SFTPOSGR","TCM_SLCTPOSGR","TCM_ENDPOSGR","TCM_GTWDTG","TCM_SYNCPOS").any(f.key::startsWith))
                GearDiagram(f.key.last().toString())
            if (f.key.startsWith("TCM_NWHL")) WheelGrid(p,time,f.key)
            HorizontalDivider()
            Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Small("${f.key}  ·  ${f.group}")
                val rate=p.rates[f.group]?.takeUnless { it=="—" }
                val interval=p.intervals[f.group]
                if (rate!=null || interval!=null) Small(listOfNotNull(rate?.let { "$it Гц" },
                    interval?.let { "Интервал $it мс" }).joinToString("  ·  "))
                if (help!=null && help.source!="OBD-II") Small("По HDS 3.104.024 · ${help.source}")
            }
        }
    }
}

@Composable internal fun ReferenceRange(help: ParameterHelp, reading: Double?, unit: String) {
    val lo=help.min
    val hi=help.max
    val outside=reading!=null && (lo!=null && reading<lo || hi!=null && reading>hi)
    val label=when {
        hi!=null && lo!=null -> "${numberText(lo)} – ${numberText(hi)}"
        lo!=null -> "от ${numberText(lo)}"
        hi!=null -> "до ${numberText(hi)}"
        else -> return
    }
    Column {
        Text("Ориентир HDS · $label$unit",style=MaterialTheme.typography.titleMedium)
        if (lo!=null && hi!=null && hi>lo && reading!=null) {
            val color=if (outside) amber() else blue
            val track=MaterialTheme.colorScheme.surfaceVariant
            val zone=mint
            Canvas(Modifier.fillMaxWidth().height(32.dp).padding(horizontal=7.dp)) {
                val width=size.width
                drawLine(track,Offset(0f,center.y),Offset(width,center.y),6.dp.toPx(),StrokeCap.Round)
                drawLine(zone,Offset(width*.1f,center.y),Offset(width*.9f,center.y),6.dp.toPx(),StrokeCap.Round)
                val x=(.1+.8*(reading-lo)/(hi-lo)).coerceIn(0.0,1.0).toFloat()
                drawCircle(color,7.dp.toPx(),Offset(x*width,center.y))
            }
        }
        if (outside) Text("Последний замер за пределами ориентира",color=amber())
    }
}

@Composable private fun GearDiagram(selected: String) {
    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.fillMaxWidth()) {
        Small("Схема рядов · передача $selected")
        listOf(listOf("1","3","5",""),listOf("2","4","6","R")).forEachIndexed { i,row ->
            if (i==1) {
                val stroke=muted
                Canvas(Modifier.widthIn(max=280.dp).fillMaxWidth().height(32.dp)) {
                    val d=size.width/8
                    drawLine(stroke,Offset(d,center.y),Offset(7*d,center.y),2.dp.toPx())
                    repeat(4) { k ->
                        val x=(2*k+1)*d
                        drawLine(stroke,Offset(x,if (k==3) center.y else 0f),Offset(x,size.height),2.dp.toPx())
                    }
                }
            }
            Row(Modifier.widthIn(max=280.dp).fillMaxWidth()) {
                row.forEach {
                    Box(Modifier.weight(1f).padding(3.dp).background(if (it==selected) blue else sheet,MaterialTheme.shapes.small)
                        .padding(vertical=5.dp),contentAlignment=Alignment.Center) {
                        Text(it,color=if (it==selected) MaterialTheme.colorScheme.onPrimary else ink,
                            style=MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
