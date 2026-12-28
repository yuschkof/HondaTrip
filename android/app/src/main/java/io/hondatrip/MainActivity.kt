package io.hondatrip

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.viewModels
import androidx.activity.compose.BackHandler
import androidx.core.net.toUri
import androidx.core.content.edit
import androidx.compose.ui.platform.LocalDensity
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File

class MainActivity : ComponentActivity() {
    private val updates by viewModels<Updates>()
    private val prefs by lazy { getSharedPreferences("display",MODE_PRIVATE) }
    private val dir by lazy { File(filesDir,"trips").apply { mkdirs() } }
    private val decoder by lazy { Decoder(assets.open("catalog.tsv"),if (english) assets.open("help-en.tsv") else null) }
    private var devices by mutableStateOf<List<BluetoothDevice>>(emptyList())
    private var warning by mutableStateOf("")
    private var denied by mutableStateOf(false)
    private var address by mutableStateOf("")
    private var honda by mutableStateOf(true)
    private val hasBt get() = Build.VERSION.SDK_INT<31 || checkSelfPermission(BLUETOOTH_CONNECT)==PERMISSION_GRANTED

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        honda = state?.getBoolean("honda",true) ?: true
        enableEdgeToEdge()
        setContent {
            var mode by remember { mutableStateOf(Mode.valueOf(prefs.getString("mode",null) ?: Mode.SYSTEM.name)) }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic",false)) }
            var appearance by rememberSaveable { mutableStateOf(false) }
            TripTheme(mode,dynamic) {
                App(mode) { appearance=true }
                if (appearance) Appearance(mode,dynamic,languageOverride(),::selectLanguage,{ m,d ->
                    mode=m
                    dynamic=d
                    prefs.edit { putString("mode",m.name); putBoolean("dynamic",d) }
                },{ appearance=false })
            }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("honda",honda)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (hasBt) refreshDevices() else devices=emptyList()
    }

    @SuppressLint("MissingPermission")
    private fun refreshDevices() {
        if (!hasBt) {
            denied=true
            warning=Ui.allowNearbyDevicesToSelectAn
            return
        }
        denied=false
        val bt = getSystemService(BluetoothManager::class.java).adapter
        devices=if (bt?.isEnabled==true) bt.bondedDevices.filter { it.type!=BluetoothDevice.DEVICE_TYPE_LE }
            .sortedByDescending { it.name.orEmpty().contains(Regex("OBD|ELM",RegexOption.IGNORE_CASE)) } else emptyList()
        warning=when {
            bt==null -> Ui.thisDeviceDoesnTSupportBluetooth
            !bt.isEnabled -> Ui.turnOnBluetoothInSettings
            devices.isEmpty() -> Ui.pairYourElm327InBluetoothSettings
            else -> ""
        }
    }

