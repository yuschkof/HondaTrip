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

internal enum class AnalysisView(private val titleText: () -> String) {
    CAR({ Ui.vehicle }), CODES({ Ui.faultCodes }), FREEZE({ Ui.freezeFrame }), REPORTS({ Ui.diagnosticHistory }),
    LEARNING({ Ui.iShiftLearning }), GEARS({ Ui.gearChanges }), ENGINE({ Ui.engine }),
    ABS({ Ui.absVsaBeta }), ELECTRIC({ Ui.electrical }), CLIMATE({ Ui.climate }), CRUISE({ Ui.cruiseControl }),
    GUIDE({ Ui.hdsSystems });

    val title get() = titleText()
}

@Composable private fun MenuGroup(title: String, entries: List<Pair<AnalysisView,String>>, select: (AnalysisView)->Unit) {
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

private val friction=coefficients+"TCM_FRCOEFGA"
private val wheelKeys=listOf("TCM_NWHLFL","TCM_NWHLFR","TCM_NWHLRL","TCM_NWHLRR")

@Composable internal fun AnalysisPage(decoder: Decoder,p: Panel,time: Long,sensors: Map<String,Sensor>,
                                       current: AnalysisView?,select: (AnalysisView?)->Unit,home: ()->Unit) {
    var key by rememberSaveable { mutableStateOf("") }
    BackHandler(current!=null) { select(null) }
    sensors[key]?.let { ParameterSheet(it,decoder.help[key],p,time) { key="" } }
    val states=contacts.indices.map { p.values["TCM_AMTCLTP${it+1}"]?.value }
    val count=states.count { it=="Learnt" }
    val trained=if (states.all { it!=null }) Ui.pointsLearned(count) else Ui.contactPointsAndFriction
    val pages=rememberSaveableStateHolder()
    if (current==null) {
        pages.SaveableStateProvider("overview") {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=24.dp)) {
                Heading(Ui.diagnostics)
                Spacer(Modifier.height(6.dp))
                Small(when {
                    p.replay -> Ui.tripReplay(replayClock(p.elapsedMs))
                    p.ready -> Ui.liveSessionReadOnly
                    p.active -> p.status
                    else -> Ui.browseTheGuideOffline
                })
                val vehicle=p.vehicle
                val identity=vehicle.identity
                val car=when {
                    vehicle.reading==VehicleTask.IDENTITY -> Ui.readingVin
                    identity?.maskedVin!=null -> listOfNotNull(identity.model,identity.year,identity.maskedVin).joinToString(" · ")
                    else -> Ui.vinReadinessAndCalibration
                }
                val codes=when {
                    p.readingCodes -> Ui.reading
                    p.faults==null -> Ui.obdIiScanAndCodeLookup
                    p.faults.error.isNotEmpty() -> Ui.couldnTReadCodes
                    else -> Ui.storedObdIiCodes(p.faults.codes.size)
                }
                val powertrain=listOf(
                    AnalysisView.ENGINE to if (p.active && !p.honda) Ui.mixtureAndFuelTrims else Ui.engineSummary,
                    AnalysisView.LEARNING to trained,
                    AnalysisView.GEARS to if (p.shifts.isEmpty()) Ui.shiftTimesByGearPair else Ui.timingSamples(p.shifts.size),
                    AnalysisView.ABS to Ui.wheelSpeedsFromTheTransmission
                )
                val equipment=listOf(
                    AnalysisView.ELECTRIC to Ui.powerLoadAndSteeringAssist,
                    AnalysisView.CLIMATE to Ui.airConditioningAndFans,
                    AnalysisView.CRUISE to Ui.controlsAndCancellationHistory,
                    AnalysisView.GUIDE to Ui.bodyInstrumentsRainAndLightSensor
                )
                if (!p.replay) MenuGroup(Ui.vehicleChecks,listOf(
                    AnalysisView.CAR to car,
                    AnalysisView.CODES to codes,
                    AnalysisView.FREEZE to (vehicle.freeze?.code ?: Ui.conditionsWhenAFaultOccurred),
                    AnalysisView.REPORTS to Ui.hdsReportsAndObdIiResults
                )) { select(it) }
                MenuGroup(Ui.powertrainAndChassis,powertrain) { select(it) }
                MenuGroup(Ui.equipment,equipment) { select(it) }
                if (p.replay) MenuGroup(Ui.reference,listOf(
                    AnalysisView.CODES to Ui.searchByCodeOrDescription,
                    AnalysisView.REPORTS to Ui.checksOutsideTripRecording
                )) { select(it) }
                if (!p.active) {
                    Spacer(Modifier.height(16.dp))
                    Small(Ui.connectAnAdapterOrOpenAn)
                    TextButton(onClick=home) { Text(Ui.connect) }
                }
            }
        }
        return
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick={ select(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack,Ui.backToDiagnostics) }
        Heading(current.title)
    }
    pages.SaveableStateProvider(current.name) {
        when (current) {
            AnalysisView.CODES -> FaultPage(p)
            AnalysisView.GEARS -> ShiftPage(p)
            AnalysisView.CAR,AnalysisView.FREEZE -> VehiclePage(p,current==AnalysisView.FREEZE,home) { select(AnalysisView.REPORTS) }
            AnalysisView.REPORTS -> HdsReportsPage()
            else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                if (current==AnalysisView.GUIDE) {
                    EquipmentIndex()
                    return@Column
                }
                if (!p.ready) Small(if (p.active) p.status else Ui.noReadingsConnectOrReplayA)
                else Small(if (p.replay) Ui.recording(replayClock(p.elapsedMs)) else Ui.liveSession)
                @Composable fun readings(keys: List<String>) {
                    keys.forEach { id ->
                        val sensor=sensors.getValue(id)
                        Measurement(sensor.title,p,time,id,sensor.unit) { key=id }
                    }
                }
                when(current) {
                    AnalysisView.ELECTRIC,AnalysisView.CLIMATE,AnalysisView.CRUISE ->
                        EquipmentPage(current.name.lowercase(),p,time) { key=it }
                    AnalysisView.LEARNING -> {
                        val learning=LearningReadings(p.values,time)
                        val checks=learning.checks()
                        Text(trained,style=MaterialTheme.typography.titleMedium,color=blue)
                        LearningTemperature(learning.clutch,checks)
                        contacts.forEachIndexed { i,id ->
                            val status=states[i]?.let(::sensorValue) ?: Ui.statusUnavailable
                            Measurement(Ui.learningPoint(i+1, listOf(Ui.longTerm,Ui.mediumTerm,Ui.shortTerm)[i]),
                                p,time,id,Ui.mm,status) { key=id }
                        }
                        Small(Ui.contactLimits)
                        SectionTitle(Ui.frictionCoefficients)
                        readings(friction)
                        FrictionSummary(learning.friction(),p.learning)
                        Small(Ui.torqueLearning)
                        Small(Ui.hdsReference200700TheseValues)
                        SectionTitle(Ui.howLearningWorks)
                        Text(Ui.theControlUnitStoresActuatorAnd)
                        Small(Ui.theseValuesAreSavedByThe)
                        ParkingChecklist(checks,learning,p.learning,time)
                    }
                    AnalysisView.ENGINE -> {
                        val basic=p.active && !p.honda
                        if (!basic) {
                            SectionTitle(Ui.engineStatus)
                            Measurement("Check Engine (MIL)",p,time,"FI_MILSTAT","")
                            Measurement(Ui.engineDtcCount,p,time,"FI_NTRBCD","")
                            Measurement(Ui.idleThrottleLearn,p,time,"FI_IDLBLC","",Ui.idleThrottleStates)
                        }
                        SectionTitle(Ui.mixtureAndFuelTrims)
                        if (basic) readings(listOf("STFT_pct","LTFT_pct","load_pct","timing_deg"))
                        else {
                            readings(listOf("FI_FSS","FI_LAMBDA","FI_KLAF","FI_KLAFAVE","FI_FC","FI_KNRTD"))
                            Small(Ui.aLambdaBelow1MeansRich)
                            SectionTitle(Ui.misfires)
                            readings(listOf("FI_CMFIRE","FI_MFCYL"))
                            p.values["FI_MFCYL"]?.value?.let { mask ->
                                val cylinders=(1..4).filter { mask.reversed().getOrNull(it-1)=='1' }
                                if (cylinders.isNotEmpty()) Small(Ui.cylindersInTheLatestMask(cylinders.joinToString()))
                            }
                            SectionTitle(Ui.electricalLoad)
                            readings(listOf("FI_VB","FI_ELOAD"))
                            Measurement(Ui.epsCurrent,p,time,"FI_IEPSLD",Ui.a)
                            Measurement(Ui.fanCommand,p,time,"FI_FANC","")
                            Small(Ui.epsAndFanNote)
                            SectionTitle(Ui.oil)
                            readings(listOf("FI_OILT","FI_CNDOLVL","FI_LOIL"))
                            Measurement(Ui.averageLevel,p,time,"FI_LOILREF",Ui.mm)
                            Measurement(Ui.lowOilThreshold,p,time,"FI_LOILLO",Ui.mm)
                            Small(Ui.oilLevelNote)
                            readings(listOf("FI_EOP"))
                            Measurement(Ui.vtecPressureVoltage,p,time,"FI_POIL_B",Ui.v)
                        }
                    }
                    AnalysisView.ABS -> {
                        Text(Ui.dataViaIShift,style=MaterialTheme.typography.titleMedium,color=blue)
                        Small(Ui.theseSignalsComeFromTheTransmission)
                        WheelGrid(p,time)
                        readings(listOf("TCM_ABSACT","TCM_VSAACT","TCM_AMTFTBRK","TCM_HNDBRK"))
                        TextButton(onClick={ select(AnalysisView.CODES) }) { Text(Ui.codeLookup) }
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

@Composable private fun LearningTemperature(temp: Double?,checks: ParkingChecks) {
    if (!checks.frozen && (temp==null || temp<240)) return
    val messages=buildList {
        if (checks.cool==false) add(Ui.adaptationPaused)
        if (checks.boardOutside) add(Ui.boardPause)
        if (temp!=null && temp>=300) {
            if (temp>=400) add(Ui.criticalClutchOverheat)
            add(Ui.clutchOverheat)
            add(Ui.clutchCooling)
        } else if (temp!=null && temp>=240) {
            add(Ui.hotFade)
            add(Ui.clutchHeatNote)
        }
    }
    Note(messages.joinToString("\n"),problem=temp!=null && temp>=300)
}

@Composable private fun FrictionSummary(triple: Friction?,session: LearningSession) {
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(Ui.frictionSum(triple?.sum),color=if (triple!=null && triple.sum!=810) MaterialTheme.colorScheme.error else ink)
            Text(Ui.frictionSpread(triple?.spread),color=if (triple!=null && triple.spread>90) MaterialTheme.colorScheme.error else ink)
            HorizontalDivider()
            Small(Ui.torqueSeen)
            Text(torqueWindows.joinToString("    ") { (if (it in session.windows) "✓ " else "○ ")+it }+" "+Ui.nM,
                style=MaterialTheme.typography.titleMedium)
            session.frictionStep?.let { delta ->
                Text(Ui.frictionStep+" · "+delta.joinToString(" / ") { if (it>0) "+$it" else "−${-it}" },color=blue)
            }
        }
    }
}

@Composable private fun ParkingChecklist(checks: ParkingChecks,readings: LearningReadings,session: LearningSession,time: Long) {
    SectionTitle(Ui.parkingCheck)
    Small(Ui.parkingDisclaimer)
    if (checks.stopped!=true) {
        Small(Ui.parkingOnly)
        return
    }
    val remaining=if (checks.ready) session.remaining(time) else null
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(when (remaining) {
                null -> Ui.parkingWaiting
                0L -> Ui.parkingElapsed
                else -> replayClock(remaining+999)
            },style=MaterialTheme.typography.titleMedium,color=blue)
            if (remaining!=null) LinearProgressIndicator(
                progress={ 1f-remaining.toFloat()/parkingDuration },modifier=Modifier.fillMaxWidth())
            val conditions=listOf(
                "0 "+Ui.kmH to checks.stopped, Ui.gear+" D/1" to checks.drive,
                "${Ui.engine} · ECT ${fk2Heat.coolantReady}–${fk2Heat.coolantHigh} °C" to checks.warm,
                Ui.clutch+" < 250 °C" to checks.cool, Ui.airConditioningOff to checks.acOff,
                Ui.brakePedalPressed to checks.brake
            )
            for ((label,met) in conditions) {
                Text(when (met) { true -> "✓  "; false -> "×  "; null -> "—  " }+label,
                    color=if (met==true) mint else muted)
            }
            if (checks.boardOutside) Small(Ui.boardPause)
            Small(Ui.parkingReminder)
            if (remaining!=null) {
                HorizontalDivider()
                Small(Ui.parkingChanges)
                for (key in contacts.asReversed()) {
                    val state=when (readings.pointChanged(session,key)) {
                        true -> Ui.pointChanged
                        false -> Ui.pointStable
                        null -> "—"
                    }
                    Text(key.removePrefix("TCM_")+" · "+state)
                }
            }
        }
    }
}

