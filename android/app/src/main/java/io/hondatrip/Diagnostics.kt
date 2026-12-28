package io.hondatrip

import java.time.Instant

data class FaultRead(val received: Instant, val ecu: String, val codes: List<String>, val error: String = "")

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
internal class ShiftHistory {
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
            changes.addLast(ShiftTime(ms,i,seconds))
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
