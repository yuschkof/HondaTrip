package io.hondatrip

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class FcanChannel(
    val id: String,
    val expectedHz: Int,
    private val titleText: () -> String,
    private val sourceText: () -> String
) {
    TORQUE_19E("19E", 95, { Ui.fcan19eTitle }, { "TCM → PGM-FI" }),
    GEAR_1A2("1A2", 55, { Ui.fcan1a2Title }, { "TCM → METER" }),
    ENGINE_17C("17C", 100, { Ui.fcan17cTitle }, { "PGM-FI" }),
    WHEELS_0D0("0D0", 97, { Ui.fcan0d0Title }, { "ABS / VSA" });

    val title get() = titleText()
    val source get() = sourceText()
}

data class FcanDecoded(
    val channel: FcanChannel,
    val rawHex: String,
    val primaryLabel: String,
    val primaryValue: String,
    val secondaryLabel: String,
    val secondaryValue: String,
    val tertiaryLabel: String,
    val tertiaryValue: String,
    val plotValue: Double
)

data class FcanState(
    val active: Boolean = false,
    val channel: FcanChannel = FcanChannel.TORQUE_19E,
    val hz: Double = 0.0,
    val totalFrames: Int = 0,
    val bufferFulls: Int = 0,
    val latest: FcanDecoded? = null,
    val trace: List<Point> = emptyList(),
    val recording: Boolean = false,
    val savedFile: String = "",
    val error: String = ""
)

object FcanDecoder {
    fun decode(channel: FcanChannel, compactLine: String): FcanDecoded? {
        val clean = compactLine.uppercase(Locale.ROOT).filterNot(Char::isWhitespace)
        if (!clean.startsWith(channel.id)) return null
        val dataHex = clean.drop(channel.id.length)
        if (dataHex.length < 12 || dataHex.length % 2 != 0 || dataHex.any { it !in "0123456789ABCDEF" }) return null
        val b = dataHex.chunked(2).map { it.toInt(16) }
        return when (channel) {
            FcanChannel.TORQUE_19E -> {
                if (b.size < 7) return null
                // Verified against RPJ-3360 0x3A5B8..0x3A70C & live frame 19E 0F FF FF FC C3 22 8
                val ch1 = ((b[0] and 0x0F) shl 8) or b[1]
                val ch2 = (b[2] shl 4) or (b[3] shr 4)
                val active = ch1 != 0x0FFF || ch2 != 0x0FFF
                val loadRaw = b[5]
                val loadPct = (loadRaw - 50).coerceIn(-50, 200)
                val plot = if (active) (ch1 - 2048).toDouble() else loadPct.toDouble()
                FcanDecoded(
                    channel = channel, rawHex = dataHex,
                    primaryLabel = Ui.fcanTorqueReq,
                    primaryValue = if (active) Ui.fcanActive else Ui.fcanIdle,
                    secondaryLabel = Ui.fcanChannel1,
                    secondaryValue = if (ch1 == 0x0FFF) "—" else ch1.toString(),
                    tertiaryLabel = Ui.load,
                    tertiaryValue = "$loadPct %",
                    plotValue = plot
                )
            }
            FcanChannel.GEAR_1A2 -> {
                if (b.size < 8) return null
                // Verified against RPJ-3360 0x3A714..0x3A89C & live frame 1A2 07 42 07 00 00 00 07 3D
                val code = b[0] and 0x0F
                val gearText = when (code) {
                    in 1..6 -> code.toString()
                    7 -> "N"
                    8 -> "R"
                    else -> "0x%02X".format(Locale.ROOT, b[0])
                }
                val modeFlags = b[1]
                val buzzer = b[5] != 0
                FcanDecoded(
                    channel = channel, rawHex = dataHex,
                    primaryLabel = Ui.gear,
                    primaryValue = gearText,
                    secondaryLabel = Ui.fcanTargetByte,
                    secondaryValue = "0x%02X".format(Locale.ROOT, b[6]),
                    tertiaryLabel = Ui.fcanBuzzer,
                    tertiaryValue = if (buzzer) Ui.onVehiclePage else "0x%02X".format(Locale.ROOT, modeFlags),
                    plotValue = (if (code in 1..6) code else 0).toDouble()
                )
            }
            FcanChannel.ENGINE_17C -> {
                if (b.size < 8) return null
                // Verified against live frame 17C 00 00 02 B4 00 00 00 6D (0x02B4 = 692 rpm)
                val rpm = (b[2] shl 8) or b[3]
                val pedalRaw = b[0]
                val pedalPct = (pedalRaw * 100.0 / 255.0).toInt().coerceIn(0, 100)
                val brakeActive = (b[4] and 0x20) != 0 || (b[6] and 0x01) != 0
                FcanDecoded(
                    channel = channel, rawHex = dataHex,
                    primaryLabel = Ui.engineSpeed,
                    primaryValue = "$rpm ${Ui.rpm}",
                    secondaryLabel = Ui.fcanPedal,
                    secondaryValue = "$pedalPct %",
                    tertiaryLabel = Ui.fcanBrake,
                    tertiaryValue = if (brakeActive) Ui.onVehiclePage else Ui.offVehiclePage,
                    plotValue = rpm.toDouble()
                )
            }
            FcanChannel.WHEELS_0D0 -> {
                if (b.size < 6) return null
                // Verified against RPJ-3360 0x3CB10..0x3CB72 (4 x 12-bit wheel speeds)
                val fl = (b[0] shl 4) or (b[1] shr 4)
                val fr = ((b[1] and 0x0F) shl 8) or b[2]
                val rl = (b[3] shl 4) or (b[4] shr 4)
                val rr = ((b[4] and 0x0F) shl 8) or b[5]
                val avg = (fl + fr + rl + rr) / 4.0
                FcanDecoded(
                    channel = channel, rawHex = dataHex,
                    primaryLabel = Ui.front,
                    primaryValue = "$fl / $fr",
                    secondaryLabel = Ui.rear,
                    secondaryValue = "$rl / $rr",
                    tertiaryLabel = Ui.fcanSpread,
                    tertiaryValue = "${maxOf(fl, fr, rl, rr) - minOf(fl, fr, rl, rr)}",
                    plotValue = avg
                )
            }
        }
    }
}

