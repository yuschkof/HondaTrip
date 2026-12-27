package io.hondatrip

import java.io.BufferedReader
import java.io.Closeable
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale

data class ShiftMark(val ms: Long,val from: String,val to: String)

// Use the observed gear code, including FK2 neutral (24) and reverse (16).
internal fun gear(code: String?)=when (code) {
    "24" -> "N"
    "16" -> "R"
    "1","2","3","4","5","6" -> code
    else -> null
}

internal fun shiftMarks(input: InputStream,csv: Boolean,start: Long,decoder: Decoder,
    history: ShiftHistory = ShiftHistory(),
    slip: MutableList<Point>?=null,
    active: ()->Boolean): List<ShiftMark> {
    val marks=mutableListOf<ShiftMark>()
    var previous: String?=null
    var last=0L
    input.bufferedReader().use { reader ->
        if (csv) reader.readLine()
        while (active() && marks.size<5000) {
            val line=reader.readLine() ?: break
            if ("2490" !in line && "24D5" !in line && (slip==null || "2480" !in line)) continue
            val row=Archive.parse(line,csv)
            if (row.status!="OK" || !row.payload.startsWith("62") ||
                ("2490" !in row.payload && "24D5" !in row.payload && "2480" !in row.payload)) continue
            val decoded=decoder.decode(row.rx,row.payload)
            val ms=row.received.toEpochMilli()-start
            if (slip!=null && slip.size<100_000 && ms>(slip.lastOrNull()?.time ?: -1L)) {
                decoded.values["TCM_ECLAMT"]?.toDoubleOrNull()?.let { slip.add(Point(ms,it)) }
            }
            if ("24D5" in decoded.groups) history.accept(ms,decoded.values)
            if ("2490" !in decoded.groups) continue
            val current=gear(decoded.values["actual_code"]) ?: continue
            val before=previous
            if (before!=null && current!=before && ms-last in 1L..10000L) marks+=ShiftMark(ms,before,current)
            previous=current
            last=ms
        }
    }
    return marks
}

// Only the next row stays in memory. A CSV may be much larger than the app heap.
internal class ReplayCursor(private val csv: Boolean, private val open: () -> InputStream) : Closeable {
    private var reader=begin()
    private var next: Archive?
    val start: Long
    val duration: Long
    var elapsed=0L
        private set
    val finished get()=next==null

    init {
        try {
            val first=checkNotNull(read()) { "В записи нет данных" }
            next=first
            start=first.received.toEpochMilli()
            duration=(last().received.toEpochMilli()-start).coerceAtLeast(0)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private fun begin(): BufferedReader = open().bufferedReader().apply { if (csv) readLine() }
    private fun read()=reader.readLine()?.let { Archive.parse(it,csv) }

    private fun last(): Archive = open().use { input ->
        // Skip directly to the tail. Imported lines are limited to 256 KiB.
        if (csv && input is FileInputStream) {
            val channel=input.channel
            channel.position((channel.size()-512*1024).coerceAtLeast(0))
        }
        input.bufferedReader().useLines { lines -> Archive.parse(lines.last { it.isNotBlank() },csv) }
    }

    // Never feed future data to the decoder. Rebuild from the start on a backward jump
    // because thermal hysteresis and intermittent sensor failures depend on earlier samples.
    fun advance(target: Long, reset: () -> Unit, keepGoing: () -> Boolean = { true }, consume: (Archive) -> Unit) {
        if (target<elapsed) {
            reader.close()
            reader=begin()
            next=read()
            reset()
        }
        elapsed=target.coerceAtLeast(0)
        while (keepGoing()) {
            val row=next ?: break
            if (row.received.toEpochMilli()-start>elapsed) break
            consume(row)
            next=read()
        }
    }

    override fun close()=reader.close()
}

internal fun replayClock(ms: Long): String {
    val s=ms/1000
    return if (s<3600) String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)
        else String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60)
}

internal fun parseReplayTime(text: String): Long? {
    val fields=text.split(':')
    if (fields.size !in 2..3 || fields.any { it.isEmpty() || it.length>4 || !it.all(Char::isDigit) }) return null
    if (fields.drop(1).any { it.toInt()>59 }) return null
    return fields.fold(0L) { total,value -> total*60+value.toInt() }*1000
}
