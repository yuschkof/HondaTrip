package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class VehicleObdTest {
    private fun textHex(s: String) = s.map { it.code.toString(16).uppercase().padStart(2,'0') }.joinToString("")

    // Fake ECU with a hard failure for duplicate or unexpected requests.
    private fun fixture(vararg answers: Pair<String,String>): (String)->String {
        val pending = answers.toMap().toMutableMap()
        return { q ->
            assertTrue(VehicleObd.allowed(q))
            pending.remove(q) ?: throw AssertionError("Лишний запрос $q")
        }
    }

    @Test fun filterHasOnlyTheReadCommands() {
        listOf("0902","0904","0906","0101","0141","020000","020200","020C00").forEach {
            assertTrue(VehicleObd.allowed(it))
        }
        listOf("","04","0901","090200","09 02","0902\r04","0902 ","0102","020201",
            "020C","020D01","020c00","22F190","2EF190","ATZ").forEach {
            assertFalse(VehicleObd.allowed(it))
        }
    }

    private fun identify(vin: String) = VehicleObd.identify(fixture(
        "0900" to "490040000000", "0902" to "490201"+textHex(vin)
    ))

    @Test fun vinIsMaskedAndUsesEuropeanCodePositions() {
        val fake = "XXX"+"FK2"+"XXX"+"B"+"X".repeat(7)
        val id = identify(fake)
        assertNull(id.error)
        assertEquals("Civic FK2",id.model)
        assertEquals(2011,id.year)
        assertEquals("•••• XXXX",id.maskedVin)
        assertFalse(id.toString().contains(fake))
        assertTrue(id.groupHash!!.matches(Regex("[0-9a-f]{64}")))
        assertEquals(vehicleGroupHash(fake.lowercase()),id.groupHash)
        assertNotEquals(id.groupHash,identify(fake.dropLast(1)+"1").groupHash)
        assertEquals(2006,identify(fake.replace('B','6')).year)
        assertNull(identify(fake.replace('B','C')).year)
        assertNull(identify(fake.replace("FK2","XX2")).model)
        assertNull(identify(fake.replace("FK2","XX2")).year)
        assertNull(identify(fake.replace('B','I')).groupHash)
    }

    @Test fun noVinRequestWithoutSupportOrAfterBadMask() {
        for (reply in listOf("490000000000","49004000","490140000000","4900XX000000","7F0911","")) {
            val id = VehicleObd.identify(fixture("0900" to reply))
            assertNull(id.maskedVin)
            assertNotNull(id.error)
        }
        for (reply in listOf("490201","490200"+"41".repeat(17),"490201"+"41".repeat(18),
            "490401"+"41".repeat(17),"490201"+"00".repeat(17))) {
            val id = VehicleObd.identify(fixture("0900" to "490040000000","0902" to reply))
            assertNull(id.groupHash)
            assertNotNull(id.error)
            assertFalse(id.toString().contains(reply))
        }
        val id = VehicleObd.identify { if (it=="0900") "490040000000" else error("private-data") }
        assertFalse(id.toString().contains("private-data"))
    }

    @Test fun supportPagesGateCountersAndReadiness() {
        val report = VehicleObd.inspect(fixture(
            "0900" to "490014000000",
            "0904" to "490402"+textHex("CAL-A".padEnd(16,'\u0000')+"CAL-B".padEnd(16)),
            "0906" to "490602AABBCCDD00010203",
            "0100" to "410080000001", "0101" to "410182130501",
            "0120" to "412080018001","0140" to "4140800C0000",
            "0141" to "414100080B08", "0130" to "413000",
            "0131" to "41310123","0121" to "41210000",
            "014D" to "414D00FF","014E" to "414E0100"
        ))
        assertEquals(emptyList<String>(),report.issues)
        assertEquals(listOf("CAL-A","CAL-B"),report.calibrations)
        assertEquals(listOf("AABBCCDD","00010203"),report.cvns)
        assertEquals(true,report.mil)
        assertEquals(2,report.dtcCount)
        assertEquals(listOf(false,true,false,true),report.monitors.map { it.ready })
        assertEquals(listOf(true,true,false),report.cycleMonitors.map { it.ready })
        assertEquals("Наддув",report.cycleMonitors.last().name)
        assertEquals(0,report.warmups)
        assertEquals(291,report.kmSinceClear)
        assertEquals(0,report.kmWithMil)
        assertEquals(255,report.minutesWithMil)
        assertEquals(256,report.minutesSinceClear)
    }

    @Test fun partialResponsesKeepOnlyValidatedFields() {
        val report = VehicleObd.inspect(fixture(
            "0900" to "490014000000","0904" to "490402"+"41".repeat(16),
            "0906" to "49060100001234","0100" to "410080000001",
            "0101" to "410000000000","0120" to "412000018000",
            "0130" to "413005","0131" to "7F0112"
        ))
        assertTrue(report.calibrations.isEmpty())
        assertEquals(listOf("00001234"),report.cvns)
        assertNull(report.mil)
        assertNull(report.dtcCount)
        assertNull(report.kmSinceClear)
        assertNull(report.kmWithMil)
        assertNull(report.minutesSinceClear)
        assertEquals(5,report.warmups)
        assertEquals(3,report.issues.size)
    }

    @Test fun noFreezeFrameRequiresAValidZeroCode() {
        val empty = VehicleObd.freeze(fixture("020000" to "4200007FFFFFFF","020200" to "4202000000"))
        assertNull(empty.code)
        assertTrue(empty.issues.isEmpty())
        for (reply in listOf("4202010000","42020000","420200000000","7F0212","NO DATA")) {
            val failed = VehicleObd.freeze(fixture("020000" to "42000040000000","020200" to reply))
            assertNull(failed.code)
            assertTrue(failed.issues.isNotEmpty())
        }
        assertTrue(VehicleObd.freeze(fixture("020000" to "42000000000000")).issues.isNotEmpty())
    }

    @Test fun freezeFrameUsesFrameZeroAndKeepsPartialData() {
        val frame = VehicleObd.freeze(fixture(
            "020000" to "4200004C380000","020200" to "4202000301",
            "020500" to "42050078","020600" to "42060080","020B00" to "420B0150",
            "020C00" to "420C001770","020D00" to "420D0000"
        ))
        assertEquals("P0301",frame.code)
        assertEquals(listOf("80 °C","0 %","1500 об/мин","0 км/ч"),frame.values.values.toList())
        assertEquals(1,frame.issues.size)
    }

    @Test fun transportFailureAndCancellationStopImmediately() {
        assertThrows(IOException::class.java) { VehicleObd.inspect { throw IOException() } }
        assertThrows(CancellationException::class.java) { VehicleObd.freeze { throw CancellationException() } }
        assertThrows(InterruptedException::class.java) { VehicleObd.identify { throw InterruptedException() } }
    }
}
