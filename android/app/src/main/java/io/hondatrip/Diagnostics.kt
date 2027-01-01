package io.hondatrip

import java.time.Instant

data class TcmPassport(
    val firmware: String = "",
    val factoryStamp: String = "",
    val build: String = "",
    val ecuId: String = ""
) {
    val hasData get() = firmware.isNotEmpty() || build.isNotEmpty() || ecuId.isNotEmpty()
}

data class ActuatorSnapshot(
    val clutchMaxMm: Double? = null,
    val clutchMinMm: Double? = null,
    val rawWords: List<Int> = emptyList(),
    val updatedAt: Instant? = null
)

internal fun parseActuator24D4(payload: String, at: Instant = Instant.now()): ActuatorSnapshot? {
    val prefix = "6224D4"
    if (!payload.startsWith(prefix) || payload.length < prefix.length + 72) return null
    val body = payload.drop(prefix.length) // 36 bytes = 4 mask + 32 data (16 words)
    val words = body.drop(8).chunked(4).map { it.toInt(16) }
    // Words 6 and 7 in 24D4 are clutch endstops 0xC656 (11.30 mm) and 0xC654 (2.00 mm)
    val maxMm = words.getOrNull(6)?.takeIf { it in 500..2500 }?.div(100.0)
    val minMm = words.getOrNull(7)?.takeIf { it in 50..800 }?.div(100.0)
    return ActuatorSnapshot(maxMm, minMm, words, at)
}

internal fun parseTcm24F0(payload: String): Pair<String, String>? {
    val ascii = UnverifiedProbe.parseAsciiDid("24F0", payload) ?: return null
    val clean = ascii.replace(" ", "")
    // Verified live FK2 format: "28125-RPJ-316022880RPJL050M1" (14 chars fw + 14 chars factory stamp)
    val fwMatch = Regex("[0-9]{5}-[A-Z0-9]{3}-[A-Z0-9]{4}").find(clean)
    val fw = fwMatch?.value ?: clean.take(14)
    val rest = if (fwMatch != null) clean.drop(fwMatch.range.last + 1) else clean.drop(14)
    return fw to rest.take(14)
}

data class FaultRead(
    val received: Instant,
    val ecu: String,
    val codes: List<String>,
    val error: String = "",
    val pendingCodes: List<String> = emptyList(),
    val tcmConfirmed: List<String>? = null,
    val tcmPending: List<String>? = null,
    val tcmError: String = ""
) {
    val totalCount get() = codes.size + pendingCodes.size + (tcmConfirmed?.size ?: 0) + (tcmPending?.size ?: 0)
}

// ISO 15765-4, service 03 only. An invalid/negative reply is never an empty list.
internal fun storedCodes(payload: String): List<String> {
    require(payload.startsWith("43") && payload.length>=4 && payload.all { it in "0123456789ABCDEF" }) {
        Ui.noObdIiResponseToThe
    }
    val count=payload.substring(2,4).toInt(16)
    require(payload.length==4+4*count) { Ui.codeCountDoesnTMatchResponse }
    return payload.drop(4).chunked(4).map {
        require(it!="0000") { Ui.emptyFaultCodeInResponse }
        val high=it.first().digitToInt(16)
        "${"PCBU"[high shr 2]}${high and 3}${it.drop(1)}"
    }
}

internal data class Fault(val system: String, val code: String, val title: String)
internal fun faultCatalog(input: java.io.InputStream) = input.bufferedReader().useLines { lines ->
    lines.map { line ->
        val (system,code,title)=line.split('\t')
        Fault(when (system) {
            "Приборы" -> Ui.instruments
            "Климат" -> Ui.climate
            else -> system
        },code,title)
    }.toList()
}

data class ShiftTime(val ms: Long, val from: Int, val seconds: Double) {
    val pair get()="$from → ${from+1}"
}

// These registers retain the last value. A first nonzero reading is a baseline,
// and identical consecutive durations cannot be counted separately.
internal class ShiftHistory(private val onChange: ((ShiftTime) -> Unit)? = null) {
    private val prior=arrayOfNulls<Double>(5)
    private val changes=ArrayDeque<ShiftTime>()
    var snapshot: List<ShiftTime> = emptyList()
        private set
    fun accept(ms: Long, values: Map<String,String>) {
        var changed=false
        for (i in 1..5) {
            val seconds=values["TCM_GRSFTTM$i${i+1}"]?.toDoubleOrNull() ?: continue
            val previous=prior[i-1]
            prior[i-1]=seconds
            if (previous==null || seconds<=0 || seconds==previous) continue
            if (changes.size==5000) changes.removeFirst()
            val change=ShiftTime(ms,i,seconds)
            onChange?.invoke(change)
            if (onChange!=null) continue
            changes.addLast(change)
            changed=true
        }
        if (changed) snapshot=changes.toList()
    }
}

internal fun medianSeconds(entries: List<ShiftTime>): Double? {
    val times=entries.map { it.seconds }.sorted()
    if (times.isEmpty()) return null
    return (times[(times.size-1)/2]+times[times.size/2])/2
}
