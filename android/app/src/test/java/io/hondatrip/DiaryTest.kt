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

    @Test fun realHybridRotationAtDifferentRatesKeepsStationaryReadings() {
        val decoder=Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
        val plan=pollPlan(hybridFastQueries+hybridSlowQueries,decoder,Priority.DAILY)
        for (hz in listOf(2.85,5.0,6.2,10.0)) {
            val c=HealthCollector("test","live")
            repeat(14*plan.size) { i ->
                val ms=(i*1000.0/hz).toLong()
                when(val group=plan[i%plan.size].removePrefix("22")) {
                    "2610" -> c.sample(ms,group,"FI_NE" to "675","FI_ECT" to "87","FI_VSP" to "0","FI_ACC" to "OFF","FI_GAIR" to "1.92")
                    "2611" -> c.sample(ms,group,"FI_FSS" to "CLOSED","FI_KLAF" to "1","FI_KLAFAVE" to "0.95")
                    "2612" -> c.sample(ms,group,"FI_APP" to "0","FI_ACTLGEAR" to "Neutral","FI_RELTHW" to "2.5")
                    "2661" -> c.sample(ms,group,"FI_TRGIDL" to "670")
                }
            }
            for(key in listOf("idle.fuel","maf.670","angle.670")) assertTrue("$key at $hz",(c.entry().diary.stats[key]?.count ?: 0)>=5)
        }
    }

    @Test fun dailyMixtureNeedsMotionAndPedalAtHybridCadence() {
        val decoder=Decoder(File("build/generated/tripAssets/catalog.tsv").inputStream())
        val plan=pollPlan(hybridFastQueries+hybridSlowQueries,decoder,Priority.DAILY)
        fun drive(hz: Double,load: Int,pedal: String,speed: Int=60): DiaryData {
            val c=HealthCollector("test","live")
            repeat(14*plan.size) { i ->
                val ms=(i*1000.0/hz).toLong()
                when(val group=plan[i%plan.size].removePrefix("22")) {
                    "2610" -> c.sample(ms,group,"FI_NE" to "2200","FI_ECT" to "87","FI_VSP" to "$speed",
                        "FI_TOUT" to "4","FI_CLV" to "$load")
                    "2611" -> c.sample(ms,group,"FI_FSS" to "CLOSED","FI_KLAF" to "1.02",
                        "FI_KLAFAVE" to "0.95","FI_LAMBDA" to "1")
                    "2612" -> c.sample(ms,group,"FI_APP" to pedal)
                }
            }
            return c.entry().diary
        }
        for(hz in listOf(5.0,6.2,10.0)) {
            for((band,load) in listOf("road" to 35,"load" to 65)) {
                val stats=drive(hz,load,"25").stats
                for(key in listOf("st","lt","fuel","lambda"))
                    assertTrue("$band.$key at $hz",(stats["$band.$key"]?.count ?: 0)>=5)
                assertFalse((if(load<60) "load.fuel" else "road.fuel") in stats)
            }
            assertNull(drive(hz,35,"0").stats["road.fuel"])
            assertNull(drive(hz,65,"25",0).stats["load.fuel"])
        }
    }

    @Test fun delayedPedalMustConfirmMovementBeforeMixtureCounts() {
        fun simulate(end: String): DiaryData {
            val c=HealthCollector("drive","live")
            for(t in 0L..7900L step 500L) {
                c.sample(t,"2610","FI_NE" to "2100","FI_VSP" to "55","FI_TOUT" to "4","FI_CLV" to "30","FI_ECT" to "88")
                if(t==0L || t==4000L) c.sample(t,"2612","FI_APP" to "20")
            }
            c.sample(7800,"2611","FI_FSS" to "CLOSED","FI_KLAF" to "1.0","FI_KLAFAVE" to "1.0")
            if(end=="stop") c.sample(7900,"2610","FI_NE" to "710","FI_VSP" to "0","FI_TOUT" to "2")
            if(end=="miss") c.missed("2612")
            c.sample(if(end=="late") 12000 else 8000,"2612","FI_APP" to if(end=="lift") "0" else "20")
            return c.entry().diary
        }
        assertEquals(1,simulate("ok").stats["road.fuel"]?.count)
        for(end in listOf("stop","miss","lift","late")) assertNull(end,simulate(end).stats["road.fuel"])
    }

    @Test fun delayedRegisterKeepsEachTransitionAndRejectsAmbiguity() {
        val c=HealthCollector("gear","live")
        c.sample(0,"24D5","TCM_GRSFTTM23" to "0.6","TCM_GRSFTTM34" to "0.7")
        listOf(2,3,4,4,4,4,4,4,4).forEachIndexed { i,g ->
            c.sample(i*950L,"2480","TCM_TRQACT" to if(i==1) "85" else "120","TCM_PCBTMP" to "28")
            c.sample(i*950L+10,"2490","actual_code" to g.toString())
        }
        c.sample(8100,"24D5","TCM_GRSFTTM23" to "0.81","TCM_GRSFTTM34" to "0.95")
        assertEquals(0.81,c.entry().diary.stats.getValue("shift23").value,0.001)
        assertEquals(0.95,c.entry().diary.stats.getValue("shift34.high").value,0.001)
        listOf(2,3,2,3).forEachIndexed { i,g -> c.sample(8300+i*500L,"2490","actual_code" to g.toString()) }
        c.sample(10000,"24D5","TCM_GRSFTTM23" to "0.82")
        assertFalse(c.entry().diary.events.last().confirmed)
        c.missed("2490")
        c.sample(10500,"2490","actual_code" to "4")
        c.sample(11000,"24D5","TCM_GRSFTTM34" to "0.83")
        assertFalse(c.entry().diary.events.last().confirmed)
    }

    @Test fun gradualDriftDirectionAndRepair() {
        fun series(f: (Int)->Double)=(1..40).map { i ->
            val v=f(i)
            HealthEntry("id$i",1000L+i,600,"live",minVbAmt=v,diary=DiaryData(revision=DIARY_VERSION,
                stats=mapOf("shift23" to DiaryStat(v,2,v))))
        }
        val m=diaryMetrics.getValue("shift23")
        val slope=m.trend(series { 0.6+it*0.005 })
        assertTrue(slope.gradual)
        assertEquals(DiaryState.REPEATED,slope.state)
        assertEquals(DiaryState.IMPROVED,m.trend(series { if(it>37) 0.6 else 0.8 }).state)
        assertEquals(DiaryState.DIFFERENT,diaryMetrics.getValue("power").trend(series { if(it>37) 14.18 else 13.94 }).state)
        assertEquals(DiaryState.USUAL,m.trend(series { if(it>20) 0.6 else 0.8 },1021L).state)
    }

    private fun shiftTrips(seconds: List<Double>)=seconds.mapIndexed { i,v ->
        val time=1_700_000_000_000L+i*86_400_000L
        HealthEntry("trip-$i",time,600,"live",diary=DiaryData(revision=DIARY_VERSION,
            stats=mapOf("shift23" to DiaryStat(v,3,v)),
            events=listOf(DiaryEvent(time,"shift23",v,temp=30.0,torque=if(i<5) 75.0 else 95.0,volts=14.0,confirmed=true))))
    }

    @Test fun repeatedUsesMedianSpikeUsesLastAndNotificationDoesNotControlBadge() {
        val m=diaryMetrics.getValue("shift23")
        val base=List(9) { .68 }
        val values=base+listOf(.78,.80,.85)
        fun status(data: List<Double>)=DiaryBook(shiftTrips(data)).headline { it.minChange }!!
        val repeat=m.trend(shiftTrips(values))
        assertEquals(DiaryState.REPEATED,repeat.state)
        assertTrue(repeat.usesMedian)
        assertEquals(.80,repeat.current!!,1e-6)
        assertEquals(.12,repeat.delta!!,1e-6)
        assertEquals(.85,repeat.points.last().second,1e-6)
        val spike=m.trend(shiftTrips(base+.85))
        assertEquals(DiaryState.SPIKE,spike.state)
        assertFalse(spike.usesMedian)
        assertEquals(.85,spike.current!!,1e-6)
        assertNull(status(base+.85).notification)
        assertNotNull(status(values).notification)
        assertEquals(DiaryState.REPEATED,status(values+.82).state)
        assertNull(status(values+.82).notification)
        val recovered=status(values+.68)
        assertNull(recovered.state)
        assertNotNull(recovered.notification)
        assertNull(status(values+listOf(.68,.68)).notification)
        val check=DiaryBook(listOf(shiftTrips(listOf(.68)).single().copy(mil=true))).headline { it.minChange }!!
        assertEquals(DiaryState.CHECK,check.state)
        assertNull(check.notification)
    }

    @Test fun anchorContextAndHeadlineUseOriginalFiveOutsideVisibleMonth() {
        val rows=shiftTrips(List(10){.60}+List(50){.76})
        val m=diaryMetrics.getValue("shift23")
        val t=m.trend(rows.lastMonth(),history=rows)
        assertTrue(t.anchored)
        assertEquals(rows.take(5),t.anchorRows)
        assertTrue(shiftContext(m,t).any { "75 → 95" in it.second })
        assertEquals(DiaryState.REPEATED,DiaryBook(rows).headline { it.minChange }!!.state)
    }

    @Test fun afterServiceIsScopedAndPinsUseTheSameFallbacks() {
        val mark=ServiceMark(1700000000000L,"coil",null,"")
        val marks=listOf(mark)
        assertEquals(0L,afterServiceStart(marks,0))
        assertEquals(0L,afterServiceStart(marks,3))
        assertEquals(mark.nextDay(),afterServiceStart(marks,1))
        val stat=DiaryStat(.6,1,.6)
        val rows=listOf(HealthEntry("trip",1000L,60,"live",diary=DiaryData(
            stats=mapOf("maf.710" to stat,"shift23.all" to stat),revision=2)))
        assertEquals("shift23.all",resolvedPins(false,emptyList(),rows).first().key)
        assertTrue(resolvedPins(true,emptyList(),rows).any { it.key=="maf.710" })
        val pins=defaultTiles[0].reversed()
        assertEquals(pins,resolvedPins(false,pins,rows).map { it.key })
    }

    @Test fun deltaUsesVisiblePrecisionWithoutRoundingTheUnderlyingTrend() {
        val t=Trend(emptyList(),base=119.5,current=152.0)
        assertEquals(32.5,t.delta!!,0.0)
        assertEquals(32.0,diaryMetrics.getValue("temp").displayDelta(t)!!,0.0)
        val shift=Trend(emptyList(),base=.675,current=.8)
        val metric=diaryMetrics.getValue("shift23")
        assertEquals(.12,metric.displayDelta(shift)!!,0.0)
        assertEquals("+18%",metric.relative(shift))
    }

    @Test fun upgradeOfMultiPartSessionRequiresAllLinkedFiles() {
        val parts=listOf(DiaryFile("FK2-a.csv",1000,20000),DiaryFile("FK2-b.csv",21000,61000))
        val old=HealthEntry("trip",1000,60,"live",diary=DiaryData(revision=1,files=parts))
        fun next(files: List<DiaryFile>)=old.copy(diary=DiaryData(revision=DIARY_VERSION,files=files))
        assertFalse(canUpgrade(old,next(parts.take(1))))
        assertFalse(canUpgrade(old,next(parts.map { it.copy(name="FK2-other.csv") })))
        assertTrue(canUpgrade(old,next(parts)))
    }

    @Test fun noUpgradeFromShortFragment() {
        val old=HealthEntry("id",10000,600,"live",diary=DiaryData(revision=1))
        val next=old.copy(diary=DiaryData(revision=DIARY_VERSION))
        assertTrue(canUpgrade(old,next))
        assertFalse(canUpgrade(old,next.copy(durationSec=20)))
        assertFalse(canUpgrade(old,next.copy(timeMs=120000L)))
        assertFalse(canUpgrade(next,old))
    }

    @Test fun stableNewLevelDoesNotHideEarlierBaselineAndDriftInsideBandIsNotAnAlert() {
        val m=diaryMetrics.getValue("shift23")
        fun rows(f:(Int)->Double)=(1..60).map { n ->
            val v=f(n)
            HealthEntry("row$n",10000L+n,600,"live",diary=DiaryData(revision=DIARY_VERSION,
                stats=mapOf("shift23" to DiaryStat(v,3,v))))
        }
        val step=rows { if(it<=12) 0.60 else 0.76 }
        val t=m.trend(step.takeLast(15),history=step)
        assertTrue(t.anchored)
        assertEquals(DiaryState.REPEATED,t.state)
        assertEquals(DiaryState.USUAL,m.trend(step.takeLast(15),since=10014L,history=step).state)
        val drift=m.trend(rows { 0.61 + it*0.0007 })
        assertTrue(drift.earlyDrift)
        assertFalse(drift.state.attention)
        assertFalse(diaryMetrics.getValue("voltageDiff").changeState(-0.24,false).attention)
    }

    @Test fun motionBreaksIdleAndMissingVoltageIsNotZero() {
        val c=HealthCollector("mix","live")
        c.sample(0,"2612","FI_APP" to "0","FI_ACTLGEAR" to "Neutral")
        repeat(25) { i ->
            val t=i*500L
            if(i%2==0) c.sample(t,"2612","FI_APP" to "0","FI_ACTLGEAR" to "Neutral")
            if(i==0) c.sample(t,"2480","TCM_NEW" to "750","TCM_VBAMT" to "13.8")
            c.sample(t,"2610","FI_NE" to "750","FI_ACC" to "OFF","FI_VSP" to if(i==12) "12" else "0",
                "FI_GAIR" to "2","FI_ECT" to "85","FI_VB" to "14")
        }
        val s=c.entry().diary.stats
        assertEquals(4,s.getValue("maf").count)
        assertEquals(2,s.getValue("voltageDiff").count)
        assertEquals(0.2,s.getValue("voltageDiff").value,0.001)
        assertTrue(s.getValue("idlePct").value in 90.0..99.99)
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
