package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal fun DiaryMetric.shortTitle()=when(key) {
    "misRate" -> diaryText("Пропуски / ч","Misfires / h")
    "retard.high" -> diaryText("Коррекция ≥ 2000","Retard ≥ 2000")
    "oilMargin" -> diaryText("Запас масла","Oil margin")
    "ga" -> diaryText("Коэф. трения","Friction")
    else -> title
}
internal fun DiaryMetric.relative(t: Trend): String? {
    if (unit=="%" || unit=="°C" || key in listOf("advance","voltageDiff")) return null
    val base=t.base?.let(::displayed) ?: return null
    if(base<=0.0001) return null
    val pct=(displayDelta(t) ?: return null)*100/base
    if(kotlin.math.abs(pct)<1 || kotlin.math.abs(pct)>999) return null
    return (if(pct>0) "+" else "")+numberText(pct,0)+"%"
}
internal fun DiaryMetric.need()=when {
    key.startsWith("shift") -> diaryText("Нужна смена передачи","Shift required")
    key=="ectCruise" -> diaryText("От 60 км/ч после прогрева","Warm, above 60 km/h")
    key=="misRate" -> diaryText("От 5 минут работы","5 min running")
    key.startsWith("retard") -> diaryText("Нужна нагрузка","Load required")
    key.startsWith("oil") -> diaryText("Нет замера ACTIVE","No ACTIVE sample")
    key.endsWith("670") -> diaryText("Нужен ХХ 670","Idle at 670 required")
    key.startsWith("idle") -> diaryText("Нужен прогретый ХХ","Warm idle required")
    else -> DiaryState.EMPTY.label()
}

@Composable internal fun DiaryTile(m: DiaryMetric,rows: List<HealthEntry>,trend: Trend,open: ()->Unit,modifier: Modifier) {
    val last=remember(m,rows) { rows.lastOrNull { m.value(it)!=null } }
    val state=trend.state
    val same=last!=null && last==rows.lastOrNull() && last.id==trend.lastId
    val v=if(same) trend.current else last?.let(m::value)
    val color=if(same) state.tone() else muted
    val showDelta=same && trend.delta!=null && state!=DiaryState.USUAL
    val badge=when {
        !same -> ""
        state==DiaryState.USUAL -> "✓"
        state==DiaryState.LEARNING -> "${trend.points.size}/8"
        state==DiaryState.CHECK -> "!"
        showDelta -> (if(trend.delta!!>0) "↑" else "↓")+" "+(m.relative(trend) ?: "")
        else -> ""
    }
    val caption=when {
        same && trend.earlyDrift -> diaryText("Есть тенденция","Early trend")
        same && m.key=="misRate" && !showDelta && !trend.usesMedian -> diaryText("За поездку · ","This trip · ")+last!!.misfireDelta
        last==null -> m.need()
        last!=rows.lastOrNull() -> diaryDate(last.timeMs).take(8)
        last.diary.partial -> diaryText("Неполная запись","Partial session")
        !m.compatible(last) -> diaryText("Старая запись","Legacy")
        !same -> diaryText("Вне сравнения","Not compared")
        showDelta -> m.format(m.displayDelta(trend),true)
        state==DiaryState.LEARNING && trend.sinceService -> diaryText("После ТО","After service")
        state==DiaryState.LEARNING -> diaryText("Сбор истории","Learning")
        state==DiaryState.USUAL -> diaryText("Как обычно","As usual")
        else -> state.label()
    }
    Surface(modifier=modifier,shape=RoundedCornerShape(18.dp),color=sheet,onClick=open) {
        Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(m.shortTitle(),style=MaterialTheme.typography.labelMedium,color=ink)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append(numberText(v,m.digits))
                    if(v!=null) withStyle(androidx.compose.ui.text.SpanStyle(fontSize=12.sp,color=muted,fontWeight=FontWeight.Medium)) {
                        append(m.format(v).removePrefix(numberText(v,m.digits)))
                    }
                },style=MaterialTheme.typography.titleLarge.copy(fontSize=21.sp,fontFeatureSettings="tnum"),modifier=Modifier.weight(1f))
                if(badge.isNotBlank()) StatusTag(badge.trim(),color)
            }
            DiaryChart(m,rows,trend,true)
            if (same && trend.usesMedian) Text(
                if(state==DiaryState.REPEATED) diaryText("3 подряд · медиана","3 in a row · median")
                else diaryText("Медиана 3 поездок","Median of 3 trips"),
                style=MaterialTheme.typography.labelSmall,color=if(showDelta) color else muted)
            else if(same && state==DiaryState.SPIKE)
                Text(diaryText("Разово · 1 поездка","Once · 1 trip"),style=MaterialTheme.typography.labelSmall,color=color)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(caption,style=MaterialTheme.typography.labelMedium,color=color,modifier=Modifier.weight(1f))
                if(same && trend.base!=null)
                    Text(diaryText("было ","was ")+numberText(trend.base,m.digits),style=MaterialTheme.typography.labelSmall,color=muted)
            }
        }
    }
}

