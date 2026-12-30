package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FcanStreamTest {
    private val dir = File("build/generated/tripAssets")
    private val decoder = Decoder(File(dir, "catalog.tsv").inputStream())

    @Test fun decodesLiveCapturedFcanFrames() {
        // Real 2007 FK2 frames captured via ELM327 ATSP6 + ATCAF0 + ATCRA <id> + ATMA
        val idle19e = FcanDecoder.decode(FcanChannel.TORQUE_19E, "19E0FFFFFFFCC3228")
        assertNotNull(idle19e)
        assertEquals(Ui.fcanIdle, idle19e!!.primaryValue)
        assertEquals("—", idle19e.secondaryValue)
        assertEquals("0 %", idle19e.tertiaryValue)

        val cut19e = FcanDecoder.decode(FcanChannel.TORQUE_19E, "19E0760FFFFCC4628")
        assertNotNull(cut19e)
        assertEquals(Ui.fcanActive, cut19e!!.primaryValue)
        assertEquals("1888", cut19e.secondaryValue)
        assertEquals("20 %", cut19e.tertiaryValue)
        assertEquals(-160.0, cut19e.plotValue, 0.01)

        val gear1a2 = FcanDecoder.decode(FcanChannel.GEAR_1A2, "1A2074207000000073D")
        assertNotNull(gear1a2)
        assertEquals("N", gear1a2!!.primaryValue)
        assertEquals("0x07", gear1a2.secondaryValue)

        val eng17c = FcanDecoder.decode(FcanChannel.ENGINE_17C, "17C000002B40000006D")
        assertNotNull(eng17c)
        assertEquals("692 ${Ui.rpm}", eng17c!!.primaryValue)
        assertEquals("0 %", eng17c.secondaryValue)
        assertEquals(692.0, eng17c.plotValue, 0.01)

        val whl0d0 = FcanDecoder.decode(FcanChannel.WHEELS_0D0, "0D00000000000001A")
        assertNotNull(whl0d0)
        assertEquals("0 / 0", whl0d0!!.primaryValue)
        assertEquals("0 / 0", whl0d0.secondaryValue)
        assertEquals("0", whl0d0.tertiaryValue)

        assertNull(FcanDecoder.decode(FcanChannel.TORQUE_19E, "1A2074207000000073D"))
        assertNull(FcanDecoder.decode(FcanChannel.TORQUE_19E, "19E0FFFF"))
    }

    @Test fun parsesReal24F0And24D4Payloads() {
        val f0Ascii = "28125-RPJ-316022880RPJL050M1".toByteArray(Charsets.US_ASCII)
            .joinToString("") { "%02X".format(it) }
        val parsed24f0 = parseTcm24F0("6224F0FFFFFFF0" + f0Ascii + "00000000")
        assertNotNull(parsed24f0)
        assertEquals("28125-RPJ-3160", parsed24f0!!.first)
        assertEquals("22880RPJL050M1", parsed24f0.second)

        val act = parseActuator24D4("6224D4FFFFFFF00000000000000000FFFD0000046A00C800040000FF26FF1B0000000000000000")
        assertNotNull(act)
        assertEquals(11.30, act!!.clutchMaxMm!!, 0.005)
        assertEquals(2.00, act.clutchMinMm!!, 0.005)
        assertEquals(16, act.rawWords.size)
    }

    @Test fun virtualElmRunsDualFaultScanAndFcanStream() {
        val sim = VirtualElm(decoder, emptyList())
        val vehicle = VehicleSession()
        var faults: FaultRead? = null
        sim.openWire().use { wire ->
            Polling(
                decoder = decoder, honda = true, wire = wire,
                clock = { System.currentTimeMillis() }, emit = {}, progress = {},
                vehicle = vehicle, onFaults = { faults = it }
            ).scanFaults { true }
        }
        val state = vehicle.snapshot()
        assertEquals("•••• 0001", state.identity?.maskedVin)
        assertEquals("28125-RPJ-3160", state.tcm?.firmware)
        assertEquals("22880RPJL050M1", state.tcm?.factoryStamp)
        assertEquals("73M3X561781_076", state.tcm?.build)
        assertEquals("0007454010", state.tcm?.ecuId)
        assertEquals(11.30, state.actuators?.clutchMaxMm!!, 0.005)
        assertNotNull(faults)
        assertEquals("", faults!!.error)
        assertEquals("", faults!!.tcmError)
        assertEquals(emptyList<String>(), faults!!.codes)
        assertEquals(emptyList<String>(), faults!!.pendingCodes)
        assertEquals(emptyList<String>(), faults!!.tcmConfirmed)
        assertEquals(emptyList<String>(), faults!!.tcmPending)

        val tmp = Files.createTempDirectory("fcan-test").toFile()
        try {
            var last = FcanState()
            var cycles = 0
            var clockMs = 1000L
            sim.openWire().use { wire ->
                runFcanStream(
                    wire = wire,
                    dir = tmp,
                    clock = { clockMs += 10L; clockMs },
                    getChannel = { FcanChannel.TORQUE_19E },
                    wantRecord = { true },
                    active = { cycles++ < 2 },
                    publish = { last = it }
                )
            }
            assertTrue("expected frames > 0, got ${last.totalFrames}", last.totalFrames >= 20)
            assertEquals(0, last.bufferFulls)
            assertNotNull(last.latest)
            assertTrue("expected Hz > 0", last.hz > 10.0)
            val csvs = tmp.listFiles()?.filter { it.name.startsWith("FCAN-19E-") && it.name.endsWith(".csv") }.orEmpty()
            assertEquals(1, csvs.size)
            assertTrue(csvs.first().readLines().size > 20)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun customPresetLogs24d4RawRowCompatibleWithImportTrip() {
        val archiveLines = File(dir, "parking.tsv").readLines()
        val sim = VirtualElm(decoder, archiveLines)
        val emitted = mutableListOf<Sample>()
        val vehicle = VehicleSession()
        var steps = 0
        val custom = setOf(PollGroup.ISHIFT_CORE, PollGroup.ACTUATORS_24D4)
        sim.openWire().use { wire ->
            Polling(
                decoder = decoder, honda = true, wire = wire,
                clock = { System.currentTimeMillis() },
                emit = { emitted += it },
                progress = {},
                pace = Pace.FAST,
                priority = Priority.CUSTOM,
                vehicle = vehicle,
                customGroups = custom
            ).run(probeOnly = false) { steps++ < 18 }
        }
        val d4Samples = emitted.filter { it.request == "2224D4" && it.status == "OK" }
        assertTrue("Expected 2224D4 samples in custom loop", d4Samples.size >= 2)
        assertEquals(11.30, vehicle.snapshot().actuators?.clutchMaxMm!!, 0.005)
        // Verify FK2-*.csv containing a RAW 2224D4 row imports cleanly without breaking TripImport.
        val tmp = Files.createTempDirectory("raw-24d4-import").toFile()
        try {
            val j = Journal(tmp, "FK2", decoder.profile, decoder.columns, 0L)
            val ok2480 = emitted.first { it.request == "222480" && it.data != null }
            j.append(ok2480)
            j.append(d4Samples.first().copy(status = "RAW"))
            j.finish()
            val saved = tmp.listFiles()!!.single()
            val importDir = Files.createTempDirectory("raw-24d4-dest").toFile()
            try {
                assertTrue(importTrip(importDir, saved.name, saved.inputStream(), decoder))
                val imported = importDir.listFiles()!!.single().readLines()
                assertTrue(imported.any { ",2224D4,6224D4" in it && ",RAW," in it })
            } finally {
                importDir.deleteRecursively()
            }
        } finally {
            tmp.deleteRecursively()
        }
    }
}
