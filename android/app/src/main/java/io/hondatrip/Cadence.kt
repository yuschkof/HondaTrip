package io.hondatrip

enum class Pace(private val titleText: () -> String, val pause: Long, val minimum: Long) {
    CALM({ Ui.gentle },100,350),
    NORMAL({ Ui.normal },30,120),
    FAST({ Ui.fast },5,80);

    val title get() = titleText()

    fun delay(duration: Long) = maxOf(pause, minimum-duration)
}

enum class Priority(private val titleText: () -> String, private val hintText: () -> String) {
    DAILY({ Ui.everyday },{ Ui.pollAllSensorsInSequence }),
    SHIFT({ "i-SHIFT" },{ Ui.prioritiseGearActuatorAndSlip }),
    ENGINE({ Ui.engine },{ Ui.prioritiseRpmThrottleAndMixture }),
    BOTH({ Ui.gearboxEngine },{ Ui.readSixKeyGroupsEachCycle });

    val title get() = titleText()
    val hint get() = hintText()

    companion object {
        fun from(key: String?) = entries.find { it.name==key } ?: DAILY
    }
}

// Keep clutch, gear and the two engine speed readings together. Alternate secondary
// engine groups and rotate all background queries even with missing ECUs.
internal fun pollPlan(queries: List<String>, decoder: Decoder, priority: Priority=Priority.DAILY): List<String> {
    if (priority!=Priority.DAILY && queries.any { it.startsWith("22") }) {
        val shift=listOf("222490","2224D0","222480").filter { it in queries }
        val engine=listOf("222610","222612","222611").filter { it in queries }
        val thermal=listOf("222666","222661").filter { it in queries }
        val rest=queries-shift.toSet()-engine.toSet()-thermal.toSet()
        // One background slot per lap in BOTH. Align the thermal rotation with the
        // cycle boundary, including when one of the two groups is unavailable.
        val both=priority==Priority.BOTH
        val rounds=if (both) maxOf(4,(rest.size+3)/4*4) else 8
        return buildList {
            repeat(rounds) { i ->
                val (box,fi)=rest.subList(i*rest.size/rounds,(i+1)*rest.size/rounds)
                    .partition { decoder.dids[it.drop(2)]?.tx=="18DA1EF1" }
                addAll(box)
                repeat(if (priority==Priority.SHIFT) 3 else 1) { addAll(shift) }
                addAll(engine)
                addAll(fi)
                if (priority==Priority.ENGINE) addAll(engine)
                if (thermal.isNotEmpty() && (!both || i%2==0))
                    add(thermal[(if (both) i/2 else i)%thermal.size])
                if (priority==Priority.ENGINE) addAll(engine)
            }
        }
    }
    if ("222480" !in queries) return queries
    val primary = listOf("222490","2224D0","222480","222610").filter { it in queries }
    val slowSensors = listOf("222666","222661","010C").filter { it in queries }
    val other = listOf("222612","222663","010D","0105").filter { it in queries }
    val background = (queries - primary.toSet() - slowSensors.toSet() - other.toSet()).sortedBy {
        decoder.dids[it.drop(2)]?.tx ?: "18DA10F1"
    }
    // Two alternating sets and up to three background DIDs per lap.
    val rounds = maxOf(2,((background.size+5)/6)*2)
    return buildList {
        repeat(rounds) { i ->
            addAll(primary)
            addAll(if (i%2==0) slowSensors else other)
            addAll(background.subList(i*background.size/rounds,(i+1)*background.size/rounds))
        }
    }
}

internal class Cadence(requested: Pace) {
    var pace = requested
        private set
    private var consecutive = 0
    private var recent = 0
    private var samples = 0
    fun observe(ok: Boolean): Boolean {
        consecutive = if (ok) 0 else consecutive+1
        if (!ok) recent++
        if (consecutive >= 2 || recent >= 3) {
            if (pace != Pace.CALM) {
                pace = Pace.CALM
                return true
            }
        }
        if (++samples >= 10) { samples=0; recent=0 }
        return false
    }
}
