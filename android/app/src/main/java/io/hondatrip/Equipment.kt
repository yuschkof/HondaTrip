package io.hondatrip

// All channels use the same clock as Meter.time, including a paused replay.
internal data class EquipmentReading(val raw: String, val ageMs: Long) {
    val stale get() = ageMs >= 4_000L
    val ageText get() = if (ageMs < 1_000L) "Только что" else "${ageMs/1_000} с назад"
}

internal fun Panel.equipmentReading(key: String, group: String, time: Long): EquipmentReading? {
    if (!ready || seeking || group in failures) return null
    val m=values[key] ?: return null
    val age=(if (replay) refreshed else time)-m.time
    if (age<0 || m.value.isBlank()) return null
    return EquipmentReading(m.value,age)
}

// PARSP_355_01 lists individual codes. A combined word isn't a proven list of events.
private val cancelReasons=mapOf(
    0x0000 to "Нет записи",
    0x0001 to "Круиз выключен кнопкой MAIN",
    0x0002 to "Нажата педаль тормоза",
    0x0004 to "Передача или сцепление",
    0x0008 to "Нажата кнопка CANCEL",
    0x0010 to "Сработала VSA или ABS",
    0x0020 to "SET или RES вместе с тормозом",
    0x0040 to "Нарушена связь по CAN",
    0x0080 to "Скорость вне рабочего диапазона",
    0x0100 to "Нет связи с блоком IHCC",
    0x0200 to "Ошибка данных о скорости",
    0x0400 to "Резкое ускорение или замедление",
    0x0800 to "Включена первая передача",
    0x1000 to "Запрос отмены от IHCC",
    0x2000 to "Неисправность двигателя",
    0x4000 to "Ошибка памяти скорости в ЭБУ",
    0x8000 to "Ошибка блока IHCC"
)

internal fun cancellationReason(raw: String?): String {
    val code=raw?.toIntOrNull()?.takeIf { it in 0..0xffff } ?: return "Нет данных"
    return cancelReasons[code] ?: "Неизвестный код 0x"+code.toString(16).uppercase().padStart(4,'0')
}

internal data class CruiseHistory(val ageMs: Long, val slots: List<String?>)

internal fun Panel.cruiseHistory(time: Long): CruiseHistory? {
    val records=List(10) { equipmentReading("FI_CCSTATUS$it","2664",time) }
    val age=records.mapNotNull { it?.ageMs }.minOrNull() ?: return null
    // An older slot must never fill a blank in a newer history snapshot.
    val latest=equipmentReading("FI_CRMSW","2664",time)
    if (latest!=null && latest.ageMs<age) return null
    return CruiseHistory(age,records.map { it?.takeIf { value -> value.ageMs==age }?.raw })
}

internal fun climateStatus(request: EquipmentReading?, clutch: EquipmentReading?): String {
    if (request==null || clutch==null) return "Нет пары сигналов"
    if (request.stale || clutch.stale) return "Данные устарели"
    if (request.ageMs!=clutch.ageMs) return "Разные моменты замера"
    return when (request.raw to clutch.raw) {
        "ON" to "ON" -> "Команда на включение"
        "ON" to "OFF" -> "Запрос есть, команды нет"
        "OFF" to "ON" -> "Команда без запроса"
        "OFF" to "OFF" -> "Запроса и команды нет"
        else -> "Состояние неизвестно"
    }
}
