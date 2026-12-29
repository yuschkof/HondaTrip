package io.hondatrip

import android.content.Context
import android.util.AtomicFile
import java.io.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class HealthEntry(
    val id: String,
    val timeMs: Long,
    val durationSec: Int,
    val source: String, // "live" or "csv"
    val tpLong: Double? = null,
    val tpMedium: Double? = null,
    val tpShort: Double? = null,
    val tpLongDelta: Double? = null,
    val fr1: Int? = null,
    val fr2: Int? = null,
    val fr3: Int? = null,
    val frGa: Int? = null,
    val shift12: Double? = null,
    val shift23: Double? = null,
    val shift34: Double? = null,
    val shift45: Double? = null,
    val shift56: Double? = null,
    val neutralWidth: Double? = null,
    val forkOddMin: Double? = null,
    val forkOddMax: Double? = null,
    val forkEvenMin: Double? = null,
    val forkEvenMax: Double? = null,
    val maxClTmp: Double? = null,
    val maxClmTmp: Double? = null,
    val maxPcbTmp: Double? = null,
    val minVbAmt: Double? = null,
    val vbDips13: Int = 0,
    val vbDips12: Int = 0,
    val misfireMax: Int? = null,
    val misfireDelta: Int = 0,
    val misfireMask: String = "",
    val minOilLevel: Double? = null,
    val oilRef: Double? = null,
    val oilLow: Double? = null,
    val maxEct: Double? = null,
    val maxOilTmp: Double? = null,
    val dtcCount: Int? = null,
    val mil: Boolean? = null,
    // v2 condition-aware fields
    val oilActive: Boolean = false,
    val oilIdleMedian: Double? = null,
    val misfireCold: Boolean = false,
    val misfireCyl1: Int = 0,
    val misfireCyl2: Int = 0,
    val misfireCyl3: Int = 0,
    val misfireCyl4: Int = 0,
    val minFiVb: Double? = null,
    val ltftMedian: Double? = null,
    val shiftCold: Boolean = false
) {
    val frSum: Int? get() = if (fr1 != null && fr2 != null && fr3 != null) fr1 + fr2 + fr3 else null
    val frSpread: Int? get() = if (fr1 != null && fr2 != null && fr3 != null)
        maxOf(fr1, fr2, fr3) - minOf(fr1, fr2, fr3) else null
    val hasGearboxData: Boolean get() = tpLong != null || frGa != null || maxClTmp != null || neutralWidth != null
    fun shiftFor(pair: Int): Double? = when (pair) {
        0 -> shift12; 1 -> shift23; 2 -> shift34; 3 -> shift45; 4 -> shift56; else -> null
    }
    fun cylCount(cyl: Int): Int = when (cyl) {
        1 -> misfireCyl1; 2 -> misfireCyl2; 3 -> misfireCyl3; 4 -> misfireCyl4; else -> 0
    }
}

internal fun decodeMisfireCylinders(mask: String): List<Int> {
    if (mask.isBlank()) return emptyList()
    val bits = mask.toIntOrNull(2) ?: return emptyList()
    return (0..3).filter { (bits and (1 shl it)) != 0 }.map { it + 1 }
}

private fun medianOf(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2.0
}

// Accumulates real FK2 health indicators from a live session or saved FK2 CSV.
// Missing readings stay null; never treats absent DIDs as zero.
class HealthCollector(private val id: String, private val source: String) {
    private var firstTimeMs: Long? = null
    private var lastTimeMs: Long? = null
    private var fk2Count = 0

    private var tpLongFirst: Double? = null
    private var tpLongLast: Double? = null
    private var tpMedium: Double? = null
    private var tpShort: Double? = null

    private var fr1: Int? = null
    private var fr2: Int? = null
    private var fr3: Int? = null
    private var frGa: Int? = null

    private val shifts = arrayOfNulls<Double>(5)

    private var neutralWidth: Double? = null
    private var forkOddMin: Double? = null
    private var forkOddMax: Double? = null
    private var forkEvenMin: Double? = null
    private var forkEvenMax: Double? = null

    private var maxClTmp: Double? = null
    private var maxClmTmp: Double? = null
    private var maxPcbTmp: Double? = null
    private var minVbAmt: Double? = null
    private var vbDips13 = 0
    private var vbDips12 = 0

    private var misfireFirst: Int? = null
    private var misfirePrev: Int? = null
    private var misfireMax: Int? = null
    private var misfireMask = ""
    private var misfireCold = false
    private val misfireCyl = IntArray(4)

