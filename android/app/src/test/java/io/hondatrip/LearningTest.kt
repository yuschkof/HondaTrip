package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class LearningTest {
    private val parked=mapOf(
        "FI_VSP" to "0","lever" to "D","TCM_TMGRACT" to "1","FI_ECT" to "75",
        "FI_NE" to "750","TCM_CLTMP" to "249","FI_ACS" to "OFF","TCM_AMTFTBRK" to "ON",
        "TCM_TPLONG" to "9.1","TCM_TPMEDIUM" to "9.2","TCM_TPSHORT" to "9.3"
    )
    private val monitor=LearningMonitor()
    private fun sample(at: Long,values: Map<String,String> = parked,group: String="24D0"): LearningSession {
        monitor.accept(values.mapValues { Meter(it.value,at) },at,listOf(group))
        return monitor.session
    }

    @Test fun onlyFreshCompleteTriples() {
        val values=coefficients.zip(listOf("315","225","270")).toMap().mapValues { Meter(it.value,10) }
        val triple=LearningReadings(values,4009).friction()!!
        assertEquals(810,triple.sum)
        assertEquals(90,triple.spread)
        assertNull(LearningReadings(values,4010).friction())
        for (key in coefficients) {
            assertNull(LearningReadings(values-key,10).friction())
            assertNull(LearningReadings(values+(key to Meter("270",9)),10).friction())
            assertNull(LearningReadings(values+(key to Meter("?",10)),10).friction())
        }
        val outside=LearningReadings(values+(coefficients[0] to Meter("316",10)),10).friction()!!
        assertEquals(811,outside.sum)
        assertEquals(91,outside.spread)
    }

    @Test fun parkedReplayAndEmptyMasksDoNotReuseMissingFields() {
        val assets=File("build/generated/tripAssets")
        val decoder=Decoder(File(assets,"catalog.tsv").inputStream())
        val row=File(assets,"parking.tsv").useLines { lines ->
            Archive.parse(lines.first { "24D3" in it },false)
        }
        val data=decoder.decode(row.rx,row.payload)
        val values=(parked+data.values).mapValues { Meter(it.value,0) }.toMutableMap()
        val triple=LearningReadings(values,0).friction()!!
        assertEquals(810,triple.sum)
        assertEquals(57,triple.spread)
        monitor.accept(values,0,data.groups)
        assertEquals(0L,monitor.session.started)
        val missing=decoder.decode(row.rx,"6224D3"+"00".repeat(36)+"2490"+"00".repeat(36))
        missing.clearMissingLearningFields(values)
        monitor.accept(values,10,missing.groups)
        assertNull(LearningReadings(values,10).friction())
        assertNull(monitor.session.started)
        assertTrue("FI_VSP" in values)
    }

    @Test fun coefficientStepIsObservedIndependentlyOfWindows() {
        fun triple(vararg v: Int)=sample(0,coefficients.zip(v.map { it.toString() }).toMap(),"24D3")
        assertNull(triple(270,270,270).frictionStep)
        assertNull(triple(276,267,270).frictionStep)
        assertEquals(listOf(-3,6,-3),triple(273,273,267).frictionStep)
        assertEquals(listOf(-3,6,-3),triple(273,273,267).frictionStep)
    }

    @Test fun sessionWindowsIncludeBothEdgesAndIgnoreGaps() {
        fun torque(t: Double)=sample(0,mapOf("TCM_TRQACT" to t.toString()),"2480").windows
        for (t in listOf(-40.0,29.99,50.01,79.99,100.01,129.99,150.01)) assertTrue(torque(t).isEmpty())
        assertEquals(setOf(140),torque(150.0))
        assertEquals(setOf(40,140),torque(30.0))
        assertEquals(setOf(40,90,140),torque(80.0))
        for ((i,t) in listOf("50","100","130").withIndex()) {
            val other=LearningMonitor()
            other.accept(mapOf("TCM_TRQACT" to Meter(t,0)),0,listOf("2480"))
            assertEquals(setOf(torqueWindows[i]),other.session.windows)
        }
    }

    @Test fun longTermFreezeRequiresFreshEvidence() {
        fun frozen(temp: String?,board: String?,age: Long=0): Boolean {
            val readings=buildMap {
                if (temp!=null) put("TCM_CLTMP",Meter(temp,0))
                if (board!=null) put("TCM_PCBTMP",Meter(board,0))
            }
            return LearningReadings(readings,age).checks().frozen
        }
        assertFalse(frozen("249","-40"))
        assertFalse(frozen("249","80"))
        assertTrue(frozen("250",null))
        assertTrue(frozen(null,"-41"))
        assertTrue(frozen("249","81"))
        assertFalse(frozen("300","81",4000))
    }

    @Test fun fiveMinutesUseSampleTimeAndRememberTransientChanges() {
        assertEquals(300000L,sample(0).remaining(0))
        for (t in 1000L..299000L step 1000) {
            sample(t,if (t==5000L) parked+("TCM_TPSHORT" to "9.31") else parked)
        }
        assertEquals(1L,monitor.session.remaining(299999))
        assertEquals(0L,sample(300000).remaining(300000))
        assertEquals(mapOf("TCM_TPSHORT" to true,"TCM_TPLONG" to false,"TCM_TPMEDIUM" to false),
            monitor.session.changed)
        assertEquals(0L,sample(301000).remaining(301000))
        val moving=sample(301100,parked+("FI_VSP" to "0.1"))
        assertNull(moving.started)
        assertTrue(moving.changed.isEmpty())
        assertEquals(300000L,sample(301200).remaining(301200))
    }

    @Test fun lostConditionsAndMissingSamplesRestartTheClock() {
        for (condition in listOf("lever" to "R","TCM_TMGRACT" to "N","FI_ECT" to "74",
            "FI_ECT" to "106","FI_NE" to "0","TCM_CLTMP" to "250","TCM_PCBTMP" to "81",
            "FI_ACS" to "ON","FI_ACC" to "ON","TCM_AMTFTBRK" to "OFF","speed_kmh" to "1")) {
            sample(0)
            assertNull(condition.first,sample(100,parked+condition).started)
        }
        for (key in listOf("FI_VSP","TCM_TMGRACT","FI_ECT","TCM_CLTMP","FI_ACS","TCM_AMTFTBRK")) {
            sample(0)
            assertNull(key,sample(1,parked-key).started)
        }
        sample(100)
        assertEquals(4100L,sample(4100).started)
        val stale=parked.mapValues { Meter(it.value,6000) }+("FI_VSP" to Meter("0",4100))
        monitor.accept(stale,6000,listOf("2490"))
        assertEquals(8100L,sample(8100).started)
    }

    @Test fun firstLatePointHasNoComparisonAndStalePointsCannotConfirmStability() {
        sample(0,parked-contacts.toSet())
        assertTrue(sample(1000).changed.isEmpty())
        val result=sample(2000,parked+("TCM_TPLONG" to "9.11"))
        assertEquals(false,result.changed["TCM_TPSHORT"])
        val expired=LearningReadings(parked.mapValues { Meter(it.value,2000) },6000)
        assertNull(expired.pointChanged(result,"TCM_TPSHORT"))
        assertEquals(true,expired.pointChanged(result,"TCM_TPLONG"))
    }
}
