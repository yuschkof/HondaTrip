package io.hondatrip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val readTime=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
private val reportDay=DateTimeFormatter.ofPattern("dd.MM.yyyy")

@Composable internal fun VehiclePage(p: Panel,freeze: Boolean,home: ()->Unit,history: ()->Unit) {
    val state=p.vehicle
    val id=state.identity
    val context=LocalContext.current
    val task=if (freeze) VehicleTask.FREEZE else VehicleTask.INSPECTION
    val available=p.ready && !p.replay && !p.testing
    val blocked=when {
        state.reading!=null -> state.reading.title+"…"
        p.readingCodes -> Ui.readingCodes
        p.recording -> Ui.finishRecordingFirstToAvoidInterrupting
        p.moving -> Ui.availableWhenStopped
        else -> null
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(top=10.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if (!available) {
            Text(if (freeze) Ui.conditionsWhenTheFaultOccurred else Ui.vehicleDetails,
                style=MaterialTheme.typography.titleMedium)
            Text(if (freeze) Ui.ifTheModuleStoredAFreeze
                else Ui.onConnectionHShiftChecksVin)
            if (p.active) Note(if (p.replay) Ui.thisDataIsnTIncludedIn else p.status)
            else Button(onClick=home) { Text(Ui.connect) }
            if (p.error.isNotBlank()) Note(p.error,true)
            TextButton(onClick=history) { Text(Ui.viewDiagnosticHistory) }
            return@Column
        }
        if (!freeze) {
            Surface(shape=MaterialTheme.shapes.large,color=sheet) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(id?.model ?: Ui.obdIiVehicle,style=MaterialTheme.typography.headlineSmall)
                    id?.year?.let { Text(Ui.modelYear(it)) }
                    id?.maskedVin?.let { Text("VIN  $it") }
                    if (id?.maskedVin!=null && id.model==null) Small(Ui.vinDoesnTMatchTheFk2)
                    if (p.honda) Small(Ui.fk2ProfileEngineAndIShift)
                    else if (id?.model!=null) Small(Ui.obdIiIsActiveSelectHonda)
                    id?.error?.let { Small(it) }
                    if (state.ecu.isNotBlank()) Small(Ui.obdIiModule(state.ecu))
                    state.tcm?.takeIf { it.hasData }?.let { tcm ->
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        Text("${Ui.iShiftGearboxTitle} · ${tcm.firmware}", style = MaterialTheme.typography.titleSmall, color = blue)
                        val extra = listOfNotNull(
                            tcm.build.takeIf { it.isNotEmpty() }?.let { "${Ui.tcmBuildLabel}: $it" },
                            tcm.ecuId.takeIf { it.isNotEmpty() }?.let { "ID: $it" }
                        ).joinToString(" · ")
                        if (extra.isNotEmpty()) Small(extra)
                        if (tcm.factoryStamp.isNotEmpty()) Small("${Ui.factoryEepromStamp}: ${tcm.factoryStamp}")
                    }
                    if (id?.maskedVin==null && state.reading!=VehicleTask.IDENTITY)
                        TextButton(enabled=blocked==null,onClick={ TripService.instance?.requestVehicle(VehicleTask.IDENTITY) }) {
                            Text(Ui.retryVinRequest)
                        }
                }
            }
            Small(Ui.theFullVinIsNeverSaved)
            val latest by produceState<HdsReport?>(null,id?.groupHash) {
                val hash=id?.groupHash ?: return@produceState
                value=withContext(Dispatchers.IO) {
                    runCatching { hdsHistory(context).filter { it.vehicle==hash && it.source!="OBD" }
                        .maxByOrNull { it.time } }.getOrNull()
                }
            }
            latest?.takeIf { it.vehicle==id?.groupHash }?.let {
                TextButton(onClick=history) { Text(Ui.hdsReportFromCodes(it.time.format(reportDay), it.count)) }
                it.mileage?.let { odo -> Small(Ui.reportedMileageUnitUnknown(odo)) }
            }
        } else Small(Ui.firstObdIiFrameStoredBy)
        if (blocked!=null) {
            if (state.reading!=null || p.readingCodes) LinearProgressIndicator(Modifier.fillMaxWidth())
            Small(blocked)
        }
        val timestamp=if (freeze) state.captured else state.inspected
        Button(modifier=Modifier.fillMaxWidth(),enabled=blocked==null,
            onClick={ TripService.instance?.requestVehicle(task) }) {
            Text(when {
                timestamp!=null -> Ui.refreshData
                freeze -> Ui.readFreezeFrame
                else -> Ui.checkObdIi
            })
        }
        timestamp?.let { Small(Ui.readAt(readTime.format(it))) }
        if (freeze) state.freeze?.let { frame ->
            if (frame.code!=null) {
                Text(frame.code,style=MaterialTheme.typography.headlineMedium)
                val title by produceState<String?>(null,frame.code) {
                    value=withContext(Dispatchers.IO) { runCatching {
                        vehicleDictionary(context)
                        hdsTitle("OBD",frame.code)
                    }.getOrNull() }
                }
                title?.let { Text(it) }
                frame.values.forEach { (key,v) -> Detail(key,v) }
                if (frame.values.isEmpty()) Small(Ui.noAdditionalReadingsReturned)
            } else if (frame.issues.isEmpty()) Note(Ui.noStoredFaultForTheFirst)
            Issues(frame.issues)
        } else {
            state.report?.let { Inspection(it) }
            if (state.report==null) Small(Ui.whileParkedCheckTheEngineWarning)
        }
    }
}

