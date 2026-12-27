package io.hondatrip

import java.math.RoundingMode

// Only display values are rounded. Integer strings can be bit masks with leading zeros.
internal fun displayNumber(raw: String): String {
    if ('.' !in raw) return raw
    val value = raw.toBigDecimalOrNull() ?: return raw
    return value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
}

internal fun sensorValue(raw: String) = when (raw) {
    "ON" -> "Вкл."
    "OFF" -> "Выкл."
    "Active", "ACTIVE" -> "Активно"
    "Inactive", "INACTIVE" -> "Неактивно"
    "Enable", "ENABLE" -> "Разрешено"
    "Disable", "DISABLE" -> "Отключено"
    "Open", "OPEN" -> "Открыто"
    "Closed", "CLOSE" -> "Закрыто"
    "CLOSED" -> "Замкнутый контур"
    "Learnt", "Completed", "COMPLETED" -> "Завершено"
    "Not learnt", "Not completed", "Not Completed" -> "Не завершено"
    "Learning" -> "Обучение"
    "Failed" -> "Ошибка"
    "Fitted" -> "Установлено"
    "Not Fitted" -> "Отсутствует"
    "Auto" -> "Авто"
    "Manual" -> "Ручной"
    "Neutral" -> "Нейтраль"
    "Reverse" -> "Задняя"
    "1st", "2nd", "3rd", "4th", "5th", "6th" -> "${raw.first()}-я"
    "transition" -> "Смена"
    "12.5V", "14.5V" -> displayNumber(raw.dropLast(1)) + " В"
    else -> displayNumber(raw)
}

private val units = mapOf(
    "rpm" to "об/мин", "km/h" to "км/ч", "mm" to "мм", "Nm" to "Н·м",
    "kPa" to "кПа", "MPa" to "МПа", "g/s" to "г/с", "V" to "В", "mA" to "мА",
    "A" to "А", "ms" to "мс", "s" to "с", "km" to "км"
)

private val titles = mapOf(
    "FI_NE" to "Обороты двигателя", "FI_VSP" to "Скорость", "FI_VB" to "Напряжение аккумулятора",
    "FI_ECT" to "Температура антифриза", "FI_ECT2A" to "Антифриз в радиаторе",
    "FI_IAT" to "Температура воздуха на впуске", "FI_MAP" to "Давление во впуске",
    "FI_GAIR" to "Расход воздуха", "FI_CLV" to "Нагрузка двигателя",
    "FI_BARO" to "Атмосферное давление", "FI_ABSTH" to "Открытие дросселя",
    "FI_RELTH" to "Относительное положение дросселя", "FI_APP" to "Педаль газа",
    "FI_APP1" to "Педаль газа · канал A", "FI_APP2" to "Педаль газа · канал B",
    "FI_APPS1" to "Напряжение педали · A", "FI_APPS2" to "Напряжение педали · B",
    "FI_RELTHW" to "Угол дросселя", "FI_THO" to "Заданный угол дросселя",
    "FI_THICMD" to "Заданный угол на холостом ходу", "FI_THREQCRU" to "Запрос круиз-контроля",
    "FI_TOUT" to "Длительность впрыска", "FI_FC" to "Отключение впрыска",
    "FI_FCDEC" to "Отсечка при замедлении", "FI_LAMBDA" to "Лямбда",
    "FI_KLAF" to "Краткосрочная коррекция", "FI_KLAFAVE" to "Долгосрочная коррекция",
    "FI_FSS" to "Режим подачи топлива", "FI_KNRTD" to "Коррекция по детонации",
    "FI_OPSWR" to "Датчик давления масла", "FI_EOP" to "Давление масла VTEC",
    "FI_CNDOLVL" to "Контроль уровня масла", "FI_TCAT" to "Температура катализатора",
    "FI_WARN" to "Индикатор Check Engine", "FI_ACC" to "Муфта кондиционера",
    "FI_STS" to "Датчик стартера", "FI_SVSCMD" to "Команда клапана впуска",
    "FI_DPCS" to "Продувка адсорбера", "FI_TRGIDL" to "Целевые обороты холостого хода",
    "FI_CMFIRE" to "Пропуски · общее поле", "FI_MFCYL" to "Маска цилиндров",
    "FI_NTDCA" to "Счётчик циклов A", "FI_NTDCB" to "Счётчик циклов B",
    "FI_KCREND" to "Обучение датчика коленвала", "FI_CNLHSTAT0" to "Обучение на высоких оборотах",
    "FI_DTDC" to "Распредвал · нет импульса", "FI_DCRK" to "Коленвал · нет импульса",
    "FI_NTDC" to "Распредвал · помехи", "FI_NCRK" to "Коленвал · помехи",
    "TCM_CLTPOSRQ" to "Заданное положение", "TCM_CLTPOSACT" to "Фактическое положение",
    "TCM_ECLAMT" to "Проскальзывание сцепления", "TCM_CLMTMP" to "Температура привода",
    "TCM_TPSHORT" to "Точка контакта · краткосрочная", "TCM_TPMEDIUM" to "Точка контакта · средняя",
    "TCM_TPLONG" to "Точка контакта · долгосрочная", "TCM_TMGRREQ" to "Запрошенная передача",
    "TCM_TMGRACT" to "Включённая передача", "TCM_TRQACT" to "Крутящий момент",
    "TCM_NEW" to "Обороты двигателя", "TCM_NEIDLE" to "Целевые обороты холостого хода",
    "TCM_FRCOEFGA" to "Общий коэффициент", "TCM_SLCTNWDTH" to "Ширина нейтрали",
    "TCM_AMTFTBRK" to "Педаль тормоза", "TCM_HNDBRK" to "Стояночный тормоз",
    "TCM_ABSACT" to "Работа ABS", "TCM_VSAACT" to "Работа VSA",
    "TCM_VBAMT" to "Напряжение блока коробки", "TCM_PCBTMP" to "Температура платы",
    "TCM_APSAMT" to "Положение педали газа", "TCM_AMTCRP" to "Ползущий режим",
    "TCM_FTBRKOR" to "Тормоз · сигнал ИЛИ", "TCM_FTBRKAND" to "Тормоз · сигнал И",
    "TCM_SHFTRWD" to "Положение D"
)

