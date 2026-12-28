package io.hondatrip

import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode

data class Did(val tx: String, val rx: String, val size: Int, val maskBytes: Int, val fast: Boolean)
data class Field(val key: String, val group: String, val unit: String, val label: String)
data class ParameterHelp(val source: String, val text: String, val min: Double?, val max: Double?)
data class Decoded(val groups: List<String>, val values: Map<String, String>)

private fun number(v: Double) = BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP)
    .stripTrailingZeros().toPlainString()

private class Signal(c: List<String>) {
    val field = Field(c[1], c[2], c[10], c[11])
    private val offset = c[3].toInt()
    private val width = c[4].toInt()
    private val mask = c[5].toInt()
    private val bit = c[6].toBoolean()
    private val signed = c[7].toBoolean()
    private val factor = c[8].toDouble()
    private val add = c[9].toDouble()
    private val states = c[12].split('|').filter { it.isNotEmpty() }.map {
        val (a,b,s) = it.split(':', limit = 3)
        (a.toInt()..b.toInt()) to s
    }

    fun read(p: List<Int>, prefix: Int): String? {
        var n = 0
        for (j in offset until offset + width) {
            val i = j - prefix
            if (i < 0 || j >= p.size || p[i/8] and (128 shr (i%8)) == 0) return null
            n = n * 256 + (p[j] and mask)
        }
        if (bit && n != 0) n = 1
        if (signed) n = n.toShort().toInt()
        if (field.key == "FI_MFCYL") return n.toString(2).padStart(8,'0')
        if (states.isNotEmpty()) return states.find { n in it.first }?.second ?: "raw_$n"
        return number(n*factor + add)
    }
}

val obd by languageValue { listOf(
    Field("ECM_rpm","010C",Ui.rpm,Ui.engineSpeedDecoder),
    Field("speed_kmh","010D",Ui.kmH,Ui.speed),
    Field("MAP_kPa","010B",Ui.kpa,Ui.intakePressure),
    Field("throttle_pct","0111","%",Ui.throttle),
    Field("load_pct","0104","%",Ui.load),
    Field("ECT_C","0105","°C",Ui.engineCoolant),
    Field("STFT_pct","0106","%",Ui.shortTermFuelTrim),
    Field("LTFT_pct","0107","%",Ui.longTermFuelTrim),
    Field("timing_deg","010E","°",Ui.ignitionAdvance),
    Field("IAT_C","010F","°C",Ui.intakeAirTemperature),
    Field("MAF_gps","0110",Ui.gS,Ui.airFlow)
).associateBy { it.group } }

fun supported(payload: String): List<String> {
    require(payload.startsWith("4100") && payload.length == 12) { "Маска PID" }
    val bits = payload.drop(4).toLong(16)
    return obd.keys.filter { bits and (1L shl (32 - it.takeLast(2).toInt(16))) != 0L }
}

// Observed on FK2. A different mask is useful raw data, but not a confirmed profile.
private val masks = mapOf(
    "2480" to "FFFFFFFF", "2481" to "FF000000", "2490" to "FFFFFFE0",
    "24D0" to "FFFF0000", "24D1" to "FFFFFFFC", "24D2" to "FFF00000",
    "24D3" to "FFFF0000", "24D5" to "FFFFE000", "266F" to "F0000000",
    "2610" to "FFFDFF7DE000", "2611" to "FFF000000C00", "2612" to "FFFFC0739080",
    "2613" to "80E000000000", "2660" to "FF9FFFC00000", "2661" to "FFFCF1F801FA",
    "2662" to "3F0C30006000", "2663" to "F3FFFC3FF0E0", "2664" to "FFFFFC018000",
    "2665" to "000000F00000", "2666" to "FF0000000000", "2668" to "7800240300C0",
    "2670" to "C3F7D6C007C8"
)

class Decoder(stream: InputStream, translations: InputStream? = null) {
    private val localized = translations?.bufferedReader()?.useLines { lines ->
        lines.map { it.split('\t') }.associateBy { it[0] }
    }.orEmpty()
    private val rows = stream.bufferedReader().useLines { lines -> lines.map { it.split('\t') }.toList() }
    val profile = rows.first().joinToString("@")
    val dids = rows.filter { it[0]=="D" }.associate {
        it[1] to Did(it[2],it[3],it[4].toInt(),it[5].toInt(),it[6].toBoolean())
    }
    private val signals = rows.filter { it[0]=="F" }.map(::Signal).groupBy { it.field.group }
    private val extra = rows.filter { it[0]=="X" }.map(::Signal).groupBy { it.field.group }
    private val extraKeys = extra.mapValues { (_,signals) -> signals.map { it.field.key } }
    internal fun extraKeys(group: String) = extraKeys[group].orEmpty()
    val help = rows.filter { it[0]=="H" }.associate {
        it[1] to ParameterHelp(it[2],localized[it[1]]?.get(2) ?: it[3],it[4].toDoubleOrNull(),it[5].toDoubleOrNull())
    }
    val fields = obd.values + signals.values.flatten().map {
        val f=it.field
        localized[f.key]?.let { row -> f.copy(label=row[1]) } ?: f
    }
    val columns = fields.map { it.key } + listOf("lever","request_code","actual_code","gear_estimate")

