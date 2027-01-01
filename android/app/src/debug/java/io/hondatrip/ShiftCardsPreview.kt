package io.hondatrip

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

@Preview(name="Light", widthDp=390, locale="ru", uiMode=Configuration.UI_MODE_NIGHT_NO)
@Preview(name="Dark", widthDp=390, locale="ru", uiMode=Configuration.UI_MODE_NIGHT_YES)
@Preview(name="Large", widthDp=360, heightDp=1220, locale="ru", fontScale=1.3f)
@Composable
fun ShiftCardsPreview() {
    val rows=sampleRows()
    val metrics=defaultTiles[0].map { diaryMetrics.getValue(it) }
    val trends=metrics.associate { it.key to it.trend(rows) }
    TripTheme(Mode.SYSTEM, dynamic=false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                DiaryTabs(0,changesFor(rows,trends).size) {}
                TileGrid(metrics,rows,trends) {}
            }
        }
    }
}

private fun sampleRows(): List<HealthEntry> {
    // Nine baseline trips followed by three slower 2 → 3 shifts.
    val shifts = listOf(.67,.68,.69,.68,.67,.70,.68,.67,.69,.78,.80,.85)
    return shifts.mapIndexed { i, seconds ->
        HealthEntry(
            id="demo-$i", timeMs=1_760_000_000_000L+i*86_400_000L, durationSec=1200, source="live",
            tpLong=9.35+i%4*.01, minVbAmt=13.94+i%3*.03, frGa=101+i%3, maxClTmp=if(i==11) 152.0 else 112.0+i%5*3,
            diary=DiaryData(
                stats=mapOf(
                    "shift23" to DiaryStat(seconds,6,seconds+.03),
                    "slip" to DiaryStat(112.0+i%5,9,120.0)
                ),
                events=listOf(DiaryEvent(1_760_000_000_000L+i*86_400_000L,"shift23",seconds,
                    temp=34.0+i,torque=82.0+i,volts=14.1,confirmed=true)),revision=DIARY_VERSION
            )
        )
    }
}

@Preview(name="AfterService",widthDp=390,locale="ru")
@Composable
fun AfterServicePreview() {
    val rows=sampleRows()
    val since=ServiceMark(rows[5].timeMs,"clutch",null,"").nextDay()
    val metrics=defaultTiles[0].take(2).map { diaryMetrics.getValue(it) }
    TripTheme(Mode.SYSTEM,false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                TileGrid(metrics,rows,metrics.associate { it.key to it.trend(rows,since) }) {}
            }
        }
    }
}

@Preview(name="Overview",widthDp=390,heightDp=880,locale="ru")
@Composable
fun OverviewPreview() {
    val rows=sampleRows()
    val trends=diaryMetrics.values.associate { it.key to it.trend(rows) }
    val alerts=changesFor(rows,trends)
    TripTheme(Mode.SYSTEM,false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                DiaryTabs(3,alerts.size) {}
                DiaryOverview(rows,trends,alerts,emptyList(),resolvedPins(false,emptyList(),rows),"30 дней",{},{})
            }
        }
    }
}

@Preview(name="Comparison",widthDp=390,heightDp=730,locale="ru")
@Composable
fun ComparisonPreview() {
    val rows=sampleRows()
    TripTheme(Mode.SYSTEM,false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                DiaryTrip(rows.last(),rows,false,{_,_->},initialPeer=rows[7].id)
            }
        }
    }
}

@Preview(name="Service",widthDp=390,heightDp=850,locale="ru")
@Composable
fun ServicePreview() {
    val rows=sampleRows()
    val mark=ServiceMark(rows[5].timeMs,"clutch",null,"")
    TripTheme(Mode.SYSTEM,false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                ServiceHistory(listOf(mark),rows,{},{},{_,_->},{})
            }
        }
    }
}

@Preview(name="Detail",widthDp=390,heightDp=1040,locale="ru")
@Composable
fun ShiftDetailPreview() {
    val rows=sampleRows()
    val m=diaryMetrics.getValue("shift23")
    TripTheme(Mode.SYSTEM,false) {
        Surface(color=MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(16.dp)) {
                DiaryDetail(m,rows,emptyList(),m.trend(rows),m.minChange,rows,{},{},{})
            }
        }
    }
}
