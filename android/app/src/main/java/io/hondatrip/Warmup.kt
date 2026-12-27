package io.hondatrip

// Initial FK2 calibration. All times refer to receipts, never the key-on instant.
internal data class ThermalProfile(
    val runningRpm: Int=400, val idleLimit: Int=1000, val idleTolerance: Int=120,
    val coolantCold: Int=40, val coolantReady: Int=75, val coolantHigh: Int=105,
    val oilPartial: Int=60, val oilPartialExit: Int=56, val oilReady: Int=80,
    val oilReadyExit: Int=76, val oilHigh: Int=110, val confirmations: Int=2,
    val fastAge: Long=6000, val slowAge: Long=26000
)
internal val fk2Heat=ThermalProfile()

internal enum class Heat(val title: String) {
    NO_DATA("Нет данных"), OFF("Двигатель выключен"), COLD("Холодный запуск"),
    IDLE("Холостой ход стабилен"), START("Плавный старт"),
    GENTLE("Масло прогревается"), PARTIAL("Почти прогрет"), READY("Прогрет"),
    CHECK("Проверь приборы")
}

internal data class Warmup(val state: Heat, val water: Int?, val oil: Int?, val message: String,
                           val target: Int?=null, val rpm: Int?=null)

private val rpmKeys=listOf("FI_NE","ECM_rpm","TCM_NEW")
private val waterKeys=listOf("FI_ECT","ECT_C","TCM_TWAMT")
private val speedKeys=listOf("FI_VSP","speed_kmh")

// A tick is one distinct ECU reply. Repainting, repeated values from other DIDs and
// playback speed must never count as extra oil or idle samples.
internal class ThermalMonitor(private val c: ThermalProfile=fk2Heat) {
    private val meters=mutableMapOf<String,Meter>()
    private val watched=(rpmKeys+waterKeys+speedKeys+listOf("FI_TRGIDL","FI_OILT","FI_WARN","FI_OPSWR")).toSet()
    private var lowIdle=0
    private var moved=false
    private var underway=false
    private var partial=0
    private var full=0
    private var warm=false
    private var ready=false
    private var warning=false
    private var pressureFlag=false
    private var lastRpm: Long?=null

    private fun clearOil() {
        partial=0
        full=0
        warm=false
        ready=false
    }

    fun accept(data: Map<String,String>, at: Long, unavailable: Collection<String> = emptyList()): ThermalSnapshot {
        val rpm=data.keys.any { it in rpmKeys }
        if (lastRpm?.let { at-it !in 0 until c.fastAge }==true) {
            meters.clear()
            lowIdle=0
            moved=false
            underway=false
            clearOil()
        }
        if (rpm) lastRpm=at
        unavailable.forEach { meters.remove(it) }
        if (meters["FI_OILT"]?.let { at-it.time >= c.slowAge }!=false) clearOil()
        if (meters["FI_TRGIDL"]?.let { at-it.time >= c.slowAge }!=false) lowIdle=0
        for ((key,value) in data) if (key in watched) meters[key]=Meter(value,at)
        data["FI_WARN"]?.let { warning=it=="ON" }
        // Polarity not verified. Only suppress positive advice, never diagnose oil pressure.
        data["FI_OPSWR"]?.let { pressureFlag=it=="ON" }
        val speed=meters.latest(speedKeys,at,c.fastAge)
        val actual=meters.latest(rpmKeys,at,c.fastAge)
        if (actual==null || actual<c.runningRpm) {
            lowIdle=0
            moved=false
            underway=false
            clearOil()
            if (rpm) meters.keys.removeAll(listOf("FI_OILT","FI_TRGIDL"))
        } else {
            // Keep the driving view through traffic stops until the next engine start.
            if (speed!=null && speed>0) moved=true
            if (speed!=null && speed>=10) underway=true
            if (speed!=0 || meters["FI_TRGIDL"]?.value?.toIntOrNull()?.let {
                    kotlin.math.abs(actual-it)>c.idleTolerance }==true) lowIdle=0
            data["FI_TRGIDL"]?.toIntOrNull()?.let { goal ->
                lowIdle=if (speed==0 && goal in c.runningRpm..c.idleLimit &&
                    kotlin.math.abs(actual-goal)<=c.idleTolerance) lowIdle+1 else 0
            }
            data["FI_OILT"]?.toIntOrNull()?.let { oil ->
                val water=meters.latest(waterKeys,at,c.fastAge)
                partial=if (oil>=c.oilPartial) partial+1 else 0
                full=if (oil in c.oilReady..c.oilHigh && water!=null &&
                    water in c.coolantReady..c.coolantHigh && !warning && !pressureFlag) full+1 else 0
                if (partial>=c.confirmations) warm=true
                if (full>=c.confirmations) ready=true
                if (oil<c.oilPartialExit) warm=false
                if (oil<c.oilReadyExit || oil>c.oilHigh) ready=false
            }
        }
        if (warning || pressureFlag || (meters.latest(waterKeys,at,c.fastAge) ?: 0)>c.coolantHigh) {
            full=0
            ready=false
        }
        return ThermalSnapshot(meters.toMap(),at,lowIdle>=c.confirmations,moved,underway,warm,ready,warning,pressureFlag,c)
    }
}

