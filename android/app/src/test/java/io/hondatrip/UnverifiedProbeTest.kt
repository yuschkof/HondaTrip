package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream

class UnverifiedProbeTest {
    private val dir = File("build/generated/tripAssets")
    private val decoder = Decoder(File(dir, "catalog.tsv").inputStream())

    @Test fun probeWhitelistIsStrictlyReadOnlyAndIsolated() {
        val expectedPrimary = setOf("2224F0", "2224F8", "222400", "2224D4", "22BBBB", "222441", "190208", "190204")
        val expectedFallbacks = setOf("1902FF", "03")
        val expectedEngine = setOf("22F190", "07", "0A", "0600", "190208", "190204")
        assertEquals(expectedPrimary, UnverifiedProbe.tcmRequests.toSet())
        assertEquals(expectedFallbacks, UnverifiedProbe.tcmFallbacks)
        assertEquals(expectedEngine, UnverifiedProbe.engineRequests)
        for (q in expectedPrimary + expectedFallbacks + expectedEngine) {
            assertTrue(q, UnverifiedProbe.allowed(q))
            if (q != "03") assertFalse(q, allowed(q, true, decoder))
        }
        for (bad in listOf("04", "14FFFFFF", "2E2480", "2F24C0", "310124C0", "190208\r04", "222480", "0902")) {
            assertFalse(bad, UnverifiedProbe.allowed(bad))
        }
    }

    @Test fun parsesHondaUdsVinPrivately() {
        val vin = "SHHFK27607U000123"
        val hex = "62F190" + vin.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
        val id = UnverifiedProbe.parseHondaVin(hex)
        assertEquals("•••• 0123", id.maskedVin)
        assertEquals("Civic FK2", id.model)
        assertEquals(2007, id.year)
        assertNull(UnverifiedProbe.parseHondaVin("7F2231").maskedVin)
    }

    @Test fun stripsPending7F78FramesOnlyWhenFollowUpExists() {
        val withFollowUp = "18DAF11E037F1978\r18DAF11E035902FF\r>"
        val cleaned = UnverifiedProbe.stripPendingFrames(withFollowUp)
        assertEquals("5902FF", Elm.parse(cleaned, "190208", "18DAF11E").payload)

        val lonePending = "18DAF11E037F1978\r>"
        assertEquals(lonePending, UnverifiedProbe.stripPendingFrames(lonePending))
        assertEquals("7F1978", Elm.parse(UnverifiedProbe.stripPendingFrames(lonePending), "190208", "18DAF11E").payload)
    }

    @Test fun parsesAsciiDidsAndEcuId() {
        val fwHex = "6224F0FFFFFC00" + "28125-RPJ-3360".toByteArray(Charsets.US_ASCII)
            .joinToString("") { "%02X".format(it) } + "0000"
        assertEquals("28125-RPJ-3360", UnverifiedProbe.parseAsciiDid("24F0", fwHex))
        assertEquals("20 B", UnverifiedProbe.summarizeBytes("24F0", fwHex))

        val buildHex = "6224F8FFFE00000000000000" + "561781_178".toByteArray(Charsets.US_ASCII)
            .joinToString("") { "%02X".format(it) }
        assertEquals("561781_178", UnverifiedProbe.parseAsciiDid("24F8", buildHex))

        val idHex = "622400F80000000007454010" + "00".repeat(27)
        assertEquals("0007454010", UnverifiedProbe.parseEcuId2400(idHex))
        assertNull(UnverifiedProbe.parseEcuId2400("7F2231"))
    }

    @Test fun parsesUdsIshiftDtcsAndRejectsErrors() {
        val ok = UnverifiedProbe.parseUdsDtcs("5902FF19E7020819FF020C01710108")
        assertTrue(ok.isSuccess)
        assertEquals(listOf("P19E7", "P19FF"), ok.getOrThrow())

        val empty = UnverifiedProbe.parseUdsDtcs("5902FF")
        assertTrue(empty.isSuccess)
        assertTrue(empty.getOrThrow().isEmpty())

        assertTrue(UnverifiedProbe.parseUdsDtcs("7F1911").isFailure)
        assertTrue(UnverifiedProbe.parseUdsDtcs("5902FF19E7").isFailure)
        assertTrue(UnverifiedProbe.parseUdsDtcs("622480").isFailure)
    }

