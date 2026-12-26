package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.time.Instant
import java.nio.file.Files

class CoreTest {
    private val dir = File("build/generated/tripAssets")
    private val decoder = Decoder(File(dir,"catalog.tsv").inputStream())
    private fun archive(name: String) = File(dir,"$name.tsv").readLines().map { Archive.parse(it,false) }

    @Test fun allColumns() {
        val csv = File("../../Trips/Honda-20261226-123509-254.csv").readLines()
        val cols = csv.first().split(',')
        val seen = mutableSetOf<String>()
        var count = 0
        for (line in csv.drop(1)) {
            val c = line.split(',')
            val rx = if (c[5]=="iSHIFT") "18DAF11E" else "18DAF110"
            val data = decoder.decode(rx,c[7])
            for (field in decoder.fields) {
                val key = field.key
                val a = c[cols.indexOf(key)]
                val b = data.values[key].orEmpty()
                if (a.toDoubleOrNull()!=null && key!="FI_MFCYL") {
                    assertEquals(key,a.toDouble(),b.toDouble(),if (key in obd.values.map { it.key }) 0.00006 else 0.0000011)
                } else assertEquals(key,a,b)
                if (a!="" && field.group in decoder.dids) { seen+=key; count++ }
            }
        }
        assertEquals(241,seen.size)
        assertEquals(2496,count)
    }

    @Test fun episodes() {
        val park = archive("parking").map { decoder.decode(it.rx,it.payload).values }
        assertTrue(park.any { it["TCM_VBAMT"]=="11.67" && it["TCM_CLTPOSRQ"]=="3.24" && it["TCM_CLTPOSACT"]=="9.1" })
        val shifts = archive("shift").mapNotNull { decoder.decode(it.rx,it.payload).values["lever"] }
        assertEquals(89,shifts.size)
        assertEquals("DRDRDR",shifts.filterIndexed { i,x -> x!="N" && shifts.getOrNull(i-1)!=x }.joinToString(""))
        val sample = File("../../replay/iShift-20261226-121611.jsonl").useLines { lines ->
            lines.first { "08:29:52.826" in Instant.ofEpochMilli(it.substringAfter("\"us\":").substringBefore(',').toLong()/1000).toString() && "18DAF11E" in it }
        }
        val raw = sample.substringAfter("\"payload\":\"").substringBefore('"')
        assertEquals("-11.8",decoder.decode("18DAF11E",raw).values["TCM_TRQACT"])
        val empty = "622480"+"00".repeat(36)
        assertTrue(decoder.decode("18DAF11E",empty).values.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { decoder.decode("18DAF11E",empty,"222480") }
        assertFalse(rpmMatches(680.0,700.0,1500.0))
    }

    @Test fun elm() {
        val payload = archive("parking").first().payload.take(78)
        val frames = listOf("1027"+payload.drop(0).take(12))+
            payload.drop(12).chunked(14).mapIndexed { i,s -> "2${i+1}"+s.padEnd(14,'0') }
        val raw = "22 24 80\r\n"+frames.joinToString("\r") { "18 DA F1 1E "+it.chunked(2).joinToString(" ") }+"\r>"
        val p = Elm.parse(raw,"222480","18DAF11E")
        assertEquals(payload,p.payload)
        decoder.decode(p.rx,p.payload,"222480")
        for (s in listOf(raw.replace("21 ","22 "),raw.substringBeforeLast("18 DA")+">",raw.dropLast(1),
            "NO DATA>","STOPPED>","BUFFER FULL>","?>","CAN ERROR>")) {
            assertThrows(RuntimeException::class.java) { Elm.parse(s,"222480",p.rx) }
        }
        assertThrows(RuntimeException::class.java) { Elm.parse(raw,"222480","18DAF110") }
        assertThrows(RuntimeException::class.java) { decoder.decode(p.rx,p.payload,"222490") }
        assertThrows(RuntimeException::class.java) { decoder.decode(p.rx,"7F2231","222480") }
        assertEquals("410C0A70",Elm.parse("010C\rSEARCHING...\r7E8 04 41 0C 0A 70 00 00 00\r>","010C").payload)
        assertTrue("010C" in supported("410000100000"))
    }

    @Test fun wireReconnect() {
        repeat(2) {
            val input = object : ByteArrayInputStream("OK\r>OK\r>".toByteArray()) {
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b,off,1)
            }
            val out = ByteArrayOutputStream()
            Wire(input,out,Closeable {}).use { w ->
                assertEquals("OK\r>",w.command("ATE0",1000))
                assertEquals("OK\r>",w.command("ATH1",1000))
                assertThrows(IOException::class.java) { w.deadline(10) { Thread.sleep(100) } }
            }
        }
    }