    @Composable
    private fun App(mode: Mode,appearance: () -> Unit) {
        val catalog=remember { sensorCatalog(decoder.fields) }
        val lookup=remember { catalog.associateBy { it.field.key } }
        var layout by remember { mutableStateOf(readLayout(prefs.getString("layout",null))) }
        var instruments by remember { mutableStateOf(prefs.getBoolean("instruments",true)) }
        val library=remember { TripLibrary(this) }
        var editor by rememberSaveable { mutableStateOf(false) }
        var paceDialog by rememberSaveable { mutableStateOf(false) }
        var pace by remember { mutableStateOf(Pace.valueOf(prefs.getString("pace",null) ?: Pace.NORMAL.name)) }
        var priority by remember { mutableStateOf(Priority.from(prefs.getString("priority",null))) }
        var p by remember { mutableStateOf(TripService.panel) }
        var time by remember { mutableLongStateOf(now()) }
        var page by rememberSaveable { mutableIntStateOf(0) }
        var analysisView by rememberSaveable { mutableStateOf<AnalysisView?>(null) }
        var recovered by remember { mutableStateOf(false) }
        var files by remember { mutableStateOf<List<File>?>(null) }
        var recoveryError by remember { mutableStateOf(false) }
        var importResult by rememberSaveable { mutableStateOf("") }
        var importing by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        val notify=rememberLauncherForActivityResult(RequestPermission()) {}
        val scope=rememberCoroutineScope()
        val importTrips = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty() && !importing && TripService.instance == null) scope.launch {
                importing = true
                importResult = ""
                try {
                    val results = withContext(Dispatchers.IO) {
                        uris.map { uri ->
                            runCatching {
                                val col = OpenableColumns.DISPLAY_NAME
                                val name = contentResolver.query(uri, arrayOf(col), null, null, null)?.use {
                                    if (it.moveToFirst()) it.getString(0) else null
                                }.orEmpty()
                                checkNotNull(contentResolver.openInputStream(uri)).use {
                                    importTrip(dir, name, it, decoder)
                                }
                            }.getOrNull()
                        }
                    }
                    refresh++
                    val summary = Ui.importSummary(results.count { it == true }, results.count { it == false }) +
                        Ui.errorCount(results.count { it == null })
                    importResult = summary + if (results.any { it == null }) Ui.ncheckTheCsvFormatAndFree else ""
                } finally {
                    importing = false
                }
            }
        }
        var save by rememberSaveable { mutableStateOf("") }
        val export=rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
            if (uri!=null) scope.launch {
                val result=withContext(Dispatchers.IO) {
                    runCatching {
                        File(dir,save).inputStream().use { input ->
                            checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { out -> input.copyTo(out) }
                        }
                    }
                }
                Toast.makeText(this@MainActivity,if (result.isSuccess) Ui.csvSaved else Ui.exportFailed,Toast.LENGTH_LONG).show()
            }
        }
        LaunchedEffect(Unit) {
            if (TripService.instance==null) withContext(Dispatchers.IO) {
                runCatching { Journal.recover(dir) }.onFailure { withContext(Dispatchers.Main) { recoveryError=true } }
            }
            recovered=true
            while (isActive) {
                p=TripService.panel
                time=if (p.replay) p.refreshed else now()
                delay(if (p.active && page==0) 100L else 250L)
            }
        }
        LaunchedEffect(page,p.active,recovered,refresh) {
            if (page==2 && recovered) files=withContext(Dispatchers.IO) {
                dir.listFiles().orEmpty().filter { it.extension=="csv" }.sortedByDescending { it.lastModified() }
            }
        }
        fun start(source: String="", address: String="", honda: Boolean=true, probe: Boolean=false,
                  benchmark: Boolean=false, passive: Boolean=false, resumeAt: Long=0L) {
            if (importing || !recovered || TripService.instance!=null) return
            page=0
            startForegroundService(Intent(this,TripService::class.java).putExtra("source",source)
                .putExtra("resumeMs",resumeAt)
                .putExtra("device",address).putExtra("honda",honda).putExtra("probe",probe)
                .putExtra("benchmark",benchmark).putExtra("passive",passive))
            if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(POST_NOTIFICATIONS)!=PERMISSION_GRANTED)
                notify.launch(POST_NOTIFICATIONS)
        }
        val pages=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        if (paceDialog) {
            PaceSettings(pace,priority,honda,p.active,{ tempo,order ->
                pace=tempo
                priority=order
                prefs.edit { putString("pace",tempo.name); putString("priority",order.name) }
                paceDialog=false
            },{ paceDialog=false })
            return
        }
        if (editor) {
            Surface(color=paper,modifier=Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
                    LayoutEditor(layout,catalog,{
                        layout=it
                        prefs.edit { putString("layout",layoutJson(it)) }
                        editor=false
                    },{ editor=false })
                }
            }
            return
        }
        BackHandler(page!=0) { page=0 }
        val short=LocalConfiguration.current.screenHeightDp<480
        val iconsOnly=short || LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 365f
        val destinations=listOf(Ui.dashTab,Ui.sensorsTab,Ui.tripsTab,Ui.analysisTab,Ui.settings)
        val searching=(page==1 || page==3) && keyboardVisible()
        val civic=instruments && page==0 && p.active && p.ready && p.honda && !p.testing
        fun switchPanel(enabled: Boolean) {
            instruments=enabled
            prefs.edit { putBoolean("instruments",enabled) }
        }
        Scaffold(containerColor=paper, bottomBar={
            if (!searching) Column(Modifier.background(sheet).navigationBarsPadding()) {
                if (p.active && p.ready && (page!=4 || p.recording)) {
                    if (p.replay) Playback(p,analysisDetail=page==3 && analysisView!=null)
                    if (!p.replay || p.recording) RecordBar(p)
                }
                HorizontalDivider()
                NavigationBar(containerColor=sheet, tonalElevation=0.dp,windowInsets=WindowInsets(0),
                    modifier=if (short) Modifier.height(52.dp) else Modifier) {
                    destinations.forEachIndexed { i,s ->
                        NavigationBarItem(selected=page==i,onClick={ page=i },
                            icon={ Icon(painterResource(listOf(R.drawable.gauge,R.drawable.signal,R.drawable.journeys,R.drawable.diagnostic,R.drawable.settings)[i]),
                                if (iconsOnly) s else null) },
                            label=if (iconsOnly) null else ({ Text(s) }))
                    }
                }
            }
        }) { insets ->
            Column(Modifier.padding(insets).consumeWindowInsets(insets).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max=720.dp).fillMaxSize().padding(horizontal=if (civic) 0.dp else 16.dp)) {
                if (!searching) Row(Modifier.fillMaxWidth().background(if (civic) MaterialTheme.colorScheme.surfaceContainerHigh else paper)
                    .padding(horizontal=if (civic) 16.dp else 0.dp).heightIn(min=if (short) 48.dp else 60.dp),verticalAlignment=Alignment.CenterVertically) {
                    if (civic && p.replay && !p.recording) {
                        IconButton(onClick={TripService.instance?.disconnect();page=if (p.source.endsWith(".csv")) 2 else 0}) {
                            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,Ui.endReplay)
                        }
                    } else Icon(painterResource(R.drawable.civic_mark),null,Modifier.size(34.dp),tint=ink)
                    Text(if (iconsOnly && page!=4) destinations[page] else if (civic && p.replay) Ui.tripReplayMainActivity else "H-Shift",
                        Modifier.padding(start=8.dp).weight(1f),style=if (iconsOnly) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,color=ink)
                    if (civic && !p.replay && !iconsOnly) Small("Civic FK2  ")
                    if (p.active && !p.recording) {
                        val end=if (p.replay) Ui.end else if (p.ready) Ui.disconnect else Ui.cancel
                        val disconnect={ TripService.instance?.disconnect(); page=0 }
                        if (civic && p.replay) Unit
                        else if (compactText()) IconButton(onClick=disconnect) { Icon(Icons.Default.Close,end) }
                        else TextButton(onClick=disconnect) { Text(end) }
                    } else if (p.recording) {
                        Box(Modifier.size(9.dp).background( accent,CircleShape).semantics { contentDescription=Ui.recordingMainActivity })
                        Text(replayClock(p.seconds*1000),Modifier.padding(start=7.dp),style=MaterialTheme.typography.labelLarge)
                    }
                }
                if (recoveryError) Note(Ui.couldnTRecoverTheCsvCheck,true)
                if (!recovered || importing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Small(if (importing) Ui.importingCsv else Ui.recoveringTrips)
                }
                if (p.seeking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Small(Ui.seekingTo(replayClock(p.elapsedMs)))
                } else pages.SaveableStateProvider(page) {
                    when(page) {
                        0 -> if (civic) CivicPanel(p,time,layout,lookup) { editor=true }
                            else if (p.active) Dashboard(p,time,layout,lookup) { editor=true }
                            else Setup(p,instruments,::switchPanel,recovered && !importing,pace,priority,{paceDialog=true}) {
                                source,address,profile,probe,test,passive -> start(source,address,profile,probe,test,passive)
                            }
                        1 -> Sensors(decoder,p,time,honda)
                        4 -> SettingsPage(instruments,::switchPanel,mode,languageOverride(),pace,priority,honda,
                            {editor=true},{paceDialog=true},appearance,updates)
                        3 -> AnalysisPage(decoder,p,time,lookup,analysisView,{ analysisView=it }) { page=0 }
                        2 -> Trips(files,p.active,library,decoder,{ file,ms -> start(file.name,resumeAt=ms) },{ save=it.name; export.launch(save) },
                            importing,importResult) { importTrips.launch(arrayOf("*/*")) }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Composable
    private fun Setup(p: Panel, instruments: Boolean, selectPanel: (Boolean)->Unit, enabled: Boolean, pace: Pace, priority: Priority, settings: ()->Unit,
                      start: (String,String,Boolean,Boolean,Boolean,Boolean)->Unit) {
        var menu by remember { mutableStateOf(false) }
        var test by remember { mutableStateOf<String?>(null) }
        val device=devices.find { it.address==address } ?: devices.firstOrNull()
        if (test!=null && device!=null) {
            val passive=test=="can"
            AlertDialog(onDismissRequest={test=null},title={Text(if (passive) Ui.monitorCan else Ui.testPollingSpeed)},
                text={Text(if (passive) Ui.onlyWhileParkedTwoPassesOf
                    else Ui.parkWithTheIgnitionOnThe(pace.title) )},
                confirmButton={TextButton(enabled=enabled,onClick={
                    test=null
                    start("",device.address,honda,false,!passive,passive)
                }) { Text(Ui.start) }},dismissButton={TextButton(onClick={test=null}) { Text(Ui.cancel) }})
        }
        val permission=rememberLauncherForActivityResult(RequestPermission()) { refreshDevices(); menu=devices.isNotEmpty() }
        fun choose() {
            if (!hasBt) permission.launch(BLUETOOTH_CONNECT) else {
                refreshDevices()
                menu=devices.isNotEmpty()
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (p.displayStatus.isNotEmpty() || p.error.isNotEmpty())
                Note(listOf(p.displayStatus,p.error).filter { it.isNotEmpty() }.joinToString(" · "),p.error.isNotEmpty())
            if (p.results.isNotEmpty()) TestResults(p)
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(Ui.connection,style=MaterialTheme.typography.headlineSmall,modifier=Modifier.padding(bottom=8.dp).semantics { heading() })
                VehicleProfile(honda) { honda=it }
                if (honda) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(if (instruments) Ui.civicDashboard else Ui.detailedDashboard,
                            Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        TextButton(enabled=enabled,onClick={ start("shift.tsv","",true,false,false,false) }) {
                            Icon(Icons.Default.PlayArrow,null)
                            Text(Ui.preview)
                        }
                    }
                    PanelStyle(instruments,selectPanel)
                }
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.Button,onClick=settings),
                    verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Ui.pollingSpeed,style=MaterialTheme.typography.titleMedium)
                        Small(if (honda) "${pace.title} · ${priority.title}" else pace.title)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=blue)
                }
                HorizontalDivider(Modifier.padding(vertical=4.dp))
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text("ELM327 · Bluetooth Classic",style=MaterialTheme.typography.titleMedium)
                    Small(Ui.closeCarScannerBeforeConnecting)
                }
                if (warning.isNotEmpty()) Note(warning,denied)
                Box {
                    if (device==null) {
                        Button(onClick={
                            when {
                                denied && !shouldShowRequestPermissionRationale(BLUETOOTH_CONNECT) ->
                                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        "package:$packageName".toUri()))
                                warning.isNotEmpty() && !denied -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                else -> choose()
                            }
                        }, shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)) {
                            Icon(painterResource(R.drawable.bluetooth),null)
                            Spacer(Modifier.width(8.dp))
                            Text(when {
                                denied -> Ui.allowAccess
                                warning.isNotEmpty() -> Ui.bluetoothSettings
                                else -> Ui.chooseAdapter
                            })
                        }
                    } else OutlinedButton(onClick={ choose() },modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),
                        shape=MaterialTheme.shapes.medium) {
                        Text(device.name ?: "ELM327",Modifier.weight(1f),color=ink)
                        Small("•• "+device.address.takeLast(5))
                        Icon(Icons.Default.ArrowDropDown,null)
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                        devices.forEach { d -> DropdownMenuItem(text={ Text((d.name ?: "Bluetooth")+"  ·  "+d.address.takeLast(5)) },
                            onClick={ address=d.address; menu=false }) }
                    }
                }
                if (device!=null) {
                    Button(onClick={ start("",device.address,honda,false,false,false) },enabled=enabled,
                        shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)) {
                        Text(Ui.connectMainActivity)
                    }
                    TextButton(onClick={ start("",device.address,honda,true,false,false) },enabled=enabled,
                        modifier=Modifier.align(Alignment.CenterHorizontally)) { Text(Ui.checkConnectionWhileParked) }
                    OutlinedButton(onClick={test="speed"},enabled=enabled,modifier=Modifier.fillMaxWidth()) {
                        Text(Ui.speedTest60S)
                    }
                    if (TripService.checkedAdapter?.first==device.address)
                        OutlinedButton(onClick={test="can"},enabled=enabled,modifier=Modifier.fillMaxWidth()) {
                            Text(Ui.testPassiveCan)
                        }
                }
            }
            Column(Modifier.padding(top=8.dp)) {
                Heading(Ui.withoutAnAdapter)
                Spacer(Modifier.height(4.dp))
                Small(Ui.sampleTripsFromACivicFk2)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().background(sheet,MaterialTheme.shapes.large).clip(MaterialTheme.shapes.large)
                    .padding(horizontal=16.dp)) {
                    listOf(Ui.parked to "parking.tsv",Ui.dRManoeuvres to "shift.tsv").forEachIndexed { i,(title,file) ->
                        Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClickLabel=Ui.play) {
                            start(file,"",true,false,false,false)
                        }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(44.dp).background(tint,CircleShape),contentAlignment=Alignment.Center) {
                                Icon(Icons.Default.PlayArrow,null,tint=MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                Text(title,style=MaterialTheme.typography.titleMedium,color=ink)
                                Small(if (i==0) Ui.clutchAndTcmVoltage else Ui.threeDirectionChanges)
                            }
                            Small(if (i==0) "0:24" else "1:34")
                        }
                        if (i==0) HorizontalDivider(Modifier.padding(start=56.dp))
                    }
                }
            }
            Small(Ui.onlyOperateRecordingControlsWhileParked)
        }
    }
}

