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
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

fun now() = SystemClock.elapsedRealtime()
data class Point(val time: Long, val value: Double)
internal data class ClutchTrend(val points: List<Point>) {
    val duration=points.last().time-points.first().time
    val change=(points.last().value-points.first().value).toInt()
    // Presentation cue, not an i-SHIFT overheat threshold.
    val risingFast=duration>=5000 && change*1000L>=duration
}

internal fun clutchTrend(points: List<Point>,now: Long): ClutchTrend? {
    val last=points.lastOrNull() ?: return null
    if (now-last.time !in 0L until 4000L) return null
    var start=points.lastIndex
    while (start>0 && last.time-points[start-1].time<=20000 &&
        points[start].time-points[start-1].time in 1L until 4000L) start--
    if (last.time-points[start].time<1000) return null
    return ClutchTrend(points.subList(start,points.size))
}

data class Meter(val value: String, val time: Long)
enum class SessionEnd { DISCONNECTED, REPLAY_FINISHED, FAILED }
data class Panel(
    val active: Boolean=false, val replay: Boolean=false, val ready: Boolean=false,
    val recording: Boolean=false, val seconds: Long=0, val count: Int=0,
    val status: String="", val error: String="", val issues: Int=0, val elm: Boolean=false,
    val values: Map<String,Meter> = emptyMap(), val rates: Map<String,Double?> = emptyMap(),
    val plots: Map<String,List<Point>> = emptyMap(), val failures: Map<String,String> = emptyMap(),
    val paused: Boolean=false, val speed: Int=1, val honda: Boolean=false, val position: String="", val refreshed: Long=0,
    val thermal: ThermalSnapshot?=null, val intervals: Map<String,Long> = emptyMap(), val pairMs: Long?=null,
    val elapsedMs: Long=0, val durationMs: Long=0, val seeking: Boolean=false, val sampleAge: Long=0,
    val marks: List<ShiftMark> = emptyList(), val indexing: Boolean=false, val indexFailed: Boolean=false,
    val testing: Boolean=false, val testMs: Long=0, val results: List<GroupResult> = emptyList(),
    val readingCodes: Boolean=false, val faults: FaultRead?=null, val shifts: List<ShiftTime> = emptyList(),
    val vehicle: VehicleState = VehicleState(), val notes: List<Long> = emptyList(),
    val slipTrace: List<Point> = emptyList(), val source: String="", val end: SessionEnd?=null,
    val learning: LearningSession=LearningSession(), val collectResult: CollectSummary?=null,
    val fcan: FcanState = FcanState(), val scanDone: Boolean = false
)

// A paused replay keeps its samples across language changes.
internal fun Panel.rate(group: String) = rates[group]?.let { displayNumber(it.toString()) }

private fun replayStatus(source: String) = when (source) {
    "parking.tsv" -> Ui.parkedEngineAndGearbox
    "shift.tsv" -> Ui.manoeuvresThreeDRChanges
    else -> Ui.replayTripService + source.removeSuffix(".csv")
}

internal val Panel.displayStatus: String
    get() = when (end) {
        SessionEnd.DISCONNECTED -> Ui.disconnected
        SessionEnd.REPLAY_FINISHED -> Ui.clipEndedReplies(count)
        SessionEnd.FAILED -> Ui.sessionEnded
        null -> if (replay && ready && source.isNotEmpty()) replayStatus(source) else status
    }

class TripService : Service() {
    companion object {
        @Volatile var panel = Panel()
            private set
        @Volatile var instance: TripService? = null
            private set
        @Volatile var checkedAdapter: Pair<String,String>?=null
            private set
    }
    @Volatile private var socket: Closeable? = null
    @Volatile private var running = false
    @Volatile var paused = false
    @Volatile var speed = 1
    @Volatile private var fcanChannel = FcanChannel.TORQUE_19E
    @Volatile private var fcanRecord = false
    private var fcanState = FcanState()
    fun setFcanChannel(ch: FcanChannel) { fcanChannel = ch }
    fun setFcanRecord(on: Boolean) { fcanRecord = on }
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
    private var monitor = ThermalMonitor()
    private var learning=LearningMonitor()
    private var healthCollector: HealthCollector?=null
    private var diaryVehicle=DEFAULT_CAR
    private var lastCheckpoint=0L
    private var collectSummary: CollectSummary?=null
    private val requestedTime=AtomicLong(-1)
    private val faultRequest=java.util.concurrent.atomic.AtomicBoolean()
    @Volatile private var vehicle: VehicleSession?=null
    private var faults: FaultRead?=null
    private val history=ShiftHistory()
    private val library by lazy { TripLibrary(this) }
    @Volatile private var recordingName=""
    @Volatile private var recordingStart=-1L
    @Volatile private var notes=emptyList<Long>()
    @Volatile private var trace=emptyList<Point>()
    private var replayName=""