    @Test fun plan() {
        val plan = Rotation(listOf("2480","24D0","2490"),decoder.dids.keys.drop(3))
        val queries = List(200) { plan.next(setOf("266F")) }
        assertFalse("266F" in queries)
        assertTrue(queries.count { it=="2480" } > queries.count { it=="2660" })
        assertTrue("2670" in queries)
        for (q in listOf("04","2E2480","22F190","010C0D","222480\r04")) assertFalse(allowed(q,true,decoder))
        assertFalse(allowed("222480",false,decoder))
    }

    @Test fun switchEcusAndReconnect() {
        val payloads = mutableMapOf<String,String>()
        for (a in archive("parking")) {
            if (!a.payload.startsWith("62")) continue
            var s = a.payload.drop(2)
            while (s.isNotEmpty()) {
                val id = s.take(4)
                val n = 4+decoder.dids.getValue(id).size*2
                payloads.putIfAbsent(id,"62"+s.take(n))
                s = s.drop(n)
            }
        }
        repeat(2) {
            val commands = mutableListOf<String>()
            val responses = mutableListOf<Sample>()
            val output = ByteArrayOutputStream()
            val input = object : InputStream() {
                override fun read(): Int = error("Use bulk read")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val cmd = output.toString().trim()
                    output.reset()
                    commands += cmd
                    val result = when(cmd) {
                        "ATZ" -> "ELM327 v1.5"
                        "ATDPN" -> "A7"
                        "0100" -> "18DAF11006410000100000"
                        "010C" -> "18DAF11004410C0C50"
                        "222663" -> "NO DATA"
                        else -> if (cmd.startsWith("AT")) "OK" else {
                            val id=cmd.drop(2)
                            val rx=decoder.dids.getValue(id).rx
                            val data=payloads.getValue(id)
                            val header="10"+(data.length/2).toString(16)
                            val lines=listOf(header+data.take(12))+data.drop(12).chunked(14).mapIndexed { i,v -> "2${i+1}"+v }
                            lines.joinToString("\r") { rx+it }
                        }
                    }
                    val bytes = (result+"\r>").toByteArray()
                    bytes.copyInto(b,off)
                    return bytes.size
                }
            }
            Wire(input,output,Closeable {}).use {
                Polling(decoder,true,it,System::currentTimeMillis,{ s -> responses+=s },{}).run(true) { true }
            }
            assertEquals(listOf("010C","0100","010C","2224D0","222480","222490","222610","222663"),
                commands.filterNot { it.startsWith("AT") })
            assertEquals(listOf("ATSHDA10F1","ATSHDA1EF1","ATSHDA10F1"),commands.filter { it.startsWith("ATSH") })
            assertTrue(responses.last().status.contains("NODATA"))
            assertEquals(6,responses.count { it.data!=null })
        }
    }

    @Test fun migrateTrip() {
        val tmp = Files.createTempDirectory("migration").toFile()
        try {
            val a = archive("parking").first()
            val journal = Journal(tmp,"FK2",decoder.profile,decoder.columns,0)
            journal.append(Sample(a.sent,a.received,10,25,"",a.rx,"",a.payload,"OK","OK",decoder.decode(a.rx,a.payload)))
            journal.finish()
            val original = tmp.listFiles()!!.single().readBytes()
            fun load(name: String, bytes: ByteArray = original) = importTrip(tmp,name,bytes.inputStream(),decoder)
            assertTrue(load("FK2-old.csv"))
            assertFalse(load("renamed.csv"))
            assertTrue(load("Replay-old.csv"))
            assertThrows(IllegalArgumentException::class.java) { load("broken.csv","other".toByteArray()) }
            assertThrows(IllegalArgumentException::class.java) { load("bad.csv",original + ByteArray(270000)) }
            val files = tmp.listFiles()!!
            assertEquals(3,files.size)
            assertTrue(files.all { it.readBytes().contentEquals(original) })
            assertTrue(files.any { it.name.startsWith("Replay-import-") })
            assertTrue(files.any { it.name.startsWith("FK2-import-") })
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun export() {
        val tmp = Files.createTempDirectory("trip").toFile()
        val j = Journal(tmp,"Replay",decoder.profile,decoder.columns,5)
        for (a in archive("parking")) {
            val d = decoder.decode(a.rx,a.payload)
            j.append(Sample(a.sent,a.received,10,25,"",a.rx,"",a.payload,"OK\r\n>","OK",d))
        }
        j.finish()
        val csv = tmp.listFiles()!!.single().readLines()
        assertEquals("",csv[1].split(',')[csv.first().split(',').indexOf("FI_NE")])
        assertEquals(archive("parking").map { it.payload },csv.drop(1).map { Archive.parse(it,true).payload })
        File(tmp,"Trip.part").writeText("a,b\r\n1,2\r\n3")
        Journal.recover(tmp)
        assertEquals("a,b\r\n1,2\r\n",File(tmp,"Trip-recovered.csv").readText())
    }
}
