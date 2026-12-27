package io.hondatrip

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class Packet(val rx: String, val payload: String)

object Elm {
    fun lines(raw: String, command: String): List<String> {
        require('>' in raw) { "Нет приглашения ELM" }
        val lines = raw.substringBefore('>').uppercase().split('\r','\n')
            .map { it.filterNot(Char::isWhitespace).replace("SEARCHING...","") }
            .filter { it.isNotEmpty() && it != command }
        val error = listOf("NODATA","STOPPED","BUFFERFULL","?","CANERROR","UNABLETOCONNECT",
            "BUSERROR","DATAERROR","ERROR").find { msg -> lines.any { it.contains(msg) } }
        require(error==null) { error ?: "ELM" }
        return lines
    }

    // ATH1 + CAF1: retain CAN IDs and ISO-TP PCI. Never infer the ECU from a headerless reply.
    fun parse(raw: String, command: String, expected: String? = null): Packet {
        val frames = lines(raw,command).map { line ->
            val idSize = if (line.startsWith("18DA")) 8 else 3
            val id = line.take(idSize)
            require(id.matches(Regex("18DAF1[0-9A-F]{2}|7E[89A-F]"))) { "Нет адреса CAN" }
            id to line.drop(idSize)
        }
        val id = expected ?: frames.firstOrNull { it.first in listOf("7E8","18DAF110") }?.first
            ?: frames.firstOrNull()?.first ?: error("Пустой ответ")
        val data = frames.filter { it.first == id }.map { it.second }
        require(data.isNotEmpty()) { "Другой адрес CAN" }
        var length = -1
        val body = StringBuilder()
        for ((index,line) in data.withIndex()) {
            require(line.length in 4..16 && line.length%2==0 && line.all { it.digitToIntOrNull(16)!=null }) { "Кадр CAN" }
            val pci = line.take(2).toInt(16)
            if (index == 0) {
                when {
                    pci in 1..7 -> {
                        length = pci
                        require(data.size==1) { "Лишний кадр" }
                        body.append(line.drop(2))
                    }
                    pci in 16..31 && line.length==16 -> {
                        length = line.take(4).toInt(16) and 4095
                        require(length>7) { "Длина ISO-TP" }
                        body.append(line.drop(4))
                    }
                    else -> error("Начало ISO-TP")
                }
            } else {
                require(body.length < length*2 && pci == 32 + index%16) { "Порядок ISO-TP" }
                body.append(line.drop(2))
            }
            require(body.length >= length*2 || line.length==16) { "Обрыв кадра" }
        }
        require(body.length >= length*2) { "Неполный ответ" }
        return Packet(id,body.toString().take(length*2))
    }
}

class Wire(private val input: InputStream, private val output: OutputStream,
           private val socket: Closeable) : Closeable {
    private val timer = Executors.newSingleThreadScheduledExecutor()
    var partial = ""
        private set

    // Closing the socket also cancels a blocked RFCOMM connect/read on Android.
    fun deadline(ms: Long, block: () -> Unit) {
        val waiting = AtomicBoolean(true)
        val task = timer.schedule({
            if (waiting.compareAndSet(true,false)) runCatching { socket.close() }
        },ms,TimeUnit.MILLISECONDS)
        try {
            block()
        } finally {
            task.cancel(false)
            if (!waiting.getAndSet(false)) throw IOException("Тайм-аут ELM")
        }
    }

    fun command(cmd: String, ms: Long): String {
        partial = ""
        val bytes = ByteArray(256)
        val text = StringBuilder()
        try {
            deadline(ms) {
                output.write((cmd+"\r").toByteArray(Charsets.US_ASCII))
                output.flush()
                while ('>' !in text) {
                    val n = input.read(bytes)
                    if (n < 0) throw IOException("Обрыв Bluetooth")
                    text.append(String(bytes,0,n,Charsets.US_ASCII))
                    if (text.length > 8192) throw IOException("Переполнение ELM")
                }
            }
        } finally { partial = text.toString() }
        return partial
    }

    // Fixed ELM monitor command only. A space interrupts ATMA without repeating it
    // if the adapter already stopped. Drain through the prompt before any next AT.
    internal fun monitor(ms: Long, line: (String)->Unit) {
        val buffer=ByteArray(512)
        val row=StringBuilder()
        deadline(ms+2500) {
            output.write("ATMA\r".toByteArray(Charsets.US_ASCII))
            output.flush()
            val stop=timer.schedule({
                runCatching { output.write(32); output.flush() }
            },ms,TimeUnit.MILLISECONDS)
            try {
                var prompt=false
                while (!prompt) {
                    val n=input.read(buffer)
                    if (n<0) throw IOException("Обрыв Bluetooth")
                    for (i in 0 until n) {
                        val c=buffer[i].toInt().toChar()
                        if (c=='\r' || c=='\n' || c=='>') {
                            if (row.isNotEmpty()) line(row.toString().trim())
                            row.clear()
                            if (c=='>') { prompt=true; break }
                        } else {
                            if (row.length>=128) throw IOException("Некорректная строка CAN")
                            row.append(c)
                        }
                    }
                }
            } finally { stop.cancel(false) }
        }
    }

    override fun close() {
        timer.shutdownNow()
        socket.close()
    }
}

data class Target(val tx: String, val rx: String)
fun physical(rx: String) = Target(if (rx.length==3) (rx.toInt(16)-8).toString(16).uppercase()
    else "18DA"+rx.takeLast(2)+"F1",rx)

fun allowed(q: String, honda: Boolean, catalog: Decoder, inspection: Boolean=false): Boolean =
    if (inspection) VehicleObd.allowed(q)
    else q in obd || q=="0100" || q=="03" || (honda && q.startsWith("22") && q.drop(2) in catalog.dids)

fun rpmMatches(before: Double?, after: Double?, other: Double?): Boolean {
    if (before==null || after==null || other==null || kotlin.math.abs(before-after)>80) return true
    return kotlin.math.abs(other-(before+after)/2) <= maxOf(150.0,after*0.12)
}