@Composable internal fun StatusTag(text: String,color: Color) {
    Surface(shape=RoundedCornerShape(9.dp),color=color.copy(alpha=.13f).compositeOver(sheet)) {
        Text(text,style=MaterialTheme.typography.labelSmall,color=color,modifier=Modifier.padding(horizontal=6.dp,vertical=3.dp))
    }
}

@Composable internal fun DiaryTabs(tab: Int,count: Int,onTab: (Int)->Unit) {
    val tabs=listOf(diaryText("Обзор","Overview"),"i-SHIFT",Ui.tabEngine,Ui.tabTrips)
    val keys=listOf(3,0,1,2)
    val split=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp/LocalDensity.current.fontScale<370
    val weights=listOf(if(count>0) 1.15f else .9f,.9f,1.25f,1f)
    val dark=paper.luminance()<.45f
    Column(Modifier.fillMaxWidth().background(if(dark) sheet else tint,RoundedCornerShape(16.dp)).padding(4.dp),
        verticalArrangement=Arrangement.spacedBy(2.dp)) {
        for(group in tabs.indices.toList().chunked(if(split) 2 else 4)) {
          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
          for(i in group) {
            val title=tabs[i]
            val selected=tab==keys[i]
            Surface(shape=RoundedCornerShape(12.dp),color=if(!selected) Color.Transparent else if(dark) tint else sheet,
                modifier=Modifier.weight(if(split) 1f else weights[i])
                    .heightIn(min=48.dp).testTag("diary_tab_"+keys[i]).selectable(selected=selected,role=androidx.compose.ui.semantics.Role.Tab,
                    onClick={onTab(keys[i])})) {
                Row(Modifier.padding(horizontal=2.dp,vertical=6.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                    Text(title,color=if(selected) blue else ink,style=MaterialTheme.typography.labelLarge)
                    if(i==0 && count>0) { Spacer(Modifier.width(4.dp)); StatusTag(count.toString(),warnAmber) }
                }
            }
          }
          }
        }
    }
}

@Composable internal fun TileGrid(metrics: List<DiaryMetric>,rows: List<HealthEntry>,trends: Map<String,Trend>,
                                 byNode: List<List<HealthEntry>>?=null,open: (String)->Unit) {
    val width=androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val columns=if (LocalDensity.current.fontScale>1.35f || width/LocalDensity.current.fontScale<310) 1 else 2
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        metrics.chunked(columns).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                for (m in pair) DiaryTile(m,byNode?.get(if(m.engine) 1 else 0) ?: rows,trends.getValue(m.key),{open(m.key)},Modifier.weight(1f))
            }
        }
    }
}

