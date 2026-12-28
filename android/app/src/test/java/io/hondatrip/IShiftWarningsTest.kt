package io.hondatrip

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class IShiftWarningsTest {
    private val now=5000L
    private fun panel(vararg samples: Pair<String,Meter>)=Panel(values=mapOf(*samples))

    @Test fun highestTemperatureThresholdWins() {
        fun warnings(temp: String)=panel("TCM_CLTMP" to Meter(temp,now)).iShiftWarnings(now)
        assertTrue(warnings("239").isEmpty())
        for ((range,warning) in listOf(240..249 to Ui.hotFade,250..299 to Ui.adaptationPaused,
            300..399 to Ui.clutchOverheat,400..401 to Ui.criticalClutchOverheat)) {
            assertEquals(listOf(warning),warnings(range.first.toString()))
            assertEquals(listOf(warning),warnings(range.last.toString()))
        }
    }

    @Test fun actuatorNeedsSameReplyAndStrictlyOverHalfAMillimetre() {
        fun warnings(actual: String,time: Long=now)=panel("TCM_CLTPOSRQ" to Meter("4.10",now),
            "TCM_CLTPOSACT" to Meter(actual,time)).iShiftWarnings(now)
        assertTrue(warnings("4.60").isEmpty())
        assertTrue(warnings("3.60").isEmpty())
        assertEquals(listOf(Ui.actuatorMismatch),warnings("4.61"))
        assertEquals(listOf(Ui.actuatorMismatch),warnings("3.59"))
        assertTrue(warnings("4.61",now-1).isEmpty())
        assertTrue(warnings("—").isEmpty())
    }

    @Test fun lowSupplyNeedsFreshRunningEngine() {
        val supply="TCM_VBAMT" to Meter("11.99",now)
        val running="TCM_NEW" to Meter("400",now-1)
        assertEquals(listOf(Ui.lowTcmSupply),panel(supply,running).iShiftWarnings(now))
        assertTrue(panel("TCM_VBAMT" to Meter("12.00",now),running).iShiftWarnings(now).isEmpty())
        assertTrue(panel(supply).iShiftWarnings(now).isEmpty())
        for (rpm in listOf("399","0","—"))
            assertTrue(panel(supply,running,"FI_NE" to Meter(rpm,now)).iShiftWarnings(now).isEmpty())
        assertTrue(panel(supply,"ECM_rpm" to Meter("800",now-4000)).iShiftWarnings(now).isEmpty())
    }

    @Test fun dropIsDirectionalAndRequiresCloseSamples() {
        fun warnings(tcm: String,fi: String,gap: Long=0)=panel(
            "TCM_VBAMT" to Meter(tcm,now-500),"FI_VB" to Meter(fi,now-500+gap)).iShiftWarnings(now)
        assertTrue(warnings("12.1","13.1").isEmpty())
        assertTrue(warnings("13.2","12.1").isEmpty())
        for (gap in listOf(-500L,500L)) assertEquals(listOf(Ui.tcmVoltageDrop),warnings("12.09","13.1",gap))
        assertTrue(warnings("12.09","13.1",-501).isEmpty())
        assertTrue(warnings("12.09","—").isEmpty())
        assertTrue(warnings("—","13.1").isEmpty())
    }

    @Test fun warningsExpireWithReadoutsAndFreezeOnPause() {
        val p=panel("TCM_CLTMP" to Meter("400",now),"TCM_CLTPOSRQ" to Meter("4",now),
            "TCM_CLTPOSACT" to Meter("5",now),"TCM_VBAMT" to Meter("11",now),
            "FI_VB" to Meter("13",now),"FI_NE" to Meter("800",now))
        val warnings=p.iShiftWarnings(now+3999)
        assertEquals(listOf(Ui.criticalClutchOverheat,Ui.actuatorMismatch,Ui.lowTcmSupply,Ui.tcmVoltageDrop),warnings)
        assertTrue(p.iShiftWarnings(now+4000).isEmpty())
        assertEquals(warnings,p.copy(replay=true,paused=true,refreshed=now).iShiftWarnings(now+4000))
        assertTrue(p.iShiftWarnings(now-1).isEmpty())
        assertTrue(Panel().iShiftWarnings(now).isEmpty())
        assertTrue(p.copy(values=p.values.mapValues { Meter("—",now) }).iShiftWarnings(now).isEmpty())
    }

    @Test fun builtInReplaysShowOnlyExpectedWarnings() {
        val assets=File("build/generated/tripAssets")
        val decoder=Decoder(File(assets,"catalog.tsv").inputStream())
        assertEquals("%",decoder.fields.single { it.key=="TCM_APSAMT" }.unit)
        fun warnings(file: String): Set<String> {
            val readings=mutableMapOf<String,Meter>()
            val seen=mutableSetOf<String>()
            File(assets,file).forEachLine {
                val row=Archive.parse(it,false)
                val time=row.received.toEpochMilli()
                for ((key,value) in decoder.decode(row.rx,row.payload).values) readings[key]=Meter(value,time)
                seen+=Panel(values=readings).iShiftWarnings(time)
            }
            return seen
        }
        assertEquals(setOf(Ui.actuatorMismatch),warnings("shift.tsv"))
        assertEquals(setOf(Ui.actuatorMismatch,Ui.lowTcmSupply),warnings("parking.tsv"))
    }
}