@Composable private fun Measurement(title: String,p: Panel,time: Long,key: String,unit: String,
                                    caption: String?=null,open: (()->Unit)?=null) {
    val value=p.values[key]
    val age=value?.let { (time-it.time).coerceAtLeast(0) }
    val stale=age!=null && age>=4000
    val label=value?.let { measurementValue(key,it.value)+(if (unit.isBlank()) "" else " $unit") } ?: "—"
    Column(Modifier.fillMaxWidth().then(if (open!=null) Modifier.clickable(onClick=open) else Modifier)
        .heightIn(min=48.dp),verticalArrangement=Arrangement.Center) {
        val stacked=compactText() || (key!="FI_FSS" && label.length>13)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(title,Modifier.weight(1f))
            if (!stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=if (stale) muted else ink)
        }
        if (stacked) Text(label,style=MaterialTheme.typography.titleMedium,color=if (stale) muted else ink)
        if (caption!=null) Small(caption)
        if (stale) Small(Ui.sampleAge(age!!/1000))
        HorizontalDivider(Modifier.padding(top=9.dp))
    }
}

@Composable internal fun WheelGrid(p: Panel,time: Long,selected: String?=null) {
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Small(Ui.wheelSpeedRpm)
            listOf(Ui.front,Ui.rear).forEachIndexed { axle,title ->
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    listOf(Ui.left,Ui.right).forEachIndexed { side,label ->
                        val k=wheelKeys[2*axle+side]
                        val v=p.values[k]
                        Column(Modifier.weight(1f)) {
                            Text("$title $label",color=if (k==selected) blue else muted,style=MaterialTheme.typography.bodySmall)
                            Text(v?.let { sensorValue(it.value) } ?: "—",style=MaterialTheme.typography.titleLarge)
                            if (v!=null && time-v.time>=4000) Small(Ui.secondsAgo((time-v.time)/1000))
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
            Small(if (p.replay) Ui.fullTrip24D5Timing else Ui.liveSession24D5Timing)
            if (p.indexing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (p.indexFailed) Note(Ui.couldnTReadThisTripTry,true)
            Row(Modifier.padding(vertical=12.dp)) {
                SmallCell(Ui.gears,Modifier.weight(1f))
                SmallCell(Ui.median,Modifier.weight(1.2f))
                SmallCell(Ui.samples,Modifier.weight(1f))
            }
        }
        items(5) { index ->
            val from=index+1
            val readings=grouped[from].orEmpty()
            val seconds=remember(readings) { medianSeconds(readings) }
            val selected=pair==from
            Row(Modifier.fillMaxWidth().background(if (selected) tint else sheet)
                .clickable(enabled=seconds!=null,onClickLabel=Ui.filterByGear) { pair=if (selected) 0 else from }
                .heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("$from → ${from+1}",Modifier.weight(1f).padding(start=10.dp),fontWeight=FontWeight.Bold)
                Text(seconds?.let { numberText(it)+Ui.secondsSuffix } ?: "—",Modifier.weight(1.2f),color=blue)
                Text(if (seconds==null) "—" else readings.size.toString(),Modifier.weight(1f))
            }
            HorizontalDivider()
        }
        item {
            Spacer(Modifier.height(14.dp))
            Small(Ui.shiftTimingNote)
            if (!p.indexing && events.isEmpty()) Note(Ui.noTimingChangesChooseAnFk2)
            if (events.isNotEmpty()) {
                SectionTitle(if (pair==0) Ui.timingUpdates else Ui.updates(pair, pair+1))
                if (seekable) Small(Ui.tapARowToPausePlayback)
                if (pair!=0) TextButton(onClick={ pair=0 }) { Text(Ui.allGears) }
            }
        }
        items(entries.asReversed()) { event ->
            Row(Modifier.fillMaxWidth().clickable(enabled=seekable) {
                TripService.instance?.apply { paused=true; seek(event.ms) }
            }.heightIn(min=54.dp),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically) {
                Text(replayClock(event.ms),color=if (seekable) blue else muted)
                Text(event.pair)
                Text(numberText(event.seconds)+Ui.secondsSuffix,style=MaterialTheme.typography.titleMedium)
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
                    Text(Ui.storedObdIiCodesAnalysisPage,style=MaterialTheme.typography.titleMedium)
                    when {
                        p.replay -> Small(Ui.onlyCodeLookupIsAvailableDuring)
                        !canRead -> {
                            Small(Ui.connectTheElm327OnTheDashboard)
                            if (p.error.isNotBlank()) Note(p.error,true)
                        }
                        p.readingCodes -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Small(Ui.waitingForTheModule)
                        }
                        else -> {
                            Small(Ui.storedCodesFromTheSelectedModule)
                            if (result!=null) {
                                val clock=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
                                Small(Ui.lastAttempt(clock.format(result.received), result.ecu))
                                if (result.error.isNotBlank()) Note(Ui.noResult(result.error),true)
                                else if (result.codes.isEmpty()) Text(Ui.theModuleReturnedNoCodes,color=mint)
                                else result.codes.forEach { code ->
                                    val desc=catalog?.find { it.system=="OBD-II" && it.code==code }
                                    TextButton(onClick={ query=code }) { Text("$code  ·  "+(desc?.title ?: Ui.browseCodes)) }
                                }
                            }
                            if (result!=null && result.error.isBlank()) SaveReading(p,result)
                            if (p.vehicle.reading!=null) Small(p.vehicle.reading.title+"…")
                            Button(onClick={ TripService.instance?.readCodes() },enabled=p.vehicle.reading==null,
                                modifier=Modifier.fillMaxWidth()) {
                                Text(if (result==null) Ui.readCodes else Ui.readAgain)
                            }
                        }
                    }
                }
            }
        }
        item(key="search") {
            OutlinedTextField(query,{ query=it.take(80) },singleLine=true,
                modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),
                placeholder={ Text(Ui.codeOrDescription) },label={ Text(Ui.searchCodes) },
                leadingIcon={ Icon(Icons.Default.Search,null) },trailingIcon=if (query.isEmpty()) null else ({
                    IconButton(onClick={query=""; focus.clearFocus()}) { Icon(Icons.Default.Close,Ui.clearSearch) }
                }),shape=MaterialTheme.shapes.medium)
            when {
                dictionary==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                catalog==null -> TextButton(onClick={ retry++ }) { Text(Ui.retryLoadingCodes) }
                query.isBlank() -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf("i-SHIFT","OBD-II","ABS","MICU",Ui.instruments,Ui.climate,"RLS").forEach { s ->
                            FilterChip(false,{query=s},{Text(s)})
                        }
                    }
                    Small(Ui.tryP19FfP0301Or1101)
                    SectionTitle(Ui.iShiftCodes)
                }
                matches.isEmpty() -> Note(Ui.noMatchesCheckTheCodeAnd)
                else -> Small(Ui.entries(matches.size))
            }
        }
        items(matches) { entry ->
            Column(Modifier.fillMaxWidth().padding(vertical=13.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(entry.code,style=MaterialTheme.typography.titleMedium,color=blue)
                    Small(entry.system)
                }
                Text(entry.title)
                Ui.faultHint(entry)?.let { Small(it) }
            }
            HorizontalDivider()
        }
    }
}
