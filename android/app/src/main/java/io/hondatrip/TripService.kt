package io.hondatrip

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import java.io.Closeable
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

fun now() = SystemClock.elapsedRealtime()
data class Point(val time: Long, val value: Double)
data class Meter(val value: String, val time: Long)
data class Panel(
    val active: Boolean=false, val replay: Boolean=false, val ready: Boolean=false,
    val recording: Boolean=false, val seconds: Long=0, val count: Int=0,
    val status: String="", val error: String="", val issues: Int=0, val elm: Boolean=false,
    val values: Map<String,Meter> = emptyMap(), val rates: Map<String,String> = emptyMap(),
    val plots: Map<String,List<Point>> = emptyMap(), val failures: Map<String,String> = emptyMap(),
    val paused: Boolean=false, val speed: Int=1, val honda: Boolean=false, val position: String="", val refreshed: Long=0,
    val thermal: ThermalSnapshot?=null, val intervals: Map<String,Long> = emptyMap(), val pairMs: Long?=null
)

class TripService : Service() {
    companion object {
        @Volatile var panel = Panel()
            private set
        @Volatile var instance: TripService? = null
            private set
    }
    @Volatile private var socket: Closeable? = null
    @Volatile private var running = false
    @Volatile var paused = false
    @Volatile var speed = 1
    private val actions = ConcurrentLinkedQueue<Boolean>()
    private val values = mutableMapOf<String,Meter>()
    private val rates = mutableMapOf<String,MutableList<Long>>()
    private val plots = mutableMapOf<String,MutableList<Point>>()
    private val failures = mutableMapOf<String,String>()
    private lateinit var decoder: Decoder
    private var journal: Journal? = null
    private var diagnostic: Journal? = null
    private val intervals=mutableMapOf<String,Long>()
    private val lastReply=mutableMapOf<String,Long>()
    private var pairMs: Long?=null
    private val monitor = ThermalMonitor()
    private var thermal: ThermalSnapshot?=null
    private var total = 0
    private var checking = true
    private var errors = 0
    private var status = ""
    private var error = ""
    private var position = ""
    private var replay = false
    private var honda = false
    private var elm = false
    private var probe = false
    private val profile get() = if (honda) decoder.profile else "obd-ii@1"
    private val directory get() = File(filesDir,"trips").apply { mkdirs() }

