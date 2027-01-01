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
        var autoRecord by remember { mutableStateOf(prefs.getBoolean("auto_record",false)) }
        val library=remember { TripLibrary(this) }
        var editor by rememberSaveable { mutableStateOf(false) }
        var paceDialog by rememberSaveable { mutableStateOf(false) }
        var pace by remember { mutableStateOf(Pace.valueOf(prefs.getString("pace",null) ?: Pace.NORMAL.name)) }
        var priority by remember { mutableStateOf(Priority.from(prefs.getString("priority",null))) }
        var customGroups by remember { mutableStateOf(decodeCustomGroups(prefs.getString("custom_groups",null))) }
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
                  benchmark: Boolean=false, passive: Boolean=false, collect: Boolean=false,
                  scan: Boolean=false, fcan: Boolean=false, fcanChannel: FcanChannel=FcanChannel.TORQUE_19E,
                  resumeAt: Long=0L) {
            if (importing || !recovered || TripService.instance!=null) return
            if (!fcan && !scan) page=0
            startForegroundService(Intent(this,TripService::class.java).putExtra("source",source)
                .putExtra("resumeMs",resumeAt)
                .putExtra("device",address).putExtra("honda",honda).putExtra("probe",probe)
                .putExtra("benchmark",benchmark).putExtra("passive",passive).putExtra("collect",collect)
                .putExtra("scan",scan).putExtra("fcan",fcan).putExtra("fcanChannel",fcanChannel.name))
            if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(POST_NOTIFICATIONS)!=PERMISSION_GRANTED)
                notify.launch(POST_NOTIFICATIONS)
        }
        LaunchedEffect(p.scanDone) {
            if (p.scanDone && !p.active) {
                page=3
                analysisView=AnalysisView.CODES
            }
        }
        val selectedAddress = remember(devices, address) {
            when {
                BuildConfig.DEBUG && address == VIRTUAL_FK2_ADDRESS -> VIRTUAL_FK2_ADDRESS
                devices.any { it.address == address } -> address
                devices.isNotEmpty() -> devices.first().address
                BuildConfig.DEBUG -> VIRTUAL_FK2_ADDRESS
                else -> ""
            }
        }
        val pages=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        if (paceDialog) {
            PaceSettings(pace,priority,customGroups,honda,p.active,{ tempo,order,groups ->
                pace=tempo
                priority=order
                customGroups=groups
                prefs.edit {
                    putString("pace",tempo.name)
                    putString("priority",order.name)
                    putString("custom_groups",encodeCustomGroups(groups))
                }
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
        fun switchAutoRecord(enabled: Boolean) {
            autoRecord=enabled
            prefs.edit { putBoolean("auto_record",enabled) }
        }
        val diaryOpen=page==3 && analysisView==AnalysisView.HEALTH
        var diaryDetail by remember { mutableStateOf(false) }
        Scaffold(containerColor=paper, bottomBar={
            if (!searching) Column(Modifier.background(sheet).navigationBarsPadding()) {
                if (p.active && p.ready && (page!=4 || p.recording)) {
                    if (p.replay) Playback(p,analysisDetail=page==3 && analysisView!=null)
                    if (!p.replay || p.recording) RecordBar(p)
                }
                HorizontalDivider()
                if (!diaryOpen || !diaryDetail) NavigationBar(containerColor=sheet, tonalElevation=0.dp,windowInsets=WindowInsets(0),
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
                if (!searching && !diaryOpen) Row(Modifier.fillMaxWidth().background(if (civic) MaterialTheme.colorScheme.surfaceContainerHigh else paper)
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
                        Surface(color=MaterialTheme.colorScheme.errorContainer,shape=CircleShape) {
                            Row(Modifier.padding(horizontal=10.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(8.dp).background(accent,CircleShape).semantics { contentDescription=Ui.recordingMainActivity })
                                Text(replayClock(p.seconds*1000),style=MaterialTheme.typography.labelMedium,
                                    color=MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                        if (!p.replay) {
                            Spacer(Modifier.width(6.dp))
                            Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh,shape=MaterialTheme.shapes.small,
                                modifier=Modifier.size(36.dp).clickable { TripService.instance?.disconnect(); page=0 }) {
                                Box(contentAlignment=Alignment.Center) {
                                    Icon(Icons.Default.Close,Ui.disconnect,Modifier.size(18.dp),tint=ink)
                                }
                            }
                        }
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
                            else if (p.active && p.fcan.active) FcanStreamPage(p.fcan,selectedAddress.isNotEmpty(),
                                onStart={ ch -> start("",selectedAddress,honda,fcan=true,fcanChannel=ch) },
                                onChannel={ ch -> TripService.instance?.setFcanChannel(ch) },
                                onRecord={ on -> TripService.instance?.setFcanRecord(on) },
                                onStop={ TripService.instance?.disconnect() },
                                onExport={ name -> save=name; export.launch(name) })
                            else if (p.active) Dashboard(p,time,layout,lookup) { editor=true }
                            else Setup(p,autoRecord,::switchAutoRecord,priority,customGroups,
                                onOpenPolling={ paceDialog=true },
                                recovered && !importing,selectedAddress,
                                { logName -> save=logName; export.launch(logName) },
                                onOpenFcan={ page=3; analysisView=AnalysisView.FCAN },
                                onScanFaults={ start("",selectedAddress,honda,scan=true) }) {
                                source,addr,profile,probe,test,passive,collect -> start(source,addr,profile,probe,test,passive,collect)
                            }
                        1 -> Sensors(decoder,p,time,honda)
                        4 -> SettingsPage(instruments,::switchPanel,autoRecord,::switchAutoRecord,mode,languageOverride(),pace,priority,customGroups,honda,
                            selectedAddress.isNotEmpty(),p.active,
                            onCollect={ start("",selectedAddress,honda,collect=true) },
                            onProbe={ start("",selectedAddress,honda,probe=true) },
                            onSpeedTest={ start("",selectedAddress,honda,benchmark=true) },
                            {editor=true},{paceDialog=true},appearance,updates)
                        3 -> AnalysisPage(decoder,p,time,lookup,analysisView,{ analysisView=it },
                            hasAdapter=selectedAddress.isNotEmpty(),
                            onScanFaults={ start("",selectedAddress,honda,scan=true) },
                            onStartFcan={ ch -> start("",selectedAddress,honda,fcan=true,fcanChannel=ch) },
                            onDiaryDetail={ diaryDetail=it },
                            onDiaryReplay={ name,ms -> start(name,resumeAt=ms) },
                            onExportCsv={ name -> save=name; export.launch(name) }) { page=0 }
                        2 -> Trips(files,p.active,library,decoder,{ file,ms -> start(file.name,resumeAt=ms) },{ save=it.name; export.launch(save) },
                            importing,importResult) { importTrips.launch(arrayOf("*/*")) }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Composable
    private fun Setup(p: Panel,
                      autoRecord: Boolean, setAutoRecord: (Boolean)->Unit,
                      priority: Priority, customGroups: Set<PollGroup>,
                      onOpenPolling: ()->Unit,
                      enabled: Boolean, selectedAddress: String,
                      exportLog: (String)->Unit,
                      onOpenFcan: ()->Unit,
                      onScanFaults: ()->Unit,
                      start: (String,String,Boolean,Boolean,Boolean,Boolean,Boolean)->Unit) {
        var menu by remember { mutableStateOf(false) }
        val device=devices.find { it.address==selectedAddress }
        val isVirtual=BuildConfig.DEBUG && selectedAddress==VIRTUAL_FK2_ADDRESS
        val hasTarget=device!=null || isVirtual
        val permission=rememberLauncherForActivityResult(RequestPermission()) { refreshDevices(); menu=devices.isNotEmpty() || BuildConfig.DEBUG }
        fun choose() {
            if (!hasBt && !BuildConfig.DEBUG) permission.launch(BLUETOOTH_CONNECT) else {
                if (hasBt) refreshDevices()
                menu=devices.isNotEmpty() || BuildConfig.DEBUG
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=4.dp,bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if (p.displayStatus.isNotEmpty() || p.error.isNotEmpty())
                Note(listOf(p.displayStatus,p.error).filter { it.isNotEmpty() }.joinToString(" · "),p.error.isNotEmpty())
            if (p.results.isNotEmpty()) TestResults(p)
            p.collectResult?.let { CollectResults(it, exportLog) }

            // Hero M3 Connection Card
            Surface(color=MaterialTheme.colorScheme.surfaceContainerHigh,shape=MaterialTheme.shapes.large,
                modifier=Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(Modifier.fillMaxWidth().clickable(role=Role.Button) { honda=!honda },
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Small(Ui.vehicleProfile)
                            Text(if (honda) "Civic 5D FK2 · i-SHIFT" else "OBD-II",
                                style=MaterialTheme.typography.titleMedium)
                        }
                        M3Pill(if (honda) "2007 · R18A2" else "OBD-II", tint, MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    HorizontalDivider()
                    if (warning.isNotEmpty() && !BuildConfig.DEBUG) Note(warning,denied)
                    Box {
                        if (!hasTarget) {
                            OutlinedButton(onClick={
                                when {
                                    denied && !shouldShowRequestPermissionRationale(BLUETOOTH_CONNECT) ->
                                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            "package:$packageName".toUri()))
                                    warning.isNotEmpty() && !denied -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                                    else -> choose()
                                }
                            }, shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
                                Icon(painterResource(R.drawable.bluetooth),null)
                                Spacer(Modifier.width(8.dp))
                                Text(when {
                                    denied -> Ui.allowAccess
                                    warning.isNotEmpty() -> Ui.bluetoothSettings
                                    else -> Ui.chooseAdapter
                                })
                            }
                        } else Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .clickable(role=Role.Button,onClick={ choose() }).padding(vertical=4.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            M3IconBox(bg=sheet,fg=blue) { Icon(painterResource(R.drawable.bluetooth),null,Modifier.size(20.dp)) }
                            Column(Modifier.weight(1f)) {
                                Text(if (isVirtual) Ui.virtualFk2Adapter else (device?.name ?: "ELM327"),
                                    style=MaterialTheme.typography.titleSmall)
                                Small(if (isVirtual) Ui.virtualFk2Subtitle else "${Ui.adapterVerifiedFk2} · •• ${device?.address?.takeLast(5).orEmpty()}")
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
                        }
                        DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                            devices.forEach { d ->
                                DropdownMenuItem(text={ Text((d.name ?: "Bluetooth")+"  ·  "+d.address.takeLast(5)) },
                                    onClick={ address=d.address; menu=false })
                            }
                            if (BuildConfig.DEBUG) {
                                DropdownMenuItem(text={ Text(Ui.virtualFk2Adapter) },
                                    onClick={ address=VIRTUAL_FK2_ADDRESS; menu=false })
                            }
                        }
                    }
                    if (hasTarget) {
                        Button(onClick={ start("",selectedAddress,honda,false,false,false,false) },enabled=enabled,
                            shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp)) {
                            Icon(painterResource(R.drawable.bluetooth),null,Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(Ui.connectMainActivity)
                        }
                        Row(Modifier.fillMaxWidth().clickable(role=Role.Switch) { setAutoRecord(!autoRecord) }
                            .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(Ui.autoRecord,style=MaterialTheme.typography.titleSmall)
                                Small(Ui.autoRecordSummary)
                            }
                            Switch(checked=autoRecord,onCheckedChange=setAutoRecord)
                        }
                        if (honda) {
                            HorizontalDivider()
                            val est = estimatePollProfile(priority, customGroups)
                            val hz = "%.1f".format(uiLocale, est.coreHz)
                            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .clickable(role=Role.Button,onClick=onOpenPolling)
                                .heightIn(min=46.dp).padding(vertical=4.dp),
                                verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Small(Ui.pollPresetTitle)
                                    Text("${priority.title} · ${Ui.shortHzPill(hz)}",
                                        style=MaterialTheme.typography.titleSmall,color=blue)
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
                            }
                        }
                    }
                }
            }

            // Quick parked tools (2 clean M3 bento cards)
            if (hasTarget) {
                Text(Ui.quickToolsParked,style=MaterialTheme.typography.labelMedium,color=blue)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Surface(color=sheet,shape=MaterialTheme.shapes.large,
                        modifier=Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable(enabled=enabled,onClick=onScanFaults)) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            M3IconBox { Icon(Icons.Default.Search,null,Modifier.size(20.dp)) }
                            Text(Ui.scanFaultsTile,style=MaterialTheme.typography.titleSmall)
                            Small(Ui.scanFaultsSub)
                        }
                    }
                    Surface(color=sheet,shape=MaterialTheme.shapes.large,
                        modifier=Modifier.weight(1f).clip(MaterialTheme.shapes.large).clickable(enabled=enabled,onClick=onOpenFcan)) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            M3IconBox(fg=mint) { Icon(painterResource(R.drawable.signal),null,Modifier.size(20.dp)) }
                            Text(Ui.stream100HzTile,style=MaterialTheme.typography.titleSmall)
                            Small(Ui.stream100HzSub)
                        }
                    }
                }
            }

            // Demo drives without adapter
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                Text(Ui.tryWithoutAdapter,style=MaterialTheme.typography.labelMedium,color=blue)
                Small(Ui.demoDrivesBadge)
            }
            Surface(color=sheet,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal=16.dp)) {
                    listOf(Ui.parked to "parking.tsv",Ui.dRManoeuvres to "shift.tsv").forEachIndexed { i,(title,file) ->
                        Row(Modifier.fillMaxWidth().clickable(enabled=enabled,role=Role.Button,onClickLabel=Ui.play) {
                            start(file,"",true,false,false,false,false)
                        }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).background(tint,CircleShape),contentAlignment=Alignment.Center) {
                                Icon(Icons.Default.PlayArrow,null,tint=MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                Text(title,style=MaterialTheme.typography.titleSmall,color=ink)
                                Small(if (i==0) Ui.clutchAndTcmVoltage else Ui.threeDirectionChanges)
                            }
                            Small(if (i==0) "0:24" else "1:34")
                        }
                        if (i==0) HorizontalDivider(Modifier.padding(start=52.dp))
                    }
                }
            }
            Small(Ui.onlyOperateRecordingControlsWhileParked)
        }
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

@Composable private fun CollectResults(summary: CollectSummary, exportLog: (String)->Unit) {
    Sheet {
        Text("${Ui.collectDone} · ${summary.bus}",style=MaterialTheme.typography.titleMedium)
        summary.items.forEachIndexed { idx,item ->
            if (idx>0) HorizontalDivider()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(if (item.ok) "✓" else "—",color=if (item.ok) mint else accent,
                    style=MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f)) {
                    Text(item.label,style=MaterialTheme.typography.bodyMedium)
                    Small(item.detail)
                }
            }
        }
        if (summary.logSaved) {
            Small(Ui.collectSavedHint)
            if (summary.logFile.isNotEmpty()) Button(onClick={ exportLog(summary.logFile) },
                modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium) {
                Text(Ui.exportElmLog)
            }
        }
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
        1 -> it.name.startsWith("Replay-") || it.name.startsWith("FCAN-")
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
