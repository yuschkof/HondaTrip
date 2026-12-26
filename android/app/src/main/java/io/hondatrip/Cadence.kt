package io.hondatrip

enum class Pace(val title: String, val pause: Long, val minimum: Long) {
    CALM("Бережный",100,350),
    NORMAL("Обычный",30,120),
    FAST("Быстрый",5,80);

    fun delay(duration: Long) = maxOf(pause, minimum-duration)
}

// Keep clutch, gear and the two engine speed readings together. Alternate secondary
// engine groups and rotate all background queries even with missing ECUs.
internal fun pollPlan(queries: List<String>, decoder: Decoder): List<String> {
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
