package io.hondatrip

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("display",MODE_PRIVATE) }
    private val dir by lazy { File(filesDir,"trips").apply { mkdirs() } }
    private val decoder by lazy { Decoder(assets.open("catalog.tsv")) }
    private var devices by mutableStateOf<List<BluetoothDevice>>(emptyList())
    private var warning by mutableStateOf("")
    private var address by mutableStateOf("")
    private var honda by mutableStateOf(true)
    private val hasBt get() = Build.VERSION.SDK_INT<31 || checkSelfPermission(BLUETOOTH_CONNECT)==PERMISSION_GRANTED

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        honda = state?.getBoolean("honda",true) ?: true
        enableEdgeToEdge()
        setContent {
            var mode by remember { mutableStateOf(Mode.valueOf(prefs.getString("mode",null) ?: Mode.SYSTEM.name)) }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic",false)) }
            var appearance by remember { mutableStateOf(false) }
            TripTheme(mode,dynamic) {
                App { appearance=true }
                if (appearance) Appearance(mode,dynamic,{ m,d ->
                    mode=m
                    dynamic=d
                    prefs.edit().putString("mode",m.name).putBoolean("dynamic",d).apply()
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
        if (!hasBt) { warning="Нужен доступ к устройствам поблизости"; return }
        val bt = getSystemService(BluetoothManager::class.java).adapter
        devices=if (bt?.isEnabled==true) bt.bondedDevices.filter { it.type!=BluetoothDevice.DEVICE_TYPE_LE }
            .sortedByDescending { it.name.orEmpty().contains(Regex("OBD|ELM",RegexOption.IGNORE_CASE)) } else emptyList()
        warning=when {
            bt==null -> "Устройство не поддерживает Bluetooth Classic"
            !bt.isEnabled -> "Включи Bluetooth в настройках"
            devices.isEmpty() -> "Сначала создай пару с ELM327 в настройках Bluetooth"
            else -> ""
        }
    }

    @Composable
    private fun App(appearance: () -> Unit) {
        val catalog=remember { sensorCatalog(decoder.fields) }
        val lookup=remember { catalog.associateBy { it.field.key } }
        var layout by remember { mutableStateOf(readLayout(prefs.getString("layout",null))) }
        var editor by remember { mutableStateOf(false) }
        var paceDialog by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }
        var pace by remember { mutableStateOf(Pace.valueOf(prefs.getString("pace",null) ?: Pace.NORMAL.name)) }
        var p by remember { mutableStateOf(TripService.panel) }
        var time by remember { mutableLongStateOf(now()) }
        var page by rememberSaveable { mutableIntStateOf(0) }
        var recovered by remember { mutableStateOf(false) }
        var files by remember { mutableStateOf(emptyList<File>()) }
        var importing by remember { mutableStateOf(false) }
        var refresh by remember { mutableIntStateOf(0) }
        val notify=rememberLauncherForActivityResult(RequestPermission()) {}
        val scope=rememberCoroutineScope()
        val importTrips = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty() && !importing && TripService.instance == null) scope.launch {
                importing = true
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
                    val summary = "Добавлено: ${results.count { it == true }} · Уже есть: ${results.count { it == false }}" +
                        " · Ошибок: ${results.count { it == null }}"
                    Toast.makeText(this@MainActivity, summary, Toast.LENGTH_LONG).show()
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
                Toast.makeText(this@MainActivity,if (result.isSuccess) "CSV сохранён" else "Ошибка экспорта",Toast.LENGTH_LONG).show()
            }
        }
        LaunchedEffect(Unit) {
            if (TripService.instance==null) withContext(Dispatchers.IO) {
                runCatching { Journal.recover(dir) }.onFailure { withContext(Dispatchers.Main) { warning="Ошибка восстановления CSV" } }
            }
            recovered=true
            while (isActive) {
                p=TripService.panel
                time=now()
                delay(250)
            }
        }
        LaunchedEffect(page,p.active,recovered,refresh) {
            if (page==2) files=withContext(Dispatchers.IO) {
                dir.listFiles().orEmpty().filter { it.extension=="csv" }.sortedByDescending { it.lastModified() }
            }
        }
        fun start(source: String="", address: String="", honda: Boolean=true, probe: Boolean=false) {
            if (importing || !recovered || TripService.instance!=null) return
            page=0
            startForegroundService(Intent(this,TripService::class.java).putExtra("source",source)
                .putExtra("device",address).putExtra("honda",honda).putExtra("probe",probe))
            if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(POST_NOTIFICATIONS)!=PERMISSION_GRANTED)
                notify.launch(POST_NOTIFICATIONS)
        }
        if (paceDialog) PaceDialog(pace,p.active,{
            pace=it
            prefs.edit().putString("pace",it.name).apply()
        },{ paceDialog=false })
        if (editor) {
            Surface(color=paper,modifier=Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
                    LayoutEditor(layout,catalog,{
                        layout=it
                        prefs.edit().putString("layout",layoutJson(it)).apply()
                        editor=false
                    },{ editor=false })
                }
            }
            return
        }
        Scaffold(containerColor=paper, bottomBar={
            Column {
                if (p.active && p.ready) RecordBar(p)
                NavigationBar(containerColor=sheet, tonalElevation=0.dp) {
                    listOf("Панель","Датчики","Поездки").forEachIndexed { i,s ->
                        NavigationBarItem(selected=page==i,onClick={ page=i },
                            icon={ Icon(listOf(Icons.Default.Home,Icons.AutoMirrored.Filled.List,Icons.Default.DateRange)[i],null) },
                            label={ Text(s) })
                    }
                }
            }
        }) { insets ->
            Column(Modifier.fillMaxSize().padding(insets).padding(horizontal=16.dp).widthIn(max=760.dp)) {
                Row(Modifier.fillMaxWidth().height(58.dp),verticalAlignment=Alignment.CenterVertically) {
                    Image(androidx.compose.ui.res.painterResource(R.drawable.trip),null,
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                    Text("H-Shift",Modifier.padding(start=9.dp).weight(1f),fontWeight=FontWeight.Bold,
                        fontSize=23.sp,letterSpacing=(-.8).sp,color=ink)
                    if (p.active && !p.recording) TextButton(onClick={ TripService.instance?.disconnect(); page=0 }) {
                        Text(if (p.replay) "Завершить" else if (p.ready) "Отключить" else "Отмена")
                    } else if (p.recording) Text("● ЗАПИСЬ",fontSize=11.sp,color=accent,fontWeight=FontWeight.Bold)
                    Box {
                        IconButton(onClick={ menu=true }) { Icon(Icons.Default.Settings,"Настройки",tint=ink) }
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                            DropdownMenuItem(text={ Text("Моя панель") },leadingIcon={Icon(Icons.Default.Edit,null)},
                                onClick={menu=false; editor=true})
                            DropdownMenuItem(text={ Text("Скорость опроса") },leadingIcon={Icon(Icons.Default.Refresh,null)},
                                onClick={menu=false; paceDialog=true})
                            DropdownMenuItem(text={ Text("Оформление") },leadingIcon={Icon(Icons.Default.Star,null)},
                                onClick={menu=false; appearance()})
                        }
                    }
                }
                if (p.active && p.replay) Playback(p)
                when(page) {
                    0 -> if (p.active) Dashboard(p,time,layout,lookup) { editor=true } else Setup(p,::start)
                    1 -> Sensors(decoder,p,time,honda)
                    2 -> Trips(files,p.active,{ start(it.name) },{ save=it.name; export.launch(save) }, importing) {
                        importTrips.launch(arrayOf("*/*"))
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Composable
    private fun Setup(p: Panel, start: (String,String,Boolean,Boolean)->Unit) {
        var menu by remember { mutableStateOf(false) }
        val device=devices.find { it.address==address } ?: devices.firstOrNull()
        val permission=rememberLauncherForActivityResult(RequestPermission()) { refreshDevices(); menu=devices.isNotEmpty() }
        fun choose() {
            if (!hasBt) permission.launch(BLUETOOTH_CONNECT) else {
                refreshDevices()
                menu=devices.isNotEmpty()
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if (p.status!="" || p.error!="") Note(listOf(p.status,p.error).filter { it!="" }.joinToString(" • "),p.error!="")
            Sheet {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(tint,CircleShape),contentAlignment=Alignment.Center) {
                        val symbolColor=blue
                        Canvas(Modifier.size(24.dp)) {
                            val w=size.width/24
                            val points=listOf(6 to 7,17 to 17,12 to 22,12 to 2,17 to 7,6 to 17)
                            points.zipWithNext().forEach { (a,b) -> drawLine(symbolColor,Offset(a.first*w,a.second*w),
                                Offset(b.first*w,b.second*w),2*w,StrokeCap.Round) }
                        }
                    }
                    Column(Modifier.padding(start=12.dp)) {
                        Heading("Подключение")
                        Small("ELM327  ·  Bluetooth Classic")
                    }
                }
                Box {
                    OutlinedButton(onClick={ choose() },modifier=Modifier.fillMaxWidth().heightIn(min=58.dp),
                        shape=RoundedCornerShape(16.dp)) {
                        Text(device?.name ?: "Выбрать адаптер",Modifier.weight(1f),fontSize=16.sp,color=ink)
                        if (device!=null) Small("•• "+device.address.takeLast(5))
                        Icon(Icons.Default.ArrowDropDown,null)
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                        devices.forEach { d -> DropdownMenuItem(text={ Text((d.name ?: "Bluetooth")+"  •  "+d.address.takeLast(5)) },
                            onClick={ address=d.address; menu=false }) }
                    }
                }
                if (warning!="") {
                    Small(warning)
                    TextButton(onClick={ startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }) { Text("Настройки Bluetooth") }
                }
                Small("ПРОФИЛЬ АВТОМОБИЛЯ")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("Honda FK2","OBD-II").forEachIndexed { i,label ->
                        val selected=honda==(i==0)
                        Surface(onClick={honda=i==0},shape=RoundedCornerShape(14.dp),modifier=Modifier.weight(1f),
                            color=if (selected) tint else paper) {
                            Row(Modifier.padding(vertical=13.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                                if (selected) Icon(Icons.Default.Check,null,Modifier.size(18.dp),tint=blue)
                                Text(" $label",color=if (selected) blue else muted,fontWeight=FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Small(if (honda) "Civic FK2 2007 • двигатель и i-SHIFT" else "Стандартные параметры двигателя")
                Button(onClick={ if (device==null) choose() else start("",device.address,honda,false) },
                    modifier=Modifier.fillMaxWidth().height(54.dp)) { Text("Подключиться",fontSize=17.sp) }
                TextButton(onClick={ if (device==null) choose() else start("",device.address,honda,true) },
                    modifier=Modifier.align(Alignment.CenterHorizontally)) { Text("Проверить связь на стоянке") }
            }
            Sheet {
                Heading("Воспроизведение")
                Small("Записи с Civic FK2 • без адаптера")
                listOf("Стоянка" to "parking.tsv","Манёвры D/R" to "shift.tsv").forEachIndexed { i,(title,file) ->
                    Row(Modifier.fillMaxWidth().clickable { start(file,"",true,false) }.padding(vertical=5.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).background(mint.copy(alpha=.12f),CircleShape),contentAlignment=Alignment.Center) {
                            Icon(Icons.Default.PlayArrow,"Запустить $title",tint=mint)
                        }
                        Column(Modifier.weight(1f).padding(start=12.dp)) {
                            Text(title,fontWeight=FontWeight.SemiBold,color=ink)
                            Small(if (i==0) "Сцепление и питание TCM" else "Три переключения вперёд и назад")
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=muted)
                    }
                }
            }
            Small("Перед подключением закрой Car Scanner. Управляй записью только на стоянке.")
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable fun Small(text: String) = Text(text,color=muted,fontSize=13.sp,lineHeight=18.sp)
@Composable fun Heading(text: String) = Text(text,fontWeight=FontWeight.Bold,color=ink,fontSize=19.sp,letterSpacing=(-.4).sp)
@Composable fun Note(s: String,problem: Boolean=false) {
    Text(s,Modifier.fillMaxWidth().background(if (problem) accent.copy(alpha=.10f) else tint,
        RoundedCornerShape(14.dp)).padding(12.dp),color=if (problem) accent else blue,fontSize=14.sp)
}
@Composable fun Sheet(content: @Composable ColumnScope.()->Unit) {
    Surface(color=sheet,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}

@Composable private fun Trips(files: List<File>,active: Boolean,play: (File)->Unit,save: (File)->Unit, importing: Boolean, load: ()->Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val filtered=files.filter { when(tab) {
        0 -> it.name.startsWith("FK2-") || it.name.startsWith("OBD-")
        1 -> it.name.startsWith("Replay-")
        else -> it.name.startsWith("ELM-")
    } }
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                Heading("Поездки")
                TextButton(onClick=load, enabled=!active && !importing) {
                    Text(if (importing) "Импорт…" else "Импорт CSV")
                }
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("Машина","Повторы","ELM").forEachIndexed { i,title ->
                    FilterChip(selected=tab==i,onClick={tab=i},label={Text(title)})
                }
            }
        }
        if (filtered.isEmpty()) item { Note(if (tab==2) "Здесь будут журналы проверки и подключения." else "Завершённые записи появятся здесь.") }
        if (active) item { Small("Для просмотра заверши текущий сеанс.") }
        items(filtered) { f ->
            Sheet {
                Text(java.text.SimpleDateFormat("dd MMMM yyyy  ·  HH:mm:ss",java.util.Locale.forLanguageTag("ru")).format(java.util.Date(f.lastModified())),
                    fontWeight=FontWeight.Bold)
                Small(f.name.substringBefore('-')+"  •  "+(f.length()/1024)+" КБ"+
                    if ("recovered" in f.name) " • восстановлено" else "")
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if (tab!=2) OutlinedButton(onClick={play(f)},enabled=!active && !importing) { Text("Просмотр") }
                    Button(onClick={save(f)}) { Text("Экспорт CSV") }
                }
            }
        }
    }
}
