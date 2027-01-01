package io.hondatrip

import kotlin.math.abs
import kotlin.math.ceil

internal const val DIARY_VERSION=3

data class DiaryStat(val value: Double, val count: Int, val p90: Double)
data class DiaryEvent(
    val ms: Long, val key: String, val value: Double, val temp: Double?=null,
    val torque: Double?=null, val rpm: Double?=null, val volts: Double?=null,
    val confirmed: Boolean=false
)
data class DiaryFile(val name: String, val first: Long, val last: Long)
data class DiaryData(
    val stats: Map<String,DiaryStat> = emptyMap(),
    val events: List<DiaryEvent> = emptyList(),
    val files: List<DiaryFile> = emptyList(),
    val groups: Set<String> = emptySet(),
    val preset: String = "",
    val partial: Boolean = false,
    val misses: Int = 0,
    val revision: Int = 0
)

internal fun List<Double>.middle(): Double {
    val a=sorted()
    return (a[(size-1)/2]+a[size/2])/2
}

internal fun shiftKey(pair: Int)="shift$pair${pair+1}"
internal val shiftKeys=(1..5).map(::shiftKey)

// Match only fresh answers. Time is the receipt time, not the instant of the mechanical event.
internal class DiaryStats(private val preset: String) {
    private val samples=mutableMapOf<String,MutableList<Double>>()
    private val totals=mutableMapOf<String,Double>()
    private val groups=mutableSetOf<String>()
    private val events=ArrayDeque<DiaryEvent>()
    private val files=linkedMapOf<String,DiaryFile>()
    private val latest=mutableMapOf<String,Pair<Long,Map<String,String>>>()
    private val prior=mutableMapOf<String,Long>()
    private var now=0L
    private var idleSince: Long?=null
    private var lastTarget: Int?=null
    private var firstEngine: Long?=null
    private var lastSpeed: Double?=null
    private var previousGear: String?=null
    // A slow register may cover several different shifts. Repeated transitions
    // of the same pair in one interval are ambiguous.
    private val pending=mutableMapOf<String,DiaryEvent?>()
    private val intervals=mutableMapOf<String,Long>()
    private fun window(group: String): Long {
        val period=intervals[group] ?: return 2000L
        return (period+period/3+250).coerceIn(2000L,22000L)
    }
    private var warmed=false
    private var cruising: Long?=null
    private var gearSince=0L
    private var movingSince: Long?=null
    private data class Mixture(val ms: Long,val band: String,val st: Double?,val lt: Double?,val lambda: Double?)
    private var pendingMixture: Mixture?=null
    private fun recordMixture(m: Mixture) {
        val band=m.band
        m.st?.let { add("$band.st",(it-1)*100) }
        m.lt?.let { add("$band.lt",(it-1)*100) }
        if (m.st!=null && m.lt!=null) add("$band.fuel",(m.st*m.lt-1)*100)
        add("$band.lambda",m.lambda)
    }
    private var prevTp: Double?=null
    private var prevDip=false
    private var prevCounter: Int?=null
    private var previousMil: String?=null
    private var lastRequest: Pair<Long,String>?=null
    private var misses=0
    var delta=0
        private set
    var coldMisfire=false
        private set

