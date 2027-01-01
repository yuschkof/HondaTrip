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
@Preview(name="Large", widthDp=360, heightDp=1040, locale="ru", fontScale=1.3f)
@Composable
fun ShiftCardsPreview() {
    // Nine baseline trips followed by three slower 2 → 3 shifts.
    val shifts = listOf(.67,.68,.69,.68,.67,.70,.68,.67,.69,.79,.81,.81)
    val rows = shifts.mapIndexed { i, seconds ->
        HealthEntry(
            id="demo-$i", timeMs=1_760_000_000_000L+i*86_400_000L, durationSec=1200, source="live",
            tpLong=9.35+i%4*.01, minVbAmt=13.94+i%3*.03, frGa=101+i%3, maxClTmp=112.0+i%5*3,
            diary=DiaryData(
                stats=mapOf(
                    "shift23" to DiaryStat(seconds,6,seconds+.03),
                    "slip" to DiaryStat(112.0+i%5,9,120.0)
                ),
                revision=DIARY_VERSION
            )
        )
    }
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
