package io.hondatrip

import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CancellationException

data class VehicleIdentity(
    val maskedVin: String? = null,
    val groupHash: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val error: String? = null
) {
    override fun toString() = "VehicleIdentity($maskedVin, $model, $year, $error)"
}

data class VehicleMonitor(val name: String, val ready: Boolean)

data class VehicleReport(
    val calibrations: List<String> = emptyList(),
    val cvns: List<String> = emptyList(),
    val mil: Boolean? = null,
    val dtcCount: Int? = null,
    val monitors: List<VehicleMonitor> = emptyList(),
    val cycleMonitors: List<VehicleMonitor> = emptyList(),
    val warmups: Int? = null,
    val kmSinceClear: Int? = null,
    val minutesSinceClear: Int? = null,
    val kmWithMil: Int? = null,
    val minutesWithMil: Int? = null,
    val issues: List<String> = emptyList()
)

data class VehicleFreeze(
    val code: String? = null,
    val values: Map<String,String> = emptyMap(),
    val issues: List<String> = emptyList()
)

internal fun vehicleGroupHash(vin: String): String =
    MessageDigest.getInstance("SHA-256").digest(vin.uppercase(Locale.ROOT).toByteArray(Charsets.US_ASCII))
        .joinToString("") { "%02x".format(Locale.ROOT,it.toInt() and 255) }

// European HDS model/year codes. This does not establish engine, gearbox or date of manufacture.
internal fun civicYear(vin: String): Int? =
    "6789AB".indexOf(vin[9]).takeIf { vin.substring(3,6)=="FK2" && it>=0 }?.plus(2006)

// The caller supplies one complete ISO-TP payload from the selected ECU, without logging it.
object VehicleObd {
    private val frameFields by languageValue { linkedMapOf(
        "020400" to Ui.load, "020500" to Ui.coolantTemperatureVehicleObd,
        "020600" to Ui.shortTermTrim, "020700" to Ui.longTermTrim,
        "020B00" to Ui.intakePressure, "020C00" to Ui.engineSpeed,
        "020D00" to Ui.speed, "020F00" to Ui.intakeTemperature,
        "021000" to Ui.airFlow, "021100" to Ui.throttle
    ) }
    private val requests = setOf(
        "0900","0902","0904","0906",
        "0100","0101","0120","0121","0130","0131","0140","0141","014D","014E",
        "020000","020200"
    ) + frameFields.keys

    fun allowed(request: String) = request in requests

    fun identify(ask: (String)->String): VehicleIdentity {
        val r = Reader(ask)
        val support = r.read("0900",4)
        if (!support.has(2)) return VehicleIdentity(error=r.issues.firstOrNull() ?: Ui.ecuDoesnTSupportVinRequests)
        val data = r.read("0902",18)
        if (data == null) return VehicleIdentity(error=r.issues.first())
        val vin = data.drop(1).map { it.toChar() }.joinToString("")
        if (data[0]!=1 || !vin.matches(Regex("[A-HJ-NPR-Z0-9]{17}")) || vin.all { it==vin[0] })
            return VehicleIdentity(error=Ui.invalidVin)
        val fk2 = vin.substring(3,6)=="FK2"
        return VehicleIdentity("•••• "+vin.takeLast(4),vehicleGroupHash(vin),
            if (fk2) "Civic FK2" else null,civicYear(vin))
    }

    fun inspect(ask: (String)->String): VehicleReport {
        val r = Reader(ask)
        val info = r.read("0900",4)
        val ids = if (info.has(4)) r.records("0904",16) else emptyList()
        val cvns = if (info.has(6)) r.records("0906",4) else emptyList()
        if (ids.isNotEmpty() && cvns.isNotEmpty() && ids.size!=cvns.size)
            r.issues += Ui.calibrationAndCvnCountsDiffer

        val first = r.read("0100",4)
        val status = if (first.has(1)) r.read("0101",4) else null
        val second = if (first.has(32)) r.read("0120",4) else null
        val third = if (second.has(32)) r.read("0140",4) else null
        val cycle = if (third.has(1)) r.read("0141",4) else null
        if (cycle!=null && cycle[0]!=0) r.issues += Ui.value0141InvalidCycleStatus
        fun counter(mask: List<Int>?, query: String, size: Int = 2): Int? {
            val bit = (query.takeLast(2).toInt(16)-1)%32+1
            return if (mask.has(bit)) r.read(query,size)?.number() else null
        }
        return VehicleReport(
            calibrations=ids, cvns=cvns,
            mil=status?.let { it[0] and 128 != 0 }, dtcCount=status?.get(0)?.and(127),
            monitors=monitors(status), cycleMonitors=monitors(cycle?.takeIf { it[0]==0 }),
            warmups=counter(second,"0130",1), kmSinceClear=counter(second,"0131"),
            minutesSinceClear=counter(third,"014E"), kmWithMil=counter(second,"0121"),
            minutesWithMil=counter(third,"014D"), issues=r.issues.toList()
        )
    }