internal fun changesFor(rows: List<HealthEntry>,trends: Map<String,Trend>): List<DiaryMetric> {
    val id=rows.lastOrNull()?.id ?: return emptyList()
    return diaryMetrics.values.filter { m ->
        val t=trends[m.key]
        t!=null && t.lastId==id && t.state.attention
    }.sortedByDescending { trends.getValue(it.key).state }.distinctBy { it.family }
}

internal fun DiaryMetric.changeText(t: Trend): String {
    if(t.base==null) return title+" · "+format(t.current)
    val pct=relative(t)
    val amount=pct ?: format(displayDelta(t),true)
    return when {
        key.startsWith("shift") && t.delta!!>0 -> title+diaryText(" дольше на "," took ")+amount.removePrefix("+")+if(english) " longer" else ""
        else -> "$title · $amount"
    }
}

@Composable internal fun DiaryOverview(rows: List<HealthEntry>,trends: Map<String,Trend>,alerts: List<DiaryMetric>,
                                      marks: List<ServiceMark>,pins: List<DiaryMetric>,period: String,
                                      tab: (Int)->Unit,open: (String)->Unit,byNode: List<List<HealthEntry>>?=null,
                                      history: List<HealthEntry> = rows) {
    val urgent=alerts.filter { trends.getValue(it.key).state!=DiaryState.SPIKE }
    val first=alerts.firstOrNull()
    val hints=diaryMetrics.values.filter { m -> trends.getValue(m.key).let { it.earlyDrift && it.lastId==rows.lastOrNull()?.id } }
    val latest=rows.lastOrNull()
    val usual=trends.values.count { it.state==DiaryState.USUAL && it.lastId==latest?.id }
    val summary=when {
        latest==null -> diaryText("Нет поездок за этот период","No trips in this period")
        latest.diary.partial -> diaryText("Последняя запись неполная","Last trip incomplete")
        urgent.any { trends.getValue(it.key).state==DiaryState.CHECK } -> diaryText("Проверь показания ЭБУ","Check ECU readings")
        urgent.size==1 -> diaryText("Одно устойчивое изменение","One repeated change")
        urgent.isNotEmpty() -> diaryText("Устойчивые изменения · ","Repeated changes · ")+urgent.size
        first!=null -> diaryText("Есть разовое отклонение","Single deviation")
        usual>0 -> diaryText("Без устойчивых сдвигов","No repeated changes")
        else -> diaryText("Собираем историю","Building history")
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Sheet {
            Small(diaryText("СОСТОЯНИЕ АВТОМОБИЛЯ","VEHICLE STATUS")+" · "+period.uppercase(uiLocale))
            Text(summary,style=MaterialTheme.typography.titleLarge,color=if(first!=null) warnAmber else ink)
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                for(i in 0..1) {
                    val issues=alerts.count { it.engine==(i==1) }
                    val eligible=diaryMetrics.values.filter { it.engine==(i==1) }.map { trends.getValue(it.key) }
                    val fresh=eligible.filter { it.lastId!=null && it.lastId==latest?.id }
                    val ok=fresh.count { it.state==DiaryState.USUAL }
                    val better=fresh.count { it.state==DiaryState.IMPROVED }
                    Surface(modifier=Modifier.weight(1f).testTag("diary_summary_$i"),shape=RoundedCornerShape(14.dp),color=tint,onClick={tab(i)}) {
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Small(if(i==0) "i-SHIFT" else diaryText("Двигатель R18A2","Engine R18A2"))
                            Text(when {
                                issues>0 -> diaryText("Изменения · ","Changes · ")+issues
                                better>0 -> diaryText("Улучшения · ","Improved · ")+better
                                ok>0 -> diaryText("Как обычно · ","As usual · ")+ok
                                fresh.isEmpty() -> diaryText("Нет свежих данных","No recent data")
                                else -> diaryText("Сбор истории","Learning")
                            },color=when { issues>0 -> warnAmber; ok>0 || better>0 -> mint; else -> muted },style=MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            if(latest!=null && usual==0 && first==null)
                Small(diaryText("Для сравнения нужны 5 прежних и 3 новые поездки в похожих условиях.","Comparison needs 5 earlier and 3 recent trips in similar conditions."))
        }
        if(first!=null) {
            val t=trends.getValue(first.key)
            Surface(shape=RoundedCornerShape(18.dp),color=sheet,onClick={open(first.key)}) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(diaryText("Требует внимания","Review"),style=MaterialTheme.typography.titleMedium)
                        Text(diaryText("Разбор  ›","Details  ›"),color=blue,style=MaterialTheme.typography.labelLarge)
                    }
                    Text(first.changeText(t),style=MaterialTheme.typography.titleSmall)
                    Small(if(t.anchored) diaryText("Первые 5 → медиана последних 3","First 5 → median of last 3")
                        else if(t.state==DiaryState.REPEATED) diaryText("Повторяется · медиана 3 поездок","Repeated · median of 3 trips")
                        else if(t.state==DiaryState.SPIKE) diaryText("Разово · последняя поездка","Once · last trip")
                        else t.state.label())
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text(first.format(t.current),style=MaterialTheme.typography.headlineSmall)
                        if(t.delta!=null) StatusTag(first.format(first.displayDelta(t),true),t.state.tone())
                        if(t.base!=null) Small(diaryText("было ","was ")+first.format(t.base))
                    }
                    if(t.points.size>=2) {
                        DiaryChart(first,rows,t)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Small(diaryDate(rows.first().timeMs).take(5))
                            Small(diaryText("По поездкам","By trip"))
                            Small(diaryDate(rows.last().timeMs).take(5))
                        }
                    }
                    val context=shiftContext(first,t)
                    if(context.isNotEmpty()) Surface(shape=RoundedCornerShape(12.dp),color=tint) {
                        Column(Modifier.fillMaxWidth().padding(10.dp)) { context.take(3).forEach { (k,v) -> ComparisonLine(k,v) } }
                    }
                }
            }
            if(alerts.size>1) Sheet {
                alerts.drop(1).forEach { m ->
                    val tr=trends.getValue(m.key)
                    DiaryRow(m.changeText(tr),tr.state.label()) {open(m.key)}
                }
            }
        }
        if(hints.isNotEmpty()) Sheet {
            Text(diaryText("В пределах личного диапазона","Within your usual range"),style=MaterialTheme.typography.titleMedium)
            for(m in hints.take(3)) DiaryRow(m.title,diaryText("Постепенно меняется","Gradual change")) {open(m.key)}
        }
        marks.firstOrNull()?.let { mark ->
            val pairs=remember(mark,marks,history) {
                diaryMetrics.values.filter { mark.applies(it) && !it.descriptive }.mapNotNull { m ->
                    val (a,b)=serviceComparison(mark,marks,history,m)
                    if(a.size<3 || b.size<3) null else m to (a.middle() to b.middle())
                }.sortedByDescending { (m,p) -> kotlin.math.abs(p.first-p.second)/m.minChange }
            }
            Sheet {
                DiaryRow(diaryText("После обслуживания","After service"),mark.title()+" · "+diaryDate(mark.time).take(8)) {open("service")}
                if(pairs.isEmpty()) Small(diaryText("Нужно по 3 подходящие поездки до и после работ.","Need 3 eligible trips before and after."))
                pairs.take(2).forEach { (m,p) -> Small(m.title+" · "+m.format(p.first)+" → "+m.format(p.second)) }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick={open("add")},modifier=Modifier.weight(1f)) {Text(diaryText("Отметить ТО","Add service"))}
            OutlinedButton(onClick={open("compare")},enabled=rows.size>1,modifier=Modifier.weight(1f)) {Text(diaryText("Сравнить","Compare"))}
        }
        Text(diaryText("Ключевые показатели","Key readings"),style=MaterialTheme.typography.titleMedium)
        TileGrid(pins,rows,trends,byNode,open)
    }
}
