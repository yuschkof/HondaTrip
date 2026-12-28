package io.hondatrip

// All channels use the same clock as Meter.time, including a paused replay.
internal data class EquipmentReading(val raw: String, val ageMs: Long) {
    val stale get() = ageMs >= 4_000L
    val ageText get() = if (ageMs < 1_000L) Ui.justNow else Ui.secondsAgo(ageMs/1_000)
}

internal fun Panel.equipmentReading(key: String, group: String, time: Long): EquipmentReading? {
    if (!ready || seeking || group in failures) return null
    val m=values[key] ?: return null
    val age=(if (replay) refreshed else time)-m.time
    if (age<0 || m.value.isBlank()) return null
    return EquipmentReading(m.value,age)
}

// PARSP_355_01 lists individual codes. A combined word isn't a proven list of events.
private val cancelReasons by languageValue { mapOf(
    0x0000 to Ui.noEntry,
    0x0001 to Ui.cruiseControlSwitchedOffWithMain,
    0x0002 to Ui.brakePedalPressed,
    0x0004 to Ui.gearOrClutchOperation,
    0x0008 to Ui.cancelPressed,
    0x0010 to Ui.vsaOrAbsActivated,
    0x0020 to Ui.setOrResPressedWhileBraking,
    0x0040 to Ui.canCommunicationLost,
    0x0080 to Ui.speedOutsideOperatingRange,
    0x0100 to Ui.lostCommunicationWithIhcc,
    0x0200 to Ui.speedDataError,
    0x0400 to Ui.rapidAccelerationOrDeceleration,
    0x0800 to Ui.firstGearEngaged,
    0x1000 to Ui.ihccCancellationRequest,
    0x2000 to Ui.engineFault,
    0x4000 to Ui.ecuSpeedMemoryError,
    0x8000 to Ui.ihccModuleError
) }

internal fun cancellationReason(raw: String?): String {
    val code=raw?.toIntOrNull()?.takeIf { it in 0..0xffff } ?: return Ui.noData
    return cancelReasons[code] ?: Ui.unknownCode0X+code.toString(16).uppercase().padStart(4,'0')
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
    if (request==null || clutch==null) return Ui.signalPairUnavailable
    if (request.stale || clutch.stale) return Ui.staleData
    if (request.ageMs!=clutch.ageMs) return Ui.samplesTakenAtDifferentTimes
    return when (request.raw to clutch.raw) {
        "ON" to "ON" -> Ui.onCommand
        "ON" to "OFF" -> Ui.requestedButNotCommanded
        "OFF" to "ON" -> Ui.commandWithoutRequest
        "OFF" to "OFF" -> Ui.noRequestOrCommand
        else -> Ui.unknownState
    }
}
