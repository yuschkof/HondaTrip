package io.hondatrip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File


internal fun tripSummary(e: HealthEntry)=buildList {
    if(e.diary.partial) add(diaryText("Неполная запись","Partial"))
    if(e.diary.revision==0) add(diaryText("Старый формат","Legacy"))
    e.diary.stats["km"]?.let { add(numberText(it.value,1)+diaryText(" км"," km")) }
    if (e.hasGearboxData) add("i-SHIFT")
    e.maxEct?.let { add("R18A2") }
    diaryMetrics.getValue("mis").value(e)?.let { add(diaryText("Пропуски +","Misfires +")+it.toInt()) }
    if (e.mil==true) add("MIL")
}.joinToString(" · ")

private fun DiaryMetric.method(): String {
    val base=key.substringBefore('.')
    return when {
        key.endsWith(".all") -> diaryText("Все изменения регистра 24D5. Первое значение пропускаем. Совпадающие времена подряд неразличимы.",
            "All register changes after the first observation. Equal consecutive durations cannot be distinguished.")
        key.endsWith(".cold") -> diaryText("Новые значения 24D5 при температуре платы ниже 5 °C.","New 24D5 readings with board temperature below 5 °C.")
        key=="voltageDiff" -> diaryText("Напряжение двигателя минус питание TCM. Сравниваем при работе мотора с интервалом ответов до 0,5 с.","Engine voltage minus TCM supply. Running, readings within 0.5 s.")
        key=="ectCruise" -> diaryText("После прогрева до 80 °C при скорости от 60 км/ч не менее 10 секунд.","After 80 °C, at least 10 s at 60 km/h or above.")
        key.startsWith("sync") -> diaryText("Последнее положение по 24D2. Изменение требует проверки условий обучения.","Latest 24D2 position. Check learning conditions before interpreting changes.")
        key.startsWith("shift") -> {
            val range=when {
                key.endsWith(".light")-> "<70"
                key.endsWith(".high")-> ">110"
                else -> "70–110"
            }
            diaryText("Смена передачи по 2490 и новое время 24D5. Плата от 5 °C, момент при смене передачи $range Н·м. Одинаковые времена подряд неразличимы.",
                "Gear transition and a new 24D5 reading. Board ≥5 °C, torque near the response $range Nm. Equal consecutive times are indistinguishable.")
        }
        base in listOf("idle","angle","angleError","maf","map","advance","inject","rpmError") ->
            diaryText("ОЖ от 80 °C, нейтраль, 0 км/ч, газ отпущен, кондиционер выключен, от 5 с на ХХ. Для смеси нужен замкнутый контур.",
                "Coolant ≥80 °C, neutral, stopped, pedal released, A/C off, at least 5 s at idle. Fuel trim requires closed loop.")
        base=="load" || base=="road" -> diaryText("ОЖ от 80 °C, замкнутый контур, скорость от 10 км/ч, газ нажат. Граница нагрузки 60%.",
            "Coolant ≥80 °C, closed loop, speed ≥10 km/h, pedal pressed. Load split at 60%.")
        base=="knock" || base=="retard" -> diaryText("Пик по всей поездке. Доля ненулевой задержки считается при нагрузке от 60%. Это замеры коррекции, а не число детонаций.",
            "Peak across the trip. Nonzero retard share uses load ≥60%. These are correction readings, not a knock count.")
        key=="misRate" || key=="perRev" -> diaryText("Покрытие оборотов от 80% записи. Для частоты за час нужны хотя бы 5 минут работы, для частоты на 10 тыс. оборотов — минимум 10 тыс. записанных оборотов.",
            "At least 80% RPM coverage. Hourly rate requires 5 minutes running. Rate per 10k requires 10k recorded revolutions.")
        key.startsWith("mis") -> diaryText("Сумма положительных приращений общего счётчика. Перезапуск начинает новое окно. Цилиндры показывают поездки с признаком.",
            "Positive total counter changes. A restart begins a new window. Cylinder counts refer to trips with a signal.")
        key in listOf("oil","oilIdle","oilMargin") -> diaryText("Только ACTIVE. Среднее и порог берутся из одного ответа. Для стоянки нужны свежие скорость 0 и 500–1000 об/мин. Проверяй по щупу.",
            "ACTIVE only. Average and threshold come from one reply. Idle needs fresh zero speed and 500–1000 rpm. Verify on dipstick.")
        key.startsWith("warm") -> diaryText("От первого замера работающего мотора ниже 30 °C до 80 °C. Сравнивай схожие начальные температуры.",
            "From first running reading below 30 °C to 80 °C. Compare similar starting temperatures.")
        key=="slip" -> diaryText("Передачи 2–6 без смены от 2,5 с, запрос совпадает с фактом, момент выше 20 Н·м. Замыкание сцепления отдельно не подтверждено.",
            "Gears 2–6 unchanged for ≥2.5 s, request matches actual gear, torque >20 Nm. Full clutch lock is not independently confirmed.")
        key=="drive" -> diaryText("Абсолютная разница положения привода и команды из одного ответа.","Absolute command/position difference in one response.")
        key=="crankV" -> diaryText("Минимум до первого запуска при 1–499 об/мин. Между ответами напряжение могло быть ниже.","Minimum at 1–499 rpm before first start. Sampling can miss the actual minimum.")
        key=="heatRise" || key=="heatFall" -> diaryText("Медиана скорости изменения температуры за непрерывные минутные интервалы. Нагрев и остывание отдельно.","Median absolute rate over uninterrupted one-minute intervals. Heating and cooling separately.")
        key=="imtOpen" -> diaryText("Число ответов с командой OPEN. Полярность обратной связи требует сверки с HDS.","OPEN command samples. Feedback polarity needs verification.")
        key in listOf("tp","medium","short","ga","sum","spread") ->
            diaryText("Последние данные обучения за поездку. Изменение после адаптации само по себе не говорит об износе.",
                "Last learned readings. A change after relearning does not establish wear.")
        key=="ltft" -> diaryText("Медиана OBD 0107 за поездку. При его отсутствии используется KLAFAVE.","Trip OBD 0107 median, falling back to KLAFAVE.")
        key=="power" || key=="vb" -> diaryText("Минимум при оборотах от 500 об/мин.","Minimum at 500 rpm or higher.")
        key=="mil" || key=="dtc" -> diaryText("Последний ответ 2660. Список ошибок доступен в отдельном скане.","Latest 2660 response. Read codes separately.")
        key=="vtec" -> diaryText("Давление в контуре VTEC при включённом клапане.","VTEC circuit pressure during activation.")
        key.startsWith("engage") -> diaryText("От запроса до подтверждения на стоянке. Точность ограничена опросом.","Request to confirmation while stopped. Limited by sampling.")
        else -> diaryText("Одна точка на поездку. Пропущенные значения не учитываются.","One point per trip. Missing values are excluded.")
    }
}

