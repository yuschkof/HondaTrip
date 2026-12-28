package io.hondatrip

import java.io.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PriorityTest {
    private val assets=File("build/generated/tripAssets")
    private val decoder=Decoder(File(assets,"catalog.tsv").inputStream())
    private val all=obd.keys.toList()+decoder.dids.keys.map { "22$it" }
    private val fast=listOf("222490","2224D0","222480","222610","222612","222611")

    @Test fun priorityCoverage() {
        assertEquals(Priority.DAILY,Priority.from("unknown"))
        for (priority in Priority.entries) {
            val plan=pollPlan(all,decoder,priority)
            assertEquals(all.toSet(),plan.toSet())
            assertTrue(plan.all { allowed(it,true,decoder) })
            assertEquals(obd.keys.toList(),pollPlan(obd.keys.toList(),decoder,priority))
            val count=plan.groupingBy { it }.eachCount()
            when (priority) {
                Priority.DAILY -> assertEquals(82,plan.size)
                Priority.SHIFT -> assertEquals(listOf(24,24,24,8,8,8),fast.map { count[it] })
                Priority.ENGINE -> assertEquals(listOf(8,8,8,24,24,24),fast.map { count[it] })
                Priority.BOTH -> {
                    assertEquals(List(6){28},fast.map { count[it] })
                    assertEquals(7,count["222666"])
                    assertEquals(7,count["222661"])
                    assertEquals(28,plan.windowed(6).count { it==fast })
                    val remaining=all.filterNot { it.startsWith("2224") }
                    assertEquals(remaining.toSet(),pollPlan(remaining,decoder,priority).toSet())
                }
            }
        }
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
