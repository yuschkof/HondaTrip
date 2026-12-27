package io.hondatrip

internal const val TEST_MS=60_000L

data class GroupResult(
    val group: String, val replies: Int, val errors: Int,
    val meanDelay: Long?, val meanInterval: Long?, val maxInterval: Long?
)

// Only the timed poll loop is measured. Header changes and sleep affect the interval
// between successful replies, but are not themselves counted as sensor readings.
internal class PollTest(val start: Long) {
    private class Stats {
        var first=0L
        var last=0L
        var longest=0L
        var duration=0L
        var count=0
        var failed=0
    }
    private val groups=linkedMapOf<String,Stats>()
    fun accept(s: Sample) {
        if (s.request.startsWith("AT") || s.request=="0100" || s.start<start) return
        val stat=groups.getOrPut(s.request.removePrefix("22")) { Stats() }
        if (s.data==null) {
            stat.failed++
            return
        }
        if (stat.count==0) stat.first=s.end else stat.longest=maxOf(stat.longest,s.end-stat.last)
        stat.last=s.end
        stat.count++
        stat.duration+=s.end-s.start
    }

    fun results()=groups.map { (id,s) ->
        GroupResult(id,s.count,s.failed,if (s.count>0) s.duration/s.count else null,
            if (s.count>1) (s.last-s.first)/(s.count-1) else null,if (s.count>1) s.longest else null)
    }
}
