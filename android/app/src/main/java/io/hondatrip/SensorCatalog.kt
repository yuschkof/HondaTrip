package io.hondatrip

import java.math.RoundingMode

// Only display values are rounded. Integer strings can be bit masks with leading zeros.
internal fun displayNumber(raw: String): String {
    if ('.' !in raw) return raw
    val value = raw.toBigDecimalOrNull() ?: return raw
    return value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', decimalSeparator)
}

internal fun measurementValue(key: String,raw: String) = when (key) {
    "FI_VB" -> raw.toBigDecimalOrNull()?.setScale(1,RoundingMode.HALF_UP)
        ?.toPlainString()?.replace('.',decimalSeparator) ?: raw
    "FI_IDLBLC" -> if (raw=="NG") Ui.idleThrottleNotReady else raw
    else -> sensorValue(raw)
}

internal fun sensorValue(raw: String) = when (raw) {
    "ON" -> Ui.on
    "OFF" -> Ui.off
    "Active", "ACTIVE" -> Ui.active
    "Inactive", "INACTIVE" -> Ui.inactive
    "Enable", "ENABLE" -> Ui.enabled
    "Disable", "DISABLE" -> Ui.disabled
    "Open", "OPEN" -> Ui.open
    "Closed", "CLOSE" -> Ui.closed
    "CLOSED" -> Ui.closedLoop
    "Learnt", "Completed", "COMPLETED" -> Ui.complete
    "Not learnt", "Not completed", "Not Completed" -> Ui.incomplete
    "Learning" -> Ui.learning
    "Failed" -> Ui.error
    "Fitted" -> Ui.fitted
    "Not Fitted" -> Ui.notFitted
    "Auto" -> Ui.auto
    "Manual" -> Ui.manual
    "Neutral" -> Ui.neutral
    "Reverse" -> Ui.reverse
    "1st", "2nd", "3rd", "4th", "5th", "6th" -> raw.takeIf { english } ?: Ui.ordinal(raw.first())
    "transition" -> Ui.shifting
    "12.5V", "14.5V" -> displayNumber(raw.dropLast(1)) + Ui.voltSuffix
    else -> displayNumber(raw)
}

private val units by languageValue { mapOf(
    "rpm" to Ui.rpm, "km/h" to Ui.kmH, "mm" to Ui.mm, "Nm" to Ui.nM,
    "kPa" to Ui.kpa, "MPa" to Ui.mpa, "g/s" to Ui.gS, "V" to Ui.v, "mA" to Ui.ma,
    "A" to Ui.a, "ms" to Ui.ms, "s" to Ui.second, "km" to Ui.km
) }

