package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class DiaryTest {
    private fun HealthCollector.sample(ms: Long, group: String, vararg pairs: Pair<String,String>) =
        accept(ms, Decoded(listOf(group),mapOf(*pairs)))
    private fun HealthCollector.entry() = build(1)!!

    @Test fun retainedShiftIsNotANewShift() {
        val c=HealthCollector("test","live")
        c.sample(0,"24D5","TCM_GRSFTTM23" to "0.8")
        c.sample(100,"24D5","TCM_GRSFTTM23" to "0.8")
        assertNull(c.entry().shift23)
        c.sample(200,"2480","TCM_PCBTMP" to "2","TCM_TRQACT" to "80")
        c.sample(250,"2490","actual_code" to "2")
        c.sample(500,"2490","actual_code" to "3")
        c.sample(700,"24D5","TCM_GRSFTTM23" to "0.9")
        c.sample(900,"2480","TCM_PCBTMP" to "18")
        val e=c.entry()
        assertEquals(0.9,e.shift23!!,0.001)
        assertEquals(2.0,e.diary.events.single().temp!!,0.01)
        assertTrue(e.diary.events.single().confirmed)
        assertNull(e.diary.stats["shift23"])
        assertEquals(0.9,e.diary.stats["shift23.cold"]!!.value,0.01)
    }

    @Test fun resetsAndInactiveOilDoNotPolluteDiary() {
        val c=HealthCollector("test","csv")
        c.sample(0,"2610","FI_NE" to "700","FI_VSP" to "0","FI_ECT" to "82")
        listOf(4,6,0,1).forEachIndexed { i,v -> c.sample(i*400L,"2663","FI_CMFIRE" to "$v") }
        c.sample(8000,"2666","FI_CNDOLVL" to "ACTIVE","FI_LOIL" to "60","FI_LOILREF" to "50","FI_LOILLO" to "47")
        c.sample(9000,"2666","FI_CNDOLVL" to "INACTIVE","FI_LOIL" to "1","FI_LOILREF" to "41")
        val e=c.entry()
        assertEquals(3,e.misfireDelta)
        assertNull(e.oilIdleMedian)
        assertEquals(50.0,e.oilRef!!,0.0)
        assertEquals(60.0,e.minOilLevel!!,0.0)
        assertFalse(e.hasGearboxData)
        val bytes=ByteArrayOutputStream()
        writeHealthJournal(bytes,listOf(e))
        assertEquals(e,readHealthJournal(bytes.toByteArray().inputStream()).single())
    }
    @Test fun separatesTargetsAndIgnoresOpenLoopAndTransientIdle() {
        val c=HealthCollector("test","live")
        repeat(36) { i ->
            val t=i*500L
            val first=i<18
            c.sample(t,"2661","FI_TRGIDL" to if(first) "670" else "710")
            c.sample(t,"2612","FI_APP" to "0","FI_ACTLGEAR" to "Neutral")
            c.sample(t,"2610","FI_VSP" to "0","FI_ECT" to "82","FI_NE" to "700","FI_ACC" to "OFF",
                "FI_GAIR" to if(first) "1.9" else "2.2")
            c.sample(t,"2611","FI_FSS" to if (i%2==0) "CLOSED" else "OL DRV","FI_KLAF" to "0.95","FI_KLAFAVE" to "0.96")
        }
        val s=c.entry().diary.stats
        assertEquals(1.9,s.getValue("maf.670").value,0.001)
        assertEquals(2.2,s.getValue("maf.710").value,0.001)
        assertEquals(8,s.getValue("idle.fuel").count)
        assertEquals(-8.8,s.getValue("idle.fuel").value,0.01)
    }

    @Test fun compareTripsWithDifferentDurationsAndExcludeIncompleteAndMissing() {
        val m=diaryMetrics.getValue("tp")
        val rows=(0..7).map { HealthEntry("id$it",1000L+it,it*100,"live",tpLong=if(it<5) 9.0 else 9.2,
            diary=DiaryData(revision=1)) }
        assertEquals(DiaryState.REPEATED,m.trend(rows).state)
        assertEquals(DiaryState.LEARNING,m.trend(rows,1001).state)
        assertEquals(DiaryState.LEARNING,m.trend(rows.dropLast(1)+rows.last().copy(tpLong=null)).state)
        assertEquals(DiaryState.LEARNING,m.trend(rows.dropLast(1)+rows.last().copy(diary=DiaryData(partial=true,revision=1))).state)
        assertEquals(DiaryState.SPIKE,m.trend(rows.take(5)+rows.take(2)+rows.last()).state)
        assertEquals(DiaryState.USUAL,m.trend(rows,limit=0.5).state)
    }

    @Test fun readsLegacyAndBacksUpServiceHistory() {
        val old=HealthEntry("live-1",4000L,60,"live",tpLong=9.7)
        val raw=ByteArrayOutputStream()
        writeHealthJournal(raw,listOf(old))
        val legacy=raw.toByteArray().dropLast(27).toByteArray()
        legacy[3]=2
        assertEquals(old,readHealthJournal(legacy.inputStream()).single())
        val book=DiaryBook(listOf(old),listOf(ServiceMark(1000L,"coil",210000,"1+2")))
        val bytes=ByteArrayOutputStream()
        book.backup(bytes)
        assertEquals(book,readDiaryBackup(bytes.toByteArray().inputStream()))
        assertTrue(runCatching { readDiaryBackup(bytes.toByteArray().dropLast(2).toByteArray().inputStream()) }.isFailure)
        assertFalse(validDiaryFile("FK2-../test.csv"))
    }

    @Test fun sameTripUsesRecordingLinkForPartialCsv() {
        val f=DiaryFile("FK2-demo.csv",10000,30000)
        val a=HealthEntry("live-1",5000,120,"live",diary=DiaryData(files=listOf(f),revision=1))
        assertTrue(sameTrip(a,HealthEntry(f.name,10000,20,"csv",diary=DiaryData(files=listOf(f),revision=1))))
        assertFalse(sameTrip(a,HealthEntry("other",300000,60,"live")))
    }

    @Test fun serviceSeparatesOnlyTheRelevantPeriodsAndSkipsTheDayOfWork() {
        val day=86400000L
        val rows=(0..10).map { HealthEntry("id$it",day*(1000+it),600,"live",tpLong=it.toDouble(),
            diary=DiaryData(revision=1)) }
        val marks=listOf(2,5,9).map { ServiceMark(rows[it].timeMs,"clutch",null,"") }
        val tp=diaryMetrics.getValue("tp")
        val (before,after)=serviceComparison(marks[1],marks,rows,tp)
        assertEquals(listOf(3.0,4.0),before)
        assertEquals(listOf(6.0,7.0,8.0),after)
        assertFalse(marks.first().applies(diaryMetrics.getValue("oil")))
        assertEquals(5,tp.trend(rows,marks[1].nextDay()).points.size)
    }

    @Test fun archivedYearKeepsMoreThanFiveThousandSummaries() {
        val rows=(0..5000).map { HealthEntry("id$it",1600000000000L+it*6000000L,300,"live",
            tpLong=9.0,diary=DiaryData(revision=1)) }
        val out=ByteArrayOutputStream()
        DiaryBook(rows).backup(out)
        assertEquals(rows,readDiaryBackup(out.toByteArray().inputStream()).entries)
    }

    @Test fun changePerDistanceNeedsContinuousMeasuredCoverage() {
        val tp=diaryMetrics.getValue("tp")
        val rows=(0..12).map { HealthEntry("id$it",1000L+it,7200,"live",tpLong=if(it<10) 9.0 else 9.2,
            diary=DiaryData(revision=1,stats=mapOf("km" to DiaryStat(125.0,1,125.0),"running" to DiaryStat(7200.0,1,7200.0)))) }
        assertEquals(1125.0,tp.trend(rows).distanceChange(rows)!!.second,0.0001)
        val gap=rows.mapIndexed { i,e -> if(i==6) e.copy(diary=DiaryData()) else e }
        assertNull(tp.trend(gap).distanceChange(gap))
        assertNull(tp.trend(rows.take(8)).distanceChange(rows.take(8)))
    }

    @Test fun aggregateAndColdShiftsAreNeverRepeatedAlerts() {
        for (key in listOf("shift23.all","shift23.cold")) {
            val rows=(1..10).map { HealthEntry("id$it",1000L+it,600,"live",
                diary=DiaryData(revision=1,stats=mapOf(key to DiaryStat(if(it<8) 0.5 else 1.0,1,1.0)))) }
            assertEquals(DiaryState.OBSERVED,diaryMetrics.getValue(key).trend(rows).state)
            val csv=exportHealthCsv(rows).lines()
            assertTrue(csv.first().contains("stat_$key"))
            assertEquals(csv.first().split(",").size,csv[1].split(",").size)
        }
    }

    @Test fun shortTripDoesNotExtrapolateHourlyRatesOrPerTenThousand() {
        val short=HealthEntry("brief",1234L,15,"live",misfireDelta=2,
            diary=DiaryData(revision=1,stats=mapOf("mis" to DiaryStat(2.0,1,2.0),
                "running" to DiaryStat(15.0,1,15.0),"rotations" to DiaryStat(300.0,1,300.0))))
        assertNull(diaryMetrics.getValue("misRate").value(short))
        assertNull(diaryMetrics.getValue("perRev").value(short))
        assertEquals(2.0,diaryMetrics.getValue("mis").value(short)!!,0.01)
        val mark=ServiceMark(1000L,"coil",null,"")
        assertTrue(mark.applies(diaryMetrics.getValue("mis")))
        assertFalse(mark.applies(diaryMetrics.getValue("charging")))
    }

    @Test fun localCsvMatchesDecodedTrip() {
        val paths=System.getenv("HSHIFT_DIARY_TEST_FILES") ?: return
        val decoder=Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
        val entries=paths.split(File.pathSeparator).map { checkNotNull(parseTripHealthCsv(File(it),decoder)) }
        for (entry in entries) {
            assertTrue(entry.durationSec>0)
            assertTrue(entry.diary.groups.isNotEmpty())
            val bytes=ByteArrayOutputStream()
            DiaryBook(listOf(entry)).backup(bytes)
            assertEquals(entry,readDiaryBackup(bytes.toByteArray().inputStream()).entries.single())
            println("Diary: seconds=${entry.durationSec} engine=${entry.maxEct!=null} box=${entry.hasGearboxData} mis=${entry.misfireDelta} " +
                listOf("idle.fuel","maf.670","maf.710","retard").joinToString { "$it=${entry.diary.stats[it]?.value}" })
        }
    }
}
