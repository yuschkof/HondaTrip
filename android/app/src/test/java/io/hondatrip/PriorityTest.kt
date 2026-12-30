package io.hondatrip

import java.io.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PriorityTest {
    private val assets=File("build/generated/tripAssets")
    private val decoder=Decoder(File(assets,"catalog.tsv").inputStream())
    private val all=obd.keys.toList()+decoder.dids.keys.map { "22$it" }
    private val duplicateObd = setOf("0104","0105","010B","010C","010D","010E","010F","0110","0111")

    @Test fun priorityCoverage() {
        assertEquals(Priority.DAILY,Priority.from("unknown"))
        assertEquals(Priority.DAILY,Priority.from("BOTH"))
        assertEquals(Priority.FULL,Priority.from("FULL"))
        assertEquals(Priority.CUSTOM,Priority.from("CUSTOM"))
        assertEquals(defaultCustomGroups,decodeCustomGroups(null))
        assertEquals(defaultCustomGroups,decodeCustomGroups("unknown"))
        val customSet = setOf(PollGroup.ISHIFT_CORE, PollGroup.ACTUATORS_24D4)
        assertEquals(customSet, decodeCustomGroups(encodeCustomGroups(customSet)))

        for (priority in Priority.entries) {
            val plan=pollPlan(all,decoder,priority)
            assertTrue(plan.all { allowed(it,true,decoder) })
            assertTrue("Duplicate OBD leaked in $priority", plan.none { it in duplicateObd })
            assertEquals(obd.keys.toList(),pollPlan(obd.keys.toList(),decoder,priority))
            when (priority) {
                Priority.DAILY -> {
                    val expected = (hybridFastQueries + hybridSlowQueries).toSet()
                    assertEquals(expected, plan.toSet())
                    assertEquals(45, plan.size) // 9 laps * (4 fast + 1 slow)
                    assertTrue(plan.withIndex().filter { it.value=="222480" }.all { plan[it.index+1]=="222610" })
                    assertTrue(plan.withIndex().filter { it.value in listOf("2224D5","2224D3") }.all { plan[it.index+1]=="222490" })
                }
                Priority.SHIFT -> {
                    assertEquals((shiftFastQueries + shiftSlowQueries).toSet(), plan.toSet())
                    assertTrue(plan.all { it.startsWith("2224") })
                }
                Priority.ENGINE -> {
                    assertEquals((engineFastQueries + engineSlowQueries).toSet(), plan.toSet())
                    assertTrue(plan.none { it.startsWith("2224") })
                }
                Priority.FULL -> {
                    val expectedFull = decoder.dids.keys.map { "22$it" }.toSet() + fk2AllowedObdPids
                    assertEquals(expectedFull, plan.toSet())
                    assertTrue(plan.withIndex().filter { it.value=="222480" }.all { plan[it.index+1]=="222610" })
                    val remaining=all.filterNot { it.startsWith("2224") }
                    val engOnly = pollPlan(remaining,decoder,priority)
                    assertEquals((remaining.filter { it.startsWith("22") || it in fk2AllowedObdPids }).toSet(), engOnly.toSet())
                }
                Priority.CUSTOM -> {
                    val with24d4 = pollPlan(all + "2224D4", decoder, Priority.CUSTOM, customSet)
                    assertEquals(setOf("222490","2224D0","222480","2224D4"), with24d4.toSet())
                }
            }
        }
        val estShift = estimatePollProfile(Priority.SHIFT)
        val estEngine = estimatePollProfile(Priority.ENGINE)
        val estHybrid = estimatePollProfile(Priority.DAILY)
        val estFull = estimatePollProfile(Priority.FULL)
        assertTrue(estShift.coreHz > estEngine.coreHz)
        assertTrue(estEngine.coreHz > estHybrid.coreHz)
        assertTrue(estHybrid.coreHz > estFull.coreHz)
        assertTrue(estHybrid.syncPair)
    }

    @Test fun onlyTimedSamples() {
        val test=PollTest(500)
        fun emit(t: Long,ok: Boolean,cmd: String="222490") {
            test.accept(Sample(Instant.EPOCH,Instant.EPOCH,t-100,t,"","",cmd,"","","",
                if (ok) Decoded(listOf("2490"),emptyMap()) else null))
        }
        emit(100,true); emit(600,true); emit(800,true,"ATSHDA10F1")
        emit(900,false); emit(1600,true); emit(2100,true); emit(2400,false,"010C")
        assertEquals(listOf(GroupResult("2490",3,1,100,750,1000),GroupResult("010C",0,1,null,null,null)),test.results())
    }

    @Test fun deltaNeedsMatchingFreshReadings() {
        fun result(time: Long, second: Long)=Panel(values=mapOf("TCM_CLTPOSRQ" to Meter("9.22",100),
            "TCM_CLTPOSACT" to Meter("9.04",second))).delta(time)
        val previous=english
        try {
            english=false
            assertEquals("0,18 мм",result(120,100))
            english=true
            assertEquals("0.18 mm",result(120,100))
        } finally {
            english=previous
        }
        assertEquals("—",result(120,105))
        assertEquals("—",result(4100,100))
    }

    @Test fun marksFromArchive() {
        val file=File(assets,"shift.tsv")
        ReplayCursor(false) { file.inputStream() }.use { cursor ->
            val marks=shiftMarks(file.inputStream(),false,cursor.start,decoder) { true }
            assertTrue(marks.isNotEmpty())
            assertTrue(marks.all { it.ms in 0..cursor.duration && it.from!=it.to })
            assertTrue(marks.zipWithNext().all { (a,b) -> a.ms<b.ms })
        }
        assertEquals("N",gear("24"))
        assertEquals("R",gear("16"))
        assertNull(gear("0"))
    }

    @Test fun canMonitorOnlyWithSilentConfirmation() {
        val sent=mutableListOf<String>()
        fun check(silent: Boolean): String {
            sent.clear()
            var reply=byteArrayOf()
            val input=object: InputStream() {
                override fun read(): Int=error("block read expected")
                override fun read(b: ByteArray): Int {
                    reply.copyInto(b)
                    return reply.size
                }
            }
            val output=object: OutputStream() {
                override fun write(b: Int)=error("unexpected output")
                override fun write(b: ByteArray) {
                    val cmd=String(b).trim()
                    sent+=cmd
                    reply=when(cmd) {
                        "ATMA" -> "17c AA BB\r123 01 02\r18 DA F1 10 01 02\rSTOPPED\r>"
                        "ATCSM1" -> if (silent) "OK\r>" else "?\r>"
                        else -> "OK\r>"
                    }.toByteArray()
                }
            }
            return Wire(input,output,Closeable {}).use { listenCan(it,"7",{true},{}) }
        }
        assertThrows(IllegalArgumentException::class.java) { check(false) }
        assertFalse("ATMA" in sent)
        val report=check(true)
        assertTrue(report.contains("кадров 6 · ID 3"))
        assertTrue(report.contains("Civic FK2"))
        assertTrue(report.contains("17C ×2 · PGM-FI"))
        assertTrue(report.endsWith("123 ×2\n18DAF110 ×2"))
        assertFalse(report.contains("AA BB"))
        assertEquals("ATZ ATE0 ATL0 ATH1 ATS1 ATCAF0 ATCFC0 ATTP6 ATCSM1 ATMA ATTP7 ATCSM1 ATMA",sent.joinToString(" "))
    }
}