// Context comes from the same group of shift events used for the selected metric.
internal fun shiftContext(m: DiaryMetric,t: Trend): List<Pair<String,String>> {
    if (!m.key.startsWith("shift") || t.base==null || t.radius==null) return emptyList()
    fun events(e: HealthEntry)=e.diary.events.filter {
        it.key==m.key.substringBefore('.') && it.confirmed && it.temp!=null && it.temp>=5 &&
            it.torque!=null && when {
                m.key.endsWith(".light") -> it.torque<70
                m.key.endsWith(".high") -> it.torque>110
                else -> it.torque in 70.0..110.0
            }
    }
    val old=if(t.anchored) t.anchorRows.map(::events) else t.points.dropLast(3).takeLast(30).map { events(it.first) }
    val recent=t.points.takeLast(3).map { events(it.first) }
    return buildList {
        fun pair(label: String,unit: String,digits: Int,f: (DiaryEvent)->Double?) {
            fun med(group: List<List<DiaryEvent>>)=group.mapNotNull { row ->
                row.mapNotNull(f).takeIf { it.isNotEmpty() }?.middle()
            }
            val a=med(old)
            val b=med(recent)
            if (a.size>=5 && b.size==3) add(label to (numberText(a.middle(),digits)+" → "+numberText(b.middle(),digits)+" "+unit))
        }
        pair(diaryText("Питание TCM","TCM voltage"),diaryText("В","V"),2) { it.volts }
        pair(diaryText("Момент","Torque"),diaryText("Н·м","Nm"),0) { it.torque }
        pair(diaryText("Плата TCM","TCM board"),"°C",0) { it.temp }
        val list=recent.flatten()
        if (list.size>=10) {
            val slow=list.count { it.value>t.base+t.radius }
            add(diaryText("Дольше обычного за 3 поездки","Above band in last 3 trips") to diaryText("$slow из ${list.size}","$slow of ${list.size}"))
        }
    }
}

