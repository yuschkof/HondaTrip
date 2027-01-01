package io.hondatrip

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

internal fun diaryText(ru: String,en: String)=if (english) en else ru
internal fun numberText(v: Double?,places: Int=2): String =
    if (v==null) "—" else String.format(Locale.ROOT,"%.${places}f",v).replace('.',decimalSeparator)

internal data class DiaryMetric(
    val key: String, val ru: String, val en: String, val unit: String, val digits: Int,
    val minChange: Double, val engine: Boolean, val code: String, val minSamples: Int=1
) {
    val title get()=diaryText(ru,en)
    // Round endpoints only for presentation. Detection always uses the original readings.
    fun displayed(value: Double)=java.math.BigDecimal.valueOf(value).setScale(digits,java.math.RoundingMode.HALF_UP).toDouble()
    fun displayDelta(t: Trend): Double? {
        val before=t.base ?: return null
        val after=t.current ?: return null
        return displayed(displayed(after)-displayed(before))
    }
    fun format(value: Double?,signed: Boolean=false): String {
        if (value==null) return "—"
        val suffix=if (!english) unit else when (unit) {
            "В" -> "V"; "с" -> "s"; "кПа" -> "kPa"; "г/с" -> "g/s"; "мм" -> "mm"
            "об/мин" -> "rpm"; "мс" -> "ms"; "км" -> "km"; else -> unit
        }
        return (if (signed && value>0) "+" else "")+numberText(value,digits)+
            (if (suffix.isEmpty()) "" else " $suffix")
    }
    fun value(e: HealthEntry): Double? = when(key) {
        "tp" -> e.tpLong
        "medium" -> e.tpMedium
        "short" -> e.tpShort
        "tpDelta" -> e.tpLongDelta
        "ga" -> e.frGa?.toDouble()
        "fr1" -> e.fr1?.toDouble()
        "fr2" -> e.fr2?.toDouble()
        "fr3" -> e.fr3?.toDouble()
        "spread" -> e.frSpread?.toDouble()
        "sum" -> e.frSum?.toDouble()
        "neutral" -> e.neutralWidth
        "temp" -> e.maxClTmp
        "motor" -> e.maxClmTmp
        "pcb" -> e.maxPcbTmp
        "power" -> e.minVbAmt
        "oil" -> e.oilRef?.takeIf { e.oilActive }
        "oilIdle" -> e.oilIdleMedian
        "oilMargin" -> if (e.oilActive && e.oilLow!=null) e.oilRef?.minus(e.oilLow) else null
        "ect" -> e.maxEct
        "oilTemp" -> e.maxOilTmp
        "vb" -> e.minFiVb
        "ltft" -> e.ltftMedian
        "mil" -> e.mil?.let { if (it) 1.0 else 0.0 }
        "dtc" -> e.dtcCount?.toDouble()
        "mis" -> if(e.diary.revision==0) e.misfireMax?.let { e.misfireDelta.toDouble() } else e.diary.stats[key]?.value
        "misRate","perRev" -> {
            val s=e.diary.stats
            val denom=s[if (key=="misRate") "running" else "rotations"]?.value ?: 0.0
            val minimum=if (key=="misRate") 300.0 else 10000.0
            if (denom>=minimum && (s["running"]?.value ?: 0.0)>=e.durationSec*0.8 && s["mis"]!=null)
                e.misfireDelta*(if (key=="misRate") 3600.0 else 10000.0)/denom else null
        }
        else -> e.diary.stats[key]?.value
    }
}

