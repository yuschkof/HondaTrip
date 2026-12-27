package io.hondatrip

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ReplayTest {
    private val csv = """utc_request,utc_received,elapsed_ms,duration_ms,tx_id,rx_id,request_hex,response_hex,status,profile
2026-01-01T00:00:00Z,2026-01-01T00:00:00Z,0,0,7E0,7E8,010C,410C1000,OK,obd-ii@1
2026-01-01T00:20:00Z,2026-01-01T00:20:00Z,1200000,0,7E0,7E8,010C,410C2000,OK,obd-ii@1
2026-01-01T00:20:00Z,2026-01-01T00:20:00Z,1200000,0,7E0,7E8,010D,410D32,OK,obd-ii@1
2026-01-01T00:30:01Z,2026-01-01T00:30:01Z,1801000,0,7E0,7E8,010C,410C3000,OK,obd-ii@1"""

    @Test fun seekForwardBackAndEnd() {
        val seen=mutableListOf<String>()
        ReplayCursor(true) { csv.byteInputStream() }.use { cursor ->
            fun jump(ms: Long) = cursor.advance(ms,{seen.clear()}) { seen.add(it.payload) }
            assertEquals(1801000L,cursor.duration)
            jump(0)
            assertEquals(listOf("410C1000"),seen)
            jump(1200000)
            assertEquals(listOf("410C1000","410C2000","410D32"),seen)
            jump(1199999)
            assertEquals(listOf("410C1000"),seen)
            jump(1200000)
            jump(1200000)
            assertEquals(3,seen.size)
            jump(cursor.duration)
            assertTrue(cursor.finished)
            assertEquals(4,seen.size)
            jump(0)
            assertFalse(cursor.finished)
            assertEquals(1,seen.size)
        }
    }

    @Test fun builtInSeekMatchesContinuousPlayback() {
        val file=File("build/generated/tripAssets/parking.tsv")
        val expected=file.readLines().map { Archive.parse(it,false) }
        ReplayCursor(false) { file.inputStream() }.use { cursor ->
            val rows=mutableListOf<Archive>()
            for (ms in listOf(17000L,4000L,10000L,cursor.duration,0L)) {
                cursor.advance(ms,{rows.clear()}) { rows.add(it) }
                assertEquals(expected.takeWhile { it.received.toEpochMilli()<=cursor.start+ms },rows)
            }
        }
    }

    @Test fun timeEntry() {
        assertEquals("20:00",replayClock(1200000))
        assertEquals("1:00:03",replayClock(3603000))
        assertEquals(1200000L,parseReplayTime("20:00"))
        assertEquals(3603000L,parseReplayTime("1:00:03"))
        assertNull(parseReplayTime("1:60"))
        assertNull(parseReplayTime("-1:12"))
    }
}
