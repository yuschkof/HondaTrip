package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EquipmentTest {
    @Test fun cancelWordsAreDecimalAndUnknownCombinationsArePreserved() {
        assertEquals("Нет записи",cancellationReason("0"))
        assertEquals("Нет данных",cancellationReason(null))
        for (bad in listOf("-1","65536","0x01","1.5","")) assertEquals("Нет данных",cancellationReason(bad))
        assertEquals("Нажата педаль тормоза",cancellationReason("2"))
        assertEquals("Сработала VSA или ABS",cancellationReason("16"))
        assertEquals("Ошибка блока IHCC",cancellationReason("32768"))
        assertEquals("Неизвестный код 0x0003",cancellationReason("3"))
        assertEquals("Неизвестный код 0xFFFF",cancellationReason("65535"))
        val known=(0..15).map { cancellationReason((1 shl it).toString()) }
        assertEquals(16,known.distinct().size)
        assertFalse(known.any { it.startsWith("Неизвестный") })
    }

    @Test fun historyUsesOneSnapshotAndKeepsMissingPositions() {
        val p=Panel(ready=true,values=mapOf("FI_CCSTATUS0" to Meter("1",900),
            "FI_CCSTATUS1" to Meter("1",900),"FI_CCSTATUS2" to Meter("2",800),
            "FI_CCSTATUS9" to Meter("0",900)))
        val history=p.cruiseHistory(1000)!!
        assertEquals(100L,history.ageMs)
        assertEquals(listOf("1","1",null,null,null,null,null,null,null,"0"),history.slots)
        assertNull(p.copy(seeking=true).cruiseHistory(1000))
        assertNull(p.copy(failures=mapOf("2664" to "NO DATA")).cruiseHistory(1000))
        assertNull(p.copy(values=p.values+("FI_CRMSW" to Meter("ON",1000))).cruiseHistory(1000))
        assertNull(Panel(ready=true).cruiseHistory(1000))
    }

    @Test fun replayClockSurvivesPauseAndLiveSamplesExpire() {
        val p=Panel(ready=true,values=mapOf("FI_VB" to Meter("0",500)))
        fun reading(panel: Panel, time: Long)=panel.equipmentReading("FI_VB","2610",time)
        assertFalse(reading(p,4499)!!.stale)
        assertTrue(reading(p,4500)!!.stale)
        val replay=p.copy(replay=true,paused=true,refreshed=500)
        assertEquals(EquipmentReading("0",0),reading(replay,9999999))
        assertNull(reading(replay.copy(refreshed=400),9999999))
        assertNull(reading(p.copy(ready=false),1000))
        assertNull(reading(p.copy(failures=mapOf("2610" to "NO DATA")),1000))
    }

    @Test fun compressorSummaryRequiresTwoContemporaneousReadings() {
        val on=EquipmentReading("ON",500)
        val off=EquipmentReading("OFF",500)
        assertEquals("Команда на включение",climateStatus(on,on))
        assertEquals("Запрос есть, команды нет",climateStatus(on,off))
        assertEquals("Команда без запроса",climateStatus(off,on))
        assertEquals("Запроса и команды нет",climateStatus(off,off))
        assertEquals("Нет пары сигналов",climateStatus(null,on))
        assertEquals("Разные моменты замера",climateStatus(on,off.copy(ageMs=501)))
        assertEquals("Данные устарели",climateStatus(on,on.copy(ageMs=4000)))
        assertEquals("Состояние неизвестно",climateStatus(on.copy(raw="raw_2"),off))
    }

    @Test fun offlineCatalogReadsAllHistoryWordsAndPressureSensor() {
        val decoder=Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
        fun decode(id: String,mask: String,offset: Int,bytes: String): Map<String,String> {
            val did=decoder.dids.getValue(id)
            val payload=mask.padEnd(offset*2,'0').plus(bytes).padEnd(did.size*2,'0')
            return decoder.decode(did.rx,"62$id$payload").values
        }
        val words=listOf(1,2,2,0,8,16,256,512,32768,65535)
        val hex=words.joinToString("") { it.toString(16).padStart(4,'0').uppercase() }
        val sample=decode("2664","FFFFFC018000",8,hex)
        assertEquals(words.map(Int::toString),List(10) { sample["FI_CCSTATUS$it"] })
        assertNull(decode("2664","FFFFFC018001",8,hex)["FI_CCSTATUS0"])
        val voltage=decode("2613","80E000000000",14,"80").getValue("FI_ACRPS").toDouble()
        assertEquals(128.0*5/255,voltage,0.000001)
    }
}
