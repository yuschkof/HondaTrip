package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TripLibraryTest {
    @Test fun bookmarkKeepsPrecisionAndDeduplicatesSameSecond() {
        val a=addMoment(emptyList(),20304L)
        assertSame(a,addMoment(a,20999L))
        assertEquals(listOf(0L,20304L),addMoment(a,0L))
        assertSame(a,addMoment(a,-1L))
    }

    @Test fun windowIncludesBothEdgesAndUsesOnlyRecordedValues() {
        val trace=listOf(2L,50L,10000L,20050L,20051L).map { Point(it,1.0) }
        assertEquals(trace.subList(1,4),slipWindow(trace,10050))
        assertEquals(trace.take(3),slipWindow(trace,0))
        assertTrue(slipWindow(trace,60000).isEmpty())
    }

    @Test fun builtInSlipComesFromSameDecoderAsPanel() {
        val assets=File("build/generated/tripAssets")
        val decoder=Decoder(File(assets,"catalog.tsv").inputStream())
        val file=File(assets,"parking.tsv")
        val trace=mutableListOf<Point>()
        ReplayCursor(false) { file.inputStream() }.use { cursor ->
            shiftMarks(file.inputStream(),false,cursor.start,decoder,slip=trace) { true }
            assertTrue(trace.isNotEmpty())
            val expected=mutableListOf<Point>()
            cursor.advance(cursor.duration,{}) { row ->
                decoder.decode(row.rx,row.payload).values["TCM_ECLAMT"]?.let {
                    expected+=Point(row.received.toEpochMilli()-cursor.start,it.toDouble())
                }
            }
            assertEquals(expected,trace)
        }
    }
}
