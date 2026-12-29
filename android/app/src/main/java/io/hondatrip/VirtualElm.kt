package io.hondatrip

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.math.sin

internal const val VIRTUAL_FK2_ADDRESS = "DEV:FK2:SIM"

// Debug-only in-process ELM327 simulator backed by real FK2 archive replies.
// Exercises the exact production Wire, Elm, Polling, VehicleObd, and FcanStream code paths.
internal class VirtualElm(
    private val decoder: Decoder,
    archiveLines: List<String>
) {
    private val framesByDid = mutableMapOf<String, MutableList<String>>()
    private val cursor = mutableMapOf<String, Int>()
    private var header = "18DB33F1"
    private var canFilter = ""
    private var protocol = "7"
    private var tick = 0

    init {
        for (line in archiveLines) {
            val a = runCatching { Archive.parse(line, false) }.getOrNull() ?: continue
            if (!a.payload.startsWith("62")) continue
            var s = a.payload.drop(2)
            while (s.length >= 4) {
                val id = s.take(4)
                val did = decoder.dids[id] ?: break
                val n = 4 + did.size * 2
                if (s.length < n) break
                framesByDid.getOrPut(id) { mutableListOf() }.add("62" + s.take(n))
                s = s.drop(n)
            }
        }
    }

    private fun nextDid(id: String): String? {
        val list = framesByDid[id] ?: return null
        val i = cursor[id] ?: 0
        cursor[id] = (i + 1) % list.size
        return list[i]
    }

    private fun isotp(rx: String, payload: String): String {
        val len = payload.length / 2
        if (len <= 7) return rx + "%02X".format(Locale.ROOT, len) + payload
        val head = "10" + "%02X".format(Locale.ROOT, len)
        val lines = listOf(head + payload.take(12)) + payload.drop(12).chunked(14).mapIndexed { i, chunk ->
            "2${((i + 1) % 16).toString(16).uppercase(Locale.ROOT)}" + chunk.padEnd(14, '5')
        }
        return lines.joinToString("\r") { rx + it }
    }

    private fun handle(cmd: String): String {
        tick++
        if (cmd == "ATZ") return "ELM327 v1.5 (DEV FK2)"
        if (cmd == "ATDPN") return "A$protocol"
        if (cmd.startsWith("ATSP")) {
            val p = cmd.drop(4)
            if (p != "0") protocol = p
            return "OK"
        }
        if (cmd.startsWith("ATSH")) {
            header = cmd.drop(4)
            return "OK"
        }
        if (cmd.startsWith("ATCRA")) {
            canFilter = cmd.drop(5)
            return "OK"
        }
        if (cmd.startsWith("AT")) return "OK"

        if (cmd == "010C") {
            val rpm = 720 + ((tick * 37) % 1800)
            return isotp("18DAF110", "410C" + "%04X".format(Locale.ROOT, rpm * 4))
        }
        if (cmd == "0100") return isotp("18DAF110", "4100BE3FA813")
        if (cmd == "0120") return isotp("18DAF110", "4120801DB011")
        if (cmd == "0140") return isotp("18DAF110", "41407AD00000")
        if (cmd == "0101") return isotp("18DAF110", "41010007E100")
        if (cmd == "0130") return isotp("18DAF110", "4130D0")
        if (cmd == "0131") return isotp("18DAF110", "41310A79")
        if (cmd == "0121") return isotp("18DAF110", "41210000")
        if (cmd == "0105") return isotp("18DAF110", "410581")
        if (cmd == "010D") return isotp("18DAF110", "410D24")
        if (cmd == "0107") return isotp("18DAF110", "41077E")
        if (cmd == "0106") return isotp("18DAF110", "410681")
        if (cmd == "0110") return isotp("18DAF110", "41100180")
        if (cmd.startsWith("01")) return isotp("18DAF110", "41" + cmd.drop(2) + "30")

        if (cmd == "020000") return isotp("18DAF110", "4200007E3F8003")
        if (cmd == "020200") return isotp("18DAF110", "4202000000")
        if (cmd == "03") return isotp("18DAF110", "4300")
        if (cmd == "07") return isotp("18DAF110", "4700")
        if (cmd == "0A") return "NO DATA"
        if (cmd == "0600") return isotp("18DAF110", "4600C0000001")

        if (cmd == "0900") return isotp("18DAF110", "490014000000")
        if (cmd == "0904") return isotp("18DAF110", "490401" + "37805-RSA-G420\u0000\u0000".toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) })
        if (cmd == "0906") return isotp("18DAF110", "490601F4CCAF58")

        if (cmd == "22F190") {
            val fakeVin = "SHHFK27607U000001"
            return isotp("18DAF110", "62F190" + fakeVin.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) })
        }
        if (cmd == "2224F0") {
            val ascii = "28125-RPJ-316022880RPJL050M1".toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
            return isotp("18DAF11E", "6224F0FFFFFFF0" + ascii + "00000000")
        }
        if (cmd == "2224F8") {
            val ascii = "73M3X561781_076".toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
            return isotp("18DAF11E", "6224F8FFFE0000" + ascii + "00".repeat(17))
        }
        if (cmd == "222400") return isotp("18DAF11E", "622400F80000000007454010" + "00".repeat(27))
        if (cmd == "2224D4") return isotp("18DAF11E", "6224D4FFFFFFF00000000000000000FFFD0000046A00C800040000FF26FF1B0000000000000000")
        if (cmd == "22BBBB") return isotp("18DAF11E", "62BBBB000000005555005500550100000000075307521108FE4040C0C000059D059D1481000000")
        if (cmd == "222441") return isotp("18DAF11E", "622441010000")

        if (cmd == "190208" || cmd == "190204") {
            val rx = if (header.endsWith("1EF1")) "18DAF11E" else "18DAF110"
            return isotp(rx, "59020C")
        }

        if (cmd.startsWith("22")) {
            val id = cmd.drop(2)
            val payload = nextDid(id)
            if (payload != null) {
                val rx = decoder.dids[id]?.rx ?: "18DAF110"
                return isotp(rx, payload)
            }
        }
        return "NO DATA"
    }

    private fun monitorBurst(): String {
        val sb = StringBuilder()
        val id = canFilter.ifEmpty { "19E" }
        repeat(28) { i ->
            val phase = (tick * 28 + i)
            val frame = when (id) {
                "19E" -> {
                    val shifting = (phase % 90) in 35..50
                    val ch1 = if (shifting) 0x0760 else 0x0FFF
                    val load = 50 + (18 + (10 * sin(phase * 0.12)).toInt())
                    "19E%04XFFFFCC%02X28".format(Locale.ROOT, ch1, load.coerceIn(0, 255))
                }
                "1A2" -> {
                    val g = ((phase / 40) % 4) + 1
                    "1A2%02X42%02X000000%02X3D".format(Locale.ROOT, g, g, g)
                }
                "17C" -> {
                    val rpm = 900 + (1600 * (0.5 + 0.5 * sin(phase * 0.08))).toInt()
                    val ped = (40 + 35 * sin(phase * 0.08)).toInt().coerceIn(0, 255)
                    "17C%02X00%04X0000006D".format(Locale.ROOT, ped, rpm)
                }
                else -> {
                    val spd = 120 + (40 * sin(phase * 0.05)).toInt()
                    val b0 = (spd shr 4) and 0xFF
                    val b1 = ((spd and 0xF) shl 4) or ((spd shr 8) and 0xF)
                    val b2 = spd and 0xFF
                    "0D0%02X%02X%02X%02X%02X%02X1A".format(Locale.ROOT, b0, b1, b2, b0, b1, b2)
                }
            }
            sb.append(frame).append('\r')
        }
        sb.append("\r>")
        return sb.toString()
    }

    fun openWire(): Wire {
        val lock = Object()
        val buf = ArrayDeque<Byte>()
        var closed = false
        val pending = StringBuilder()

        fun push(text: String) {
            synchronized(lock) {
                for (b in text.toByteArray(Charsets.US_ASCII)) buf.addLast(b)
                lock.notifyAll()
            }
        }

        val out = object : OutputStream() {
            override fun write(b: Int) {
                if (b == 32 && pending.isEmpty()) return // stop char for ATMA
                if (b == '\r'.code || b == '\n'.code) {
                    val cmd = pending.toString().trim().uppercase(Locale.ROOT)
                    pending.clear()
                    if (cmd.isEmpty()) return
                    Thread.sleep(if (cmd == "ATMA") 60L else 28L)
                    if (cmd == "ATMA") push(monitorBurst())
                    else push(handle(cmd) + "\r>")
                } else {
                    pending.append(b.toChar())
                }
            }
        }

        val input = object : InputStream() {
            override fun read(): Int {
                val arr = ByteArray(1)
                val n = read(arr, 0, 1)
                return if (n < 0) -1 else arr[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                synchronized(lock) {
                    while (buf.isEmpty() && !closed) lock.wait(100)
                    if (buf.isEmpty()) return -1
                    var n = 0
                    while (n < len && buf.isNotEmpty()) {
                        b[off + n] = buf.removeFirst()
                        n++
                    }
                    return n
                }
            }
        }

        val closer = Closeable {
            synchronized(lock) {
                closed = true
                lock.notifyAll()
            }
        }
        return Wire(input, out, closer)
    }
}
