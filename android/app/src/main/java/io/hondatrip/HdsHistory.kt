package io.hondatrip

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

// A versioned, normalized local format. No XML, source names, URIs or raw ECU identifiers.
internal fun writeHdsHistory(output: OutputStream, reports: List<HdsReport>) {
    require(reports.size<=2000)
    val data=DataOutputStream(output)
    with(data) {
        writeInt(2)
        writeInt(reports.size)
        reports.forEach { report ->
            writeUTF(report.vehicle)
            writeUTF(report.source)
            writeUTF(report.time.toString())
            writeInt(report.mileage ?: -1)
            writeInt(report.fk2Year ?: -1)
            writeInt(report.groups.size)
            report.groups.forEach {
                writeUTF(it.system)
                writeUTF(it.kind)
                writeInt(it.codes.size)
                it.codes.forEach(::writeUTF)
            }
        }
    }
}

internal fun readHdsHistory(input: InputStream): List<HdsReport> = with(DataInputStream(input)) {
    val version=readInt().also { require(it in 1..2) }
    List(readInt().also { require(it in 0..2000) }) {
        val id=readUTF()
        val source=readUTF()
        val time=LocalDateTime.parse(readUTF())
        val mileage=readInt().takeIf { it>=0 }
        val year=if (version==1) null else readInt().takeIf { it in 2006..2011 }
        val groups=List(readInt().also { require(it in 1..192) }) {
            HdsGroup(readUTF(),readUTF(),List(readInt().also { require(it in 0..128) }) { readUTF() })
        }
        HdsReport(id,source,time,mileage,groups,year)
    }.also { require(read()==-1) }
}

@Synchronized
internal fun hdsHistory(context: Context, add: List<HdsReport> = emptyList()): List<HdsReport> {
    val file=AtomicFile(File(context.noBackupFilesDir,"reports-hds.bin"))
    val old=try {
        file.openRead().buffered().use(::readHdsHistory)
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) throw e
        emptyList()
    }
    if (add.isEmpty()) return old
    val next=(add+old).distinctBy { it.copy(fk2Year=null) }.sortedByDescending { it.time }
    if (old!=next) {
        val stream=file.startWrite()
        try {
            val buffer=stream.buffered()
            writeHdsHistory(buffer,next)
            buffer.flush()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
    return next
}

internal fun saveHdsReading(
    context: Context, system: String, codes: List<String>, at: Instant,
    vehicle: String, mileageKm: Int?=null
): Boolean = runCatching {
    require(system=="OBD" && (vehicle.isEmpty() || vehicle.matches(Regex("[a-f0-9]{64}"))))
    require(mileageKm==null || mileageKm>=0)
    require(codes.size<=128 && codes.all { it.matches(Regex("[PCBU][0-3][A-F0-9]{3}")) })
    val group=HdsGroup(system,"ConfDTCs",codes.distinct().sorted())
    val time=LocalDateTime.ofInstant(at,ZoneId.systemDefault())
    hdsHistory(context,listOf(HdsReport(vehicle,"OBD",time,mileageKm,listOf(group))))
    true
}.getOrDefault(false)