    fun bookmark(): Boolean {
        val current=panel
        val name=if (current.replay) replayName else recordingName
        if (name.isEmpty() || current.seeking || !current.ready) return false
        val ms=if (current.replay) current.elapsedMs.coerceAtMost(current.durationMs)
            else if (current.recording && recordingStart>=0) now()-recordingStart else return false
        val next=addMoment(notes,ms)
        library.save(name,next)
        notes=next
        return true
    }
    private val sessionStart=now()
    @Volatile private var shifts=emptyList<ShiftTime>()

    fun readCodes() {
        val current=panel
        if (current.ready && !current.replay && !current.testing && !current.readingCodes && vehicle?.busy!=true)
            faultRequest.compareAndSet(false,true)
    }
    fun requestVehicle(task: VehicleTask) {
        val p=panel
        if (p.ready && !p.replay && !p.testing && !faultRequest.get() && !p.recording && !p.moving)
            vehicle?.request(task)
    }
    private var elapsedMs=0L
    private var durationMs=0L
    private var replayTime=0L
    private var lastThermalTime=0L
    private var seeking=false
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
    private var collect = false
    private var scanOnly = false
    private var fcanMode = false
    private var benchmark=false
    private var passive=false
    private var test: PollTest?=null
    @Volatile private var marks=emptyList<ShiftMark>()
    @Volatile private var indexing=false
    @Volatile private var indexFailed=false
    private val profile get() = if (honda) decoder.profile else "obd-ii@1"
    private val directory get() = File(filesDir,"trips").apply { mkdirs() }

    fun record(start: Boolean) { actions.add(start) }
    fun seek(ms: Long) {
        if (panel.replay && !panel.recording) requestedTime.set(ms.coerceIn(0,panel.durationMs))
    }
    fun disconnect() {
        running=false
        // Let a running ATMA receive its timed stop character before closing RFCOMM.
        if (!passive) runCatching { socket?.close() }
    }
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() {
        if (instance===this) instance=null
        disconnect()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    internal fun refreshNotification() {
        val notifications=getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("trip",Ui.trip,NotificationManager.IMPORTANCE_LOW))
        notifications.notify(1,notification())
    }