@Composable internal fun ComparisonLine(label: String,value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Small(label) }
        Text(value,style=MaterialTheme.typography.labelLarge,color=ink)
    }
}

@Composable internal fun DiaryDetail(m: DiaryMetric,rows: List<HealthEntry>,marks: List<ServiceMark>,
                                     trend: Trend,threshold: Double,history: List<HealthEntry>,compare: (HealthEntry)->Unit,setThreshold: (Double)->Unit,
                                     open: (HealthEntry)->Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable { mutableStateOf(numberText(threshold,m.digits)) }
    val readings=remember(m,rows) { rows.filter { m.value(it)!=null } }
    val last=readings.lastOrNull()
    var focus by rememberSaveable { mutableStateOf("") }
    var method by rememberSaveable { mutableStateOf(false) }
    val point=readings.firstOrNull { it.id==focus } ?: last
    val valid=remember(trend) { trend.points.mapTo(hashSetOf()) { it.first.id } }
    val service=marks.firstOrNull { it.applies(m) }
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Sheet {
                StatusTag(when {
                    last!=null && last.id!=trend.lastId -> diaryText("Последний замер вне сравнения","Latest reading excluded")
                    trend.earlyDrift -> diaryText("Тенденция внутри диапазона","Drift within range")
                    trend.gradual -> diaryText("Постепенный сдвиг","Gradual drift")
                    else -> trend.state.label()
                },if(trend.earlyDrift || last?.id!=trend.lastId) muted else trend.state.tone())
                if(last==null) {
                    Text(DiaryState.EMPTY.label(),style=MaterialTheme.typography.titleMedium)
                    Small(when {
                        m.key.startsWith("shift") -> diaryText("Нужны новые замеры этой пары. Посмотри также все изменения 24D5.",
                            "New readings for this pair required. Check all 24D5 changes too.")
                        m.code=="24D1" -> diaryText("Включи группу механики в своём наборе или полный опрос.","Choose the gearbox health group or full polling.")
                        else -> diaryText("Проверь режим опроса и условия ниже.","Check the polling mode and conditions below.")
                    })
                } else {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text(m.format(if(last.id==trend.lastId) trend.current else m.value(last)),style=MaterialTheme.typography.headlineMedium)
                        if(trend.delta!=null && last.id==trend.lastId) {
                            StatusTag(m.format(m.displayDelta(trend),true)+m.relative(trend)?.let { " ($it)" }.orEmpty(),trend.state.tone())
                        }
                    }
                    if(trend.usesMedian && last.id==trend.lastId) {
                        Small(diaryText("Медиана последних 3 подходящих поездок","Median of last 3 eligible trips"))
                        ComparisonLine(diaryText("Последний замер","Latest reading"),m.format(m.value(last)))
                    } else Small(diaryDate(last.timeMs)+" · "+diaryText("последний замер","latest reading"))
                    if(trend.base!=null) {
                        val label=if(trend.anchored) diaryText("От исходной базы","From baseline")
                            else if(trend.state==DiaryState.SPIKE) diaryText("Разовый сдвиг","One-off change")
                            else diaryText("Сравнение","Comparison")
                        Small(label+" · "+m.format(trend.base)+" → "+m.format(trend.current))
                    }
                    if (readings.size>1 && point!=null) {
                        Surface(color=tint,shape=MaterialTheme.shapes.medium) {
                            Row(Modifier.padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable {open(point)}.padding(vertical=10.dp)) {
                                    Text(diaryDate(point.timeMs).take(8)+" · "+m.format(m.value(point)),style=MaterialTheme.typography.titleSmall,color=blue)
                                    Small(if(point.id !in valid) diaryText("Вне сравнения · открыть","Excluded · open") else diaryText("Открыть поездку ›","Open trip ›"))
                                }
                                TextButton(onClick={compare(point)}) { Text(diaryText("Сравнить","Compare")) }
                            }
                        }
                        DiaryChart(m,rows,trend,service=service,selected=point.id,select={focus=it.id})
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Small(diaryDate(rows.first().timeMs).take(8))
                            Small(diaryText("По поездкам","By trip"))
                            Small(diaryDate(rows.last().timeMs).take(8))
                        }
                        if(trend.radius!=null && trend.base!=null)
                            Small(diaryText("Личный диапазон ","Personal range ")+m.format(trend.base-trend.radius)+" – "+m.format(trend.base+trend.radius))
                        if(service!=null && rows.first().timeMs<service.nextDay() && rows.last().timeMs>=service.nextDay())
                            Small(diaryText("Линия ТО · ","Service line · ")+service.title()+" · "+diaryDate(service.time).take(8))
                        Small(diaryText("Проведи по графику, чтобы выбрать поездку.","Slide to select a trip."))
                        if (valid.size<readings.size) Small(diaryText("Пустые кружки вне сравнения.","Hollow points are excluded."))
                    }
                    val guide=when(m.key) {
                        "oil","oilMargin" -> last.oilLow?.let { diaryText("Порог масла из ЭБУ · ","ECU oil threshold · ")+m.format(it) }
                        "neutral" -> diaryText("Ориентир P0909 · 15,5–21,0 мм","P0909 reference · 15.5–21.0 mm")
                        "spread" -> diaryText("Ориентир обучения · до 90","Learning reference · up to 90")
                        "sum" -> diaryText("Ориентир обучения · 810","Learning reference · 810")
                        else -> null
                    }
                    if(guide!=null) Small(guide)
                    last.diary.stats[m.key]?.takeIf { it.count>1 }?.let { s ->
                        Small(diaryText("Замеров: ","Samples: ")+s.count+if (s.count>=10 && !m.key.startsWith("retard")) " · P90 "+m.format(s.p90) else "")
                    }
                }
                if (m.key in shiftKeys || m.key.endsWith(".all")) {
                    val key=m.key.substringBefore(".")
                    val all=rows.sumOf { it.diary.stats["$key.all"]?.count ?: 0 }
                    val cold=rows.sumOf { it.diary.stats["$key.cold"]?.count ?: 0 }
                    Small(diaryText("Изменений регистра: $all · на холодную: $cold","Register changes: $all · cold: $cold"))
                }
            }
        }
        val context=shiftContext(m,trend)
        if (context.isNotEmpty()) item {
            Sheet {
                Text(diaryText("При тех же переключениях","During the same shifts"),style=MaterialTheme.typography.titleMedium)
                for ((label,value) in context) ComparisonLine(label,value)
                Small(diaryText("Показания рядом с ответом ЭБУ. Совпадение не доказывает причину.","Readings near the ECU response. Co-occurrence does not establish cause."))
            }
        }
        if(last!=null) item {
            Sheet {
                Text(diaryText("Данные для сравнения","Comparison coverage"),style=MaterialTheme.typography.titleMedium)
                val count=trend.points.sumOf { it.first.diary.stats[m.key]?.count ?: 1 }
                Small(diaryText("Подошло поездок · ${valid.size} из ${rows.size}   ·   значений $count",
                    "Eligible trips · ${valid.size} of ${rows.size}   ·   $count values"))
                if(!m.descriptive) LinearProgressIndicator(progress={ (valid.size/8f).coerceAtMost(1f) },modifier=Modifier.fillMaxWidth())
                if(trend.state==DiaryState.LEARNING) Small(diaryText("Для личного диапазона нужно 8 поездок.","8 trips needed for a personal range."))
                if(trend.initial!=null && trend.points.size>8) {
                    ComparisonLine(diaryText("Первые 5 поездок","First 5 trips"),m.format(trend.initial))
                    ComparisonLine(diaryText("Скользящая база","Rolling base"),m.format(trend.rolling))
                }
                val longTerm=remember(history,m,service,threshold) { m.trend(history,service?.nextDay() ?: 0,threshold) }
                longTerm.distanceChange(history)?.let { (change,km) ->
                    Small(m.format(change,true)+diaryText(" на 1000 км · записано "," per 1000 km · recorded ")+numberText(km,0)+diaryText(" км"," km"))
                }
            }
        }
        val related=when(m.key) {
            "heat","temp","motor" -> listOf("ambient","idlePct","starts")
            "power","voltageDiff","vb" -> listOf("power","vb","voltageDiff","charging")
            "idle.fuel","road.fuel","load.fuel" -> listOf("idle.fuel","road.fuel","load.fuel","maf.670","maf.710")
            "ectCruise","warmup" -> listOf("startAir","ambient","idlePct")
            else -> emptyList()
        }.filter { it!=m.key && last!=null && diaryMetrics.getValue(it).value(last)!=null }
        if(last!=null && related.isNotEmpty()) item {
            Sheet {
                Text(diaryText("В той же поездке","In the same trip"),style=MaterialTheme.typography.titleMedium)
                for(key in related) {
                    val other=diaryMetrics.getValue(key)
                    DiaryRow(other.title,value=other.format(other.value(last)))
                }
            }
        }
        if(m.key=="mis" || m.key=="misRate") item {
            Sheet {
                Text(diaryText("Поездки с пропусками","Trips with misfires"),style=MaterialTheme.typography.titleMedium)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    for(i in 1..4) {
                        val n=readings.count { i in decodeMisfireCylinders(it.misfireMask) || it.cylCount(i)>0 }
                        Column(horizontalAlignment=Alignment.CenterHorizontally) {
                            Small("№ $i")
                            Text("$n",style=MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                Small(diaryText("Поездок с признаком на холодную: ","Cold misfire trips: ")+readings.count { it.misfireCold })
                val phases=listOf("cold","warming","idle","load","other","unknown")
                val labels=if(english) listOf("Cold","Warming up","Idle","Load","Other","Unknown") else
                    listOf("До 40 °C","Прогрев","Холостой ход","Нагрузка","Другой режим","Режим неизвестен")
                phases.forEachIndexed { i,phase ->
                    val n=readings.sumOf { it.diary.stats["mis.$phase"]?.value?.toInt() ?: 0 }
                    if(n>0) Small(labels[i]+" · +$n")
                }
            }
        }
        if (m.key in setOf("oil","oilMargin","oilIdle","oilNow") && last!=null) item {
            Sheet {
                Small(diaryText("Последний замер ACTIVE","Last ACTIVE sample")+" · "+m.format(last.diary.stats["oilNow"]?.value))
                Small(diaryText("Порог ЭБУ","ECU threshold")+" · "+m.format(last.oilLow))
                Small(diaryText("На стоянке","At idle")+" · "+m.format(last.oilIdleMedian))
                Small(diaryText("Минимум ACTIVE","ACTIVE minimum")+" · "+m.format(last.minOilLevel))
            }
        }
        item {
            Sheet {
                DiaryRow(diaryText("Методика и ЭБУ","Method and ECU")) { method=!method }
                if(method) {
                    Small(m.code)
                    Small(m.method())
                    Small(diaryText("Для сравнения подходят ${valid.size} из ${rows.size} поездок. Минимум замеров: ${m.minSamples}.",
                        "${valid.size} of ${rows.size} trips eligible. Minimum readings: ${m.minSamples}."))
                    service?.let { Small(it.title()+" · "+diaryDate(it.time).take(8)) }
                    if (last!=null) {
                        val source=if(last.source=="csv") "CSV" else diaryText("Сеанс","Live")
                        Small(source+" · "+diaryText("расчёт v","method v")+last.diary.revision)
                    }
                    if (m.descriptive) Small(diaryText("Сводное значение без оценки изменения.","Summary only, no trend judgement."))
                    else {
                        TextButton(onClick={expanded=!expanded}) { Text(diaryText("Настроить сравнение","Comparison settings")) }
                        if (expanded) {
                            Small(diaryText("Сравниваем 3 последние поездки с 5–30 предыдущими после обслуживания. Границы задаёт больший из двух порогов — твой или тройное медианное отклонение. Это личный ориентир.",
                                "Last 3 trips vs 5–30 earlier trips since service. Personal band uses the larger of your threshold and 3 median absolute deviations."))
                            OutlinedTextField(limit,{limit=it.take(12)},singleLine=true,label={Text(diaryText("Мин. изменение","Minimum change")+" · "+m.unit)})
                            val parsed=limit.replace(',','.').toDoubleOrNull()
                            Row {
                                TextButton(enabled=parsed!=null && parsed in 0.00001..100000.0,onClick={setThreshold(parsed!!);expanded=false}) { Text(Ui.done) }
                                TextButton(onClick={limit=numberText(m.minChange,m.digits);setThreshold(m.minChange);expanded=false}) {
                                    Text(diaryText("По умолчанию","Default"))
                                }
                            }
                        }
                    }
                }
            }
        }
        items(readings.asReversed(),key={it.id}) { e ->
            Surface(color=sheet,shape=MaterialTheme.shapes.medium) {
                Box(Modifier.padding(horizontal=14.dp)) {
                    val reason=when {
                        e.id in valid -> tripSummary(e)
                        e.diary.partial -> diaryText("Неполная запись","Partial session")
                        !m.compatible(e) -> diaryText("Старый формат","Legacy")
                        service!=null && e.timeMs<service.nextDay() -> diaryText("До обслуживания или в день работ","Before or on service date")
                        (e.diary.stats[m.key]?.count ?: 1)<m.minSamples -> diaryText("Мало замеров","Too few samples")
                        else -> diaryText("Другие условия","Different conditions")
                    }
                    DiaryRow(diaryDate(e.timeMs),reason,
                        m.format(m.value(e))) {open(e)}
                }
            }
        }
    }
}

@Composable internal fun Difference(m: DiaryMetric,before: Double,after: Double) {
    val diff=after-before
    val t=Trend(emptyList(),base=before,current=after)
    val shown=m.displayDelta(t) ?: return
    if(shown==0.0) return
    val color=if(kotlin.math.abs(diff)<m.minChange || m.descriptive) muted else m.changeState(diff,true).tone()
    val percent=if(kotlin.math.abs(diff)>=m.minChange && !m.descriptive) m.relative(t) else null
    Text(m.format(shown,true)+percent?.let { " ($it)" }.orEmpty(),style=MaterialTheme.typography.labelMedium,color=color)
}

@Composable internal fun DiaryTrip(e: HealthEntry,rows: List<HealthEntry>,active: Boolean,play: (String,Long)->Unit,
                                  compare: Boolean=false,initialPeer: String="") {
    val dir=File(LocalContext.current.filesDir,"trips")
    val d=e.diary
    val files=remember(e) { d.files.filter { validDiaryFile(it.name) && File(dir,it.name).isFile } }
    val options=remember(e,rows) { rows.filter { it.id!=e.id }.reversed() }
    var other by rememberSaveable { mutableStateOf(initialPeer) }
    var choose by rememberSaveable { mutableStateOf(compare && initialPeer.isEmpty() && options.isNotEmpty()) }
    val peer=options.find { it.id==other }
    var show by rememberSaveable { mutableStateOf(false) }
    val events=if (show) d.events else d.events.takeLast(5)
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Sheet {
                if(peer!=null) {
                    val sameDay=dayOf(peer.timeMs)==dayOf(e.timeMs)
                    fun date(row: HealthEntry)=diaryDate(row.timeMs).let { if(sameDay) it.takeLast(5) else it.take(8) }
                    Text(date(peer)+" → "+date(e),style=MaterialTheme.typography.titleLarge)
                    Small(diaryText("Длительность · ","Duration · ")+replayClock(peer.durationSec*1000L)+" → "+replayClock(e.durationSec*1000L))
                } else {
                    Text(e.tripTitle(),style=MaterialTheme.typography.titleMedium)
                    Small(tripSummary(e))
                }
                if (peer==null && d.revision>0) {
                    Small(listOfNotNull(Priority.entries.find { it.name==d.preset }?.title,
                        diaryText("Групп: ","Groups: ")+d.groups.size,diaryText("Без ответа: ","Missed: ")+d.misses).joinToString(" · "))
                } else if(peer==null) Small(diaryText("Старая сводка. Для новых показателей обнови дневник из исходных поездок.",
                    "Legacy summary. Scan original recordings to calculate new metrics."))
                if (files.isEmpty() && peer==null) Small(diaryText("Доступна только сводка","Summary only"))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(files.isNotEmpty()) TextButton(onClick={play(files.first().name,0)},enabled=!active) {
                        Text(diaryText("Открыть запись","Open recording"))
                    }
                    if (options.isNotEmpty()) TextButton(onClick={if(peer==null) choose=true else other=""}) {
                        Text(if (peer==null) diaryText("Сравнить","Compare") else diaryText("Завершить","Finish"))
                    }
                }
            }
        }
        if (peer==null && d.events.isNotEmpty()) {
            item { Text(diaryText("Эпизоды","Events")+" · "+d.events.size,style=MaterialTheme.typography.titleMedium) }
            items(events.asReversed()) { ev ->
                val f=files.find { ev.ms in it.first..it.last }
                val metric=diaryMetrics[ev.key]
                val shift=ev.key in shiftKeys
                val title=when(ev.key) {
                    "dip" -> diaryText("Просадка TCM","TCM dip")
                    "gear" -> diaryText("Включение передачи","Gear engagement")
                    else -> metric?.title ?: ev.key
                }
                val context=buildList {
                    add(replayClock(ev.ms-e.timeMs))
                    if (shift) add(if(ev.confirmed) "2490 + 24D5" else "24D5")
                    ev.rpm?.let { add(numberText(it,0)+diaryText(" об/мин"," rpm")) }
                    ev.temp?.let { add(numberText(it,0)+" °C") }
                    ev.torque?.let { add(numberText(it,0)+if(shift || ev.key in listOf("dip","tp","gear")) diaryText(" Н·м"," Nm") else "%") }
                    ev.volts?.let { add(numberText(it,1)+diaryText(" В"," V")) }
                }
                Surface(shape=MaterialTheme.shapes.medium,color=sheet) {
                    Box(Modifier.padding(horizontal=14.dp)) {
                        DiaryRow(title,context.joinToString(" · "),metric?.format(ev.value) ?: numberText(ev.value),
                            if (active || f==null) null else ({play(f.name,(ev.ms-f.first-10000).coerceAtLeast(0))}))
                    }
                }
            }
            if(!show && d.events.size>5) item {TextButton(onClick={show=true}) { Text(diaryText("Все эпизоды","All events")) }}
        }
        for ((name,metrics) in listOf("i-SHIFT" to gearboxMetrics,"R18A2" to engineMetrics)) {
            item {
                val visible=metrics.filter { it.value(e)!=null || peer!=null && it.value(peer)!=null }.filterNot { m ->
                    peer!=null && m.key.endsWith(".all") && diaryMetrics[m.family]?.let { main ->
                        main.value(e)==m.value(e) && main.value(peer)==m.value(peer)
                    }==true
                }.sortedByDescending { m ->
                    val a=peer?.let(m::value)
                    val b=m.value(e)
                    if(a==null || b==null) -1.0 else kotlin.math.abs(b-a)/m.minChange
                }
                Sheet {
                    Text(name,style=MaterialTheme.typography.titleMedium)
                    if(visible.isEmpty()) Small(DiaryState.EMPTY.label())
                    for(m in visible) {
                        val a=peer?.let(m::value)
                        val b=m.value(e)
                        val left=if(peer==null) "" else (if(b==null) m.format(a) else numberText(a,m.digits))+" → "
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) { Small(m.title) }
                            Column(Modifier.widthIn(max=176.dp),horizontalAlignment=Alignment.End) {
                                Text(left+m.format(b).replace(' ','\u00a0'),style=MaterialTheme.typography.titleSmall,
                                    textAlign=androidx.compose.ui.text.style.TextAlign.End)
                                if(a!=null && b!=null) Difference(m,a,b)
                            }
                        }
                    }
                    if (d.revision==0 && name=="i-SHIFT") {
                        for(i in 0..4) e.shiftFor(i)?.let { Small("${i+1} → ${i+2} · "+numberText(it)+" s · 24D5") }
                    }
                }
            }
        }
    }
    if (choose) AlertDialog(onDismissRequest={choose=false},title={Text(Ui.tabTrips)},text={
        LazyColumn { items(options,key={it.id}) { row ->
            DiaryRow(row.tripTitle(),tripSummary(row)) { other=row.id;choose=false }
        } }
    },confirmButton={TextButton(onClick={choose=false}) {Text(Ui.cancel)}})
}