    private fun fresh(group: String, ttl: Long=2000): Map<String,String>? =
        latest[group]?.takeIf { now-it.first in 0..ttl }?.second
    private fun get(group: String,key: String,ttl: Long=2000)=fresh(group,ttl)?.get(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun add(key: String,v: Double?) {
        if (v!=null && v.isFinite()) samples.getOrPut(key){ArrayList()}.add(v)
    }
    private fun total(key: String,v: Double) { totals[key]=(totals[key] ?: 0.0)+v }
    private fun event(key: String,value: Double,confirmed: Boolean=false) {
        val box=key.startsWith("shift") || key in listOf("dip","tp","gear","heat")
        rememberEvent(DiaryEvent(now,key,value,
            if (box) get("2480","TCM_PCBTMP") else get("2610","FI_ECT"),
            if (box) get("2480","TCM_TRQACT") else get("2610","FI_CLV"),
            if (box) get("2480","TCM_NEW") else get("2610","FI_NE"),
            if (box) get("2480","TCM_VBAMT") else get("2610","FI_VB"),confirmed))
    }
    private fun rememberEvent(e: DiaryEvent) {
        events.addLast(e)
        if (events.size>512) events.removeFirst()
    }

    private var thermalStart: Pair<Long,Double>?=null
    private var lastD5: Long?=null
    private val shifts=ShiftHistory { s ->
        val key=shiftKey(s.from)
        val context=pending[key]?.takeIf { t -> lastD5?.let { t.ms>it && now-it in 1..window("24D5") }==true &&
            fresh("2490",2500)!=null }
        val match=context!=null
        val cold=context?.temp?.let { it<5 }
        val torque=context?.torque
        if (context!=null) rememberEvent(context.copy(value=s.seconds,confirmed=true))
        else rememberEvent(DiaryEvent(now,key,s.seconds))
        add("$key.all",s.seconds)
        if (cold==true) add("$key.cold",s.seconds)
        if (cold==false && match && torque!=null) {
            val bucket=when { torque<70 -> ".light"; torque>110 -> ".high"; else -> "" }
            add(key+bucket,s.seconds)
        }
    }

    fun recorded(name: String,timeMs: Long) {
        val old=files[name]
        files[name]=DiaryFile(name,old?.first ?: timeMs,timeMs)
    }
    fun missed(group: String) {
        misses++
        latest.remove(group)
        prior.remove(group)
        intervals.remove(group)
        if (group=="2610") { cruising=null; movingSince=null; lastSpeed=null }
        if (group=="2661") { idleSince=null; lastTarget=null }
        if (group in setOf("2610","2612","2611")) { idleSince=null; pendingMixture=null }
        if (group=="2490") { previousGear=null; pending.clear() }
        if (group=="24D5") lastD5=null
    }

    fun accept(timeMs: Long,data: Decoded) {
        now=timeMs
        val v=data.values
        fun n(k: String)=v[k]?.toDoubleOrNull()?.takeIf { it.isFinite() }
        if (v["FI_CNDOLVL"]=="ACTIVE") n("FI_LOIL")?.let { totals["oilNow"]=it }
        for (group in data.groups) {
            groups+=group
            val elapsed=prior.put(group,now)?.let { now-it }
            if (elapsed!=null && group in setOf("2612","2661","24D5")) {
                val old=intervals[group]
                if (elapsed in 1..21000 && (old==null || elapsed<=window(group))) {
                    intervals[group]=if(old==null) elapsed else (old*3+elapsed)/4
                } else {
                    intervals.remove(group)
                    if(group=="24D5") pending.clear() else idleSince=null
                }
            }
            val dt=elapsed?.takeIf { it in 1..2500 }?.div(1000.0)
            latest[group]=now to v
            when(group) {
                "2490" -> {
                    val current=v["actual_code"]?.let(::gear)
                    val before=previousGear
                    if (current!=before || dt==null) {
                        gearSince=now
                        val from=before?.toIntOrNull()
                        if (dt==null || current==null) pending.clear()
                        if (dt!=null && from!=null && current?.toIntOrNull()==from+1) {
                            val key=shiftKey(from)
                            pending[key]=if (key in pending) null else DiaryEvent(now,key,0.0,
                                get("2480","TCM_PCBTMP"),get("2480","TCM_TRQACT"),
                                get("2480","TCM_NEW"),get("2480","TCM_VBAMT"))
                        }
                        if (dt!=null && before!=null && current!=null) total("starts",if(before=="N" && current=="1") 1.0 else 0.0)
                    }
                    previousGear=current
                    val req=v["request_code"]?.let(::gear)
                    if (req!=lastRequest?.second || dt==null) lastRequest=req?.takeIf { it!=current }?.let { now to it }
                    lastRequest?.let { (start,g) ->
                        if (g==current && now-start in 1..5000 && (g=="R" || g=="1") && get("2610","FI_VSP")==0.0) {
                            add("engage$g",(now-start)/1000.0)
                            event("gear",(now-start)/1000.0)
                        }
                    }
                    if (current==req) lastRequest=null
                }
                "24D5" -> {
                    shifts.accept(now,v)
                    pending.clear()
                    lastD5=now
                    for (i in listOf("1","2","3","4","5","6","R")) n("TCM_GTWDTG$i")?.let { totals["gap$i"]=it }
                }
                "24D2" -> for(i in 1..6) n("TCM_SYNCPOS$i")?.let { totals["sync$i"]=it }
                "24D1" -> for (i in listOf("1","2","3","4","5","6","R")) n("TCM_SFTPOSGR$i")?.let { totals["fork$i"]=it }
                "24D0" -> {
                    val rq=n("TCM_CLTPOSRQ")
                    val act=n("TCM_CLTPOSACT")
                    if (rq!=null && act!=null) add("drive",abs(act-rq))
                    n("TCM_TPLONG")?.let { tp ->
                        n("TCM_TPMEDIUM")?.let { totals["tpMediumGap"]=tp-it }
                        n("TCM_TPSHORT")?.let { totals["tpShortGap"]=tp-it }
                        if (prevTp!=null && tp!=prevTp) { total("tpChanges",1.0); event("tp",tp) }
                        prevTp=tp
                        total("tpChanges",0.0)
                    }
                }
                "2480" -> {
                    add("ambient",n("TCM_TAAMT"))
                    val rpm=n("TCM_NEW") ?: continue
                    if (rpm<500) { prevDip=false; thermalStart=null; continue }
                    n("TCM_VBAMT")?.let { vb ->
                        val low=vb<13
                        if (dt==null) prevDip=false
                        if (low && !prevDip) event("dip",vb)
                        total("dips",if (low && !prevDip) 1.0 else 0.0)
                        if (dt!=null) total("lowSeconds",if (low && prevDip) dt else 0.0)
                        prevDip=low
                    }
                    n("TCM_CLTMP")?.let { heat ->
                        if (dt!=null) {
                            total("hotSeconds",if (heat>=200) dt else 0.0)
                            total("boxSeconds",dt)
                        }
                        add("heat",heat)
                        val start=thermalStart
                        if (start==null || dt==null) thermalStart=now to heat
                        else if (now-start.first>=60000) {
                            val slope=(heat-start.second)*60000/(now-start.first)
                            if (slope!=0.0) add(if (slope>0) "heatRise" else "heatFall",abs(slope))
                            thermalStart=now to heat
                        }
                    }
                    val g=previousGear?.toIntOrNull()
                    val slip=n("TCM_ECLAMT")?.let(::abs)
                    if (g!=null && fresh("2490")!=null && slip!=null) {
                        if (g==1) add(if (now-gearSince<3000) "startSlip" else "firstSlip",slip)
                        if (g>=2 && now-gearSince>2500 && (n("TCM_TRQACT") ?: 0.0)>20 &&
                            fresh("2490")?.get("request_code")==g.toString()) add("slip",slip)
                    }
                }
                "2610" -> {
                    val rpm=n("FI_NE")
                    if (rpm==null) { movingSince=null; pendingMixture=null; idleSince=null; continue }
                    val speed=n("FI_VSP")
                    val ect=n("FI_ECT")
                    if (rpm<500) {
                        if (firstEngine==null) add(if (rpm==0.0) "startV" else "crankV",n("FI_VB"))
                        idleSince=null
                        cruising=null
                        movingSince=null
                        pendingMixture=null
                        lastSpeed=null
                        continue
                    }
                    if (firstEngine==null) {
                        firstEngine=now
                        ect?.let { totals["startTemp"]=it }
                    }
                    if (dt!=null && lastSpeed!=null && speed!=null) {
                        total("km",(speed+lastSpeed!!)*0.5*dt/3600)
                        total("running",dt)
                        total("rotations",rpm*dt/60)
                        total("standing",if(speed==0.0) dt else 0.0)
                    }
                    lastSpeed=speed
                    if (ect!=null && ect>=80 && (totals["startTemp"] ?: 99.0)<30 && "warmup" !in totals) {
                        totals["warmup"]=(now-firstEngine!!)/1000.0
                        get("2666","FI_OILT",6000)?.let { totals["warmOil"]=it }
                        totals["km"]?.let { totals["warmKm"]=it }
                    }
                    if (ect!=null && ect>=80) warmed=true
                    if (warmed && speed!=null && speed>=60 && dt!=null) {
                        if(cruising==null) cruising=now
                        if(now-cruising!!>=10000) add("ectCruise",ect)
                    } else cruising=null
                    val boxV=get("2480","TCM_VBAMT",500)
                    val engineV=n("FI_VB")
                    if(boxV!=null && engineV!=null && (get("2480","TCM_NEW",500) ?: 0.0)>=500)
                        add("voltageDiff",engineV-boxV)
                    val target=get("2661","FI_TRGIDL",window("2661"))?.toInt()
                    val idle=speed==0.0 && rpm in 500.0..1000.0 && (ect ?: 0.0)>=80 &&
                        v["FI_ACC"]=="OFF" && fresh("2612",window("2612"))?.get("FI_ACTLGEAR")=="Neutral" &&
                        (get("2612","FI_APP",window("2612")) ?: 100.0)<1
                    if (!idle || dt==null || target!=lastTarget) idleSince=null
                    lastTarget=target
                    if (idle && idleSince==null) idleSince=now
                    if (stableIdle()) {
                        val tag=if (target==670 || target==710) ".$target" else null
                        for ((name,key) in listOf("maf" to "FI_GAIR","map" to "FI_MAP","inject" to "FI_TOUT","advance" to "FI_IG")) {
                            add(name,n(key))
                            if (tag!=null) add(name+tag,n(key))
                        }
                        if (target!=null) add("rpmError",abs(rpm-target))
                    }
                    if (speed==null || speed<10 || (n("FI_TOUT") ?: 0.0)<=0 || dt==null) {
                        movingSince=null
                        pendingMixture=null
                    }
                    else if (movingSince==null) movingSince=now
                    val cmd=n("FI_LCMD")
                    val actual=n("FI_LACT")
                    if (cmd!=null && cmd>0 && actual!=null) add("egr",abs(cmd-actual))
                    add("radiator",n("FI_ECT2A"))
                    add("charging",n("FI_VB"))
                }
                "2611" -> {
                    pendingMixture=null
                    if (v["FI_FSS"]!="CLOSED" || (get("2610","FI_ECT") ?: 0.0)<80) continue
                    val band=when {
                        stableIdle() && get("2610","FI_VSP")==0.0 -> "idle"
                        movingSince!=null && now-movingSince!!>=1000 && (get("2612","FI_APP",window("2612")) ?: 0.0)>2 &&
                            get("2610","FI_CLV")!=null -> if (get("2610","FI_CLV")!!>=60) "load" else "road"
                        else -> continue
                    }
                    val sample=Mixture(now,band,n("FI_KLAF"),n("FI_KLAFAVE"),n("FI_LAMBDA"))
                    // DAILY reads 2612 just after 2611. Confirm a slow pedal sample on both sides.
                    if (band!="idle" && fresh("2612")==null) pendingMixture=sample
                    else recordMixture(sample)
                }
                "2612" -> {
                    pendingMixture?.let { sample ->
                        if (now-sample.ms in 0..2000 && (n("FI_APP") ?: 0.0)>2 &&
                            movingSince!=null && (get("2610","FI_VSP") ?: 0.0)>=10) recordMixture(sample)
                    }
                    pendingMixture=null
                    if(v["FI_ACTLGEAR"]!="Neutral" || (n("FI_APP") ?: 100.0)>=1) idleSince=null
                    val angle=n("FI_RELTHW")
                    val goal=n("FI_THO")
                    if (stableIdle() && get("2610","FI_VSP")==0.0 && v["FI_ACTLGEAR"]=="Neutral" && (n("FI_APP") ?: 100.0)<1) {
                        add("angle",angle)
                        if (lastTarget in listOf(670,710)) add("angle.$lastTarget",angle)
                        if (angle!=null && goal!=null) add("angleError",abs(angle-goal))
                    }
                    if (v["FI_VTS"]=="ON") {
                        add("vtec",n("FI_EOP"))
                        v["FI_RVTS"]?.let { add("vtecDiff",if (it=="ON") 0.0 else 100.0) }
                    }
                    if (v["FI_SVSCMD"]=="OPEN") total("imtOpen",1.0)
                    if (v["FI_SVSCMD"]=="CLOSE") total("imtOpen",0.0)
                }
                "2662" -> {
                    if ("startAir" !in totals) n("FI_TA86INI")?.let { totals["startAir"]=it }
                    add("kctrl",n("FI_KIGKREF"))
                    val k=n("FI_KNRTD") ?: continue
                    add("knock",k)
                    val load=get("2610","FI_CLV",800) ?: continue
                    val rpm=get("2610","FI_NE",800) ?: continue
                    if (load>=60 && rpm>=500) {
                        val flag=if (k>0) 100.0 else 0.0
                        add("retard",flag)
                        add(if (rpm<2000) "retard.low" else "retard.high",flag)
                        if (k>0) event("knock",k)
                    }
                }
                "2663" -> {
                    val cm=n("FI_CMFIRE")?.toInt() ?: continue
                    val before=prevCounter
                    if (before!=null) {
                        val change=(cm-before).coerceAtLeast(0)
                        if (cm<before) total("resets",1.0)
                        delta+=change
                        total("mis",change.toDouble())
                        if (change>0) {
                            val ect=get("2610","FI_ECT")
                            if (ect!=null && ect<40) coldMisfire=true
                            val phase=when {
                                ect==null -> "unknown"
                                ect<40 -> "cold"
                                ect<80 -> "warming"
                                stableIdle() && get("2610","FI_VSP")==0.0 -> "idle"
                                (get("2610","FI_CLV") ?: 0.0)>=60 -> "load"
                                else -> "other"
                            }
                            total("mis.$phase",change.toDouble())
                            event("mis",change.toDouble())
                        }
                    }
                    prevCounter=cm
                }
                "2660" -> v["FI_MILSTAT"]?.let {
                    if (it!=previousMil) event("mil",if (it=="OFF" || it=="0") 0.0 else 1.0)
                    previousMil=it
                }
            }
        }
    }

    private fun stableIdle()=idleSince?.let { now-it>=5000 && fresh("2610")!=null && fresh("2612",window("2612"))!=null }==true
    fun oilIdle()=get("2610","FI_VSP")==0.0 && get("2610","FI_NE")?.let { it in 500.0..1000.0 }==true

    fun snapshot(partial: Boolean): DiaryData {
        val stats=totals.mapValues { DiaryStat(it.value,1,it.value) }.toMutableMap()
        for ((key,values) in samples) {
            val a=values.sorted()
            val p90=a[ceil(0.9*a.size).toInt()-1]
            val value=when {
                key.startsWith("retard") || key=="vtecDiff" -> a.average()
                key=="knock" || key=="radiator" -> a.last()
                key=="startV" -> values.last()
                key=="crankV" -> a.first()
                else -> (a[(a.size-1)/2]+a[a.size/2])/2
            }
            stats[key]=DiaryStat(value,a.size,p90)
        }
        val running=totals["running"]
        if(running!=null && running>0) totals["standing"]?.let {
            val pct=100*it/running
            stats["idlePct"]=DiaryStat(pct,1,pct)
        }
        return DiaryData(stats,events.toList(),files.values.toList(),groups.toSet(),preset,partial,misses,DIARY_VERSION)
    }
}
