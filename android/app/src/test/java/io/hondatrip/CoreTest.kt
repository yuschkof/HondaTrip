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
        val csv = File("../../samples/trips/Honda-20261226-123509-254.csv").readLines()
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
        val sample = File("../../samples/replay/iShift-20261226-121611.jsonl").useLines { lines ->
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

    private fun parkingReplies(): Map<String,String> {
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
        return payloads
    }

    private fun frames(id: String, data: String): String {
        val rx = decoder.dids.getValue(id).rx
        val header = "10"+(data.length/2).toString(16)
        val lines = listOf(header+data.take(12))+data.drop(12).chunked(14).mapIndexed { i,v -> "2${i+1}"+v }
        return lines.joinToString("\r") { rx+it }
    }

    @Test fun switchEcusAndReconnect() {
        val payloads = parkingReplies()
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
                            frames(id,payloads.getValue(id))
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

    // Keep this list independent of the production profile and polling scheduler.
    @Test fun readOnlyWireCommands() {
        val basic = "0100 0104 0105 0106 0107 010B 010C 010D 010E 010F 0110 0111".split(" ").toSet()
        val gearbox = "2480 2481 2490 24D0 24D1 24D2 24D3 24D5".split(" ")
        val engine = "2610 2611 2612 2613 2660 2661 2662 2663 2664 2665 2666 2668 266F 2670".split(" ")
        val setup = "ATZ ATE0 ATL0 ATS0 ATH1 ATCAF1 ATCFC1 ATSP0 ATDPN".split(" ")
        val headers = "ATCP18 ATSHDA10F1 ATCRA18DAF110 ATSHDA1EF1 ATCRA18DAF11E".split(" ")
        val replies = parkingReplies()
        assertEquals(basic,obd.keys+"0100")
        assertEquals((gearbox+engine).toSet(),decoder.dids.keys)
        for (service in 0..255) {
            val prefix = "%02X".format(service)
            if (prefix !in listOf("01","22"))
                for (suffix in listOf("","0C","2480")) assertEquals(prefix+suffix=="03",allowed(prefix+suffix,true,decoder))
        }

        fun simulate(honda: Boolean, protocol: String, rejectHeader: Boolean = false, priority: Priority = Priority.FULL) {
            val extended = protocol in listOf("7","9")
            val physical = honda && extended
            val rx = if (extended) "18DAF110" else "7E8"
            val expected = when {
                !physical || rejectHeader -> basic
                priority == Priority.DAILY -> setOf("0100","010C","2224D1") + hybridFastQueries + hybridSlowQueries
                else -> setOf("0100","010C","0106","0107") + (gearbox+engine).map { "22$it" }
            }
            val adapter = setup.toMutableSet()
            if (physical) adapter.addAll(headers)
            if (rejectHeader) adapter.addAll(listOf("ATD","ATSP$protocol"))
            val seen = mutableSetOf<String>()
            val output = ByteArrayOutputStream()
            var count = 0
            var header = ""
            var filter = ""
            val input = object : InputStream() {
                override fun read(): Int = error("Use bulk read")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val line = output.toString("US-ASCII")
                    output.reset()
                    assertTrue(line.endsWith("\r"))
                    val cmd = line.dropLast(1)
                    assertTrue("Unexpected wire command $cmd",cmd in expected || cmd in adapter)
                    seen += cmd
                    count++
                    val result = when {
                        cmd=="ATDPN" -> "A$protocol"
                        cmd=="ATSHDA1EF1" && rejectHeader -> "?"
                        cmd.startsWith("ATSH") -> { header=cmd; "OK" }
                        cmd.startsWith("ATCRA") -> { filter=cmd; "OK" }
                        cmd in adapter -> "OK"
                        cmd=="0100" -> rx+"064100FFFFFFFF"
                        cmd=="010C" || cmd=="0110" -> rx+"0441"+cmd.takeLast(2)+"0C50"
                        cmd in basic -> rx+"0341"+cmd.takeLast(2)+"20"
                        else -> {
                            val id = cmd.drop(2)
                            val ecu = if (id in gearbox) "1E" else "10"
                            assertEquals("ATSHDA"+ecu+"F1",header)
                            assertEquals("ATCRA18DAF1"+ecu,filter)
                            frames(id,replies.getValue(id))
                        }
                    }
                    val bytes = (result+"\r>").toByteArray()
                    bytes.copyInto(b,off)
                    return bytes.size
                }
            }
            Wire(input,output,Closeable {}).use {
                Polling(decoder,honda,it,System::currentTimeMillis,{},{},Pace.FAST,priority).run(false) {
                    count < 180 && !seen.containsAll(expected)
                }
            }
            assertTrue(seen.containsAll(setup))
            assertEquals(expected,seen-adapter)
            assertEquals(rejectHeader,"ATD" in seen)
            if (rejectHeader) assertTrue("ATSP$protocol" in seen)
        }
        simulate(true,"7",priority=Priority.FULL)
        simulate(true,"7",priority=Priority.DAILY)
        simulate(false,"7")
        simulate(true,"6")
        simulate(true,"9",rejectHeader=true)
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