@Composable private fun VehicleProfile(honda: Boolean, select: (Boolean)->Unit) {
    val labels=listOf("Honda FK2","OBD-II")
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(Ui.vehicleProfile,style=MaterialTheme.typography.titleMedium)
        if (compactText()) {
            Column(Modifier.selectableGroup()) {
                labels.forEachIndexed { i,title ->
                    val selected=honda==(i==0)
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(selected,role=Role.RadioButton,
                        onClick={ select(i==0) }),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected,onClick=null)
                        Text(title,Modifier.padding(start=12.dp))
                    }
                }
            }
        } else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i,title ->
                SegmentedButton(selected=honda==(i==0),onClick={ select(i==0) },
                    shape=SegmentedButtonDefaults.itemShape(i,labels.size,MaterialTheme.shapes.medium),
                    modifier=Modifier.heightIn(min=48.dp)) { Text(title) }
            }
        }
        Small(if (honda) Ui.value2007Civic5DEngineAndI else Ui.standardEngineParameters)
    }
}

@Composable internal fun keyboardVisible() = WindowInsets.ime.getBottom(LocalDensity.current)>0

@Composable internal fun compactText() = LocalConfiguration.current.screenWidthDp /
    LocalDensity.current.fontScale < 370f

@Composable fun Small(text: String) = Text(text,color=muted,style=MaterialTheme.typography.bodySmall)
@Composable fun Heading(text: String) = Text(text,Modifier.semantics { heading() },color=ink,style=MaterialTheme.typography.titleLarge)
@Composable fun Note(s: String,problem: Boolean=false) {
    val colors=MaterialTheme.colorScheme
    Text(s,Modifier.fillMaxWidth().background(if (problem) colors.errorContainer else tint,
        MaterialTheme.shapes.medium).padding(12.dp).semantics { liveRegion=LiveRegionMode.Polite },
        color=if (problem) colors.onErrorContainer else colors.onSecondaryContainer,style=MaterialTheme.typography.bodySmall)
}
@Composable fun Sheet(content: @Composable ColumnScope.()->Unit) {
    Surface(color=sheet,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Trips(files: List<File>?,active: Boolean,library: TripLibrary,decoder: Decoder,play: (File,Long)->Unit,save: (File)->Unit,
    importing: Boolean,result: String, load: ()->Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var stars by remember { mutableIntStateOf(0) }
    val favoriteNames=remember(files,stars) { files.orEmpty().filter { library.favorite(it.name) }.map { it.name }.toSet() }
    val filtered=files.orEmpty().filter { when(tab) {
        0 -> it.name.startsWith("FK2-") || it.name.startsWith("OBD-")
        1 -> it.name.startsWith("Replay-")
        2 -> it.name.startsWith("ELM-")
        else -> it.name in favoriteNames
    } }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=16.dp)) {
        item {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
                Text(Ui.tripsTab,Modifier.align(Alignment.CenterVertically),style=MaterialTheme.typography.headlineSmall)
                TextButton(onClick=load,enabled=!active && !importing && files!=null) { Text(Ui.importCsv) }
            }
        }
        item {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf(0,3,1,2).forEach { i ->
                    Column(Modifier.clickable {tab=i}) {
                        Box(Modifier.heightIn(min=46.dp).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                            Text(listOf(Ui.trips,Ui.clips,"ELM",Ui.favourites)[i],color=if (tab==i) blue else muted,
                                style=MaterialTheme.typography.labelLarge)
                        }
                        if (tab==i) Box(Modifier.width(40.dp).height(3.dp).background(blue))
                    }
                }
            }
        }
        if (result.isNotEmpty()) item { Note(result,'\n' in result) }
        if (files==null) item { Small(Ui.loadingTrips) }
        else if (filtered.isEmpty() && !importing) item {
            Column(Modifier.padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Heading(listOf(Ui.noTripsYet,Ui.noReplayClips,Ui.noElmLogs,Ui.noFavouriteTrips)[tab])
                Small(when(tab) {
                    0 -> Ui.connectAnAdapterAndTapRecord
                    1 -> Ui.selectRecordClipInThePlayer
                    3 -> Ui.openATripSMenuAnd
                    else -> Ui.runAConnectionCheckWhileParked
                })
            }
        }
        if (active) item { Small(Ui.endTheCurrentSessionToPlay) }
        items(filtered,key={it.name}) { f ->
            JourneyRow(f,decoder,library,tab==2,filtered.first()==f,!active && !importing,
                f.name in favoriteNames,{ library.favorite(f.name,f.name !in favoriteNames); stars++ },
                { ms->play(f,ms) },{ save(f) })
        }
    }
}