    @Test fun collectUnverifiedKeepsVinOutOfEmittedLogAndReadsTcmProbes() {
        val vin = "SHHFK27607U000123"
        val vinHex = "490201" + vin.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
        val calHex = "490401" + "37805-RSA-G420  ".toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
        val fwHex = "6224F0FFFFFC00" + "28125-RPJ-3160".toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
        val idHex = "622400F80000000007454010" + "00".repeat(27)
        val f190Hex = "62F190" + vin.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }

        fun isotp(rx: String, payload: String): String {
            val bytesLen = payload.length / 2
            if (bytesLen <= 7) return rx + "%02X".format(bytesLen) + payload
            val hdr = "10" + "%02X".format(bytesLen)
            val lines = listOf(hdr + payload.take(12)) + payload.drop(12).chunked(14).mapIndexed { i, chunk ->
                "2${(i + 1) % 16}" + chunk.padEnd(14, '0')
            }
            return lines.joinToString("\r") { rx + it }
        }

        val emitted = mutableListOf<Sample>()
        val wireCmds = mutableListOf<String>()
        val output = ByteArrayOutputStream()
        val input = object : InputStream() {
            override fun read(): Int = error("Use bulk read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val cmd = output.toString("US-ASCII").trim()
                output.reset()
                wireCmds += cmd
                val resp = when {
                    cmd == "ATZ" -> "ELM327 v1.5"
                    cmd == "ATDPN" -> "A7"
                    cmd.startsWith("AT") -> "OK"
                    cmd == "010C" -> isotp("18DAF110", "410C0000")
                    cmd == "0100" -> isotp("18DAF110", "410080100000")
                    cmd == "0101" -> isotp("18DAF110", "410100076500")
                    cmd == "03" -> isotp("18DAF110", "4300")
                    cmd == "0900" -> isotp("18DAF110", "490054000000")
                    cmd == "0902" -> isotp("18DAF110", vinHex)
                    cmd == "22F190" -> isotp("18DAF110", f190Hex)
                    cmd == "07" -> isotp("18DAF110", "4700")
                    cmd == "0A" -> isotp("18DAF110", "4A00")
                    cmd == "0600" -> isotp("18DAF110", "4600C0000001")
                    cmd == "0904" -> isotp("18DAF110", calHex)
                    cmd == "0906" -> "NO DATA"
                    cmd == "020000" -> isotp("18DAF110", "42000040000000")
                    cmd == "020200" -> isotp("18DAF110", "4202000000")
                    cmd == "2224F0" -> isotp("18DAF11E", fwHex)
                    cmd == "2224F8" -> "NO DATA"
                    cmd == "222400" -> isotp("18DAF11E", idHex)
                    cmd == "2224D4" -> isotp("18DAF11E", "6224D4FFFFFFF0" + "00".repeat(32))
                    cmd == "22BBBB" -> isotp("18DAF11E", "62BBBB00000000" + "00".repeat(32))
                    cmd == "222441" -> isotp("18DAF11E", "622441010000")
                    cmd == "190208" -> isotp("18DAF11E", "5902FF19E70208")
                    cmd == "190204" -> isotp("18DAF11E", "5902FF")
                    cmd == "ATMA" -> "1A2 01 02 03 04 05 06 07 08\r"
                    else -> "NO DATA"
                }
                val bytes = (resp + "\r>").toByteArray(Charsets.US_ASCII)
                bytes.copyInto(b, off)
                return bytes.size
            }
        }
        val summary = Wire(input, output, Closeable {}).use { w ->
            Polling(decoder, true, w, System::currentTimeMillis, { emitted += it }, {}, Pace.FAST).collectUnverified { true }
        }
        // Full VIN requests 0902 & 22F190 were sent on the wire but MUST NOT appear in emitted ELM samples
        assertTrue("0902" in wireCmds)
        assertTrue("22F190" in wireCmds)
        assertTrue(emitted.none { it.request == "0902" || it.request == "22F190" || it.raw.contains("SHHFK2") || it.payload.contains("534848") })