internal val gearboxMetrics=buildList {
    fun m(key:String,ru:String,en:String,unit:String,d:Int,step:Double,code:String,n:Int=1) =
        add(DiaryMetric(key,ru,en,unit,d,step,false,code,n))
    for (i in 1..5) {
        val label="$i → ${i+1}"
        val k=shiftKey(i)
        m(k,"Переключение $label","Shift $label","с",2,0.05,"24D5 · 2490 · 2480")
        m("$k.light","$label · до 70 Н·м","$label · below 70 Nm","с",2,0.05,"24D5 · 2490 · 2480")
        m("$k.high","$label · выше 110 Н·м","$label · above 110 Nm","с",2,0.05,"24D5 · 2490 · 2480")
        m("$k.cold","$label · на холодную","$label · cold","с",2,0.05,"24D5 · 2480")
        m("$k.all","$label · все замеры","$label · all readings","с",2,0.05,"24D5")
    }
    m("tp","Точка контакта","Contact point","мм",2,0.05,"TPLONG")
    m("medium","Среднесрочная ТК","Medium contact","мм",2,0.05,"TPMEDIUM")
    m("short","Краткосрочная ТК","Short contact","мм",2,0.05,"TPSHORT")
    m("tpDelta","Сдвиг за поездку","In-trip drift","мм",2,0.05,"TPLONG")
    m("tpMediumGap","ТК · разница со средней","Contact vs medium","мм",2,0.05,"TPLONG − TPMEDIUM")
    m("tpShortGap","ТК · разница с краткой","Contact vs short","мм",2,0.05,"TPLONG − TPSHORT")
    m("tpChanges","Изменения точки","Point changes","",0,1.0,"TPLONG")
    m("ga","Трение","Friction","",0,10.0,"FRCOEFGA")
    for (i in 1..3) m("fr$i","Трение · $i","Friction · $i","",0,10.0,"FRCOEF${i}A")
    m("sum","Сумма коэффициентов","Friction sum","",0,15.0,"24D3")
    m("spread","Разброс трения","Friction spread","",0,10.0,"24D3")
    m("drive","Ошибка привода","Actuator error","мм",2,0.05,"CLTPOSRQ − CLTPOSACT",5)
    m("temp","Пик нагрева","Peak clutch temp","°C",0,10.0,"CLTMP")
    m("heat","Нагрев сцепления","Clutch temperature","°C",0,10.0,"CLTMP",5)
    m("heatRise","Скорость нагрева","Heating rate","°C/min",1,3.0,"CLTMP",3)
    m("heatFall","Скорость остывания","Cooling rate","°C/min",1,3.0,"CLTMP",3)
    m("starts","Переходы N → 1","N → 1 changes","",0,1.0,"2490")
    m("hotSeconds","От 200 °C","At least 200 °C","с",0,10.0,"CLTMP")
    m("motor","Привод","Actuator peak","°C",0,10.0,"CLMTMP")
    m("pcb","Плата TCM","TCM board peak","°C",0,10.0,"PCBTMP")
    m("ambient","Воздух · TCM","Air · TCM","°C",0,5.0,"TAAMT")
    m("voltageDiff","Разница питания","Supply difference","В",2,0.2,"FI_VB − VBAMT",5)
    for(i in 1..6) m("sync$i","Синхронизатор · $i","Synchronizer · $i","мм",2,0.1,"24D2 · SYNCPOS$i")
    m("power","Питание TCM","TCM voltage","В",2,0.2,"VBAMT")
    m("dips","Просадки ниже 13 В","Dips below 13 V","",0,2.0,"VBAMT")
    m("lowSeconds","Ниже 13 В","Below 13 V","с",1,5.0,"VBAMT")
    m("slip","Скольжение","Slip","об/мин",0,20.0,"ECLAMT · 2490",5)
    m("startSlip","Старт с первой","Start in first","об/мин",0,50.0,"ECLAMT",3)
    m("firstSlip","Первая передача","First gear","об/мин",0,50.0,"ECLAMT",5)
    m("engage1","Включение D","Engage D","с",2,0.5,"2490 · 2610")
    m("engageR","Включение R","Engage R","с",2,0.5,"2490 · 2610")
    m("neutral","Ширина нейтрали","Neutral width","мм",2,0.05,"24D1")
    for (g in listOf("1","2","3","4","5","6","R")) {
        m("fork$g","Положение · $g","Fork · $g","мм",2,0.05,"24D1")
        m("gap$g","Зазор · $g","Gate · $g","мм",2,0.05,"24D5")
    }
}
internal val engineMetrics=buildList {
    fun m(key:String,ru:String,en:String,unit:String,d:Int,step:Double,code:String,n:Int=1) =
        add(DiaryMetric(key,ru,en,unit,d,step,true,code,n))
    m("mis","Пропуски","Misfires","",0,1.0,"CMFIRE")
    m("misRate","Пропуски за час","Misfires per hour","",1,1.0,"CMFIRE · NE")
    m("perRev","На 10 тыс. оборотов","Per 10k revs","",2,0.1,"CMFIRE · NE")
    m("ltft","Длительная коррекция","Long-term trim","%",1,2.0,"0107 / KLAFAVE")
    for ((k,ru,en) in listOf(Triple("idle","ХХ","idle"),Triple("road","движение","road"),Triple("load","нагрузка","load"))) {
        m("$k.fuel","Смесь · $ru","Fuel trim · $en","%",1,2.0,"KLAF × KLAFAVE",5)
        m("$k.st","STFT · $ru","STFT · $en","%",1,2.0,"KLAF",5)
        m("$k.lt","LTFT · $ru","LTFT · $en","%",1,2.0,"KLAFAVE",5)
        m("$k.lambda","Лямбда · $ru","Lambda · $en","",3,0.02,"LAMBDA",5)
    }
    for (target in listOf("",".670",".710")) {
        val t=target.drop(1).ifEmpty { "ХХ" }
        val en=target.drop(1).ifEmpty { "idle" }
        m("maf$target","Воздух · $t","MAF · $en","г/с",2,0.15,"GAIR",5)
        m("map$target","Впуск · $t","MAP · $en","кПа",0,2.0,"MAP",5)
        m("angle$target","Дроссель · $t","Throttle · $en","°",2,0.15,"RELTHW",5)
        m("inject$target","Впрыск · $t","Injection · $en","мс",2,0.15,"TOUT",5)
        m("advance$target","УОЗ · $t","Timing · $en","°",1,2.0,"IG",5)
    }
    m("angleError","Ошибка дросселя","Throttle error","°",2,0.05,"RELTHW − THO",5)
    m("rpmError","Отклонение ХХ","Idle deviation","об/мин",0,5.0,"NE − TRGIDL",5)
    m("knock","Пик задержки","Peak retard","°",1,2.0,"KNRTD")
    m("kctrl","Контроль детонации","Knock control","",3,0.05,"KIGKREF",5)
    m("retard","Задержка под нагрузкой","Retard under load","%",1,10.0,"KNRTD · CLV",10)
    m("retard.low","Задержка до 2000","Retard below 2000","%",1,10.0,"KNRTD · CLV",10)
    m("retard.high","Задержка от 2000","Retard above 2000","%",1,10.0,"KNRTD · CLV",10)
    m("oil","Масло · среднее","Oil · average","мм",1,1.0,"LOILREF")
    m("oilNow","Масло · последний замер","Last oil sample","мм",1,1.5,"LOIL · ACTIVE")
    m("oilIdle","Масло на стоянке","Oil at idle","мм",1,1.5,"LOIL · ACTIVE")
    m("oilMargin","Запас до порога","Oil margin","мм",1,1.0,"LOILREF − LOILLO")
    m("startAir","Воздух при пуске","Intake at start","°C",0,5.0,"TA86INI")
    m("idlePct","Доля стоянки","Time stationary","%",0,10.0,"VSP · NE")
    m("ectCruise","ОЖ на ходу","Cruise coolant","°C",0,4.0,"ECT · VSP",5)
    m("ect","Антифриз","Coolant peak","°C",0,4.0,"ECT")
    m("radiator","Радиатор","Radiator peak","°C",0,5.0,"ECT2A")
    m("oilTemp","Температура масла","Peak oil temp","°C",0,5.0,"OILT")
    m("warmup","Прогрев до 80 °C","Time to 80 °C","с",0,60.0,"ECT")
    m("warmKm","Путь до 80 °C","Distance to 80 °C","км",2,1.0,"ECT · VSP")
    m("warmOil","Масло при 80 °C ОЖ","Oil at 80 °C ECT","°C",0,5.0,"OILT · ECT")
    m("startV","До запуска","Before start","В",1,0.3,"VB · NE")
    m("crankV","Во время пуска","During start","В",1,0.3,"VB · NE")
    m("vb","Питание · минимум","Voltage minimum","В",1,0.3,"VB")
    m("charging","Зарядка","Charging","В",1,0.3,"VB",5)
    m("egr","Ошибка EGR","EGR error","мм",2,0.1,"LCMD − LACT",5)
    m("vtec","Давление VTEC","VTEC pressure","кПа",0,50.0,"EOP · VTS",5)
    m("vtecDiff","Расхождение VTEC","VTEC mismatch","%",1,5.0,"VTS · RVTS",5)
    m("imtOpen","Команда открытия IMT","IMT open samples","",0,1.0,"SVSCMD")
    m("mil","Check Engine","Check Engine","",0,1.0,"MILSTAT")
    m("dtc","Коды двигателя","Engine codes","",0,1.0,"NTRBCD")
}
internal val diaryMetrics=(gearboxMetrics+engineMetrics).associateBy { it.key }
internal val defaultTiles=listOf(
    listOf("shift23","tp","ga","temp","power","slip"),
    listOf("misRate","idle.fuel","maf.670","retard.high","oilMargin","ectCruise")
)
internal val serviceTypes=linkedMapOf(
    "clutch" to ("Замена сцепления" to "Clutch replacement"), "learn" to ("Адаптация" to "Relearn"),
    "coil" to ("Катушки" to "Coils"), "plug" to ("Свечи" to "Spark plugs"),
    "valve" to ("Клапаны" to "Valve adjustment"), "throttle" to ("Чистка дросселя" to "Throttle cleaning"),
    "oil" to ("Замена масла" to "Oil change"), "topup" to ("Долив масла" to "Oil top-up"),
    "battery" to ("Аккумулятор" to "Battery"), "fuel" to ("Заправка" to "Refuelling"),
    "other" to ("Другое" to "Other")
)
internal fun ServiceMark.title()=serviceTypes[kind]?.let { diaryText(it.first,it.second) } ?: kind
internal fun ServiceMark.applies(m: DiaryMetric)=when(kind) {
    "clutch","learn" -> !m.engine
    "oil","topup" -> m.key.startsWith("oil")
    "battery" -> m.key in setOf("power","dips","lowSeconds","vb","startV","crankV","charging")
    "coil","plug","fuel" -> m.key.substringBefore('.') in setOf("mis","misRate","perRev","idle","road","load","ltft","knock","retard","kctrl","advance","rpmError")
    "throttle" -> m.key.substringBefore('.') in setOf("angle","angleError","rpmError","maf","map","idle","inject")
    "valve" -> m.engine && m.key.substringBefore('.') !in setOf("oil","oilIdle","oilMargin","vb","charging","crankV","startV")
    "other" -> true
    else -> m.engine && !m.key.startsWith("oil")
}