    private var oilActive = false
    private var minOilLevel: Double? = null
    private var oilRef: Double? = null
    private var oilLow: Double? = null
    private val oilIdleSamples = mutableListOf<Double>()

    private var lastEct: Double? = null
    private var lastRpm: Double? = null
    private var lastVsp: Double? = null
    private var maxEct: Double? = null
    private var maxOilTmp: Double? = null
    private var minFiVb: Double? = null
    private val ltftSamples = mutableListOf<Double>()
    private val klafaveSamples = mutableListOf<Double>()
    private var dtcCount: Int? = null
    private var mil: Boolean? = null

    fun accept(timeMs: Long, data: Decoded) {
        if (firstTimeMs == null || timeMs < firstTimeMs!!) firstTimeMs = timeMs
        if (lastTimeMs == null || timeMs > lastTimeMs!!) lastTimeMs = timeMs
        val v = data.values
        if (data.groups.any { it.startsWith("24") || it.startsWith("26") }) fk2Count++

        fun dbl(key: String) = v[key]?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun num(key: String) = dbl(key)?.toInt()

        dbl("FI_ECT")?.let { lastEct = it; maxEct = maxOf(maxEct ?: it, it) }
        dbl("FI_NE")?.let { lastRpm = it }
        dbl("FI_VSP")?.let { lastVsp = it }
        dbl("FI_VB")?.let { vb ->
            if ((lastRpm ?: 0.0) >= 500.0) minFiVb = minOf(minFiVb ?: vb, vb)
        }
        dbl("LTFT_pct")?.let { ltftSamples += it }
        dbl("FI_KLAFAVE")?.let { klafaveSamples += (it - 1.0) * 100.0 }

        dbl("TCM_TPLONG")?.let {
            if (tpLongFirst == null) tpLongFirst = it
            tpLongLast = it
        }
        dbl("TCM_TPMEDIUM")?.let { tpMedium = it }
        dbl("TCM_TPSHORT")?.let { tpShort = it }

        num("TCM_FRCOEF1A")?.let { fr1 = it }
        num("TCM_FRCOEF2A")?.let { fr2 = it }
        num("TCM_FRCOEF3A")?.let { fr3 = it }
        num("TCM_FRCOEFGA")?.let { frGa = it }

        for (i in 1..5) {
            dbl("TCM_GRSFTTM$i${i + 1}")?.takeIf { it > 0.0 }?.let { shifts[i - 1] = it }
        }

        dbl("TCM_SLCTNWDTH")?.let { neutralWidth = it }
        val odds = listOf("TCM_SFTPOSGR1", "TCM_SFTPOSGR3", "TCM_SFTPOSGR5").mapNotNull(::dbl)
        if (odds.size == 3) {
            forkOddMin = odds.min()
            forkOddMax = odds.max()
        }
        val evens = listOf("TCM_SFTPOSGR2", "TCM_SFTPOSGR4", "TCM_SFTPOSGR6", "TCM_SFTPOSGRR").mapNotNull(::dbl)
        if (evens.size == 4) {
            forkEvenMin = evens.min()
            forkEvenMax = evens.max()
        }

        dbl("TCM_CLTMP")?.let { maxClTmp = maxOf(maxClTmp ?: it, it) }
        dbl("TCM_CLMTMP")?.let { maxClmTmp = maxOf(maxClmTmp ?: it, it) }
        dbl("TCM_PCBTMP")?.let { maxPcbTmp = maxOf(maxPcbTmp ?: it, it) }

        val rpm = dbl("TCM_NEW")
        val vb = dbl("TCM_VBAMT")
        if (vb != null && rpm != null && rpm >= 500.0) {
            minVbAmt = minOf(minVbAmt ?: vb, vb)
            if (vb < 13.0) vbDips13++
            if (vb < 12.0) vbDips12++
        }

        num("FI_CMFIRE")?.let { cm ->
            if (misfireFirst == null) misfireFirst = cm
            if (misfirePrev != null && cm > misfirePrev!! && (lastEct ?: 99.0) < 40.0) {
                misfireCold = true
            }
            misfirePrev = cm
            misfireMax = maxOf(misfireMax ?: cm, cm)
        }
        v["FI_MFCYL"]?.takeIf { it.contains('1') }?.let { misfireMask = it }
        for (c in 1..4) {
            val a = num("FI_NMFACYL$c") ?: 0
            val b = num("FI_NMFBCYL$c") ?: 0
            misfireCyl[c - 1] = maxOf(misfireCyl[c - 1], a, b)
        }

        val condActive = v["FI_CNDOLVL"] == "ACTIVE"
        if (condActive) oilActive = true
        dbl("FI_LOIL")?.let { lvl ->
            minOilLevel = minOf(minOilLevel ?: lvl, lvl)
            if (condActive && (lastVsp ?: 99.0) == 0.0 && (lastRpm ?: 0.0) in 500.0..1000.0) {
                oilIdleSamples += lvl
            }
        }
        dbl("FI_LOILREF")?.let { oilRef = it }
        dbl("FI_LOILLO")?.let { oilLow = it }
        dbl("FI_OILT")?.let { maxOilTmp = maxOf(maxOilTmp ?: it, it) }
        num("FI_NTRBCD")?.let { dtcCount = it }
        v["FI_MILSTAT"]?.let { mil = it != "0" && !it.equals("OFF", ignoreCase = true) }
    }

