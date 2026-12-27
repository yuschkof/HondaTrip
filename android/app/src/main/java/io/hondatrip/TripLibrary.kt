package io.hondatrip

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.time.Instant

internal class TripLibrary(context: Context) {
    private val data=context.getSharedPreferences("trip-library",Context.MODE_PRIVATE)

    fun favorite(name: String)=data.getBoolean("star:$name",false)
    fun favorite(name: String,enabled: Boolean) {
        data.edit { putBoolean("star:$name",enabled) }
    }
    fun position(name: String)=data.getLong("time:$name",0)
    fun position(name: String,ms: Long) {
        data.edit { putLong("time:$name",ms) }
    }
    fun notes(name: String)=data.getStringSet("note:$name",emptySet()).orEmpty()
        .mapNotNull { it.toLongOrNull() }.sorted()
    fun save(name: String,notes: List<Long>) {
        data.edit { putStringSet("note:$name",notes.map { it.toString() }.toSet()) }
    }
}

internal fun addMoment(notes: List<Long>,ms: Long): List<Long> {
    if (ms<0 || notes.any { it/1000==ms/1000 }) return notes
    return (notes+ms).sorted()
}

internal data class TripSpan(val start: Instant,val duration: Long)

internal fun tripSpan(file: File)=ReplayCursor(true) { file.inputStream() }.use {
    TripSpan(Instant.ofEpochMilli(it.start),it.duration)
}

// Keep only the peak for each time bucket. Never use this reduction for the live readings.
internal fun temperatureProfile(file: File,span: TripSpan,decoder: Decoder,active: ()->Boolean): List<Point> {
    val buckets=arrayOfNulls<Point>(160)
    file.bufferedReader().use { reader ->
        reader.readLine()
        while (active()) {
            val line=reader.readLine() ?: break
            if ("2480" !in line) continue
            val a=Archive.parse(line,true)
            if (a.status!="OK" || !a.payload.startsWith("62") || "2480" !in a.payload) continue
            val temp=decoder.decode(a.rx,a.payload).values["TCM_CLTMP"]?.toDoubleOrNull() ?: continue
            val t=a.received.toEpochMilli()-span.start.toEpochMilli()
            if (t !in 0..span.duration) continue
            val bucket=(t.toDouble()/span.duration.coerceAtLeast(1)*buckets.size).toInt().coerceIn(buckets.indices)
            if (temp>(buckets[bucket]?.value ?: Double.NEGATIVE_INFINITY)) buckets[bucket]=Point(t,temp)
        }
    }
    return buckets.filterNotNull()
}

internal fun slipWindow(trace: List<Point>,ms: Long): List<Point> {
    if (trace.isEmpty()) return emptyList()
    fun bound(t: Long)=trace.binarySearchBy(t) { it.time }.let { if (it<0) -it-1 else it }
    return trace.subList(bound(ms-10000),bound(ms+10001))
}