internal enum class DiaryState { EMPTY, OBSERVED, LEARNING, USUAL, IMPROVED, DIFFERENT, SPIKE, REPEATED, CHECK }
internal enum class Direction { HIGHER_WORSE, LOWER_WORSE, BOTH_SIDES, CONTEXT }
internal val DiaryMetric.direction: Direction get()=when {
    key in setOf("power","oilMargin","vb","crankV","startV") -> Direction.LOWER_WORSE
    key.startsWith("shift") || key.startsWith("retard") || key.startsWith("engage") ||
        key in setOf("voltageDiff","misRate","perRev","drive","spread","rpmError","angleError","egr","vtecDiff","slip","temp","motor","pcb","heat","heatRise") ->
        Direction.HIGHER_WORSE
    key in setOf("charging","oil","oilIdle","medium","short","ga","fr1","fr2","fr3","tpDelta","warmup","warmKm") ||
        key.startsWith("sync") || key.startsWith("fork") || key.startsWith("gap") -> Direction.CONTEXT
    else -> Direction.BOTH_SIDES
}
internal val DiaryState.attention get()=this==DiaryState.REPEATED || this==DiaryState.CHECK || this==DiaryState.SPIKE
internal val DiaryMetric.family get()=when {
    key.startsWith("shift") -> key.substringBefore(".")
    key=="misRate" || key=="perRev" -> "mis"
    key.endsWith(".lt") || key.endsWith(".st") || key.endsWith(".fuel") -> key.substringBefore(".")
    key in listOf("power","vb","voltageDiff","charging") -> "power"
    else -> key
}
internal fun DiaryMetric.changeState(delta: Double,repeated: Boolean): DiaryState {
    val worse=when(direction) {
        Direction.HIGHER_WORSE -> delta>0
        Direction.LOWER_WORSE -> delta<0
        Direction.BOTH_SIDES -> true
        Direction.CONTEXT -> return DiaryState.DIFFERENT
    }
    if(!worse) return if (repeated && (key.startsWith("shift") || key in setOf("misRate","perRev","drive","slip","rpmError")))
        DiaryState.IMPROVED else DiaryState.DIFFERENT
    return if(repeated) DiaryState.REPEATED else DiaryState.SPIKE
}