    // Null request only for offline data, where one HIM reply can contain several DIDs.
    fun decode(rx: String, hex: String, request: String? = null): Decoded {
        require(hex.length >= 4 && hex.length%2 == 0) { "Обрыв ответа" }
        if (hex.startsWith("7F")) error("Отказ ЭБУ $hex")
        val v = linkedMapOf<String,String>()
        val groups = mutableListOf<String>()
        var pos = 2
        fun take(n: Int): String {
            require(pos+2*n <= hex.length) { "Неполный ответ" }
            return hex.substring(pos,pos+2*n).also { pos += 2*n }
        }
        when (hex.take(2)) {
            "41" -> {
                require(rx.matches(Regex("7E[89A-F]|18DAF1[0-9A-F]{2}"))) { "Адрес OBD" }
                while (pos < hex.length) {
                    val q = "01"+take(1)
                    require(request == null || q == request && groups.isEmpty()) { "Другой PID" }
                    val field = obd[q] ?: error("Неизвестный PID")
                    val n = take(if (q=="010C" || q=="0110") 2 else 1).toInt(16)
                    v[field.key] = number(when(q) {
                        "010C" -> n/4.0
                        "0110" -> n/100.0
                        "0104","0111" -> n/2.55
                        "0105","010F" -> n-40.0
                        "0106","0107" -> (n-128)*100.0/128
                        "010E" -> n/2.0-64
                        else -> n.toDouble()
                    })
                    groups += q
                }
            }
            "62" -> while (pos < hex.length) {
                val id = take(2)
                val did = dids[id] ?: error("Неизвестный DID $id")
                require(did.rx == rx) { "Другой ЭБУ" }
                require(request == null || request == "22$id" && groups.isEmpty()) { "Другой DID" }
                val data = take(did.size)
                if (request != null) require(data.take(did.maskBytes*2)==masks[id]) { "Маска $id" }
                val bytes = data.chunked(2).map { it.toInt(16) }
                for (f in signals.getValue(id)) f.read(bytes,did.maskBytes)?.let { v[f.field.key]=it }
                if (data.take(did.maskBytes*2)==masks[id]) {
                    for (f in extra[id].orEmpty()) f.read(bytes,did.maskBytes)?.let { v[f.field.key]=it }
                }
                if (id=="2490") {
                    if ("TCM_TMGRREQ" in v) v["request_code"]=bytes[5].toString()
                    if ("TCM_TMGRACT" in v) v["actual_code"]=bytes[6].toString()
                    if ("request_code" in v && "actual_code" in v) {
                        v["gear_estimate"] = if (bytes[5]!=bytes[6]) "transition" else when(bytes[6]) {
                            24 -> "N"
                            16 -> "R"
                            in 1..6 -> bytes[6].toString()
                            else -> "?"
                        }
                    }
                    v["lever"] = listOf("N","R","D").find { v["TCM_SHFTRW$it"]=="ON" } ?: "?"
                }
                groups += id
            }
            else -> error("Неизвестный ответ")
        }
        if (request != null) {
            for (key in listOf("FI_NE","TCM_NEW","ECM_rpm"))
                v[key]?.let { require(it.toDouble() in 0.0..12000.0) { "Обороты вне диапазона" } }
            v["TCM_VBAMT"]?.let { require(it.toDouble() in 5.0..20.0) { "Напряжение TCM" } }
            v["TCM_CLTPOSACT"]?.let { require(it.toDouble() in -5.0..50.0) { "Ход сцепления" } }
        }
        return Decoded(groups,v)
    }
}

class Rotation(fast: List<String>, slow: List<String>) {
    private val cycle = if (fast.isEmpty() || slow.isEmpty()) fast+slow else buildList {
        var i = 0
        repeat(maxOf(slow.size,fast.size)) { k ->
            repeat(3) { add(fast[i++ % fast.size]) }
            add(slow[k % slow.size])
        }
    }
    private var cursor = 0
    fun next(disabled: Set<String>): String? {
        repeat(cycle.size) {
            val q = cycle[cursor]
            cursor = (cursor+1)%cycle.size
            if (q !in disabled) return q
        }
        return null
    }
}
