package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class VehicleSessionTest {
    private val decoder=Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
    private val commands=mutableListOf<String>()
    private val samples=mutableListOf<Sample>()
    private val session=VehicleSession()
    private val vin="SHHFK20007"+"1".repeat(7)
    private fun hex(s: String)=s.map { it.code.toString(16).uppercase() }.joinToString("")

    private fun runTrip(id: String?,probe: Boolean=false, extra: VehicleTask?=null) {
        val tx=ByteArrayOutputStream()
        val input=object: InputStream() {
            override fun read(): Int=error("bulk")
            override fun read(b: ByteArray,off: Int,len: Int): Int {
                val q=tx.toString("US-ASCII").trim()
                tx.reset()
                commands+=q
                val ecu="18DAF110"
                val reply=when(q) {
                    "010C" -> ecu+"04410C0FA0"
                    "0100" -> ecu+"06410080100000"
                    "ATDPN" -> "A7"
                    "0900" -> if (id!=null) ecu+"06490040000000" else "NO DATA"
                    "0902" -> {
                        val data=hex(checkNotNull(id))
                        ecu+"1014490201"+data.take(6)+"\r"+ecu+"21"+data.substring(6,20)+"\r"+ecu+"22"+data.drop(20)
                    }
                    "0101" -> ecu+"06410181070000"
                    "020000" -> ecu+"0742000040100000"
                    "020200" -> ecu+"054202000301"
                    "020C00" -> ecu+"05420C000FA0"
                    else -> { check(q.startsWith("AT")) { q }; "OK" }
                }
                val buf=(reply+">").toByteArray()
                buf.copyInto(b,off)
                return buf.size
            }
        }
        Wire(input,tx,Closeable {}).use {
            Polling(decoder,id!=null && id!=vin,it,System::currentTimeMillis,{ s-> samples.add(s) },{},
                vehicle=session).run(probe,onReady={
                if (extra!=null) {
                    assertTrue(session.request(extra))
                    assertFalse(session.request(VehicleTask.FREEZE))
                }
            }) { commands.count { q -> q=="010C" }<2 && commands.size<27 }
        }
    }

    @Test fun privateIdentificationAndInspectionNeverReachSamples() {
        runTrip(vin,extra=VehicleTask.INSPECTION)
        assertEquals(listOf("010C","0100","0900","0902","0900","0100","0101","010C"),
            commands.filterNot { it.startsWith("AT") })
        assertEquals("Civic FK2",session.snapshot().identity?.model)
        assertEquals(2007,session.snapshot().identity?.year)
        assertTrue(session.snapshot().report?.mil==true)
        assertEquals(1,session.snapshot().report?.dtcCount)
        assertEquals(listOf("010C","0100","010C"),samples.map { it.request }.filterNot { it.startsWith("AT") })
        assertFalse(samples.toString().contains(hex(vin.take(6))))
        assertFalse(session.snapshot().toString().contains(vin))
        assertFalse(session.busy)
    }

    @Test fun missingVinDoesNotInterruptAndFreezeStaysPrivate() {
        runTrip(null,extra=VehicleTask.FREEZE)
        assertFalse("0902" in commands)
        assertNotNull(session.snapshot().identity?.error)
        assertEquals("P0301",session.snapshot().freeze?.code)
        assertEquals("1000 об/мин",session.snapshot().freeze?.values?.get("Обороты"))
        assertFalse(samples.any { it.request.startsWith("02") })
        assertEquals("010C",commands.last())
    }

    @Test fun anotherVinDisablesManufacturerRequestsEvenOnExtendedCan() {
        runTrip(vin.replace("FK2","ABC"))
        assertNotNull(session.snapshot().identity?.maskedVin)
        assertNull(session.snapshot().identity?.model)
        assertFalse(commands.any { it.startsWith("22") })
    }

    @Test fun adapterProbeSkipsIdentificationAndArbitraryCommandsAreBlocked() {
        runTrip(vin,probe=true)
        assertFalse(commands.any { it.startsWith("09") })
        for (q in listOf("04","14FFFFFF","22F190","0902\r04","010C","020201","03","0902 "))
            assertFalse(q,allowed(q,true,decoder,inspection=true))
        assertFalse(allowed("0902",true,decoder))
    }
}