internal val DiaryMetric.descriptive get()=key.endsWith(".all") || key.endsWith(".cold") ||
    key in setOf("mis","knock","imtOpen","starts","tpChanges","dips","hotSeconds","lowSeconds",
        "maf","map","angle","inject","advance","retard","mil","dtc","oilNow","ambient","startAir","idlePct")

internal fun ServiceMark.nextDay()=dayOf(time).plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

// Compare warm-up only with similar starts. A missing start temperature is not a cold start.
internal fun DiaryMetric.matchesStart(e: HealthEntry,reference: HealthEntry): Boolean {
    if (!key.startsWith("warm")) return true
    val a=e.diary.stats["startTemp"]?.value ?: return false
    val b=reference.diary.stats["startTemp"]?.value ?: return false
    return abs(a-b)<=5
}
internal data class Trend(
    val points: List<Pair<HealthEntry,Double>>,
    val base: Double?=null, val current: Double?=null,
    val radius: Double?=null, val state: DiaryState=DiaryState.EMPTY,
    val initial: Double?=null, val gradual: Boolean=false, val rolling: Double?=null,
    val earlyDrift: Boolean=false, val anchored: Boolean=false,
    val anchorRows: List<HealthEntry> = emptyList(), val usesMedian: Boolean=false,
    val sinceService: Boolean=false
) {
    val delta get()=if (base!=null && current!=null) current-base else null
    val lastId get()=points.lastOrNull()?.first?.id
}
internal fun dayOf(ms: Long)=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

