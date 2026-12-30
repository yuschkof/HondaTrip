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
        check(Heat.GENTLE,400,frame(48,23,948,936))
        check(Heat.GENTLE,500,frame(85,60))
        check(Heat.PARTIAL,600,frame(85,62))
        check(Heat.PARTIAL,700,frame())
        check(Heat.PARTIAL,800,frame(o=null))
        val ready=m.accept(frame(),900)
        assertEquals(Heat.READY,ready.display().state)
        assertEquals("Прогрет",ready.display().state.title)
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
        assertEquals(Heat.NO_DATA,m.accept(frame(o=null),28000).display().state)
        m.accept(frame(),29000)
        assertEquals(Heat.CHECK,m.accept(frame()+("FI_WARN" to "ON"),30000).display().state)
        assertEquals(Heat.CHECK,m.accept(frame()+mapOf("FI_WARN" to "OFF","FI_OPSWR" to "ON"),31000).display().state)
        assertEquals(Heat.PARTIAL,m.accept(frame()+("FI_OPSWR" to "OFF"),40000).display().state)
        assertEquals(Heat.READY,m.accept(frame(),41000).display().state)
        assertEquals(Heat.OFF,m.accept(frame(rpm=0),42000).display().state)
        assertEquals(Heat.NO_DATA,m.accept(frame(o=null),43000).display().state)
        assertEquals(Heat.NO_DATA,m.accept(emptyMap(),44000,listOf("FI_ECT")).display().state)
    }

    @Test fun idleToDrivingAndRestart() {
        val monitor=ThermalMonitor()
        fun state(t: Long,data: Map<String,String>)=monitor.accept(data,t).display().state
        val stopped=frame(46,0,988,988)
        assertEquals(Heat.COLD,state(0,frame(6,-4,1301,1300)))
        assertEquals(Heat.GENTLE,state(1000,stopped))
        assertEquals(Heat.IDLE,state(2000,stopped))
        assertEquals(Heat.START,state(3000,frame(58,20,787,812,3)))
        assertEquals(Heat.GENTLE,state(4000,frame(71,40,2061,710,66)))
        repeat(2) { assertEquals(Heat.GENTLE,state(5000L+it,stopped)) }
        assertEquals(Heat.OFF,state(6000,frame(rpm=0)))
        repeat(2) { state(7000L+it,stopped) }
        assertEquals(Heat.IDLE,monitor.accept(emptyMap(),8000).display().state)
    }

    @Test fun clutchTrendUsesContinuousSamplesAndTripClock() {
        val points=(0..19).map { Point(it*1000L,49.0+it*25.0/19) }
        val trend=clutchTrend(points,19000)!!
        assertEquals(25,trend.change)
        assertEquals(19000L,trend.duration)
        assertTrue(trend.risingFast)
        assertNull(clutchTrend(points,23000))
        assertNull(clutchTrend(points+Point(24000,90.0),24000))
        val cooling=clutchTrend(points+listOf(Point(24000,90.0),Point(25500,89.0)),25500)!!
        assertEquals(-1,cooling.change)
        assertFalse(cooling.risingFast)
        assertEquals(1500L,cooling.duration)
        assertEquals(20000L,clutchTrend(points+Point(21000,74.0),21000)!!.duration)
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
                    if (w.state==Heat.START && firstMove==null) firstMove=t
                    total++
                }
            }
            println("trip ${i+1} $total frames, gentle start $firstMove ms")
            assertTrue(total>0)
        }
    }

    @Test fun planPairsAndCoversAllQueries() {
        val queries=obd.keys.toList()+decoder.dids.keys.map { "22$it" }
        val hybrid=pollPlan(queries,decoder,Priority.DAILY)
        assertEquals((hybridFastQueries + hybridSlowQueries).toSet(),hybrid.toSet())
        assertTrue(hybrid.withIndex().filter { it.value=="222480" }.all { hybrid[it.index+1]=="222610" })
        assertFalse("010C" in hybrid)
        val full=pollPlan(queries,decoder,Priority.FULL)
        assertEquals(decoder.dids.keys.map { "22$it" }.toSet() + fk2AllowedObdPids,full.toSet())
        assertTrue(full.count { it=="222490" } > full.count { it=="222665" })
        assertTrue(full.withIndex().filter { it.value=="222480" }.all { full[it.index+1]=="222610" })
        assertEquals(listOf("010C"),pollPlan(listOf("010C"),decoder))
        val filtered = Rotation(emptyList(),hybrid)
        repeat(hybrid.size) { assertNotEquals("222610",filtered.next(setOf("222610"))) }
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
