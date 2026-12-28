package io.hondatrip

import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class LanguageTest {
    private val assets=File("build/generated/tripAssets")
    private fun catalog() = Decoder(File(assets,"catalog.tsv").inputStream(),
        if (english) File(assets,"help-en.tsv").inputStream() else null)

    @After fun restore() { english=false }

    @Test fun engineReadingsUseLocalPrecisionAndThrottleStatus() {
        assertEquals("14,0",measurementValue("FI_VB","14"))
        assertEquals("13,9",measurementValue("FI_VB","13.85"))
        assertEquals("Не готов",measurementValue("FI_IDLBLC","NG"))
        assertEquals("OK",measurementValue("FI_IDLBLC","OK"))
        assertEquals("NG",measurementValue("FI_DEXEC67S1","NG"))
        assertEquals("Замкнутый контур",measurementValue("FI_FSS","CLOSED"))
        english=true
        assertEquals("14.0",measurementValue("FI_VB","14"))
        assertEquals("NG",measurementValue("FI_IDLBLC","NG"))
        assertEquals("OK",measurementValue("FI_IDLBLC","OK"))
    }

    @Test fun endedSessionUsesCurrentLanguage() {
        val finished=Panel(count=42,end=SessionEnd.REPLAY_FINISHED)
        val stopped=Panel(end=SessionEnd.DISCONNECTED)
        english=true
        assertEquals("Disconnected",stopped.displayStatus)
        assertEquals("Replay complete · Replies: 42",finished.displayStatus)
        english=false
        assertEquals("Отключено",stopped.displayStatus)
        assertEquals("Повтор завершён · Ответов: 42",finished.displayStatus)
    }

    @Test fun pausedReplayUsesCurrentLanguageWithoutNewSamples() {
        val panel=Panel(replay=true,ready=true,paused=true,source="shift.tsv",
            rates=mapOf("24D0" to 0.39698, "2610" to null))
        assertEquals("0,397",panel.rate("24D0"))
        assertTrue(panel.displayStatus.startsWith("Манёвры"))
        english=true
        assertEquals("0.397",panel.rate("24D0"))
        assertNull(panel.rate("2610"))
        assertTrue(panel.displayStatus.startsWith("Manoeuvres"))
    }

    @Test fun languageChangeKeepsSensorIdsAndReferenceLimits() {
        val ru=catalog()
        val original=sensorCatalog(ru.fields).associateBy { it.field.key }
        english=true
        val en=catalog()
        assertEquals(ru.columns,en.columns)
        assertEquals(ru.dids,en.dids)
        assertEquals(ru.help.keys,en.help.keys)
        assertEquals(252,en.help.size)
        val russian=Regex("[А-Яа-яЁё]")
        for (sensor in sensorCatalog(en.fields)) {
            val key=sensor.field.key
            val help=en.help.getValue(key)
            assertFalse(key,russian.containsMatchIn(listOf(sensor.title,sensor.unit,sensor.section.title,
                sensor.field.label,help.text).joinToString()))
            assertTrue(key,help.text.isNotBlank())
            assertEquals(key,ru.help[key],help.copy(text=ru.help.getValue(key).text))
        }
        assertEquals("Clutch slip",Sensor(en.fields.first { it.key=="TCM_ECLAMT" }).title)
        assertEquals("Warm",Heat.READY.title)
        assertEquals("Fast",Pace.FAST.title)
        assertEquals("14.2",displayNumber("14.20"))
        english=false
        assertEquals("Прогрет",Heat.READY.title)
        assertEquals("14,2",displayNumber("14.20"))
        assertEquals(original.getValue("TCM_ECLAMT").title,Sensor(catalog().fields.first { it.key=="TCM_ECLAMT" }).title)
    }

    @Test fun englishFaultsUseTheSameCodes() {
        val ru=faultCatalog(File(assets,"faults.tsv").inputStream())
        english=true
        val en=faultCatalog(File(assets,"faults-en.tsv").inputStream())
        assertEquals(2267,en.size)
        // Compare the original system keys before faultCatalog localises Instruments and Climate.
        fun keys(name: String)=File(assets,name).readLines().map { it.substringBeforeLast('\t') }
        assertEquals(keys("faults.tsv"),keys("faults-en.tsv"))
        for (code in listOf("C1545","P19F1","P19F8")) {
            val russian=ru.single { it.system=="i-SHIFT" && it.code==code }
            val translated=en.single { it.system=="i-SHIFT" && it.code==code }
            assertTrue(code,russian.title.isNotBlank() && russian.title!=translated.title)
        }
        assertTrue(en.all { it.title.isNotBlank() && !Regex("[А-Яа-яЁё]").containsMatchIn(it.system+it.title) })
        assertTrue(en.any { it.system=="Instruments" && it.code=="B1155" })
        assertEquals("Unconfirmed • Mask 2490", statusText("Не подтверждено • Маска 2490"))
        assertEquals("TIMEOUT",statusText("TIMEOUT"))
    }

    @Test fun failSafeHintsFollowSystemAndLanguage() {
        val checks=mapOf(
            "P0504" to ("ручной режим M" to "manual mode M"),
            "P0780" to ("Более 3" to "More than 3"),
            "P0810" to ("0,50 мм" to "0.50 mm"),
            "P0909" to ("15,5–21,0 мм" to "15.5–21.0 mm"),
            "P19FB" to ("не заблокирован" to "starter remains enabled"),
            "P19FC" to ("блокирует стартёр" to "blocks the starter"),
            "P19FD" to ("упоры вилок" to "fork end positions"),
            "P2785" to ("6-я передача" to "6th gear"),
            "P2786" to ("удерживает текущую передачу" to "holds the current gear"),
            "U1403" to ("при торможении" to "during braking"),
            "U1404" to ("при торможении" to "during braking"),
            "U0103" to ("в N ниже 5 км/ч" to "to N below 5 km/h"),
            "U0404" to ("в N ниже 5 км/ч" to "to N below 5 km/h")
        )
        val faults=faultCatalog(File(assets,"faults.tsv").inputStream())
        fun hint(code: String)=Ui.faultHint(faults.single { it.system=="i-SHIFT" && it.code==code }).orEmpty()
        for (en in listOf(false,true)) {
            english=en
            for ((code,words) in checks) {
                assertTrue(code,hint(code).contains(if (en) words.second else words.first))
                assertNull(Ui.faultHint(Fault("OBD-II",code,"")))
            }
            for (code in listOf("P19FF","P19FE","P19E7","P0919","P19E6","P2787")) assertTrue(code,hint(code).isNotBlank())
            for (limit in listOf(165,195,103,118)) assertTrue(hint("P2785").contains("$limit °C"))
            for (limit in listOf(3000,2000)) assertTrue(hint("P2786").contains("$limit "+if (en) "W" else "Вт"))
            assertTrue(hint("P0810").contains("TCM_VBAMT"))
            assertTrue(hint("U0404").contains("A/M"))
            assertTrue(hint("U0103").contains(if (en) "above 5 km/h" else "выше 5 км/ч"))
            assertNull(Ui.faultHint(Fault("i-SHIFT","P0000","")))
        }
    }

    @Test fun passiveCanLabelsOnlyMatchExactStandardIds() {
        val ids=listOf("0D0","13A","164","17C","19E","1A0","1A2","324")
        for (en in listOf(false,true)) {
            english=en
            val words=if (en) listOf("wheel speeds","idle","body","RPM","torque","paddles","cluster","coolant")
                else listOf("колёс","холостой ход","кузов","обороты","момент","лепестки","приборы","ОЖ")
            for ((id,word) in ids.zip(words)) {
                val text=canIdText(id,42)
                assertTrue(text,text.startsWith("$id ×42 · ") && text.contains(word))
            }
            assertEquals("123 ×7",canIdText("123",7))
            assertEquals("0000017C ×9",canIdText("0000017C",9))
        }
    }
}