    private fun notification(): Notification {
        val pending = PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,"trip").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(if (replay) Ui.hShiftPlayback else "H-Shift • Bluetooth")
            .setContentText(if (journal!=null) Ui.recordingTapToOpen else Ui.monitoringSensors)
            .setContentIntent(pending).setOngoing(true).build()
    }

    @SuppressLint("WakelockTimeout")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent==null || instance!=null) return START_NOT_STICKY
        val source = intent.getStringExtra("source").orEmpty()
        replay = source.isNotEmpty()
        honda = if (replay) !source.startsWith("OBD-") else intent.getBooleanExtra("honda",true)
        probe = intent.getBooleanExtra("probe",false)
        collect = !replay && intent.getBooleanExtra("collect",false)
        scanOnly = !replay && intent.getBooleanExtra("scan",false)
        fcanMode = !replay && intent.getBooleanExtra("fcan",false)
        if (fcanMode) {
            fcanChannel = runCatching { FcanChannel.valueOf(intent.getStringExtra("fcanChannel").orEmpty()) }
                .getOrDefault(FcanChannel.TORQUE_19E)
            fcanRecord = false
            fcanState = FcanState(active = true, channel = fcanChannel)
        }
        benchmark=!replay && intent.getBooleanExtra("benchmark",false)
        passive=!replay && intent.getBooleanExtra("passive",false)
        running=true
        instance=this
        status = if (replay) Ui.loadingClip else Ui.connectingViaBluetooth
        publish()
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("trip",Ui.trip,NotificationManager.IMPORTANCE_LOW))
            val simulator=BuildConfig.DEBUG && intent.getStringExtra("device")==VIRTUAL_FK2_ADDRESS
            if (Build.VERSION.SDK_INT>=34) startForeground(1,notification(),if (replay || simulator)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(1,notification())
        } catch (e: Exception) {
            panel=Panel(error=Ui.serviceUnavailableCheckBluetoothPermissions)
            stopSelf()
            return START_NOT_STICKY
        }
        thread(name="HondaTrip") {
            var end: SessionEnd?=null
            val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"HondaTrip:poll")
            try {
                wake.acquire()
                try {
                    decoder=Decoder(assets.open("catalog.tsv"))
                    if (replay) play(source,intent.getLongExtra("resumeMs",0)) else connect(intent.getStringExtra("device")!!)
                } finally {
                    wake.release()
                }
                if (!running) end=SessionEnd.DISCONNECTED
                else if (replay) end=SessionEnd.REPLAY_FINISHED
                else if (benchmark) status=Ui.testComplete(status)
                else if (collect) status=Ui.collectDone
                else if (scanOnly) status=Ui.scanComplete
                else if (fcanMode) status=Ui.fcanStopped
                else if (probe) {
                    val gotRobot=rates.keys.any { it.startsWith("24") }
                    val gotFi=rates.keys.any { it.startsWith("26") }
                    status+="\nOBD "+(if ("010C" in rates) "✓" else "—")
                    if (honda) status+="  ·  PGM-FI "+(if (gotFi) "✓" else "—")+"  ·  i-SHIFT "+(if (gotRobot) "✓" else "—")
                    status+=Ui.nlogSavedToTripsElm
                }
            } catch (e: Exception) {
                end=if (running) SessionEnd.FAILED else SessionEnd.DISCONNECTED
                if (running) error=when(e) {
                    is SecurityException -> Ui.allowBluetoothAccess
                    is java.io.IOException -> if (e.message=="Тайм-аут ELM") statusText("Тайм-аут ELM") else
                        Ui.connectionOrFileErrorCheckAdapter
                    else -> e.message?.let(::statusText) ?: Ui.sessionError
                }
            } finally {
                running=false
                runCatching { socket?.close() }
                for (j in listOfNotNull(journal,diagnostic)) runCatching { j.finish() }
                    .onFailure { error=Ui.recordingFailedCheckFreeSpace }
                journal=null
                healthCollector?.build(partial=end==SessionEnd.FAILED)?.let { entry ->
                    runCatching { DiaryStore.save(this@TripService,diaryVehicle,entry) }
                        .onFailure { error=Ui.recordingFailedCheckFreeSpace }
                        .onSuccess { if (!entry.diary.partial) runCatching { notifyDiary(diaryVehicle) } }
                }
                healthCollector=null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                panel=Panel(status=if (end==null) status else "",end=end,error=error,issues=errors,count=total,
                    testMs=test?.let { now()-it.start } ?: 0,results=test?.results().orEmpty(),
                    faults=faults,vehicle=vehicle?.snapshot() ?: VehicleState(),
                    collectResult=collectSummary,fcan=fcanState.copy(active=false),scanDone=scanOnly && faults!=null)
            }
        }
        return START_NOT_STICKY
    }

    private fun openConnection(address: String): Wire {
        if (BuildConfig.DEBUG && address == VIRTUAL_FK2_ADDRESS) {
            val lines = assets.open("shift.tsv").bufferedReader().useLines { it.toList() }
            val w = VirtualElm(decoder, lines).openWire()
            socket = w
            return w
        }
        val bt = getSystemService(BluetoothManager::class.java).adapter ?: error(Ui.bluetoothClassicUnavailable)
        val device = bt.getRemoteDevice(address)
        val spp = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
        val port = device.createRfcommSocketToServiceRecord(spp)
        socket=port
        if (!running) return Wire(port.inputStream,port.outputStream,port)
        val wire = Wire(port.inputStream,port.outputStream,port)
        wire.deadline(12000) { port.connect() }
        return wire
    }

    @SuppressLint("MissingPermission")
    private fun connect(address: String) {
        if (!passive && !fcanMode) diagnostic=Journal(directory,"ELM",profile,emptyList(),now())
        if (probe) checkedAdapter=null
        openConnection(address).use { wire ->
            if (!running) return
            if (fcanMode) {
                runFcanStream(wire, directory, ::now, { fcanChannel }, { fcanRecord }, { running }) { st ->
                    fcanState = st
                    status = "F-CAN 0x${st.channel.id} · ${st.hz.toInt()} Hz"
                    publish()
                }
                return
            }
            if (passive) {
                val protocol=checkNotNull(checkedAdapter?.takeIf { it.first==address }?.second) {
                    Ui.testThisAdapterSConnectionFirst
                }
                status=listenCan(wire,protocol,{running}) { status=it; publish() }
                return
            }
            val prefs=getSharedPreferences("display",MODE_PRIVATE)
            val pace=Pace.valueOf(prefs.getString("pace",null) ?: Pace.NORMAL.name)
            val priority=Priority.from(prefs.getString("priority",null))
            val customGroups=decodeCustomGroups(prefs.getString("custom_groups",null))
            val autoRecord=prefs.getBoolean("auto_record",false)
            if (!probe && !collect && !benchmark) vehicle=VehicleSession()
            val poll=Polling(decoder,honda,wire,::now,::accept,{
                status=it
                val identity=vehicle?.snapshot()?.identity
                if (identity?.maskedVin!=null && identity.model==null) honda=false
                publish()
            },pace,priority,vehicle,::publish,{
                faultRequest.get().also { if (it) publish() }
            },{ result ->
                faults = result
                faultRequest.set(false)
                publish()
            },customGroups)
            if (scanOnly) {
                poll.scanFaults { running }
                if (running) checkedAdapter=address to poll.canProtocol
                return
            }
            if (collect) {
                val logName = diagnostic?.file?.nameWithoutExtension?.let { "$it.csv" }.orEmpty()
                collectSummary=poll.collectUnverified { running }.copy(logFile = logName)
                if (running) checkedAdapter=address to poll.canProtocol
                return
            }
            poll.run(probe, onReady={
                honda=poll.hondaActive
                checking=false
                if (benchmark) test=PollTest(now())
                else if (!probe) {
                    if (honda) {
                        diaryVehicle=if (BuildConfig.DEBUG && address==VIRTUAL_FK2_ADDRESS) SIM_CAR else diaryCar()
                        healthCollector=HealthCollector("live-${UUID.randomUUID()}", "live",priority.name)
                        lastCheckpoint=now()
                    }
                    if (autoRecord) actions.add(true)
                }
            }) {
                if (!benchmark && vehicle?.busy!=true) handleActions()
                running && (test?.let { now()-it.start<TEST_MS } ?: true)
            }
            if (probe && running) checkedAdapter=address to poll.canProtocol
        }
    }

    private fun handleActions() {
        while (true) {
            val start = actions.poll() ?: break
            if (start && !seeking && journal==null && total>0) {
                val kind = if (replay) "Replay" else if (honda) "FK2" else "OBD"
                journal=Journal(directory,kind,profile,decoder.columns,now())
                if (!replay) {
                    recordingName=journal!!.file.nameWithoutExtension+".csv"
                    recordingStart=-1
                    notes=emptyList()
                }
            } else if (!start) {
                journal?.finish()
                journal=null
                if (!replay) recordingName=""
            }
            getSystemService(NotificationManager::class.java).notify(1,notification())
            publish()
        }
    }

    private fun play(source: String,resume: Long) {
        val csv = source.endsWith(".csv")
        require(source==File(source).name)
        status=replayStatus(source)
        fun open()=if (csv) File(directory,source).inputStream() else assets.open(source)
        ReplayCursor(csv,::open).use { cursor ->
            replayName=source
            durationMs=cursor.duration
            notes=library.notes(source).map { it.coerceIn(0,durationMs) }.distinct()
            if (resume in 1 until durationMs) {
                requestedTime.set(resume)
                paused=true
            }
            if (honda) {
                indexing=true
                thread(name="ShiftMarks") {
                    try {
                        val series=mutableListOf<Point>()
                        marks=shiftMarks(open(),csv,cursor.start,decoder,history,series) { running }
                        trace=series
                        shifts=history.snapshot
                    }
                    catch (_: Exception) { indexFailed=true }
                    finally { indexing=false }
                }
            }
            var tick=now()
            var lastUpdate=tick
            var saved=resume
            try {
                while (running) {
                    handleActions()
                    val target=requestedTime.getAndSet(-1)
                    val jump=target>=0 && journal==null
                    val wall=now()
                    if (jump) {
                        seeking=true
                        elapsedMs=target
                        publish()
                    } else if (!paused) elapsedMs+=(wall-tick)*speed
                    tick=wall
                    replayTime=cursor.start+elapsedMs
                    cursor.advance(elapsedMs,::resetReplay,{ running && requestedTime.get()<0 }) { a ->
                        val d=if (a.status=="OK") decoder.decode(a.rx,a.payload) else null
                        val q=a.request.ifEmpty {
                            val ids=d?.groups.orEmpty()
                            if (a.payload.startsWith("62")) "22"+ids.joinToString("") else "01"+ids.joinToString("") { it.drop(2) }
                        }
                        val time=now()
                        position=a.received.toString().substring(11,19)+" UTC"
                        accept(Sample(a.sent,a.received,time-(a.received.toEpochMilli()-a.sent.toEpochMilli()).coerceAtLeast(0),time,
                            if (a.rx.isEmpty()) "" else physical(a.rx).tx,a.rx,q,a.payload,"",a.status,d))
                    }
                    if (!running) return
                    if (requestedTime.get()>=0) continue
                    if (jump) {
                        tick=now()
                        seeking=false
                        if (cursor.finished) paused=true
                    }
                    if (cursor.finished && !paused) break
                    if (csv && (jump || paused!=panel.paused || elapsedMs-saved>=5000)) {
                        saved=elapsedMs
                        library.position(source,if (cursor.finished) 0 else elapsedMs)
                    }
                    if (jump || !panel.ready || paused!=panel.paused || speed!=panel.speed || panel.indexing!=indexing || notes!=panel.notes ||
                        (!paused && wall-lastUpdate>=125) || journal?.let { (wall-it.since)/1000!=panel.seconds }==true) {
                        publish()
                        lastUpdate=wall
                    }
                    Thread.sleep(25)
                }
            } finally {
                if (csv && !seeking) library.position(source,if (cursor.finished) 0 else elapsedMs)
            }
        }
    }

    private fun resetReplay() {
        values.clear()
        rates.clear()
        plots.clear()
        failures.clear()
        intervals.clear()
        lastReply.clear()
        pairMs=null
        monitor=ThermalMonitor()
        learning=LearningMonitor()
        thermal=null
        errors=0
        error=""
        total=0
        position=""
        elm=false
    }

    private fun accept(s: Sample) {
        diagnostic?.append(s)
        if (collect || scanOnly) {
            if (s.request=="ATE0" && s.status=="OK") elm=true
            return
        }
        // Keep diagnostic transactions out of recordings, replay and cadence metrics.
        if (s.request=="2224D4") {
            if (!replay && s.status=="OK" && s.start >= (journal?.since ?: Long.MAX_VALUE)) {
                journal?.append(s.copy(status="RAW"))
                if (recordingStart<0) recordingStart=s.end
            }
            return
        }
        if (s.request=="03" || s.request=="07" || s.request.startsWith("1902") || s.request in listOf("2224F0","2224F8","222400")) {
            return
        }
        test?.accept(s)
        if (benchmark && s.data?.values?.any { (key,v) ->
                key in listOf("speed_kmh","FI_VSP") && (v.toDoubleOrNull() ?: 0.0)>0
            }==true) error(Ui.testStoppedVehicleMoving)
        if (s.request.startsWith("AT")) {
            if (s.request=="ATE0" && s.status=="OK") elm=true
            return
        }
        if (s.request!="0100" && s.start >= (journal?.since ?: Long.MAX_VALUE)) {
            journal?.append(s)
            if (!replay && recordingStart<0) recordingStart=s.end
            if (s.data!=null && recordingName.isNotEmpty()) healthCollector?.recorded(recordingName,s.received.toEpochMilli())
        }
        val sampleTime = if (replay) s.received.toEpochMilli() else s.end
        lastThermalTime=sampleTime
        if (s.data==null && s.status!="OK") {
            errors++
            val key=s.request.removePrefix("22")
            healthCollector?.missed(key)
            failures[key]=statusText(s.status)
            error="$key • ${failures[key]}"
            val bad=decoder.fields.filter { it.group==key }.map { it.key }+decoder.extraKeys(key)
            bad.forEach { values.remove(it) }
            if ("TCM_CLTMP" in bad) plots.remove("TCM_CLTMP")
            thermal=monitor.accept(emptyMap(),sampleTime,bad)
            if (key=="2490") listOf("request_code","actual_code","gear_estimate","lever").forEach { values.remove(it) }
        }
        s.data?.let { data ->
            if (!replay && !probe && !collect && !benchmark) {
                healthCollector?.accept(s.received.toEpochMilli(), data)
                if (healthCollector!=null && s.end-lastCheckpoint>=120000) {
                    lastCheckpoint=s.end
                    healthCollector?.build(partial=true)?.let { entry ->
                        runCatching { DiaryStore.save(this,diaryVehicle,entry) }
                            .onFailure { error=Ui.recordingFailedCheckFreeSpace }
                    }
                }
            }
            if (!replay && "24D5" in data.groups) {
                history.accept(sampleTime-sessionStart,data.values)
                shifts=history.snapshot
            }
            total++
            thermal=monitor.accept(data.values,sampleTime)
            if (replay) data.clearMissingLearningFields(values)
            for (group in data.groups) {
                decoder.extraKeys(group).forEach { if (it !in data.values) values.remove(it) }
                lastReply.put(group,sampleTime)?.let { intervals[group]=sampleTime-it }
                if (group=="2610") pairMs=lastReply["2480"]?.let { sampleTime-it }
                failures.remove(group)
                val times=rates.getOrPut(group) { mutableListOf() }
                times.add(sampleTime)
                if (seeking) times.removeAll { it<sampleTime-10000 }
            }
            for ((key,value) in data.values) {
                values[key]=Meter(value,sampleTime)
                if (key in listOf("TCM_CLTPOSRQ","TCM_CLTPOSACT","TCM_NEW","ECM_rpm","FI_NE","TCM_ECLAMT","TCM_CLTMP","speed_kmh")) {
                    val points=plots.getOrPut(key) { mutableListOf() }
                    points.add(Point(sampleTime,value.toDouble()))
                    while (points.size>300 || points.first().time < sampleTime-30000) points.removeAt(0)
                }
            }
        }
        learning.accept(values,sampleTime,s.data?.groups.orEmpty())
        if (!replay) publish()
    }

    private fun publish() {
        val t=if (replay) replayTime else now()
        val hz=rates.mapValues { (_,times) ->
            times.removeAll { it < t-10000 }
            if (times.size<2 || t-times.last()>3000 || times.first()==times.last()) null
            else (times.size-1)*1000.0/(times.last()-times.first())
        }
        val ready=if (replay) position.isNotEmpty() else total>0 && !probe && !collect && !scanOnly && !fcanMode && !checking && !benchmark
        panel=Panel(true,replay,ready,journal!=null,journal?.let { (now()-it.since)/1000 } ?: 0,
            journal?.count ?: total,status,error,errors,elm,values.toMap(),hz,plots.mapValues { it.value.toList() },
            failures.toMap(),paused,speed,honda,position,t,thermal,intervals.toMap(),pairMs,
            elapsedMs,durationMs,seeking,if (replay) (t-lastThermalTime).coerceAtLeast(0) else 0,
            marks,indexing,indexFailed,benchmark,test?.let { t-it.start } ?: 0,test?.results().orEmpty(),
            faultRequest.get(),faults,shifts,vehicle?.snapshot() ?: VehicleState(),notes,trace,replayName,
            learning=learning.session,fcan=fcanState)
    }
}