@Composable private fun Issues(issues: List<String>) {
    if (issues.isNotEmpty()) Note(Ui.missingDataN+issues.joinToString("\n"),true)
}

@Composable private fun Detail(label: String,value: String) {
    if (compactText() || value.length>16) Column { Small(label); Text(value) }
    else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Text(value,style=MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider()
}

@Composable private fun Inspection(r: VehicleReport) {
    r.mil?.let { Detail("Check Engine",if (it) Ui.onVehiclePage else Ui.offVehiclePage) }
    r.dtcCount?.let { Detail(Ui.moduleCodeCount,it.toString()) }
    if (r.monitors.isNotEmpty() || r.cycleMonitors.isNotEmpty())
        Small(Ui.readyMeansTheModuleHasCompleted)
    listOf(Ui.sinceCodesWereCleared to r.monitors,Ui.currentCycle to r.cycleMonitors).forEach { (label,items) ->
        if (items.isNotEmpty()) {
            Text(Ui.monitorProgress(label, items.count { it.ready }, items.size),style=MaterialTheme.typography.titleMedium,color=blue)
            items.forEach { Detail(it.name,if (it.ready) Ui.done else Ui.incomplete) }
        }
    }
    r.warmups?.let { Detail(Ui.warmUpsSinceReset,it.toString()) }
    r.kmSinceClear?.let { Detail(Ui.distanceSinceReset,Ui.kmVehiclePage(it)) }
    r.minutesSinceClear?.let { Detail(Ui.timeSinceReset,Ui.minVehiclePage(it)) }
    r.kmWithMil?.let { Detail(Ui.distanceWithMilOn,Ui.kmVehiclePage(it)) }
    r.minutesWithMil?.let { Detail(Ui.timeWithMilOn,Ui.minVehiclePage(it)) }
    r.calibrations.forEach { Detail(Ui.calibration,it) }
    r.cvns.forEach { Detail(Ui.calibrationVerificationNumber,it) }
    if (r==VehicleReport()) Note(Ui.theModuleDidnTListAny)
    Issues(r.issues)
}

@Composable internal fun SaveReading(p: Panel,result: FaultRead) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val vehicle=p.vehicle.identity?.groupHash.orEmpty()
    var dialog by rememberSaveable(result.received) { mutableStateOf(false) }
    var mileage by rememberSaveable(result.received) { mutableStateOf("") }
    var saving by remember(result) { mutableStateOf(false) }
    var saved by remember(result) { mutableStateOf(false) }
    var failed by remember(result) { mutableStateOf(false) }
    if (saved) Small(Ui.savedToDiagnosticHistory)
    else TextButton(onClick={ dialog=true }) { Text(Ui.saveScan) }
    if (dialog) AlertDialog(onDismissRequest={ if (!saving) dialog=false },title={ Text(Ui.saveScan) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Small(if (vehicle.isBlank()) Ui.noVinComparisonWithPreviousScans
                    else Ui.aVinFingerprintWillBeSaved)
                OutlinedTextField(mileage,{ input -> mileage=input.filter { it in '0'..'9' }.take(7) },
                    label={ Text(Ui.odometerKm) },supportingText={ Text(Ui.optional) },
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                if (failed) Note(Ui.scanNotSavedCheckFreeSpace,true)
            }
        },confirmButton={
            TextButton(enabled=!saving,onClick={
                saving=true
                val km=mileage.toIntOrNull()
                scope.launch {
                    saved=withContext(Dispatchers.IO) {
                        saveHdsReading(context,"OBD",result.codes,result.received,vehicle,km)
                    }
                    failed=!saved
                    saving=false
                    dialog=!saved
                }
            }) { Text(Ui.save) }
        },dismissButton={ TextButton(enabled=!saving,onClick={ dialog=false }) { Text(Ui.cancel) } })
}
