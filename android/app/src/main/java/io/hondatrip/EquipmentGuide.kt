package io.hondatrip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val guides by languageValue { mapOf(
    "IPS" to (Ui.electricPowerSteering to listOf(
        Ui.torqueSensor to Ui.advt3WTorqueSensorVoltage,
        Ui.steeringAssist to Ui.iqAndItnQActualAnd,
        Ui.limits to Ui.rtocurBlAndFdrtoRegulatedCurrent,
        Ui.voltage to Ui.ig1SupplyVoltageAdntcShowsThe,
        Ui.motor to Ui.mvelBlAndAngRotorSpeed
    )),
    "METER" to (Ui.instrumentCluster to listOf(
        Ui.fuel to Ui.senMetFuel1LevelBandsFrom,
        Ui.brakes to Ui.swMetBrakefuilAndSwMet,
        Ui.buttons to Ui.swMetNextSwMetSel,
        Ui.outsideTemperature to Ui.fncMetOuttempIndicatesAFitted
    )),
    "RLS" to (Ui.rainAndLight to listOf(
        Ui.windscreenSensor to Ui.senRlsInfoNormalMeansNormal,
        Ui.rain to Ui.senRlsRainIndicatesWaterDetection,
        Ui.lightEquipmentGuide to Ui.senRlsAlsensambAndSenRls
    )),
    "MICU" to (Ui.bodyElectronics to listOf(
        Ui.doors to Ui.swIcuDrdoorDriverSDoor,
        Ui.lightsAndWipers to Ui.swIcuHlautoAutomaticLightsSw,
        Ui.cabin to Ui.swIcuSeatbeltBeltBuckleSw,
        Ui.airConditioning to Ui.swIcuAcpPressureOrThermal
    )),
    "AC" to (Ui.climateControl to listOf(
        Ui.equipmentVariant to Ui.fncAcEu5DustdAndFncAc,
        Ui.compressorOperation to Ui.openClimateUnderAnalysisForThe
    )),
    "SRS06" to (Ui.airbagsAndSeatBelts to listOf(
        Ui.latchedCodes to Ui.tcstatlcAndTcstatlpIndicateCurrentAnd
    ))
) }

@Composable internal fun EquipmentIndex() {
    Text(Ui.civicFk2SystemGuide,style=MaterialTheme.typography.titleMedium,color=blue)
    Small(Ui.thisGuideExplainsHdsParametersThese)
    guides.forEach { (system,guide) ->
        EquipmentGuide(system,"${guide.first} · $system")
        HorizontalDivider()
    }
}

@Composable internal fun EquipmentGuide(system: String,label: String=Ui.whatYouCanCheck) {
    val (title,fields)=guides[system] ?: return
    var open by remember(system) { mutableStateOf(false) }
    TextButton(onClick={ open=true }) { Text(label) }
    if (open) AlertDialog(onDismissRequest={ open=false },title={ Text(title) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Small(Ui.civicFk2HdsGuideModuleReadings)
                fields.forEach { (label,body) ->
                    Text(label,style=MaterialTheme.typography.titleMedium,color=blue)
                    Text(body)
                }
            }
        },confirmButton={ TextButton(onClick={ open=false }) { Text(Ui.close) } })
}