private fun Map<String,Meter>.latest(keys: List<String>,t: Long,age: Long) =
    keys.mapNotNull { get(it) }.filter { t-it.time in 0 until age }
        .maxByOrNull { it.time }?.value?.toDoubleOrNull()?.toInt()

class ThermalSnapshot internal constructor(private val meters: Map<String,Meter>, private val stamp: Long,
    private val idleConfirmed: Boolean, private val moved: Boolean, private val underway: Boolean,
    private val warm: Boolean, private val ready: Boolean,
    private val warning: Boolean, private val pressureFlag: Boolean, private val c: ThermalProfile) {
    internal fun display(elapsed: Long=0): Warmup {
        val t=stamp+elapsed
        val rpm=meters.latest(rpmKeys,t,c.fastAge)
        val water=meters.latest(waterKeys,t,c.fastAge)
        val speed=meters.latest(speedKeys,t,c.fastAge)
        val oil=meters.latest(listOf("FI_OILT"),t,c.slowAge)
        val goal=meters.latest(listOf("FI_TRGIDL"),t,c.slowAge)
        fun show(state: Heat, text: String) = Warmup(state,water,oil,text,goal,rpm)
        if (warning) return show(Heat.CHECK,"ЭБУ сообщил о Check Engine")
        if ((water ?: 0)>c.coolantHigh || (oil ?: 0)>c.oilHigh)
            return show(Heat.CHECK,"Температура выше ориентира")
        if (rpm==null) return show(Heat.NO_DATA,"Ждём обороты двигателя")
        if (rpm<c.runningRpm) return show(Heat.OFF,"Оценка после запуска")
        if (pressureFlag) return show(Heat.CHECK,"Проверь индикатор давления масла")
        if (water==null || water < -40)
            return show(Heat.NO_DATA,"Нет актуальных данных об антифризе")
        if (!moved && speed==0 && water<c.coolantCold && goal!=null && goal>c.idleLimit)
            return show(Heat.COLD,"Повышенные обороты холостого хода")
        if (oil==null || oil < -40) return show(Heat.NO_DATA,"Нет актуальных данных о масле")
        if (ready && water>=c.coolantReady) return show(Heat.READY,"Масло и антифриз прогреты")
        if (oil>=c.oilReady && water>=c.coolantReady) return show(Heat.PARTIAL,"Проверяем следующий замер масла")
        if (warm && water>=c.coolantCold) return show(Heat.PARTIAL,"Масло ещё набирает температуру")
        if (!moved && speed==0 && water>=c.coolantCold && idleConfirmed && goal!=null &&
            kotlin.math.abs(rpm-goal)<=c.idleTolerance)
            return show(Heat.IDLE,"Обороты близки к цели ЭБУ")
        if (!underway && speed!=null && speed>0) return show(Heat.START,"Разгоняйся плавно")
        return show(Heat.GENTLE,"Разгоняйся плавно")
    }
}

internal fun Panel.warmup(now: Long) = thermal?.display(if (replay) sampleAge else if (paused) 0 else (now-refreshed).coerceAtLeast(0))
    ?: Warmup(Heat.NO_DATA,null,null,"Ждём данные двигателя")