    fun build(minFk2Samples: Int = 5): HealthEntry? {
        val start = firstTimeMs ?: return null
        val end = lastTimeMs ?: start
        if (fk2Count < minFk2Samples) return null
        val tpDelta = if (tpLongFirst != null && tpLongLast != null) tpLongLast!! - tpLongFirst!! else null
        val mDelta = if (misfireFirst != null && misfireMax != null) (misfireMax!! - misfireFirst!!).coerceAtLeast(0) else 0
        val ltft = medianOf(ltftSamples) ?: medianOf(klafaveSamples)
        val entry = HealthEntry(
            id = id,
            timeMs = start,
            durationSec = ((end - start) / 1000L).toInt().coerceAtLeast(0),
            source = source,
            tpLong = tpLongLast,
            tpMedium = tpMedium,
            tpShort = tpShort,
            tpLongDelta = tpDelta,
            fr1 = fr1,
            fr2 = fr2,
            fr3 = fr3,
            frGa = frGa,
            shift12 = shifts[0],
            shift23 = shifts[1],
            shift34 = shifts[2],
            shift45 = shifts[3],
            shift56 = shifts[4],
            neutralWidth = neutralWidth,
            forkOddMin = forkOddMin,
            forkOddMax = forkOddMax,
            forkEvenMin = forkEvenMin,
            forkEvenMax = forkEvenMax,
            maxClTmp = maxClTmp,
            maxClmTmp = maxClmTmp,
            maxPcbTmp = maxPcbTmp,
            minVbAmt = minVbAmt,
            vbDips13 = vbDips13,
            vbDips12 = vbDips12,
            misfireMax = misfireMax,
            misfireDelta = mDelta,
            misfireMask = misfireMask,
            minOilLevel = minOilLevel,
            oilRef = oilRef,
            oilLow = oilLow,
            maxEct = maxEct,
            maxOilTmp = maxOilTmp,
            dtcCount = dtcCount,
            mil = mil,
            oilActive = oilActive,
            oilIdleMedian = medianOf(oilIdleSamples),
            misfireCold = misfireCold,
            misfireCyl1 = misfireCyl[0],
            misfireCyl2 = misfireCyl[1],
            misfireCyl3 = misfireCyl[2],
            misfireCyl4 = misfireCyl[3],
            minFiVb = minFiVb,
            ltftMedian = ltft,
            shiftCold = maxPcbTmp != null && maxPcbTmp!! < 5.0
        )
        return entry.takeIf { it.hasGearboxData || it.maxEct != null }
    }
}

private fun DataOutputStream.writeOptDouble(v: Double?) {
    writeBoolean(v != null)
    if (v != null) writeDouble(v)
}

private fun DataInputStream.readOptDouble(): Double? = if (readBoolean()) readDouble() else null

private fun DataOutputStream.writeOptInt(v: Int?) {
    writeBoolean(v != null)
    if (v != null) writeInt(v)
}

private fun DataInputStream.readOptInt(): Int? = if (readBoolean()) readInt() else null

