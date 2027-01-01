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
        key.startsWith("shift") -> {
            val range=when {
                key.endsWith(".light")-> "<70"
                key.endsWith(".high")-> ">110"
                else -> "70–110"
            }
            diaryText("Смена передачи по 2490 и новое время 24D5. Плата от 5 °C, момент около ответа $range Н·м. Одинаковые времена подряд неразличимы.",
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
internal fun shiftContext(m: DiaryMetric,t: Trend): List<String> {
    if (!m.key.startsWith("shift") || t.base==null || t.radius==null) return emptyList()
    fun events(e: HealthEntry)=e.diary.events.filter {
        it.key==m.key.substringBefore('.') && it.confirmed && it.temp!=null && it.temp>=5 &&
            it.torque!=null && when {
                m.key.endsWith(".light") -> it.torque<70
                m.key.endsWith(".high") -> it.torque>110
                else -> it.torque in 70.0..110.0
            }
    }
    val old=t.points.dropLast(3).takeLast(30).map { events(it.first) }
    val recent=t.points.takeLast(3).map { events(it.first) }
    return buildList {
        fun pair(label: String,unit: String,digits: Int,f: (DiaryEvent)->Double?) {
            fun med(group: List<List<DiaryEvent>>)=group.mapNotNull { row ->
                row.mapNotNull(f).takeIf { it.isNotEmpty() }?.middle()
            }
            val a=med(old)
            val b=med(recent)
            if (a.size>=5 && b.size==3) add(label+" · "+numberText(a.middle(),digits)+" → "+numberText(b.middle(),digits)+" "+unit)
        }
        pair(diaryText("Питание TCM","TCM voltage"),diaryText("В","V"),2) { it.volts }
        pair(diaryText("Момент","Torque"),diaryText("Н·м","Nm"),0) { it.torque }
        pair(diaryText("Плата TCM","TCM board"),"°C",0) { it.temp }
        val list=recent.flatten()
        if (list.size>=10) {
            val slow=list.count { it.value>t.base+t.radius }
            add(diaryText("Дольше обычного за 3 поездки · $slow из ${list.size}","Above band in last 3 trips · $slow of ${list.size}"))
        }
    }
}

@Composable internal fun DiaryDetail(m: DiaryMetric,rows: List<HealthEntry>,marks: List<ServiceMark>,
                                     trend: Trend,threshold: Double,setThreshold: (Double)->Unit,
                                     open: (HealthEntry)->Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable { mutableStateOf(numberText(threshold,m.digits)) }
    val readings=remember(m,rows) { rows.filter { m.value(it)!=null } }
    val last=readings.lastOrNull()
    val valid=remember(trend) { trend.points.mapTo(hashSetOf()) { it.first.id } }
    val service=marks.firstOrNull { it.applies(m) }
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Sheet {
                Text(m.code,style=MaterialTheme.typography.labelMedium,color=muted)
                if(last==null) {
                    Text(DiaryState.EMPTY.label(),style=MaterialTheme.typography.titleMedium)
                    Small(when {
                        m.key.startsWith("shift") -> diaryText("Нужны новые замеры этой пары. Посмотри также все изменения 24D5.",
                            "New readings for this pair required. Check all 24D5 changes too.")
                        m.code=="24D1" -> diaryText("Включи группу механики в своём наборе или полный опрос.","Choose the gearbox health group or full polling.")
                        else -> diaryText("Проверь режим опроса и условия ниже.","Check the polling mode and conditions below.")
                    })
                } else {
                    Text(m.format(m.value(last)),style=MaterialTheme.typography.headlineSmall)
                    Small(diaryDate(last.timeMs)+" · "+diaryText("последний замер","latest reading"))
                    if (trend.base!=null) {
                        Text(trend.state.label(),style=MaterialTheme.typography.titleSmall,color=trend.state.tone())
                        Text(diaryText("Медиана ","Median ")+m.format(trend.base)+" → "+m.format(trend.current)+
                            " ("+m.format(trend.delta,true)+")",style=MaterialTheme.typography.titleMedium)
                        if (trend.points.size>33) {
                            val initial=trend.points.take(5).map { it.second }.middle()
                            Small(diaryText("Первые 5 поездок · ","First 5 trips · ")+m.format(initial))
                        }
                        trend.distanceChange(rows)?.let { (change,km) ->
                            Small(m.format(change,true)+diaryText(" на 1000 км · записано "," per 1000 km · recorded ")+numberText(km,0)+diaryText(" км"," km"))
                        }
                    } else if (trend.state==DiaryState.CHECK) Text(trend.state.label(),color=accent)
                    if (readings.size>1) {
                        DiaryChart(m,rows,trend,service=service,select=open)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Small(diaryDate(rows.first().timeMs).take(8))
                            Small(diaryDate(rows.last().timeMs).take(8))
                        }
                        if(trend.radius!=null && trend.base!=null)
                            Small(diaryText("Обычный диапазон ","Usual range ")+m.format(trend.base-trend.radius)+" – "+m.format(trend.base+trend.radius))
                        Small(diaryText("Каждая точка — поездка. Нажми, чтобы открыть.","One point per trip. Tap to open."))
                        if (valid.size<readings.size) Small(diaryText("Пустые кружки не участвуют в сравнении.","Hollow points are excluded."))
                    }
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
                for (line in context) Small(line)
                Small(diaryText("Показания рядом с ответом ЭБУ. Совпадение не доказывает причину.","Readings near the ECU response. Co-occurrence does not establish cause."))
            }
        }
        if(m.key=="mis") item {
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
        if (m.key=="oil" && last!=null) item {
            Sheet {
                Small(diaryText("Последний замер ACTIVE","Last ACTIVE sample")+" · "+m.format(last.diary.stats["oilNow"]?.value))
                Small(diaryText("Порог ЭБУ","ECU threshold")+" · "+m.format(last.oilLow))
                Small(diaryText("На стоянке","At idle")+" · "+m.format(last.oilIdleMedian))
                Small(diaryText("Минимум ACTIVE","ACTIVE minimum")+" · "+m.format(last.minOilLevel))
            }
        }
        item {
            Sheet {
                Text(diaryText("Как считали","Method"),style=MaterialTheme.typography.titleMedium)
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
        items(readings.asReversed(),key={it.id}) { e ->
            Surface(color=sheet,shape=MaterialTheme.shapes.medium) {
                Box(Modifier.padding(horizontal=14.dp)) {
                    val reason=when {
                        e.id in valid -> tripSummary(e)
                        e.diary.partial -> diaryText("Неполная запись","Partial session")
                        e.diary.revision==0 -> diaryText("Старый формат","Legacy")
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

@Composable internal fun DiaryTrip(e: HealthEntry,rows: List<HealthEntry>,active: Boolean,play: (String,Long)->Unit) {
    val dir=File(LocalContext.current.filesDir,"trips")
    val d=e.diary
    val files=remember(e) { d.files.filter { validDiaryFile(it.name) && File(dir,it.name).isFile } }
    val options=remember(e,rows) { rows.filter { it.id!=e.id }.reversed() }
    var other by rememberSaveable { mutableStateOf("") }
    var choose by remember { mutableStateOf(false) }
    val peer=options.find { it.id==other }
    var show by rememberSaveable { mutableStateOf(false) }
    val events=if (show) d.events else d.events.takeLast(5)
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Sheet {
                Text(e.tripTitle(),style=MaterialTheme.typography.titleMedium)
                Small(tripSummary(e))
                if (d.revision>0) {
                    Small(listOfNotNull(Priority.entries.find { it.name==d.preset }?.title,
                        diaryText("Групп: ","Groups: ")+d.groups.size,diaryText("Без ответа: ","Missed: ")+d.misses).joinToString(" · "))
                } else Small(diaryText("Старая сводка. Для новых показателей обнови дневник из исходных поездок.",
                    "Legacy summary. Scan original recordings to calculate new metrics."))
                if (files.isEmpty()) Small(diaryText("Доступна только сводка","Summary only"))
                else TextButton(onClick={play(files.first().name,0)},enabled=!active) { Text(diaryText("Открыть запись","Open recording")) }
                if (options.isNotEmpty()) TextButton(onClick={if(peer==null) choose=true else other=""}) {
                    Text(if (peer==null) diaryText("Сравнить с другой поездкой","Compare trips") else diaryText("Закончить сравнение","End comparison"))
                }
                if (peer!=null) Small(diaryDate(peer.timeMs)+" → "+diaryDate(e.timeMs))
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
                val visible=metrics.filter { it.value(e)!=null || peer!=null && it.value(peer)!=null }
                Sheet {
                    Text(name,style=MaterialTheme.typography.titleMedium)
                    if(visible.isEmpty()) Small(DiaryState.EMPTY.label())
                    for(m in visible) {
                        val left=peer?.let { m.format(m.value(it))+" → " }.orEmpty()
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) { Small(m.title) }
                            Text(left+m.format(m.value(e)),style=MaterialTheme.typography.titleSmall,modifier=Modifier.widthIn(max=176.dp))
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
