package io.hondatrip

internal val contacts=listOf("TCM_TPLONG","TCM_TPMEDIUM","TCM_TPSHORT")
internal val coefficients=listOf("TCM_FRCOEF1A","TCM_FRCOEF2A","TCM_FRCOEF3A")
internal val torqueWindows=listOf(40,90,140)
internal const val parkingDuration=300_000L
private const val freshMs=4000L

// Offline HIM replies can carry a partial mask, even an entirely empty one.
private val learningFields=mapOf(
    "24D3" to coefficients, "24D0" to contacts,
    "2480" to listOf("TCM_CLTMP","TCM_PCBTMP","TCM_TRQACT","TCM_TWAMT","TCM_NEW"),
    "2490" to listOf("TCM_TMGRACT","TCM_AMTFTBRK","lever"),
    "2610" to listOf("FI_VSP","FI_ECT","FI_NE","FI_ACS","FI_ACC")
)

internal fun Decoded.clearMissingLearningFields(meters: MutableMap<String,Meter>) {
    for (group in groups) for (key in learningFields[group].orEmpty()) {
        if (key !in values) meters.remove(key)
    }
}

internal data class Friction(val values: List<Int>) {
    val sum=values.sum()
    val spread=values.max()-values.min()
}

internal data class ParkingChecks(
    val stopped: Boolean?, val drive: Boolean?, val warm: Boolean?, val cool: Boolean?,
    val acOff: Boolean?, val brake: Boolean?, val boardOutside: Boolean
) {
    val ready=stopped==true && drive==true && warm==true && cool==true &&
        acOff==true && brake==true && !boardOutside
    val frozen=cool==false || boardOutside
}

internal class LearningReadings(private val values: Map<String,Meter>,private val at: Long) {
    private fun meter(key: String)=values[key]?.takeIf { at-it.time in 0 until freshMs }
    private fun value(key: String)=meter(key)?.value
    private fun number(key: String)=value(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val clutch=number("TCM_CLTMP")

    fun friction(): Friction? {
        val stamp=meter(coefficients.first())?.time ?: return null
        return Friction(coefficients.map { key ->
            meter(key)?.takeIf { it.time==stamp }?.value?.toIntOrNull() ?: return null
        })
    }

    fun checks(): ParkingChecks {
        val speeds=listOfNotNull(number("FI_VSP"),number("speed_kmh"),number("TCM_VSP"))
        val gear=value("TCM_TMGRACT")
        val lever=value("lever")
        val ect=number("FI_ECT") ?: number("ECT_C") ?: number("TCM_TWAMT")
        val rpm=number("FI_NE") ?: number("ECM_rpm") ?: number("TCM_NEW")
        return ParkingChecks(
            stopped=speeds.takeIf { it.isNotEmpty() }?.all { it==0.0 },
            drive=if (gear==null || lever==null || lever=="?") null else gear=="1" && lever=="D",
            warm=ect?.let { it>=fk2Heat.coolantReady && it<=fk2Heat.coolantHigh &&
                (rpm==null || rpm>=fk2Heat.runningRpm) },
            cool=clutch?.let { it<250 },
            acOff=value("FI_ACS")?.let { it=="OFF" && value("FI_ACC")!="ON" },
            brake=value("TCM_AMTFTBRK")?.let { it=="ON" },
            boardOutside=number("TCM_PCBTMP")?.let { it !in -40.0..80.0 }==true
        )
    }

    fun point(key: String)=number(key)

    fun pointChanged(session: LearningSession,key: String): Boolean? =
        session.changed[key]?.takeIf { it || point(key)!=null }
}

data class LearningSession(
    val windows: Set<Int> = emptySet(), val frictionStep: List<Int>?=null,
    val started: Long?=null, val changed: Map<String,Boolean> = emptyMap()
) {
    internal fun remaining(at: Long)=started?.let { (parkingDuration-(at-it)).coerceAtLeast(0) }
}

// Advance on every reply, including failures and intermediate frames skipped by
// the player UI. A backward seek constructs a new monitor and replays the prefix.
internal class LearningMonitor {
    var session=LearningSession()
        private set
    private var previous: Friction?=null
    private var validUntil=0L
    private val baseline=mutableMapOf<String,Double>()

    fun accept(values: Map<String,Meter>,at: Long,groups: List<String>) {
        val readings=LearningReadings(values,at)
        if ("2480" in groups) {
            val torque=values["TCM_TRQACT"]?.takeIf { it.time==at }?.value?.toDoubleOrNull()
            val window=torqueWindows.find { torque!=null && torque in (it-10.0)..(it+10.0) }
            if (window!=null && window !in session.windows) session=session.copy(windows=session.windows+window)
        }
        if ("24D3" in groups) {
            val current=readings.friction()
            val last=previous
            if (current!=null && last!=null) {
                val delta=current.values.zip(last.values) { a,b -> a-b }
                if (delta.sorted()==listOf(-3,-3,6)) session=session.copy(frictionStep=delta)
            }
            previous=current
        }
        updateParking(readings,values,at,"24D0" in groups)
    }

    private fun updateParking(readings: LearningReadings,values: Map<String,Meter>,at: Long,pointsReceived: Boolean) {
        val ready=readings.checks().ready
        val start=session.started
        if (start!=null && (!ready || at<start || at>=validUntil)) {
            session=session.copy(started=null,changed=emptyMap())
            baseline.clear()
        }
        if (!ready) return
        // The next reply may replace a stale value before the UI sees the gap.
        validUntil=requiredGroups.minOf { keys -> keys.maxOf { values[it]?.time ?: Long.MIN_VALUE } }+freshMs
        if (session.started==null) {
            session=session.copy(started=at)
            for (key in contacts) readings.point(key)?.let { baseline[key]=it }
        } else if (pointsReceived) {
            for (key in contacts) {
                val point=readings.point(key) ?: continue
                val first=baseline[key]
                if (first==null) {
                    baseline[key]=point
                    continue
                }
                val changed=first!=point || session.changed[key]==true
                if (session.changed[key]!=changed) session=session.copy(changed=session.changed+(key to changed))
            }
        }
    }

    private val requiredGroups=listOf(
        listOf("FI_VSP","speed_kmh","TCM_VSP"), listOf("TCM_TMGRACT"), listOf("lever"), listOf("TCM_AMTFTBRK"),
        listOf("FI_ECT","ECT_C","TCM_TWAMT"), listOf("TCM_CLTMP"), listOf("FI_ACS")
    )
}
