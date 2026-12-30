package io.hondatrip

enum class Pace(private val titleText: () -> String, val pause: Long, val minimum: Long) {
    CALM({ Ui.gentle },100,350),
    NORMAL({ Ui.normal },30,120),
    FAST({ Ui.fast },5,80);

    val title get() = titleText()

    fun delay(duration: Long) = maxOf(pause, minimum-duration)
}

enum class PollGroup(
    val queries: List<String>,
    val fast: Boolean,
    private val titleText: () -> String,
    private val detailText: () -> String
) {
    ISHIFT_CORE(
        listOf("222490", "2224D0", "222480"), fast = true,
        { Ui.groupIshiftCore }, { Ui.groupIshiftCoreDetail }
    ),
    ISHIFT_HEALTH(
        listOf("2224D5", "2224D3", "2224D1"), fast = false,
        { Ui.groupIshiftHealth }, { Ui.groupIshiftHealthDetail }
    ),
    ENGINE_CORE(
        listOf("222610"), fast = true,
        { Ui.groupEngineCore }, { Ui.groupEngineCoreDetail }
    ),
    ENGINE_HEALTH(
        listOf("222666", "222663", "222661", "0107"), fast = false,
        { Ui.groupEngineHealth }, { Ui.groupEngineHealthDetail }
    ),
    ENGINE_MIXTURE(
        listOf("222611", "222612", "222662", "222660", "0106"), fast = false,
        { Ui.groupEngineMixture }, { Ui.groupEngineMixtureDetail }
    ),
    EXTRAS(
        listOf("222613", "222664", "222668", "22266F", "222481", "2224D2", "222665", "222670"), fast = false,
        { Ui.groupExtras }, { Ui.groupExtrasDetail }
    ),
    ACTUATORS_24D4(
        listOf("2224D4"), fast = false,
        { Ui.groupActuators24d4 }, { Ui.groupActuators24d4Detail }
    );

    val title get() = titleText()
    val detail get() = detailText()
}

internal val defaultCustomGroups: Set<PollGroup> = setOf(
    PollGroup.ISHIFT_CORE,
    PollGroup.ISHIFT_HEALTH,
    PollGroup.ENGINE_CORE,
    PollGroup.ENGINE_HEALTH
)

internal fun encodeCustomGroups(groups: Set<PollGroup>): String =
    (groups.ifEmpty { defaultCustomGroups }).joinToString(",") { it.name }

internal fun decodeCustomGroups(raw: String?): Set<PollGroup> {
    if (raw.isNullOrBlank()) return defaultCustomGroups
    val parsed = raw.split(',').mapNotNull { token ->
        PollGroup.entries.find { it.name == token.trim() }
    }.toSet()
    return parsed.ifEmpty { defaultCustomGroups }
}

enum class Priority(private val titleText: () -> String, private val hintText: () -> String) {
    DAILY({ Ui.hybridPreset }, { Ui.hybridPresetHint }),
    SHIFT({ Ui.iShiftOnlyPreset }, { Ui.iShiftOnlyPresetHint }),
    ENGINE({ Ui.engineOnlyPreset }, { Ui.engineOnlyPresetHint }),
    FULL({ Ui.fullPreset }, { Ui.fullPresetHint }),
    CUSTOM({ Ui.customPreset }, { Ui.customPresetHint });

    val title get() = titleText()
    val hint get() = hintText()

    companion object {
        fun from(key: String?): Priority = when (key) {
            "BOTH" -> DAILY
            else -> entries.find { it.name == key } ?: DAILY
        }
    }
}

internal data class PollEstimate(
    val coreHz: Double,
    val activeBlocks: Int,
    val syncPair: Boolean
)

// Keep only fuel-trim OBD PIDs in FK2 mode; all other standard OBD PIDs duplicate 2610.
internal val fk2AllowedObdPids = setOf("0106", "0107")

internal val hybridFastQueries = listOf("222490", "2224D0", "222480", "222610")
internal val hybridSlowQueries = listOf(
    "2224D5", "2224D3",
    "222666", "222663", "222661", "222611", "222612", "222662", "0107"
)
internal val shiftFastQueries = listOf("222490", "2224D0", "222480")
internal val shiftSlowQueries = listOf("2224D5", "2224D3")
internal val engineFastQueries = listOf("222610", "222611", "222612")
internal val engineSlowQueries = listOf("222666", "222663", "222661", "222662", "222660", "0106", "0107")

internal fun isTcmQuery(query: String, decoder: Decoder? = null): Boolean {
    if (query == "2224D4") return true
    if (!query.startsWith("22")) return false
    val id = query.drop(2)
    return decoder?.dids?.get(id)?.tx == "18DA1EF1" || id.startsWith("24")
}