private fun Field.shortTitle(): String = titles[key] ?: when {
    key.startsWith("FI_NMFA") -> "Цилиндр ${key.last()} · пропуски A"
    key.startsWith("FI_NMFB") -> "Цилиндр ${key.last()} · пропуски B"
    key.startsWith("TCM_ENDPOSGR") -> "Обучение привода · ${key.last()}"
    key.startsWith("TCM_SYNCPOSG") -> "Обучение синхронизации · ${key.last()}"
    key.startsWith("TCM_SYNCPOS") -> "Синхронизация · ${key.last()}"
    key.startsWith("TCM_AMTCLTP") -> "Обучение сцепления · точка ${key.last()}"
    key.startsWith("TCM_FRCOEF") -> "Коэффициент трения №${key[key.lastIndex-1]}"
    key.startsWith("TCM_SFTPOSGR") -> "Ход включения · передача ${key.last()}"
    key.startsWith("TCM_SLCTPOSGR") -> "Выбор ряда · передача ${key.last()}"
    else -> label.trim().replace("  ", " ")
}

internal enum class Section(val title: String, val gearbox: Boolean = false) {
    MAIN("Основные показатели"), MISFIRES("Пропуски по цилиндрам"), OIL("Масло"),
    FUEL("Топливо и смесь"), AIR("Впуск и дроссель"), IGNITION("Зажигание и детонация"),
    ELECTRICAL("Питание и запуск"), AUX("Охлаждение и кондиционер"), CONTROL("Педали и круиз-контроль"),
    OTHER("Другие параметры двигателя"), OBD("Стандартные датчики OBD-II"),
    CLUTCH("Сцепление", true), GEARS("Передачи и селектор", true), ADAPT("Адаптации", true),
    DRIVE("Двигатель и колёса", true), BRAKE("Тормоза", true), BOX("Сигналы i-SHIFT", true)
}

private fun Field.section(): Section = when (group) {
    in obd -> Section.OBD
    "24D0", "24D3" -> Section.CLUTCH
    "24D1", "24D2", "24D5" -> Section.ADAPT
    "2481" -> Section.BRAKE
    "2480", "2490" -> when {
        key.startsWith("TCM_SHFT") || key.startsWith("TCM_TMGR") -> Section.GEARS
        key.startsWith("TCM_ENDPOS") || key.startsWith("TCM_SYNCPOS") || key.startsWith("TCM_AMTCLTP") -> Section.ADAPT
        key.startsWith("TCM_CL") || key in setOf("TCM_ECLAMT","TCM_AMTCLOP","TCM_AMTCLTCL","TCM_AMTCRP") -> Section.CLUTCH
        "BRK" in key -> Section.BRAKE
        group == "2480" -> Section.DRIVE
        else -> Section.BOX
    }
    "2663" -> if (key in setOf("FI_KCREND","FI_CNLHSTAT0")) Section.IGNITION else Section.MISFIRES
    "2666" -> Section.OIL
    "2611" -> Section.FUEL
    "2668" -> Section.AIR
    "266F" -> Section.IGNITION
    "2662" -> when (key) {
        "FI_FLR" -> Section.FUEL
        "FI_TCAT" -> Section.OTHER
        "FI_TW86INI", "FI_TA86INI" -> Section.AUX
        else -> Section.IGNITION
    }
    "2613" -> Section.AUX
    "2664" -> Section.CONTROL
    else -> when (key) {
        "FI_NE","FI_VSP","FI_ECT","FI_ECT2A","FI_IAT","FI_VB","FI_CLV","FI_APP","FI_ACTLGEAR","FI_WARN" -> Section.MAIN
        "FI_OPSWR","FI_EOP" -> Section.OIL
        "FI_TOUT","FI_FC","FI_FCDEC" -> Section.FUEL
        "FI_IG" -> Section.IGNITION
        "FI_TRGIDL", "FI_IDLING", "FI_IALSTAT" -> Section.MAIN
        "FI_VNC", "FI_IMBLIZ", "FI_VTS", "FI_RVTS" -> Section.OTHER
        "FI_ACC","FI_ACS","FI_FANH","FI_FANL" -> Section.AUX
        "FI_ACGF" -> Section.ELECTRICAL
        else -> when (group) {
            "2661" -> Section.ELECTRICAL
            "2610","2612" -> Section.AIR
            else -> Section.OTHER
        }
    }
}

internal class Sensor(val field: Field) {
    val title = field.shortTitle()
    val unit = units[field.unit] ?: field.unit
    val section = field.section()
    private val terms = "$title ${section.title} ${field.label} ${field.key} ${field.group} $unit"
    fun matches(query: String) = terms.contains(query.trim(), ignoreCase = true)
}

internal fun sensorCatalog(fields: List<Field>): List<Sensor> {
    val priority = listOf("TCM_CLTPOSRQ","TCM_CLTPOSACT","TCM_ECLAMT","TCM_CLTMP","TCM_TMGRREQ","TCM_TMGRACT",
        "FI_NE","FI_VSP","FI_ECT","FI_VB","FI_CLV","FI_APP","FI_TOUT","FI_OILT")
    return fields.map(::Sensor).sortedBy { priority.indexOf(it.field.key).takeIf { i -> i >= 0 } ?: priority.size }
}
