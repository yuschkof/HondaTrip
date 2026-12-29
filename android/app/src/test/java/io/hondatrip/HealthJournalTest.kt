package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class HealthJournalTest {
    private val dir = File("build/generated/tripAssets")
    private val decoder = Decoder(File(dir, "catalog.tsv").inputStream())

    @Test fun decodesMisfireBitmaskToCylinderNumbers() {
        assertEquals(emptyList<Int>(), decodeMisfireCylinders(""))
        assertEquals(emptyList<Int>(), decodeMisfireCylinders("00000000"))
        assertEquals(listOf(1), decodeMisfireCylinders("00000001"))
        assertEquals(listOf(1, 2), decodeMisfireCylinders("00000011"))
        assertEquals(listOf(3), decodeMisfireCylinders("00000100"))
        assertEquals(listOf(1, 4), decodeMisfireCylinders("00001001"))
    }

    @Test fun collectsTripHealthFromArchiveAndPreservesMissingAsNull() {
        val collector = HealthCollector("shift.tsv", "csv")
        val lines = File(dir, "shift.tsv").readLines()
        for (line in lines) {
            val a = Archive.parse(line, false)
            if (a.status != "OK") continue
            val d = decoder.decode(a.rx, a.payload)
            collector.accept(a.received.toEpochMilli(), d)
        }
        val entry = collector.build()
        assertNotNull(entry)
        entry!!
        assertTrue(entry.durationSec > 60)
        assertNotNull(entry.tpLong)
        assertNotNull(entry.maxClTmp)
        assertNotNull(entry.minVbAmt)
        assertEquals(810, entry.frSum)
        assertNotNull(entry.neutralWidth)
        assertTrue(entry.neutralWidth!! in 15.5..21.0)
    }

    @Test fun binaryRoundTripAndCsvExport() {
        val original = listOf(
            HealthEntry(
                id = "FK2-1.csv", timeMs = 1798542823000L, durationSec = 1279, source = "csv",
                tpLong = 9.37, tpMedium = 9.37, tpShort = 9.37, tpLongDelta = 0.0,
                fr1 = 320, fr2 = 245, fr3 = 245, frGa = 580,
                shift12 = 0.85, shift23 = 0.84, shift34 = 0.57,
                neutralWidth = 17.55, forkOddMin = 9.52, forkOddMax = 9.60,
                forkEvenMin = -8.39, forkEvenMax = -8.16,
                maxClTmp = 68.0, maxClmTmp = -5.0, maxPcbTmp = 0.0,
                minVbAmt = 11.85, vbDips13 = 3, vbDips12 = 1,
                misfireMax = 24, misfireDelta = 23, misfireMask = "00000011",
                minOilLevel = 65.5, oilRef = 48.0, oilLow = 47.0,
                maxEct = 65.0, maxOilTmp = 49.0, dtcCount = 0, mil = false,
                oilActive = false, oilIdleMedian = null, misfireCold = true,
                misfireCyl1 = 21, misfireCyl2 = 1, misfireCyl3 = 0, misfireCyl4 = 0,
                minFiVb = 13.3, ltftMedian = -1.56, shiftCold = true
            ),
            HealthEntry(
                id = "live-2", timeMs = 1798546021000L, durationSec = 405, source = "live",
                tpLong = 9.37, maxClTmp = 96.0, minVbAmt = 12.14, vbDips13 = 2, vbDips12 = 0,
                oilActive = true, oilIdleMedian = 64.5, oilRef = 49.0, oilLow = 47.0,
                minFiVb = 12.1, ltftMedian = -0.78, shiftCold = false
            )
        )
        val out = ByteArrayOutputStream()
        writeHealthJournal(out, original)
        val decoded = readHealthJournal(ByteArrayInputStream(out.toByteArray()))
        assertEquals(original, decoded)

        val csv = exportHealthCsv(original)
        val rows = csv.trim().split("\r\n")
        assertEquals(3, rows.size)
        assertTrue(rows[1].contains("9.37"))
        assertTrue(rows[1].contains("1 2"))
        assertTrue(rows[1].contains("17.55"))
        // Missing values in row 2 stay blank, never "0"
        val cols = rows[0].split(",")
        val r2 = rows[2].split(",")
        assertEquals("", r2[cols.indexOf("fr_ga")])
        assertEquals("", r2[cols.indexOf("neutral_width_mm")])
        assertEquals("1", r2[cols.indexOf("oil_active")])
        assertEquals("64.50", r2[cols.indexOf("oil_idle_med_mm")])
    }

    @Test fun oilIdleDipstickOnlyCountsWarmedActiveIdle() {
        val c = HealthCollector("t1", "live")
        // Cold trip: INACTIVE -> must NOT set oilActive or oilIdleMedian
        c.accept(1000L, Decoded(listOf("2610"), mapOf("FI_ECT" to "20", "FI_NE" to "800", "FI_VSP" to "0", "FI_VB" to "14.2")))
        c.accept(1100L, Decoded(listOf("2666"), mapOf("FI_CNDOLVL" to "INACTIVE", "FI_LOIL" to "78.5", "FI_LOILREF" to "48.0", "FI_LOILLO" to "47.0")))
        // Warm driving (VSP = 40): ACTIVE -> sets oilActive, NOT idle median
        c.accept(2000L, Decoded(listOf("2610"), mapOf("FI_ECT" to "82", "FI_NE" to "1900", "FI_VSP" to "40", "FI_VB" to "14.0")))
        c.accept(2100L, Decoded(listOf("2666"), mapOf("FI_CNDOLVL" to "ACTIVE", "FI_LOIL" to "67.0", "FI_LOILREF" to "48.5", "FI_LOILLO" to "47.0")))
        // Warm idle (VSP = 0, RPM = 720): ACTIVE -> counts toward digital dipstick!
        c.accept(3000L, Decoded(listOf("2610"), mapOf("FI_ECT" to "84", "FI_NE" to "720", "FI_VSP" to "0", "FI_VB" to "13.9")))
        c.accept(3100L, Decoded(listOf("2666"), mapOf("FI_CNDOLVL" to "ACTIVE", "FI_LOIL" to "64.0", "FI_LOILREF" to "49.0", "FI_LOILLO" to "47.0")))
        c.accept(3200L, Decoded(listOf("2666"), mapOf("FI_CNDOLVL" to "ACTIVE", "FI_LOIL" to "66.0", "FI_LOILREF" to "49.0", "FI_LOILLO" to "47.0")))
        val entry = c.build(minFk2Samples = 1)!!
        assertTrue(entry.oilActive)
        assertEquals(65.0, entry.oilIdleMedian!!, 0.001)
        assertEquals(49.0, entry.oilRef!!, 0.001)
        assertEquals(13.9, entry.minFiVb!!, 0.001)
    }

    @Test fun scansSavedFk2CsvTripsAndIgnoresNonFk2Files() {
        val tmp = Files.createTempDirectory("health-scan").toFile()
        try {
            val j = Journal(tmp, "FK2", decoder.profile, decoder.columns, 0)
            for (line in File(dir, "parking.tsv").readLines()) {
                val a = Archive.parse(line, false)
                val d = decoder.decode(a.rx, a.payload)
                j.append(Sample(a.sent, a.received, 10, 20, "", a.rx, "", a.payload, "OK", "OK", d))
            }
            j.finish()
            File(tmp, "OBD-20261229-000000-000.csv").writeText("ignored")
            File(tmp, "Replay-20261229-000000-000.csv").writeText("ignored")
            val scanned = scanSavedFk2Trips(tmp, decoder)
            assertEquals(1, scanned.size)
            assertNotNull(scanned.single().tpLong)
            assertEquals(emptyList<HealthEntry>(), scanSavedFk2Trips(tmp, decoder, setOf(scanned.single().id)))
        } finally {
            tmp.deleteRecursively()
        }
    }
}