internal fun estimatePollProfile(
    priority: Priority,
    customGroups: Set<PollGroup> = defaultCustomGroups,
    reqPerSec: Double = 6.2
): PollEstimate {
    return when (priority) {
        Priority.DAILY -> PollEstimate(reqPerSec / 5.0, hybridFastQueries.size + hybridSlowQueries.size, syncPair = true)
        Priority.SHIFT -> PollEstimate(reqPerSec / (3.0 + 1.0 / 3.0), shiftFastQueries.size + shiftSlowQueries.size, syncPair = false)
        Priority.ENGINE -> PollEstimate(reqPerSec / 4.0, engineFastQueries.size + engineSlowQueries.size, syncPair = false)
        Priority.FULL -> PollEstimate(reqPerSec / 6.0, 24, syncPair = true)
        Priority.CUSTOM -> {
            val active = customGroups.ifEmpty { defaultCustomGroups }
            val fastCount = active.filter { it.fast }.sumOf { it.queries.size }
            val slowCount = active.filterNot { it.fast }.sumOf { it.queries.size }
            val total = fastCount + slowCount
            val lapQueries = when {
                fastCount == 0 -> slowCount.coerceAtLeast(1).toDouble()
                slowCount == 0 -> fastCount.toDouble()
                else -> fastCount + 1.0
            }
            val hasSync = PollGroup.ISHIFT_CORE in active && PollGroup.ENGINE_CORE in active
            PollEstimate(reqPerSec / lapQueries, total, syncPair = hasSync)
        }
    }
}

private fun buildGroupedPlan(
    fast: List<String>,
    slow: List<String>,
    decoder: Decoder,
    slowEveryLaps: Int = 1,
    slowPerLap: Int = 1
): List<String> {
    if (fast.isEmpty()) {
        val (tcm, eng) = slow.partition { isTcmQuery(it, decoder) }
        return tcm + eng
    }
    if (slow.isEmpty()) return fast
    val (fastTcm, fastEng) = fast.partition { isTcmQuery(it, decoder) }
    val orderedFast = fastTcm + fastEng
    val (slowTcm, slowEng) = slow.partition { isTcmQuery(it, decoder) }
    val orderedSlow = slowTcm + slowEng
    val step = slowPerLap.coerceAtLeast(1)
    val batches = orderedSlow.chunked(step)
    return buildList {
        for (batch in batches) {
            repeat((slowEveryLaps - 1).coerceAtLeast(0)) { addAll(orderedFast) }
            val (bTcm, bEng) = batch.partition { isTcmQuery(it, decoder) }
            addAll(bTcm)
            addAll(orderedFast)
            addAll(bEng)
        }
    }
}

// Build an FK2 polling schedule that keeps 2480 -> 2610 adjacent for tight engine/i-SHIFT
// synchronization, drops duplicate OBD-II PIDs, and aligns background reads with active ECU headers.
internal fun pollPlan(
    queries: List<String>,
    decoder: Decoder,
    priority: Priority = Priority.DAILY,
    customGroups: Set<PollGroup> = defaultCustomGroups
): List<String> {
    if (queries.none { it.startsWith("22") }) return queries
    // Strip duplicate standard OBD-II PIDs in FK2 mode (0106/0107 fuel trims remain available).
    val available = queries.filter { it.startsWith("22") || it in fk2AllowedObdPids }.distinct()
    val availSet = available.toSet()

    val plan = when (priority) {
        Priority.DAILY -> {
            val fast = hybridFastQueries.filter { it in availSet }
            val slow = hybridSlowQueries.filter { it in availSet && it !in fast }
            buildGroupedPlan(fast, slow, decoder, slowEveryLaps = 1, slowPerLap = 1)
        }
        Priority.SHIFT -> {
            val fast = shiftFastQueries.filter { it in availSet }
            val slow = shiftSlowQueries.filter { it in availSet && it !in fast }
            buildGroupedPlan(fast, slow, decoder, slowEveryLaps = 3, slowPerLap = 1)
        }
        Priority.ENGINE -> {
            val fast = engineFastQueries.filter { it in availSet }
            val slow = engineSlowQueries.filter { it in availSet && it !in fast }
            buildGroupedPlan(fast, slow, decoder, slowEveryLaps = 1, slowPerLap = 1)
        }
        Priority.FULL -> {
            val fast = hybridFastQueries.filter { it in availSet }
            val slow = available.filterNot { it in fast }
            buildGroupedPlan(fast, slow, decoder, slowEveryLaps = 1, slowPerLap = 2)
        }
        Priority.CUSTOM -> {
            val active = customGroups.ifEmpty { defaultCustomGroups }
            val fast = active.filter { it.fast }.flatMap { it.queries }.distinct().filter { it in availSet }
            val slow = active.filterNot { it.fast }.flatMap { it.queries }.distinct().filter { it in availSet && it !in fast }
            buildGroupedPlan(fast, slow, decoder, slowEveryLaps = 1, slowPerLap = 1)
        }
    }
    return plan.ifEmpty { available }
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