    fun record(start: Boolean) { actions.add(start) }
    fun disconnect() {
        running=false
        runCatching { socket?.close() }
    }
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() {
        if (instance===this) instance=null
        disconnect()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val pending = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"trip").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(if (replay) "H-Shift • Воспроизведение" else "H-Shift • Bluetooth")
            .setContentText(if (journal!=null) "Идёт запись • нажми, чтобы открыть" else "Мониторинг параметров")
            .setContentIntent(pending).setOngoing(true).build()
    }

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent==null || instance!=null) return START_NOT_STICKY
        val source = intent.getStringExtra("source").orEmpty()
        replay = source.isNotEmpty()
        honda = if (replay) !source.startsWith("OBD-") else intent.getBooleanExtra("honda",true)
        probe = intent.getBooleanExtra("probe",false)
        running=true
        instance=this
        status = if (replay) "Загрузка фрагмента" else "Подключение Bluetooth"
        publish()
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("trip","Поездка",NotificationManager.IMPORTANCE_LOW))
            if (Build.VERSION.SDK_INT>=34) startForeground(1,notification(),if (replay)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(1,notification())
        } catch (e: Exception) {
            panel=Panel(error="Сервис недоступен • проверь разрешения Bluetooth")
            stopSelf()
            return START_NOT_STICKY
        }
        thread(name="HondaTrip") {
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"HondaTrip:poll")
            try {
                wake.acquire()
                try {
                    decoder=Decoder(assets.open("catalog.tsv"))
                    if (replay) play(source) else connect(intent.getStringExtra("device")!!)
                } finally {
                    wake.release()
                }
                if (!running) status="Отключено"
                else if (probe) {
                    val gotRobot=rates.keys.any { it.startsWith("24") }
                    val gotFi=rates.keys.any { it.startsWith("26") }
                    status+="\nOBD "+(if ("010C" in rates) "✓" else "—")
                    if (honda) status+="  ·  PGM-FI "+(if (gotFi) "✓" else "—")+"  ·  i-SHIFT "+(if (gotRobot) "✓" else "—")
                    status+="\nЖурнал сохранён в «Поездки → ELM»"
                }
            } catch (e: Exception) {
                status=if (running) "Сеанс завершён" else "Отключено"
                if (running) error=when(e) {
                    is SecurityException -> "Разреши доступ к Bluetooth"
                    is java.io.IOException -> if (e.message=="Тайм-аут ELM") "Тайм-аут ELM" else
                        "Ошибка связи или файла • проверь адаптер, Car Scanner и память"
                    else -> e.message ?: "Ошибка сеанса"
                }
            } finally {
                running=false
                runCatching { socket?.close() }
                for (j in listOfNotNull(journal,diagnostic)) runCatching { j.finish() }
                    .onFailure { error="Ошибка записи • проверь свободное место" }
                journal=null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                panel=Panel(status=status,error=error,issues=errors,count=total)
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun connect(address: String) {
        val bt = getSystemService(BluetoothManager::class.java).adapter ?: error("Нет Bluetooth Classic")
        val device = bt.getRemoteDevice(address)
        diagnostic=Journal(directory,"ELM",profile,emptyList(),now())
        val spp = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        val port = device.createRfcommSocketToServiceRecord(spp)
        socket=port
        if (!running) return
        Wire(port.inputStream,port.outputStream,port).use { wire ->
            wire.deadline(12000) { port.connect() }
            val pace = Pace.valueOf(getSharedPreferences("display",MODE_PRIVATE).getString("pace",null) ?: Pace.NORMAL.name)
            Polling(decoder,honda,wire,::now,::accept,{
                status=it
                publish()
            },pace).run(probe, onReady={ checking=false }) { handleActions(); running }
        }
    }

    private fun handleActions() {
        while (true) {
            val start = actions.poll() ?: break
            if (start && journal==null && total>0) {
                val kind = if (replay) "Replay" else if (honda) "FK2" else "OBD"
                journal=Journal(directory,kind,profile,decoder.columns,now())
            } else if (!start) {
                journal?.finish()
                journal=null
            }
            getSystemService(NotificationManager::class.java).notify(1,notification())
            publish()
        }
    }

    private fun play(source: String) {
        val csv = source.endsWith(".csv")
        require(source==File(source).name)
        val input = if (csv) File(directory,source).inputStream() else assets.open(source)
        status = when (source) {
            "parking.tsv" -> "Стоянка • двигатель и коробка"
            "shift.tsv" -> "Манёвры • три смены D/R"
            else -> "Просмотр • "+source.removeSuffix(".csv")
        }
        var prev: Long? = null
        input.bufferedReader().useLines { lines ->
            for (line in lines.drop(if (csv) 1 else 0)) {
                if (!running) return
                val a = Archive.parse(line,csv)
                val ms=a.received.toEpochMilli()
                var wait=ms-(prev ?: ms)
                prev=ms
                var tick=now()
                while (running && (wait>0 || paused)) {
                    handleActions()
                    if (paused!=panel.paused || speed!=panel.speed || journal?.let { (now()-it.since)/1000 != panel.seconds }==true) publish()
                    Thread.sleep(25)
                    val t=now()
                    if (!paused) wait-=(t-tick)*speed
                    tick=t
                }
                if (!running) return
                handleActions()
                val d=if (a.status=="OK") decoder.decode(a.rx,a.payload) else null
                val q=a.request.ifEmpty {
                    val ids=d?.groups.orEmpty()
                    if (a.payload.startsWith("62")) "22"+ids.joinToString("") else "01"+ids.joinToString("") { it.drop(2) }
                }
                val time=now()
                position=a.received.toString().substring(11,19)+" UTC"
                accept(Sample(a.sent,a.received,time-(ms-a.sent.toEpochMilli()).coerceAtLeast(0),time,
                    if (a.rx.isEmpty()) "" else physical(a.rx).tx,a.rx,q,a.payload,"",a.status,d))
            }
        }
        status="Фрагмент завершён • $total ответов"
    }

    private fun accept(s: Sample) {
        diagnostic?.append(s)
        if (s.request.startsWith("AT")) {
            if (s.request=="ATE0" && s.status=="OK") elm=true
            return
        }
        if (s.request!="0100" && s.start >= (journal?.since ?: Long.MAX_VALUE)) journal?.append(s)
        val thermalTime = if (replay) s.received.toEpochMilli() else s.end
        if (s.data==null && s.status!="OK") {
            errors++
            val key=s.request.removePrefix("22")
            failures[key]=s.status
            error="$key • ${s.status}"
            val bad=decoder.fields.filter { it.group==key }.map { it.key }
            bad.forEach { values.remove(it) }
            thermal=monitor.accept(emptyMap(),thermalTime,bad)
            if (key=="2490") listOf("request_code","actual_code","gear_estimate","lever").forEach { values.remove(it) }
        }
        s.data?.let { data ->
            total++
            thermal=monitor.accept(data.values,thermalTime)
            for (group in data.groups) {
                lastReply.put(group,s.end)?.let { intervals[group]=s.end-it }
                if (group=="2610") pairMs=lastReply["2480"]?.let { s.end-it }
                failures.remove(group)
                rates.getOrPut(group) { mutableListOf() }.add(s.end)
            }
            for ((key,value) in data.values) {
                values[key]=Meter(value,s.end)
                if (key in listOf("TCM_CLTPOSRQ","TCM_CLTPOSACT","TCM_NEW","ECM_rpm","FI_NE","TCM_ECLAMT","speed_kmh")) {
                    val points=plots.getOrPut(key) { mutableListOf() }
                    points.add(Point(s.end,value.toDouble()))
                    while (points.size>300 || points.first().time < s.end-30000) points.removeAt(0)
                }
            }
        }
        publish()
    }

    private fun publish() {
        val t=now()
        val hz=rates.mapValues { (_,times) ->
            times.removeAll { it < t-10000 }
            if (times.size<2 || t-times.last()>3000 || times.first()==times.last()) "—"
            else displayNumber(((times.size-1)*1000.0/(times.last()-times.first())).toString())
        }
        panel=Panel(true,replay,total>0 && !probe && (replay || !checking),journal!=null,journal?.let { (t-it.since)/1000 } ?: 0,
            journal?.count ?: total,status,error,errors,elm,values.toMap(),hz,plots.mapValues { it.value.toList() },
            failures.toMap(),paused,speed,honda,position,t,thermal,intervals.toMap(),pairMs)
    }
}
