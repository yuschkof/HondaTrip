package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class DiagnosticsTest {
    private val assets=File("build/generated/tripAssets")
    private val decoder=Decoder(File(assets,"catalog.tsv").inputStream())

    @Test fun countAddressAndServiceAreMandatory() {
        assertEquals(emptyList<String>(),storedCodes("4300"))
        val packet=Elm.parse("7E8100A430403014123\r7E8218ABCD123000000>", "03","7E8")
        assertEquals(listOf("P0301","C0123","B0ABC","U1123"),storedCodes(packet.payload))
        for (s in listOf("7F0311","","430","43010000","43020001","4300FFFF","4301+001","47010101"))
            assertTrue(s,runCatching { storedCodes(s) }.isFailure)
        assertTrue(runCatching { Elm.parse("7E9024300>","03","7E8") }.isFailure)
        for (honda in listOf(true,false)) {
            assertTrue(allowed("03",honda,decoder))
            for (cmd in listOf("04","0300","14FFFFFF","03\r04","1902FF","03 ")) assertFalse(allowed(cmd,honda,decoder))
        }
    }

    @Test fun oneReadBetweenPollsUsesSameObdSource() {
        val tx=ByteArrayOutputStream()
        val commands=mutableListOf<String>()
        val input=object: InputStream() {
            override fun read(): Int=error("bulk")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val q=tx.toString("US-ASCII").trim()
                tx.reset()
                commands+=q
                val reply=when(q) {
                    "010C" -> "7E804410C0FA0"
                    "0100" -> "7E806410000100000"
                    "ATDPN" -> "A6"
                    "03" -> "7E9024300\r7E80443010301"
                    else -> { check(q.startsWith("AT")); "OK" }
                }
                val buf=(reply+">").toByteArray()
                buf.copyInto(b,off)
                return buf.size
            }
        }
        val samples=mutableListOf<Sample>()
        var pending=true
        Wire(input,tx,Closeable {}).use {
            Polling(decoder,false,it,System::currentTimeMillis,{ s-> samples.add(s) },{},
                takeFaultRequest={ pending.also { pending=false } }).run(false) {
                commands.count { cmd -> cmd=="010C" }<2 && commands.size<20
            }
        }
        assertEquals(listOf("010C","0100","03","010C"),commands.filterNot { it.startsWith("AT") })
        val s=samples.single { it.request=="03" }
        assertEquals("OK",s.status)
        assertEquals("7E8",s.rx)
        assertEquals(listOf("P0301"),storedCodes(s.payload))
    }

    @Test fun catalogsMatchProfileAndKeepSystemsSeparate() {
        assertEquals(decoder.fields.map { it.key }.toSet(),decoder.help.keys)
        assertEquals(30,decoder.help.values.count { it.min!=null || it.max!=null })
        val tp=decoder.help.getValue("TCM_TPLONG")
        assertEquals(7.0,tp.min!!,0.0)
        assertEquals(14.0,tp.max!!,0.0)
        val faults=faultCatalog(File(assets,"faults.tsv").inputStream())
        assertEquals(64,faults.count { it.system=="i-SHIFT" })
        assertEquals(2,faults.count { it.code=="P0919" })
        assertTrue(faults.any { it.system=="ABS NK12" && it.code=="11-13" })
        assertEquals(46,faults.count { it.system=="ABS Bosch" })
        assertTrue(faults.any { it.system=="ABS Bosch" && it.code=="11-01" })
        assertTrue(faults.none { it.system=="ABS Bosch" && it.code=="11-13" })
        assertEquals(faults.size,faults.distinctBy { it.system to it.code }.size)
    }

    @Test fun supplementalValuesAreMaskedAndStayOutOfCsv() {
        fun decode(id:String,values:Map<Int,Int>,mask:String):Map<String,String> {
            val did=decoder.dids.getValue(id)
            val bytes=mask.chunked(2).map { it.toInt(16) }
            val payload="62$id"+(0 until did.size).joinToString("") { "%02X".format(bytes.getOrNull(it) ?: values[it] ?: 0) }
            return decoder.decode(did.rx,payload).values
        }
        val fields=mapOf(18 to 65,22 to 72)
        val v=decode("24D5",fields,"FFFFE000")
        assertEquals("0.65",v["TCM_GRSFTTM12"])
        assertEquals("0.72",v["TCM_GRSFTTM56"])
        assertFalse("TCM_GRSFTTM12" in decoder.columns)
        assertNull(decode("24D5",fields,"FFFF0000")["TCM_GRSFTTM12"])
        val fi=decode("2661",mapOf(46 to 4,52 to 74),"FFFCF1F801FA")
        assertEquals("ON",fi["FI_FANC"])
        assertEquals("37",fi["FI_IEPSLD"])
        val oil=decode("2666",mapOf(6 to 102,7 to 106,8 to 75),"FF0000000000")
        assertEquals("51",oil["FI_LOIL"])
        assertEquals("53",oil["FI_LOILREF"])
        assertEquals("37.5",oil["FI_LOILLO"])
        val vtec=decode("2612",mapOf(31 to 128,32 to 1,33 to 2),"FFFFC0739080")
        assertEquals("2.509804",vtec["FI_POIL_B"])
        assertEquals("258",vtec["FI_EOP"])
        val status=decode("2660",mapOf(6 to 0x85,22 to 0x04),"FF9FFFC00000")
        assertEquals("ON",status["FI_MILSTAT"])
        assertEquals("5",status["FI_NTRBCD"])
        assertEquals("NG",status["FI_IDLBLC"])
        val off=decode("2660",mapOf(6 to 127,22 to 0xFB),"FF9FFFC00000")
        assertEquals("OFF",off["FI_MILSTAT"])
        assertEquals("127",off["FI_NTRBCD"])
        assertEquals("OK",off["FI_IDLBLC"])
        assertEquals("0",decode("2660",emptyMap(),"FF9FFFC00000")["FI_NTRBCD"])
        assertNull(decode("2660",emptyMap(),"7F9FFFC00000")["FI_NTRBCD"])
        for (key in listOf("FI_LOILLO","FI_POIL_B","FI_IDLBLC","FI_MILSTAT","FI_NTRBCD"))
            assertFalse(key in decoder.columns)
        val history=ShiftHistory()
        history.accept(0,decode("24D5",emptyMap(),"FFFFE000"))
        history.accept(150,v)
        history.accept(220,v)
        assertEquals(listOf(ShiftTime(150,1,0.65),ShiftTime(150,5,0.72)),history.snapshot)
        assertEquals(0.685,medianSeconds(history.snapshot)!!,0.00001)
    }
}
