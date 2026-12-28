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
        assertEquals(2264,en.size)
        assertEquals(ru.map { it.code },en.map { it.code })
        assertTrue(en.all { it.title.isNotBlank() && !Regex("[А-Яа-яЁё]").containsMatchIn(it.system+it.title) })
        assertTrue(en.any { it.system=="Instruments" && it.code=="B1155" })
        assertEquals("Unconfirmed • Mask 2490", statusText("Не подтверждено • Маска 2490"))
        assertEquals("TIMEOUT",statusText("TIMEOUT"))
    }
}