internal class FcanCsvWriter(dir: File, channel: FcanChannel) {
    private val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
    val file = File(dir, "FCAN-${channel.id}-$stamp.part")
    private val stream = FileOutputStream(file.apply { check(createNewFile()) })
    private val writer = stream.bufferedWriter()
    var count = 0
        private set

    init {
        writer.write("utc,mono_ms,can_id,data_hex,plot_value\r\n")
        writer.flush()
    }

    fun append(monoMs: Long, channel: FcanChannel, dataHex: String, plotValue: Double) {
        writer.write("${Instant.now()},$monoMs,${channel.id},$dataHex,${String.format(Locale.ROOT, "%.2f", plotValue)}\r\n")
        count++
        if (count % 40 == 0) writer.flush()
    }

    fun finish(): String {
        writer.flush()
        writer.close()
        val dest = File(file.parentFile, file.nameWithoutExtension + ".csv")
        check(file.renameTo(dest))
        return dest.name
    }
}

internal fun runFcanStream(
    wire: Wire,
    dir: File,
    clock: () -> Long,
    getChannel: () -> FcanChannel,
    wantRecord: () -> Boolean,
    active: () -> Boolean,
    publish: (FcanState) -> Unit
) {
    fun at(cmd: String) {
        val raw = wire.command(cmd, 3500L)
        val lines = Elm.lines(raw, cmd).joinToString("")
        require(cmd == "ATZ" || lines == "OK") { "ELM $cmd: $lines" }
    }
    listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATCAF0", "ATSP6").forEach(::at)
    var current: FcanChannel? = null
    var totalFrames = 0
    var bufferFulls = 0
    var latest: FcanDecoded? = null
    val timestamps = ArrayDeque<Long>()
    val trace = ArrayDeque<Point>()
    var writer: FcanCsvWriter? = null
    var savedFile = ""

    try {
        while (active()) {
            val ch = getChannel()
            if (ch != current) {
                writer?.let { savedFile = it.finish(); writer = null }
                at("ATCRA${ch.id}")
                current = ch
                totalFrames = 0
                bufferFulls = 0
                latest = null
                timestamps.clear()
                trace.clear()
                publish(FcanState(true, ch, 0.0, 0, 0, null, emptyList(), false, savedFile))
            }
            val rec = wantRecord()
            if (rec && writer == null) {
                writer = FcanCsvWriter(dir, ch)
                savedFile = ""
            } else if (!rec && writer != null) {
                savedFile = writer!!.finish()
                writer = null
            }

            wire.monitor(350L) { line ->
                val compact = line.uppercase(Locale.ROOT).filterNot(Char::isWhitespace)
                if (compact.contains("BUFFERFULL")) {
                    bufferFulls++
                } else {
                    val decoded = FcanDecoder.decode(ch, compact)
                    if (decoded != null) {
                        val t = clock()
                        totalFrames++
                        latest = decoded
                        timestamps.addLast(t)
                        while (timestamps.size > 200 || (timestamps.isNotEmpty() && t - timestamps.first() > 2000L)) {
                            timestamps.removeFirst()
                        }
                        trace.addLast(Point(t, decoded.plotValue))
                        while (trace.size > 200 || (trace.isNotEmpty() && t - trace.first().time > 2500L)) {
                            trace.removeFirst()
                        }
                        writer?.append(t, ch, decoded.rawHex, decoded.plotValue)
                    }
                }
            }

            val hz = if (timestamps.size >= 2) {
                val span = (timestamps.last() - timestamps.first()).coerceAtLeast(1L)
                (timestamps.size - 1) * 1000.0 / span
            } else 0.0
            publish(FcanState(true, ch, hz, totalFrames, bufferFulls, latest, trace.toList(), writer != null, savedFile))
        }
    } finally {
        writer?.let { runCatching { savedFile = it.finish() } }
        runCatching { at("ATCAF1") }
    }
}
