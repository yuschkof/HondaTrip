package io.hondatrip

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class Sample(
    val sent: Instant, val received: Instant, val start: Long, val end: Long,
    val tx: String, val rx: String, val request: String, val payload: String, val raw: String,
    val status: String, val data: Decoded? = null
)

private fun cell(s: String): String {
    val value = s.replace("\r","\\r").replace("\n","\\n")
    return if (value.any { it==',' || it=='"' }) "\"" + value.replace("\"","\"\"") + "\"" else value
}

class Journal(dir: File, mode: String, private val profile: String, private val columns: List<String>,
              val since: Long) {
    private val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
    val file = File(dir,"$mode-$stamp.part")
    private val stream = FileOutputStream(file.apply { check(createNewFile()) })
    private val writer = stream.bufferedWriter()
    private var lastSync = since
    var count = 0
        private set
    init {
        writer.write((listOf("utc_request","utc_received","elapsed_ms","duration_ms","tx_id","rx_id",
            "request_hex","response_hex","status","profile","mono_request_ms","mono_received_ms","elm_raw")+columns)
            .joinToString(",")+"\r\n")
        writer.flush()
    }

    fun append(s: Sample) {
        val prefix = listOf(s.sent,s.received,s.start-since,s.end-s.start,s.tx,s.rx,s.request,
            s.payload,s.status,profile,s.start,s.end,s.raw)
        writer.write(prefix.joinToString(",") { cell(it.toString()) })
        for (key in columns) {
            writer.write(",")
            s.data?.values?.get(key)?.let { writer.write(cell(it)) }
        }
        writer.write("\r\n")
        writer.flush()
        if (s.end-lastSync>=1500) {
            stream.fd.sync()
            lastSync=s.end
        }
        if (s.data!=null) count++
    }

    fun finish() {
        writer.close()
        check(file.renameTo(File(file.parentFile,file.nameWithoutExtension+".csv")))
    }

    companion object {
        // A complete CRLF is the commit marker. A torn final row stays in the original file.
        fun recover(dir: File) {
            dir.listFiles()?.filter { it.extension=="part" }?.forEach { file ->
                val dest = File(dir,file.nameWithoutExtension+"-recovered.csv")
                if (dest.exists()) return@forEach
                val result = java.io.RandomAccessFile(file,"r").use { f ->
                    var size = f.length()
                    while (size>0) {
                        f.seek(size-1)
                        if (f.read()==10) break
                        size--
                    }
                    if (size==f.length()) dest
                    else {
                        f.seek(0)
                        dest.outputStream().buffered().use { out ->
                            val buf = ByteArray(8192)
                            while (size>0) {
                                val n = f.read(buf,0,minOf(size,buf.size.toLong()).toInt())
                                check(n>0)
                                out.write(buf,0,n)
                                size-=n
                            }
                        }
                        File(dir,file.nameWithoutExtension+".partial")
                    }
                }
                check(file.renameTo(result))
            }
        }
    }
}

data class Archive(val sent: Instant, val received: Instant, val rx: String, val payload: String,
                   val status: String = "OK", val request: String = "") {
    companion object {
        fun parse(line: String, csv: Boolean): Archive {
            val c = if (csv) line.split(',',limit=10) else line.split('\t')
            return if (csv) Archive(Instant.parse(c[0]),Instant.parse(c[1]),c[5],c[7],c[8],c[6])
            else Archive(Instant.parse(c[0]),Instant.parse(c[1]),c[2],c[3])
        }
    }
}
