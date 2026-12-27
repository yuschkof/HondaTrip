package io.hondatrip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable internal fun EquipmentPage(section: String,p: Panel,time: Long,openSensor: (String)->Unit) {
    val groups=when (section) {
        "cruise" -> listOf("2490","2664")
        "electric" -> listOf("2610","2661")
        "climate" -> listOf("2610","2613","2661")
        else -> return
    }
    when {
        p.seeking -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Small("Переход к выбранному моменту…")
            return
        }
        p.ready && !p.honda && !p.replay -> Note("Для этих показаний выбери профиль FK2 при подключении.")
        p.ready -> groups.forEach { group ->
            p.failures[group]?.let { Note("Нет данных группы $group · $it",true) }
        }
    }
    @Composable fun reading(key: String,group: String,title: String,unit: String="",details: Boolean=true) {
        val sample=p.equipmentReading(key,group,time)
        val label=when (val raw=sample?.raw) {
            null -> "—"
            "HIGH" -> "Высокий"
            "LOW" -> "Низкий"
            else -> {
                val numeric=raw.toDoubleOrNull()
                val value=if (unit=="%" && numeric!=null) numberText(kotlin.math.round(numeric*10)/10)
                    else sensorValue(raw)
                value+if (unit.isEmpty()) "" else " $unit"
            }
        }
        val stacked=compactText() || label.length>12
        val action=if (details) Modifier.clickable(onClickLabel="Открыть параметр") { openSensor(key) }
            else Modifier
        Row(Modifier.fillMaxWidth().then(action).heightIn(min=48.dp).padding(vertical=5.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            val color=if (sample==null || sample.stale) muted else ink
            Column(Modifier.weight(1f)) {
                Text(title)
                if (stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=color)
                if (sample?.stale==true) Small(sample.ageText)
            }
            if (!stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=color)
            if (details) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
        }
        HorizontalDivider()
    }
    when (section) {
        "cruise" -> {
            val mode=p.equipmentReading("TCM_CRSACT","2490",time)
            val status=when (mode?.raw) {
                "Active" -> "Круиз активен"
                "Inactive" -> "Круиз неактивен"
                else -> "Нет статуса круиза"
            }
            EquipmentSummary("По данным i-SHIFT",status,mode) { openSensor("TCM_CRSACT") }
            CruiseHistoryList(p,time)
            EquipmentTitle("Кнопки и педаль тормоза")
            reading("FI_CRMSW","2664","Главный выключатель")
            reading("FI_CRPL","2664","Индикатор круиза")
            reading("FI_CRSETSW","2664","Кнопка SET")
            reading("FI_CRRESSW","2664","Кнопка RES")
            reading("FI_CRCANCELSW","2664","Кнопка CANCEL")
            reading("FI_BKSW","2664","Выключатель тормоза")
            reading("FI_BKPD","2664","Выключатель тормоза B")
        }
        "electric" -> {
            val voltage=p.equipmentReading("FI_VB","2610",time)
            EquipmentSummary("Питание ЭБУ",voltage?.let { sensorValue(it.raw)+" В" } ?: "Нет замера",
                voltage) { openSensor("FI_VB") }
            EquipmentTitle("Генератор")
            reading("FI_ACGF","2610","Нагрузка генератора","%")
            reading("FI_ACGC","2661","Команда генератору")
            reading("FI_ACGL","2661","Уровень сигнала L")
            Small("Команда задаёт режим зарядки. Напряжение на входе ЭБУ может отличаться.")
            EquipmentTitle("Потребители")
            reading("FI_ELOAD","2661","Нагрузка по ELD","А")
            reading("FI_ELD","2661","Напряжение датчика ELD","В")
            reading("FI_IEPSLD","2661","Ток электроусилителя","А",details=false)
            reading("FI_FANC","2661","Команда вентилятора",details=false)
            Small("Ток усилителя и команда вентилятора определены предварительно.")
        }
        "climate" -> {
            val request=p.equipmentReading("FI_ACS","2610",time)
            val clutch=p.equipmentReading("FI_ACC","2610",time)
            EquipmentSummary("Управление компрессором",climateStatus(request,clutch),
                request?.takeIf { it.ageMs==clutch?.ageMs })
            reading("FI_ACS","2610","Запрос кондиционера")
            reading("FI_ACC","2610","Команда муфте")
            Small("При переключении сигналы могут расходиться. По команде нельзя проверить вращение компрессора.")
            EquipmentTitle("Контур охлаждения")
            reading("FI_ACRP","2613","Давление хладагента","МПа")
            reading("FI_ACRPS","2613","Напряжение датчика","В",details=false)
            reading("FI_FANC","2661","Команда вентилятора",details=false)
            Small("Давление, команда вентилятора и запрос обновляются в разное время. Сверяй возраст замеров.")
        }
    }
}

@Composable private fun EquipmentTitle(title: String) {
    Text(title,Modifier.padding(top=8.dp).semantics { heading() },
        style=MaterialTheme.typography.titleMedium,color=blue)
}

@Composable private fun EquipmentSummary(title: String,value: String,sample: EquipmentReading?,
                                          open: (()->Unit)?=null) {
    val action=if (open!=null) Modifier.clickable(onClickLabel="Открыть параметр",onClick=open) else Modifier
    Surface(shape=MaterialTheme.shapes.large,color=sheet) {
        Row(Modifier.fillMaxWidth().then(action).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Small(title)
                Text(value,style=MaterialTheme.typography.headlineSmall,
                    color=if (sample==null || sample.stale) muted else ink)
                if (sample!=null) Small(if (sample.stale) "Последний замер · ${sample.ageText}" else sample.ageText)
            }
            if (open!=null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
        }
    }
}

@Composable private fun CruiseHistoryList(p: Panel,time: Long) {
    EquipmentTitle("История отмен")
    val history=p.cruiseHistory(time)
    when {
        history==null -> Small(when {
            p.replay -> "В этой точке записи история недоступна."
            p.ready && p.honda -> "Пока нет данных о последних отменах."
            else -> "ЭБУ хранит до десяти последних причин отмены."
        })
        history.slots.all { it=="0" } -> Small("В памяти ЭБУ нет записей об отменах.")
        else -> {
            Small("Сверху последняя причина. Номера показывают порядок в памяти ЭБУ. Время отмены неизвестно.")
            Surface(shape=MaterialTheme.shapes.large,color=sheet) {
                Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp)) {
                    history.slots.forEachIndexed { i,raw ->
                        if (i>0 && history.slots[i-1]==raw) return@forEachIndexed
                        val end=(i+1 until history.slots.size).firstOrNull { history.slots[it]!=raw } ?: history.slots.size
                        if (i>0) HorizontalDivider(Modifier.padding(start=36.dp))
                        Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) {}.heightIn(min=44.dp)
                            .padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(if (end==i+1) end.toString() else "${i+1}–$end",Modifier.widthIn(min=36.dp),
                                style=MaterialTheme.typography.labelLarge,color=if (i==0) blue else muted)
                            Text(cancellationReason(raw),Modifier.weight(1f),
                                style=if (i==0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                                color=if (raw==null || raw=="0") muted else ink)
                        }
                    }
                }
            }
        }
    }
    if (history!=null && history.ageMs>=4_000) Small("История получена ${history.ageMs/1000} с назад.")
}