internal fun writeHealthJournal(output: OutputStream, entries: List<HealthEntry>) {
    require(entries.size <= 5000)
    with(DataOutputStream(output)) {
        writeInt(2)
        writeInt(entries.size)
        entries.forEach { e ->
            writeUTF(e.id)
            writeLong(e.timeMs)
            writeInt(e.durationSec)
            writeUTF(e.source)
            writeOptDouble(e.tpLong); writeOptDouble(e.tpMedium); writeOptDouble(e.tpShort); writeOptDouble(e.tpLongDelta)
            writeOptInt(e.fr1); writeOptInt(e.fr2); writeOptInt(e.fr3); writeOptInt(e.frGa)
            writeOptDouble(e.shift12); writeOptDouble(e.shift23); writeOptDouble(e.shift34); writeOptDouble(e.shift45); writeOptDouble(e.shift56)
            writeOptDouble(e.neutralWidth)
            writeOptDouble(e.forkOddMin); writeOptDouble(e.forkOddMax); writeOptDouble(e.forkEvenMin); writeOptDouble(e.forkEvenMax)
            writeOptDouble(e.maxClTmp); writeOptDouble(e.maxClmTmp); writeOptDouble(e.maxPcbTmp)
            writeOptDouble(e.minVbAmt); writeInt(e.vbDips13); writeInt(e.vbDips12)
            writeOptInt(e.misfireMax); writeInt(e.misfireDelta); writeUTF(e.misfireMask)
            writeOptDouble(e.minOilLevel); writeOptDouble(e.oilRef); writeOptDouble(e.oilLow)
            writeOptDouble(e.maxEct); writeOptDouble(e.maxOilTmp)
            writeOptInt(e.dtcCount)
            writeByte(when (e.mil) { null -> -1; false -> 0; true -> 1 })
            // v2 fields
            writeBoolean(e.oilActive)
            writeOptDouble(e.oilIdleMedian)
            writeBoolean(e.misfireCold)
            writeInt(e.misfireCyl1); writeInt(e.misfireCyl2); writeInt(e.misfireCyl3); writeInt(e.misfireCyl4)
            writeOptDouble(e.minFiVb)
            writeOptDouble(e.ltftMedian)
            writeBoolean(e.shiftCold)
        }
    }
}

internal fun readHealthJournal(input: InputStream): List<HealthEntry> = with(DataInputStream(input)) {
    val version = readInt()
    require(version in 1..2)
    List(readInt().also { require(it in 0..5000) }) {
        val base = HealthEntry(
            id = readUTF(),
            timeMs = readLong(),
            durationSec = readInt(),
            source = readUTF(),
            tpLong = readOptDouble(), tpMedium = readOptDouble(), tpShort = readOptDouble(), tpLongDelta = readOptDouble(),
            fr1 = readOptInt(), fr2 = readOptInt(), fr3 = readOptInt(), frGa = readOptInt(),
            shift12 = readOptDouble(), shift23 = readOptDouble(), shift34 = readOptDouble(), shift45 = readOptDouble(), shift56 = readOptDouble(),
            neutralWidth = readOptDouble(),
            forkOddMin = readOptDouble(), forkOddMax = readOptDouble(), forkEvenMin = readOptDouble(), forkEvenMax = readOptDouble(),
            maxClTmp = readOptDouble(), maxClmTmp = readOptDouble(), maxPcbTmp = readOptDouble(),
            minVbAmt = readOptDouble(), vbDips13 = readInt(), vbDips12 = readInt(),
            misfireMax = readOptInt(), misfireDelta = readInt(), misfireMask = readUTF(),
            minOilLevel = readOptDouble(), oilRef = readOptDouble(), oilLow = readOptDouble(),
            maxEct = readOptDouble(), maxOilTmp = readOptDouble(),
            dtcCount = readOptInt(),
            mil = when (readByte().toInt()) { 0 -> false; 1 -> true; else -> null }
        )
        if (version >= 2) base.copy(
            oilActive = readBoolean(),
            oilIdleMedian = readOptDouble(),
            misfireCold = readBoolean(),
            misfireCyl1 = readInt(), misfireCyl2 = readInt(), misfireCyl3 = readInt(), misfireCyl4 = readInt(),
            minFiVb = readOptDouble(),
            ltftMedian = readOptDouble(),
            shiftCold = readBoolean()
        ) else base
    }.also { require(read() == -1) }
}

private fun mergeHealthEntries(existing: List<HealthEntry>, incoming: List<HealthEntry>): List<HealthEntry> {
    val byId = linkedMapOf<String, HealthEntry>()
    for (e in existing) byId[e.id] = e
    for (e in incoming) {
        val duplicate = byId.values.find {
            it.id == e.id || (kotlin.math.abs(it.timeMs - e.timeMs) <= 10_000L && kotlin.math.abs(it.durationSec - e.durationSec) <= 5)
        }
        if (duplicate == null) byId[e.id] = e
    }
    return byId.values.sortedBy { it.timeMs }
}

