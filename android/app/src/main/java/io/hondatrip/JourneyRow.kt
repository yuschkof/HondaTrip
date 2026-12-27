package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val tripDate=DateTimeFormatter.ofPattern("d MMMM yyyy",Locale.forLanguageTag("ru"))
private val tripTime=DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable internal fun JourneyRow(file: File,decoder: Decoder,library: TripLibrary,log: Boolean,first: Boolean,
    enabled: Boolean,favorite: Boolean,star: () -> Unit,play: (Long)->Unit,save: ()->Unit) {
    val name=file.name
    var menu by remember { mutableStateOf(false) }
    val span by produceState<Result<TripSpan>?>(null,name) {
        if (!log) value=withContext(Dispatchers.IO) { runCatching { tripSpan(file) } }
    }
    val trip=span?.getOrNull()
    val preview by produceState<List<Point>?>(null,name,first,trip) {
        value=if (first && trip!=null && !name.startsWith("OBD-")) withContext(Dispatchers.IO) {
            runCatching { temperatureProfile(file,trip,decoder) { isActive } }.getOrDefault(emptyList())
        } else emptyList()
    }
    val start=(trip?.start ?: Instant.ofEpochMilli(file.lastModified())).atZone(ZoneId.systemDefault())
    val end=trip?.let { start.plus(Duration.ofMillis(it.duration)) }
    val resume=if (!log && enabled) library.position(name).takeIf { it in 1 until (trip?.duration ?: 0) } ?: 0 else 0
    val notes=remember(name,enabled) { library.notes(name) }
    val showChart=first && !preview.isNullOrEmpty()
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled=enabled && trip!=null) {play(resume)}) {
                Small(tripDate.format(start))
                Text(if (end==null) tripTime.format(start) else "${tripTime.format(start)} – ${tripTime.format(end)}",
                    style=if (first) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            }
            if (favorite) Icon(Icons.Default.Star,"В избранном",tint=blue)
            Box {
                IconButton(onClick={menu=true}) { Icon(Icons.Default.MoreVert,"Действия с записью") }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    if (!log) {
                        DropdownMenuItem(text={Text("С начала")},enabled=enabled && trip!=null,onClick={menu=false;play(0)})
                        DropdownMenuItem(text={Text(if (favorite) "Убрать из избранного" else "В избранное")},onClick={menu=false;star()})
                    }
                    DropdownMenuItem(text={Text("Экспорт CSV")},onClick={menu=false;save()})
                }
            }
        }
        Small(listOfNotNull(trip?.let {replayClock(it.duration)},name.substringBefore('-'),
            if (notes.isNotEmpty()) "Меток  ${notes.size}" else null,
            if (log) "${file.length()/1024} КБ" else null,if ("recovered" in name) "Восстановлено" else null).joinToString("  ·  "))
        if (!log && span==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (span?.isFailure==true) Note("Не удалось прочитать запись. Экспорт CSV доступен в меню.",true)
        if (showChart && trip!=null) {
            val points=preview.orEmpty()
            Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Small("Сцепление")
                Text("Макс. ${points.maxOf { it.value }.toInt()} °C",style=MaterialTheme.typography.labelLarge)
            }
            TraceLine(points,Modifier.fillMaxWidth().height(78.dp).padding(5.dp),0,trip.duration,
                maxGap=maxOf(4000,trip.duration/80))
        }
        if (first && !log) Button(onClick={play(resume)},enabled=enabled && trip!=null,
            shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
            Icon(Icons.Default.PlayArrow,null)
            Spacer(Modifier.width(8.dp))
            Text(if (resume>0) "Продолжить с ${replayClock(resume)}" else "Смотреть поездку")
        } else if (log || resume>0) TextButton(enabled=log || enabled,onClick={ if (log) save() else play(resume) }) {
            Text(if (log) "Экспорт CSV" else "Продолжить с ${replayClock(resume)}")
        }
        HorizontalDivider(Modifier.padding(top=6.dp))
    }
}