internal fun List<HealthEntry>.lastMonth(): List<HealthEntry> {
    val start=dayOf(lastOrNull()?.timeMs ?: return this).minusDays(29)
    return takeLastWhile { !dayOf(it.timeMs).isBefore(start) }
}

internal fun afterServiceStart(marks: List<ServiceMark>,tab: Int): Long {
    fun start(metrics: List<DiaryMetric>)=marks.firstOrNull { mark -> metrics.any(mark::applies) }?.nextDay() ?: 0L
    return when(tab) {
        0 -> start(gearboxMetrics)
        1 -> start(engineMetrics)
        2 -> marks.firstOrNull()?.nextDay() ?: 0L
        else -> minOf(start(gearboxMetrics),start(engineMetrics))
    }
}

internal fun resolvedPins(engine: Boolean,keys: List<String>,rows: List<HealthEntry>): List<DiaryMetric> {
    val saved=keys.distinct().mapNotNull { diaryMetrics[it] }.filter { it.engine==engine }
    if(saved.size==6) return saved
    return defaultTiles[if(engine) 1 else 0].map { k ->
        val key=when {
            k=="shift23" && rows.none { k in it.diary.stats } -> "shift23.all"
            k=="maf.670" && rows.lastOrNull { k in it.diary.stats || "maf.710" in it.diary.stats }
                ?.diary?.stats?.containsKey(k)==false -> "maf.710"
            else -> k
        }
        diaryMetrics.getValue(key)
    }
}

// Distance between the centres of the first five and last three eligible trips.
// Only a continuous stretch with measured speed can be used as the denominator.
internal fun Trend.distanceChange(rows: List<HealthEntry>): Pair<Double,Double>? {
    if (base==null || points.size<8) return null
    val first=points[2].first.id
    val last=points[points.size-2].first.id
    val start=rows.indexOfFirst { it.id==first }
    val end=rows.indexOfFirst { it.id==last }
    if (start<0 || end<=start) return null
    var km=0.0
    for (i in start+1..end) {
        val e=rows[i]
        val s=e.diary.stats
        if (e.diary.partial || (s["running"]?.value ?: 0.0)<e.durationSec*0.8) return null
        km+=s["km"]?.value ?: return null
    }
    if (km<1000) return null
    val initial=points.take(5).map { it.second }.middle()
    return (points.takeLast(3).map { it.second }.middle()-initial)*1000/km to km
}

