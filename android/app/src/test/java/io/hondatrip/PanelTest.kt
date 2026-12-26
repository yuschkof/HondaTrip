package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PanelTest {
    private val decoder = Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())

    private fun frame(w: Int=82, o: Int?=80, rpm: Int=800, idle: Int=800, v: Int=0) = buildMap {
        put("FI_NE",rpm.toString())
        put("FI_TRGIDL",idle.toString())
        put("FI_VSP",v.toString())
        put("FI_ECT",w.toString())
        if (o!=null) put("FI_OILT",o.toString())
    }

    @Test fun warmupStates() {
        val m=ThermalMonitor()
        fun check(expected: Heat,t: Long,data: Map<String,String>) {
            assertEquals(expected,m.accept(data,t).display().state)
        }
        check(Heat.OFF,0,frame(rpm=0))
        check(Heat.COLD,100,frame(25,12,1290,1300))
        check(Heat.GENTLE,200,frame(25,12,1290,1300,10))
        check(Heat.GENTLE,300,frame(45,20,986,980))
        assertTrue(m.accept(frame(48,23,948,936),400).display().message.startsWith("Можно"))
        check(Heat.GENTLE,500,frame(85,60))
        check(Heat.PARTIAL,600,frame(85,62))
        check(Heat.PARTIAL,700,frame())
        check(Heat.PARTIAL,800,frame(o=null))
        val ready=m.accept(frame(),900)
        assertEquals(Heat.READY,ready.display().state)
        assertEquals("VTEC READY",ready.display().state.title)
        assertEquals(Heat.NO_DATA,ready.display(6000).state)
        assertEquals(Heat.READY,Panel(thermal=ready,paused=true).warmup(18000).state)
        check(Heat.READY,1000,frame(78,79))
        check(Heat.PARTIAL,1100,frame(78,75))
        check(Heat.GENTLE,1200,frame(78,55))
        check(Heat.CHECK,1300,frame(106,85))
        check(Heat.CHECK,1400,frame(80,112))
    }

    @Test fun staleWarningsAndRestart() {
        val m=ThermalMonitor()
        m.accept(frame(),0)
        assertEquals(Heat.READY,m.accept(frame(),1000).display().state)
        for (i in 1..5) assertEquals(Heat.READY,m.accept(frame(o=null),i*5000L).display().state)
        assertEquals(Heat.GENTLE,m.accept(frame(o=null),28000).display().state)
        m.accept(frame(),29000)
        assertEquals(Heat.CHECK,m.accept(frame()+("FI_WARN" to "ON"),30000).display().state)
        assertEquals(Heat.CHECK,m.accept(frame()+mapOf("FI_WARN" to "OFF","FI_OPSWR" to "ON"),31000).display().state)
        assertEquals(Heat.PARTIAL,m.accept(frame()+("FI_OPSWR" to "OFF"),40000).display().state)
        assertEquals(Heat.READY,m.accept(frame(),41000).display().state)
        assertEquals(Heat.OFF,m.accept(frame(rpm=0),42000).display().state)
        assertEquals(Heat.GENTLE,m.accept(frame(o=null),43000).display().state)
        assertEquals(Heat.NO_DATA,m.accept(emptyMap(),44000,listOf("FI_ECT")).display().state)
    }

    @Test fun archiveThermalReplay() {
        val m=ThermalMonitor()
        var count=0
        File("build/generated/tripAssets/parking.tsv").forEachLine {
            val a=Archive.parse(it,false)
            m.accept(decoder.decode(a.rx,a.payload).values,a.received.toEpochMilli())
            count++
        }
        assertEquals(68,count)
        val logs=System.getenv("HONDA_LOCAL_CSV") ?: return
        for ((i,path) in logs.split(File.pathSeparator).withIndex()) {
            val monitor=ThermalMonitor()
            var previous: Heat?=null
            var firstMove: Long?=null
            var total=0
            File(path).useLines { lines ->
                lines.drop(1).forEach { line ->
                    val row=line.split(',',limit=14)
                    val t=row[2].toLong()+row[3].toLong()
                    val packet=Elm.parse(row[12].replace("\\r","\r").replace("\\n","\n"),row[6],row[5])
                    assertEquals(row[7],packet.payload)
                    val data=decoder.decode(row[5],row[7],row[6])
                    val w=monitor.accept(data.values,t).display()
                    if (w.state!=previous) {
                        println("trip ${i+1} $t ${w.state} ${w.water}/${w.oil}")
                        previous=w.state
                    }
                    if (w.message.startsWith("Можно") && firstMove==null) firstMove=t
                    total++
                }
            }
            println("trip ${i+1} $total frames, gentle start $firstMove ms")
            assertTrue(total>0)
        }
    }

    @Test fun planPairsAndCoversAllQueries() {
        val queries=obd.keys.toList()+decoder.dids.keys.map { "22$it" }
        val plan=pollPlan(queries,decoder)
        assertEquals(queries.toSet(),plan.toSet())
        assertEquals(82,plan.size)
        assertEquals(4,plan.count { it=="222661" })
        assertTrue(plan.count { it=="222666" } > plan.count { it=="222665" })
        assertTrue(plan.count { it=="222490" } >= plan.count { it=="222666" })
        assertTrue(plan.withIndex().filter { it.value=="222480" }.all { plan[it.index+1]=="222610" })
        assertEquals(listOf("010C"),pollPlan(listOf("010C"),decoder))
        val filtered = Rotation(emptyList(),plan)
        repeat(plan.size) { assertNotEquals("222610",filtered.next(setOf("222610"))) }
    }

    @Test fun backoffAndLimits() {
        assertEquals(80L,Pace.FAST.delay(0))
        assertEquals(5L,Pace.FAST.delay(500))
        assertEquals(30L,Pace.NORMAL.delay(200))
        val c=Cadence(Pace.FAST)
        assertFalse(c.observe(false))
        assertFalse(c.observe(true))
        assertFalse(c.observe(false))
        assertTrue(c.observe(false))
        repeat(30) { c.observe(true) }
        assertEquals(Pace.CALM,c.pace)
        val d=Cadence(Pace.NORMAL)
        d.observe(false)
        assertTrue(d.observe(false))
    }

    @Test fun groupOrderAndCoverage() {
        val names=sensorCatalog(decoder.fields).map { it.field.key }
        assertEquals(252,names.distinct().size)
        val initial=listOf(Block("Питание",keys=listOf("FI_VB","TCM_VBAMT")))+defaults
        val updated=initial.move(0,2)
        assertEquals("Питание",updated[2].title)
        assertEquals("TCM_VBAMT",updated[2].keys.move(0,1).first())
        assertEquals("Питание",initial.first().title)
        assertEquals(defaults,readLayout(null))
    }
}