    fun freeze(ask: (String)->String): VehicleFreeze {
        val r = Reader(ask)
        val support = r.read("020000",4)
        if (!support.has(2)) return VehicleFreeze(issues=r.issues.ifEmpty { listOf(Ui.freezeFrameUnsupported) })
        val bytes = r.read("020200",2) ?: return VehicleFreeze(issues=r.issues)
        if (bytes.number()==0) return VehicleFreeze()
        val code = storedCodes("4301"+bytes.hex()).single()
        val fields = linkedMapOf<String,String>()
        for ((q,label) in frameFields) {
            if (!support.has(q.substring(2,4).toInt(16))) continue
            val size = if (q=="020C00" || q=="021000") 2 else 1
            val v = r.read(q,size)?.number() ?: continue
            fields[label] = when (q) {
                "020400","021100" -> decimal(v*100.0/255)+" %"
                "020500","020F00" -> "${v-40} °C"
                "020600","020700" -> decimal((v-128)*100.0/128)+" %"
                "020B00" -> Ui.kpaVehicleObd(v)
                "020C00" -> decimal(v/4.0)+Ui.rpmSuffix
                "020D00" -> Ui.kmHVehicleObd(v)
                "021000" -> decimal(v/100.0)+Ui.flowSuffix
                else -> error(Ui.unknownFreezeFrameParameter)
            }
        }
        return VehicleFreeze(code,fields,r.issues)
    }

    private fun decimal(x: Double) = "%.2f".format(Locale.ROOT,x).trimEnd('0').trimEnd('.').replace('.',decimalSeparator)
    private fun List<Int>.number() = fold(0) { acc,b -> acc*256+b }
    private fun List<Int>.hex() = joinToString("") { "%02X".format(Locale.ROOT,it) }
    private fun List<Int>?.has(bit: Int) = this != null && this[(bit-1)/8] and (128 shr ((bit-1)%8)) != 0

    private fun monitors(status: List<Int>?): List<VehicleMonitor> {
        if (status==null) return emptyList()
        val specific = if (status[1] and 8 != 0)
            listOf(Ui.nmhcCatalyst,"NOx / SCR","",Ui.boost,"",Ui.exhaustGasSensor,Ui.particulateFilter,"EGR / VVT")
        else listOf(Ui.catalyst,Ui.heatedCatalyst,Ui.evap,Ui.secondaryAir,
            Ui.particulateFilterVehicleObd,Ui.oxygenSensor,Ui.oxygenSensorHeater,"EGR / VVT")
        return buildList {
            fun append(names: List<String>, enabled: Int, incomplete: Int) {
                names.forEachIndexed { i,name ->
                    val flag = 1 shl i
                    if (name.isNotEmpty() && enabled and flag != 0)
                        add(VehicleMonitor(name,incomplete and flag == 0))
                }
            }
            append(listOf(Ui.misfiresCivicPanel,Ui.fuelSystem,Ui.components),status[1],status[1] shr 4)
            append(specific,status[2],status[3])
        }
    }

    private class Reader(val ask: (String)->String) {
        val issues = mutableListOf<String>()

        fun read(q: String, size: Int? = null): List<Int>? {
            check(allowed(q))
            val reply = try {
                ask(q)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                ""
            } catch (_: IllegalStateException) {
                ""
            }
            // Echo includes the frame number on service 02. No raw reply or adapter message in errors.
            val error = when {
                reply.isBlank() -> Ui.noResponse
                reply.startsWith("7F"+q.take(2)) && reply.length==6 -> Ui.ecuRejectedRequest
                reply.length !in (q.length+2)..8190 || reply.length%2!=0 ||
                    !reply.startsWith("4"+q.drop(1)) || reply.any { it !in "0123456789ABCDEF" } ->
                    Ui.invalidReply
                size!=null && reply.length!=q.length+size*2 -> Ui.invalidLength
                else -> return reply.drop(q.length).chunked(2).map { it.toInt(16) }
            }
            issues += "$q · $error"
            return null
        }

        fun records(q: String, size: Int): List<String> {
            val data = read(q) ?: return emptyList()
            if (data[0]==0 || data.size!=1+data[0]*size) {
                issues += Ui.invalidRecordCount(q)
                return emptyList()
            }
            val rows = data.drop(1).chunked(size)
            if (q=="0906") return rows.map { it.hex() }
            return rows.mapNotNull { row ->
                val id = row.map { it.toChar() }.joinToString("").trimEnd('\u0000',' ')
                if (id.isNotBlank() && id.all { it in ' '..'~' }) id
                else {
                    issues += Ui.invalidCalibrationId(q)
                    null
                }
            }
        }
    }
}