        // Unverified probes were sent and logged cleanly
        for (q in UnverifiedProbe.tcmRequests) {
            assertTrue(q, emitted.any { it.request == q })
        }
        val byLabel = summary.items.associateBy { it.label }
        assertTrue(byLabel.getValue(Ui.probeObdCodes).ok)
        assertTrue(byLabel.getValue(Ui.probeVin).detail.contains("0123"))
        assertFalse(byLabel.getValue(Ui.probeVin).detail.contains("SHHFK2"))
        assertTrue(byLabel.getValue(Ui.probeTcmFw).ok)
        assertEquals("28125-RPJ-3160", byLabel.getValue(Ui.probeTcmFw).detail)
        assertTrue(byLabel.getValue(Ui.probeTcmId).ok)
        assertEquals("0007454010", byLabel.getValue(Ui.probeTcmId).detail)
        assertTrue(byLabel.getValue(Ui.probeTcmActuators).ok)
        assertTrue(byLabel.getValue(Ui.probeTcmDtcConf).detail.contains("P19E7"))
        assertTrue(byLabel.getValue(Ui.probeTcmDtcPend).ok)
    }

    @Test fun collectUnverifiedTriggersVariant2FallbacksWhenPrimaryFails() {
        var header = ""
        val wireCmds = mutableListOf<String>()
        val output = ByteArrayOutputStream()
        val input = object : InputStream() {
            override fun read(): Int = error("Use bulk read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val cmd = output.toString("US-ASCII").trim()
                output.reset()
                wireCmds += cmd
                val resp = when {
                    cmd == "ATZ" -> "ELM327 v1.5"
                    cmd == "ATDPN" -> "A7"
                    cmd.startsWith("ATSH") -> { header = cmd; "OK" }
                    cmd.startsWith("AT") -> "OK"
                    cmd == "010C" -> "18DAF11004410C0000"
                    cmd == "0100" -> "18DAF11006410080100000"
                    // Variant 1 physical 03 fails, Variant 2 functional 18DB33F1 succeeds
                    cmd == "03" && header == "ATSHDA10F1" -> "NO DATA"
                    cmd == "03" && header == "ATSHDB33F1" -> "18DAF110024300"
                    // Primary i-SHIFT 190208/190204 fail -> Variant 2 1902FF replies with 7F1978 + 5902FF19FF0208
                    cmd == "190208" || cmd == "190204" -> "18DAF11E037F1912"
                    cmd == "1902FF" -> "18DAF11E037F1978\r18DAF11E075902FF19FF0208"
                    else -> "NO DATA"
                }
                val bytes = (resp + "\r>").toByteArray(Charsets.US_ASCII)
                bytes.copyInto(b, off)
                return bytes.size
            }
        }
        val summary = Wire(input, output, Closeable {}).use { w ->
            Polling(decoder, true, w, System::currentTimeMillis, {}, {}, Pace.FAST).collectUnverified { true }
        }
        val byLabel = summary.items.associateBy { it.label }
        assertTrue(byLabel.getValue(Ui.probeObdCodes).ok)
        assertTrue(byLabel.getValue(Ui.probeObdCodes).detail.contains("18DB33F1"))
        assertFalse(byLabel.getValue(Ui.probeTcmDtcConf).ok)
        assertTrue(byLabel.getValue(Ui.probeTcmDtcAll).ok)
        assertTrue(byLabel.getValue(Ui.probeTcmDtcAll).detail.contains("P19FF"))
        assertTrue("1902FF" in wireCmds)
    }
}