@Synchronized
internal fun healthJournal(context: Context, add: List<HealthEntry> = emptyList()): List<HealthEntry> {
    val file = AtomicFile(File(context.noBackupFilesDir, "health-journal.bin"))
    val old = try {
        file.openRead().buffered().use(::readHealthJournal)
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) throw e
        emptyList()
    }
    if (add.isEmpty()) return old
    val next = mergeHealthEntries(old, add)
    if (old != next) {
        val stream = file.startWrite()
        try {
            val buffer = stream.buffered()
            writeHealthJournal(buffer, next)
            buffer.flush()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
    return next
}

internal fun parseTripHealthCsv(file: File, decoder: Decoder): HealthEntry? = runCatching {
    val collector = HealthCollector(file.name, "csv")
    file.bufferedReader().useLines { lines ->
        val iter = lines.iterator()
        if (!iter.hasNext()) return@runCatching null
        iter.next()
        while (iter.hasNext()) {
            val line = iter.next()
            if (line.isBlank()) continue
            val a = runCatching { Archive.parse(line, true) }.getOrNull() ?: continue
            if (a.status != "OK" || a.payload.isEmpty()) continue
            val decoded = runCatching { decoder.decode(a.rx, a.payload) }.getOrNull() ?: continue
            collector.accept(a.received.toEpochMilli(), decoded)
        }
    }
    collector.build()
}.getOrNull()

internal fun scanSavedFk2Trips(tripsDir: File, decoder: Decoder, existingIds: Set<String> = emptySet()): List<HealthEntry> =
    tripsDir.listFiles().orEmpty()
        .filter { it.extension == "csv" && it.name.startsWith("FK2-") && it.name !in existingIds }
        .sortedBy { it.name }
        .mapNotNull { parseTripHealthCsv(it, decoder) }

internal fun exportHealthCsv(entries: List<HealthEntry>): String {
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
    fun f(v: Double?) = v?.let { String.format(Locale.ROOT, "%.2f", it) }.orEmpty()
    fun i(v: Int?) = v?.toString().orEmpty()
    val header = "date,duration_s,source,tp_long_mm,tp_medium_mm,tp_short_mm,tp_delta_mm,fr1,fr2,fr3,fr_sum,fr_spread,fr_ga," +
        "shift_12_s,shift_23_s,shift_34_s,shift_45_s,shift_56_s,shift_cold,neutral_width_mm,fork_odd_min_mm,fork_odd_max_mm," +
        "fork_even_min_mm,fork_even_max_mm,max_cltmp_c,max_clmtmp_c,max_pcbtmp_c,min_vbamt_v,min_fivb_v,vb_dips_13v,vb_dips_12v," +
        "misfire_max,misfire_delta,misfire_cold,misfire_cyls,misfire_c1,misfire_c2,misfire_c3,misfire_c4," +
        "oil_active,oil_idle_med_mm,min_oil_mm,oil_ref_mm,oil_low_mm,ltft_med_pct,max_ect_c,max_oilt_c,dtc_count,mil"
    val rows = entries.map { e ->
        val cyls = decodeMisfireCylinders(e.misfireMask).joinToString(" ")
        listOf(
            fmt.format(Instant.ofEpochMilli(e.timeMs)), e.durationSec.toString(), e.source,
            f(e.tpLong), f(e.tpMedium), f(e.tpShort), f(e.tpLongDelta),
            i(e.fr1), i(e.fr2), i(e.fr3), i(e.frSum), i(e.frSpread), i(e.frGa),
            f(e.shift12), f(e.shift23), f(e.shift34), f(e.shift45), f(e.shift56), if (e.shiftCold) "1" else "0",
            f(e.neutralWidth), f(e.forkOddMin), f(e.forkOddMax), f(e.forkEvenMin), f(e.forkEvenMax),
            f(e.maxClTmp), f(e.maxClmTmp), f(e.maxPcbTmp), f(e.minVbAmt), f(e.minFiVb), e.vbDips13.toString(), e.vbDips12.toString(),
            i(e.misfireMax), e.misfireDelta.toString(), if (e.misfireCold) "1" else "0", cyls,
            e.misfireCyl1.toString(), e.misfireCyl2.toString(), e.misfireCyl3.toString(), e.misfireCyl4.toString(),
            if (e.oilActive) "1" else "0", f(e.oilIdleMedian), f(e.minOilLevel), f(e.oilRef), f(e.oilLow), f(e.ltftMedian),
            f(e.maxEct), f(e.maxOilTmp), i(e.dtcCount), e.mil?.let { if (it) "1" else "0" }.orEmpty()
        ).joinToString(",")
    }
    return (listOf(header) + rows).joinToString("\r\n") + "\r\n"
}