private val titles by languageValue { mapOf(
    "FI_NE" to Ui.engineSpeedDecoder, "FI_VSP" to Ui.speed, "FI_VB" to Ui.batteryVoltage,
    "FI_ECT" to Ui.coolantTemperature, "FI_ECT2A" to Ui.radiatorCoolant,
    "FI_IAT" to Ui.intakeAirTemperatureSensorCatalog, "FI_MAP" to Ui.intakePressure,
    "FI_GAIR" to Ui.airFlow, "FI_CLV" to Ui.engineLoad,
    "FI_BARO" to Ui.barometricPressure, "FI_ABSTH" to Ui.throttleOpening,
    "FI_RELTH" to Ui.relativeThrottlePosition, "FI_APP" to Ui.acceleratorPedal,
    "FI_APP1" to Ui.acceleratorChannelA, "FI_APP2" to Ui.acceleratorChannelB,
    "FI_APPS1" to Ui.pedalVoltageA, "FI_APPS2" to Ui.pedalVoltageB,
    "FI_RELTHW" to Ui.throttleAngle, "FI_THO" to Ui.targetThrottleAngle,
    "FI_THICMD" to Ui.targetIdleAngle, "FI_THREQCRU" to Ui.cruiseRequest,
    "FI_TOUT" to Ui.injectionDuration, "FI_FC" to Ui.fuelCutSensorCatalog,
    "FI_FCDEC" to Ui.decelerationFuelCut, "FI_LAMBDA" to Ui.lambda,
    "FI_KLAF" to Ui.shortTermFuelTrim, "FI_KLAFAVE" to Ui.longTermFuelTrim,
    "FI_FSS" to Ui.fuelSystemStatus, "FI_KNRTD" to Ui.knockCorrection,
    "FI_OPSWR" to Ui.oilPressureSwitch, "FI_EOP" to Ui.vtecOilPressure,
    "FI_CNDOLVL" to Ui.oilLevelMonitor, "FI_TCAT" to Ui.catalystTemperature,
    "FI_WARN" to Ui.checkEngineLight, "FI_ACC" to Ui.aCClutch,
    "FI_STS" to Ui.starterSwitch, "FI_SVSCMD" to Ui.intakeValveCommand,
    "FI_DPCS" to Ui.evapPurge, "FI_TRGIDL" to Ui.targetIdleSpeed,
    "FI_CMFIRE" to Ui.misfiresCombinedField, "FI_MFCYL" to Ui.cylinderMask,
    "FI_NTDCA" to Ui.cycleCounterA, "FI_NTDCB" to Ui.cycleCounterB,
    "FI_KCREND" to Ui.crankshaftPositionLearning, "FI_CNLHSTAT0" to Ui.highRpmLearning,
    "FI_DTDC" to Ui.camshaftMissingPulse, "FI_DCRK" to Ui.crankshaftMissingPulse,
    "FI_NTDC" to Ui.camshaftNoise, "FI_NCRK" to Ui.crankshaftNoise,
    "TCM_CLTPOSRQ" to Ui.targetPosition, "TCM_CLTPOSACT" to Ui.actualPosition,
    "TCM_ECLAMT" to Ui.clutchSlip, "TCM_CLMTMP" to Ui.actuatorTemperature,
    "TCM_TPSHORT" to Ui.contactPointShortTerm, "TCM_TPMEDIUM" to Ui.contactPointMediumTerm,
    "TCM_TPLONG" to Ui.contactPointLongTerm, "TCM_TMGRREQ" to Ui.requestedGearSensorCatalog,
    "TCM_TMGRACT" to Ui.engagedGear, "TCM_TRQACT" to Ui.torqueSensorCatalog,
    "TCM_NEW" to Ui.engineSpeedDecoder, "TCM_NEIDLE" to Ui.targetIdleSpeed,
    "TCM_FRCOEFGA" to Ui.overallCoefficient, "TCM_SLCTNWDTH" to Ui.neutralWidth,
    "TCM_AMTFTBRK" to Ui.brakePedal, "TCM_HNDBRK" to Ui.parkingBrake,
    "TCM_ABSACT" to Ui.absOperation, "TCM_VSAACT" to Ui.vsaOperation,
    "TCM_VBAMT" to Ui.transmissionModuleVoltage, "TCM_PCBTMP" to Ui.circuitBoardTemperature,
    "TCM_APSAMT" to Ui.acceleratorPosition, "TCM_AMTCRP" to Ui.creepMode,
    "TCM_FTBRKOR" to Ui.brakeOrSignal, "TCM_FTBRKAND" to Ui.brakeAndSignal,
    "TCM_SHFTRWD" to Ui.dPosition
) }

private fun Field.shortTitle(): String = titles[key] ?: when {
    key.startsWith("FI_NMFA") -> Ui.cylinderMisfiresA(key.last())
    key.startsWith("FI_NMFB") -> Ui.cylinderMisfiresB(key.last())
    key.startsWith("TCM_ENDPOSGR") -> Ui.actuatorLearning(key.last())
    key.startsWith("TCM_SYNCPOSG") -> Ui.synchronizerLearning(key.last())
    key.startsWith("TCM_SYNCPOS") -> Ui.synchronizer(key.last())
    key.startsWith("TCM_AMTCLTP") -> Ui.clutchLearningPoint(key.last())
    key.startsWith("TCM_FRCOEF") -> Ui.frictionCoefficient(key[key.lastIndex-1])
    key.startsWith("TCM_SFTPOSGR") -> Ui.shiftTravelGear(key.last())
    key.startsWith("TCM_SLCTPOSGR") -> Ui.gateSelectionGear(key.last())
    else -> label.trim().replace("  ", " ")
}

internal enum class Section(private val titleText: () -> String, val gearbox: Boolean = false) {
    MAIN({ Ui.keyReadings }), MISFIRES({ Ui.misfiresByCylinder }), OIL({ Ui.oil }),
    FUEL({ Ui.fuelAndMixture }), AIR({ Ui.intakeAndThrottle }), IGNITION({ Ui.ignitionAndKnock }),
    ELECTRICAL({ Ui.powerAndStarting }), AUX({ Ui.coolingAndAC }), CONTROL({ Ui.pedalsAndCruiseControl }),
    OTHER({ Ui.otherEngineParameters }), OBD({ Ui.standardObdIiSensors }),
    CLUTCH({ Ui.clutch }, true), GEARS({ Ui.gearsAndSelector }, true), ADAPT({ Ui.learningSensorCatalog }, true),
    DRIVE({ Ui.engineAndWheels }, true), BRAKE({ Ui.brakes }, true), BOX({ Ui.iShiftSignals }, true);

    val title get() = titleText()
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
