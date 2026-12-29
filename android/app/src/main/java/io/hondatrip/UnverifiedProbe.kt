package io.hondatrip

import java.util.Locale

data class ProbeItem(
    val label: String,
    val ok: Boolean,
    val detail: String
)

data class CollectSummary(
    val bus: String,
    val items: List<ProbeItem>,
    val logSaved: Boolean = true,
    val logFile: String = ""
)

// Explicit read-only one-shot probes for unverified FK2 commands.
// Separate from Polling's regular whitelist; never writes, clears DTCs or actuates hardware.
object UnverifiedProbe {
    val tcmTarget = Target("18DA1EF1", "18DAF11E")

    val tcmRequests = listOf(
        "2224F0", // TCM firmware ASCII + EEPROM stamp
        "2224F8", // TCM build string + RAM bytes
        "222400", // 5-byte TCM ECU ID
        "2224D4", // Live actuator currents/positions & clutch endstops
        "22BBBB", // Hidden TCM debug slice (raw TCUSTATE source & clutch flags)
        "222441", // TCM 3-byte constant DID
        "190208", // UDS ReadDTCInformation: confirmed DTCs
        "190204"  // UDS ReadDTCInformation: pending DTCs
    )

    // Variant-2 read-only fallbacks attempted only when primary i-SHIFT DTC read fails.
    val tcmFallbacks = setOf(
        "1902FF", // UDS ReadDTCInformation: all status bits
        "03"      // Standard OBD Mode 03 directed to TCM
    )

    // Extra read-only engine (PGM-FI) probes. 22F190 stays private (never logged raw).
    val engineRequests = setOf(
        "22F190", // Honda UDS VIN (private — never written to ELM log)
        "07",     // OBD-II pending DTCs
        "0A",     // OBD-II permanent DTCs
        "0600",   // OBD-II Mode 06 supported TIDs
        "190208", // UDS confirmed DTCs on PGM-FI
        "190204"  // UDS pending DTCs on PGM-FI
    )

    val passiveCanIds = listOf("1A2", "19E", "17C", "0D0")

    private val allowedSet = tcmRequests.toSet() + tcmFallbacks + engineRequests

    fun allowed(q: String): Boolean = q in allowedSet

    // If an ECU emits UDS ResponsePending (03 7F xx 78) followed by the real frame(s)
    // in the same ELM response, strip only the pending line(s) before ISO-TP reassembly.
    // Raw unmodified wire bytes are always preserved separately in ELM-*.csv.
    fun stripPendingFrames(raw: String): String {
        if ('>' !in raw) return raw
        val body = raw.substringBefore('>')
        val lines = body.split('\r', '\n').filter { it.isNotBlank() }
        val pendingRe = Regex("^(?:18DAF1[0-9A-F]{2}|7E[89A-F])037F[0-9A-F]{2}78(?:00|55)*$")
        val filtered = lines.filterNot { line ->
            val compact = line.uppercase(Locale.ROOT).filterNot(Char::isWhitespace)
            pendingRe.matches(compact)
        }
        return if (filtered.isNotEmpty() && filtered.size < lines.size) {
            filtered.joinToString("\r") + "\r>"
        } else raw
    }

    // Parses Honda UDS 22 F1 90 reply into a masked VehicleIdentity (never returns raw VIN).
    fun parseHondaVin(payload: String): VehicleIdentity {
        if (payload.startsWith("7F22")) return VehicleIdentity(error = Ui.ecuRejectedRequest + " ($payload)")
        if (!payload.startsWith("62F190") || payload.length < 40 || payload.length % 2 != 0)
            return VehicleIdentity(error = Ui.invalidReply)
        val ascii = payload.drop(6).chunked(2).map { it.toInt(16) }
            .map { if (it in 0x20..0x7E) it.toChar() else ' ' }.joinToString("")
        val match = Regex("[A-HJ-NPR-Z0-9]{17}").find(ascii)?.value
            ?: return VehicleIdentity(error = Ui.invalidVin)
        if (match.all { it == match[0] }) return VehicleIdentity(error = Ui.invalidVin)
        val fk2 = match.substring(3, 6) == "FK2"
        return VehicleIdentity("•••• " + match.takeLast(4), vehicleGroupHash(match),
            if (fk2) "Civic FK2" else null, civicYear(match))
    }

    fun parseModeDtc(prefix: String, payload: String): Result<List<String>> = runCatching {
        require(payload.startsWith(prefix) && payload.length >= 4 && payload.all { it in "0123456789ABCDEF" }) {
            if (payload.startsWith("7F")) Ui.ecuRejectedRequest + " ($payload)" else Ui.invalidReply
        }
        storedCodes("43" + payload.drop(2))
    }

    fun parseAsciiDid(did: String, payload: String): String? {
        val prefix = "62$did"
        if (!payload.startsWith(prefix) || payload.length <= prefix.length || payload.length % 2 != 0) return null
        val bytes = payload.drop(prefix.length).chunked(2).map { it.toInt(16) }
        val runs = mutableListOf<String>()
        val current = StringBuilder()
        for (b in bytes) {
            if (b in 0x20..0x7E) current.append(b.toChar())
            else {
                if (current.length >= 4) runs += current.toString().trim()
                current.clear()
            }
        }
        if (current.length >= 4) runs += current.toString().trim()
        return runs.filter { it.length >= 4 }.joinToString(" · ").ifEmpty { null }
    }

    fun parseEcuId2400(payload: String): String? {
        val prefix = "622400"
        if (!payload.startsWith(prefix) || payload.length < prefix.length + 18) return null
        // 4-byte presence mask + 5-byte ECU ID
        return payload.substring(prefix.length + 8, prefix.length + 18)
    }

    // UDS ReadDTCInformation (service 19 02 -> positive 59 02 M [H L SYS S]...).
    // Matches HDS VCAN handler for i-SHIFT (system byte 0x02). Pass systemByte = null to keep all systems.
    fun parseUdsDtcs(payload: String, systemByte: Int? = 0x02): Result<List<String>> = runCatching {
        require(payload.length >= 6 && payload.length % 2 == 0 && payload.all { it in "0123456789ABCDEF" }) {
            Ui.invalidReply
        }
        if (payload.startsWith("7F19")) error(Ui.ecuRejectedRequest + " ($payload)")
        require(payload.startsWith("5902")) { Ui.invalidReply }
        val body = payload.drop(6) // after 59 02 <availMask>
        require(body.length % 8 == 0) { Ui.invalidLength }
        val codes = mutableListOf<String>()
        for (record in body.chunked(8)) {
            val sys = record.substring(4, 6).toInt(16)
            if (systemByte != null && sys != systemByte) continue
            val hi = record[0].digitToInt(16)
            val code = "${"PCBU"[hi shr 2]}${hi and 3}${record.substring(1, 4)}"
            if (code !in codes) codes += code
        }
        codes
    }

    fun summarizeBytes(did: String, payload: String): String {
        val prefix = "62$did"
        val len = ((payload.length - prefix.length) / 2).coerceAtLeast(0)
        return String.format(Locale.ROOT, "%d B", len)
    }
}