internal fun DiaryMetric.compatible(e: HealthEntry): Boolean {
    if (e.diary.revision>=2) return true // Version 3 recovers missing samples. Existing v2 values remain valid.
    if (e.diary.revision==0) return false
    return !(key.startsWith("shift") && !key.endsWith(".all") && !key.endsWith(".cold") ||
        key.substringBefore(".") in setOf("idle","maf","map","angle","inject","advance","rpmError","angleError"))
}

internal fun DiaryMetric.trend(rows: List<HealthEntry>,since: Long=0,limit: Double=minChange,
                               history: List<HealthEntry> = rows): Trend {
    val candidates=rows.mapNotNull { e ->
        if (e.timeMs<since || e.diary.partial || !compatible(e) ||
            (e.diary.stats[key]?.count ?: 1)<minSamples) null
        else value(e)?.takeIf { it.isFinite() }?.let { e to it }
    }
    if (candidates.isEmpty()) return Trend(emptyList())
    val points=if (key.startsWith("warm")) candidates.filter { matchesStart(it.first,candidates.last().first) } else candidates
    if (points.isEmpty()) return Trend(points)
    val last=points.last().second
    if ((key=="mil" || key=="dtc") && last>0 || key=="oilMargin" && last<=0)
        return Trend(points,current=last,state=DiaryState.CHECK)
    // Raw totals and maxima depend on trip length. Keep them descriptive.
    if (descriptive) return Trend(points,current=last,state=DiaryState.OBSERVED)
    if (points.size<8)
        return Trend(points,current=last,state=DiaryState.LEARNING,sinceService=since>0)
    val old=points.dropLast(3).takeLast(30).map { it.second }
    val recent=points.takeLast(3).map { it.second }
    val base=old.middle()
    val median=recent.middle()
    val radius=maxOf(limit,old.map { abs(it-base) }.middle()*3)
    fun outside(center: Double,band: Double)=recent.all { it>center+band } || recent.all { it<center-band }
    val anchor=if(history===rows) points.take(5)
        else history.asSequence().filter { e ->
            e.timeMs>=since && e.timeMs<points[points.size-3].first.timeMs &&
                !e.diary.partial && compatible(e) && matchesStart(e,points.last().first) &&
                (e.diary.stats[key]?.count ?: 1)>=minSamples
        }.mapNotNull { e -> value(e)?.takeIf { it.isFinite() }?.let { e to it } }
            .take(5).toList().takeIf { it.size==5 } ?: points.take(5)
    val first=anchor.map { it.second }
    val initial=first.middle()
    val originalBand=maxOf(limit,first.map { abs(it-initial) }.middle()*3)
    // A persistent drift can hide inside an expanding rolling band. Require
    // agreement across three disjoint blocks, not just two distant end points.
    val center=points.subList(5,points.size-3).map { it.second }
    val gradual=points.size>=12 && center.middle().let { (it-initial)*(median-it)>0 }
    val shifted=outside(initial,originalBand)
    if (shifted && !outside(base,radius) && (gradual || points.size>=12 || history.size>rows.size))
        return Trend(points,initial,median,originalBand,changeState(median-initial,true),initial,gradual,base,
            anchored=true,anchorRows=anchor.map { it.first },usesMedian=true)
    // An early hint stays informational, never a warning or push notification.
    val early=gradual && !shifted && abs(median-initial)>=originalBand*0.6 &&
        points.takeLast(10).zipWithNext().count { (a,b) -> (b.second-a.second)*(median-initial)>0 }>=7
    val repeated=outside(base,radius)
    val spike=!repeated && abs(last-base)>radius
    val current=if(spike) last else median
    val state=if(repeated || spike) changeState(current-base,repeated) else DiaryState.USUAL
    return Trend(points,base,current,radius,state,initial,rolling=base,earlyDrift=early && state==DiaryState.USUAL,usesMedian=!spike)
}
