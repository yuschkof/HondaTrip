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
            Small(Ui.seeking)
            return
        }
        p.ready && !p.honda && !p.replay -> Note(Ui.selectTheFk2ProfileWhenConnecting)
        p.ready -> groups.forEach { group ->
            p.failures[group]?.let { Note(Ui.noDataForGroup(group, it),true) }
        }
    }
    @Composable fun reading(key: String,group: String,title: String,unit: String="",details: Boolean=true) {
        val sample=p.equipmentReading(key,group,time)
        val label=when (val raw=sample?.raw) {
            null -> "—"
            "HIGH" -> Ui.high
            "LOW" -> Ui.low
            else -> {
                val numeric=raw.toDoubleOrNull()
                val value=if (unit=="%" && numeric!=null) numberText(kotlin.math.round(numeric*10)/10)
                    else sensorValue(raw)
                value+if (unit.isEmpty()) "" else " $unit"
            }
        }
        val stacked=compactText() || label.length>12
        val action=if (details) Modifier.clickable(onClickLabel=Ui.viewParameter) { openSensor(key) }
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
                "Active" -> Ui.cruiseActive
                "Inactive" -> Ui.cruiseInactive
                else -> Ui.cruiseStatusUnavailable
            }
            EquipmentSummary(Ui.fromIShift,status,mode) { openSensor("TCM_CRSACT") }
            CruiseHistoryList(p,time)
            EquipmentTitle(Ui.buttonsAndBrakePedal)
            reading("FI_CRMSW","2664",Ui.mainSwitch)
            reading("FI_CRPL","2664",Ui.cruiseIndicator)
            reading("FI_CRSETSW","2664",Ui.setButton)
            reading("FI_CRRESSW","2664",Ui.resButton)
            reading("FI_CRCANCELSW","2664",Ui.cancelButton)
            reading("FI_BKSW","2664",Ui.brakeSwitch)
            reading("FI_BKPD","2664",Ui.brakeSwitchB)
        }
        "electric" -> {
            val voltage=p.equipmentReading("FI_VB","2610",time)
            EquipmentSummary(Ui.ecuSupply,voltage?.let { sensorValue(it.raw)+Ui.voltageSuffix } ?: Ui.noSample,
                voltage) { openSensor("FI_VB") }
            EquipmentTitle(Ui.alternator)
            reading("FI_ACGF","2610",Ui.alternatorLoad,"%")
            reading("FI_ACGC","2661",Ui.alternatorCommand)
            reading("FI_ACGL","2661",Ui.lSignalLevel)
            Small(Ui.theCommandSetsTheChargingMode)
            EquipmentTitle(Ui.electricalLoads)
            reading("FI_ELOAD","2661",Ui.eldLoad,Ui.a)
            reading("FI_ELD","2661",Ui.eldSensorVoltage,Ui.v)
            reading("FI_IEPSLD","2661",Ui.epsCurrent,Ui.a,details=false)
            reading("FI_FANC","2661",Ui.fanCommand,details=false)
            Small(Ui.steeringCurrentAndFanCommandAre)
        }
        "climate" -> {
            val request=p.equipmentReading("FI_ACS","2610",time)
            val clutch=p.equipmentReading("FI_ACC","2610",time)
            EquipmentSummary(Ui.compressorControl,climateStatus(request,clutch),
                request?.takeIf { it.ageMs==clutch?.ageMs })
            reading("FI_ACS","2610",Ui.aCRequest)
            reading("FI_ACC","2610",Ui.clutchCommand)
            Small(Ui.signalsCanDifferBrieflyDuringSwitching)
            EquipmentTitle(Ui.coolingCircuit)
            reading("FI_ACRP","2613",Ui.refrigerantPressure,Ui.mpa)
            reading("FI_ACRPS","2613",Ui.sensorVoltage,Ui.v,details=false)
            reading("FI_FANC","2661",Ui.fanCommand,details=false)
            Small(Ui.pressureFanCommandAndRequestUpdate)
        }
    }
}

@Composable private fun EquipmentTitle(title: String) {
    Text(title,Modifier.padding(top=8.dp).semantics { heading() },
        style=MaterialTheme.typography.titleMedium,color=blue)
}

@Composable private fun EquipmentSummary(title: String,value: String,sample: EquipmentReading?,
                                          open: (()->Unit)?=null) {
    val action=if (open!=null) Modifier.clickable(onClickLabel=Ui.viewParameter,onClick=open) else Modifier
    Surface(shape=MaterialTheme.shapes.large,color=sheet) {
        Row(Modifier.fillMaxWidth().then(action).padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Small(title)
                Text(value,style=MaterialTheme.typography.headlineSmall,
                    color=if (sample==null || sample.stale) muted else ink)
                if (sample!=null) Small(if (sample.stale) Ui.lastSample(sample.ageText) else sample.ageText)
            }
            if (open!=null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
        }
    }
}

@Composable private fun CruiseHistoryList(p: Panel,time: Long) {
    EquipmentTitle(Ui.cancellationHistory)
    val history=p.cruiseHistory(time)
    when {
        history==null -> Small(when {
            p.replay -> Ui.historyUnavailableAtThisPointIn
            p.ready && p.honda -> Ui.noRecentCancellationDataYet
            else -> Ui.theEcuStoresUpToTen
        })
        history.slots.all { it=="0" } -> Small(Ui.noCancellationsStoredInTheEcu)
        else -> {
            Small(Ui.latestReasonFirstNumbersShowThe)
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
    if (history!=null && history.ageMs>=4_000) Small(Ui.historyReadSAgo(history.ageMs/1000))
}
