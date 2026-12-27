package io.hondatrip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val guides=mapOf(
    "IPS" to ("Электроусилитель" to listOf(
        "Датчик усилия" to "ADVT3_W · напряжение датчика крутящего момента.",
        "Усиление" to "IQ и ITN_Q · фактический и целевой ток. AVECUR, AVELIM и ITNLMT показывают среднее значение и ограничения тока.",
        "Ограничения" to "RTOCUR_BL и FDRTO · доля регулируемого тока и ограничение при снижении усиления.",
        "Питание" to "IG1 · напряжение. ADNTC показывает сигнал термистора в вольтах.",
        "Электромотор" to "MVEL_BL и ANG · скорость и угол ротора. Угол руля по ним не определён."
    )),
    "METER" to ("Приборная панель" to listOf(
        "Топливо" to "SEN_MET_FUEL1 · диапазоны от пустого бака до полного. SEN_MET_FUEL2 · напряжение датчика. Для расчёта литров нужна калибровка.",
        "Тормоза" to "SW_MET_BRAKEFUIL и SW_MET_SIDEBRAKE · отдельные сигналы уровня жидкости и стояночного тормоза.",
        "Кнопки" to "SW_MET_NEXT, SW_MET_SEL и SW_MET_VSA_OFF · переключение информации, выбор и отключение VSA.",
        "Наружная температура" to "FNC_MET_OUTTEMP указывает на наличие термометра. Само показание здесь недоступно."
    )),
    "RLS" to ("Дождь и свет" to listOf(
        "Датчик на стекле" to "SEN_RLS_INFO · Normal — штатное состояние, Check — проверить прилегание, Fail — сбой.",
        "Дождь" to "SEN_RLS_RAIN показывает, обнаружена ли вода. Шкалы интенсивности нет.",
        "Свет" to "SEN_RLS_ALSENSAMB и SEN_RLS_ALSNSRFOR · свет вокруг и спереди. Пороги — SEN_RLS_ALSENSRMIN и SEN_RLS_ALSENSRMAX."
    )),
    "MICU" to ("Кузовная электроника" to listOf(
        "Двери" to "SW_ICU_DRDOOR · водительская дверь. У багажника отдельные сигналы концевика SW_ICU_TRUNK и ручки SW_ICU_TRUNKHAND.",
        "Свет и дворники" to "SW_ICU_HLAUTO · автоматический свет. SW_ICU_FRWIPERINT и SEN_ICU_INTVOLUME · прерывистый режим и регулятор паузы.",
        "Салон" to "SW_ICU_SEATBELT · замок ремня. SW_ICU_STOP · педаль тормоза. SW_ICU_SHIFTR · признак заднего хода по каталогу.",
        "Кондиционер" to "SW_ICU_ACP · выключатель давления или термозащиты."
    )),
    "AC" to ("Климат-контроль" to listOf(
        "Комплектация" to "FNC_AC_EU5DUSTD и FNC_AC_EU5SISTD различают варианты оснащения пятидверного Civic.",
        "Работа компрессора" to "Открой «Климат» в разделе «Анализ». Запрос, команда муфте и давление доступны по данным двигателя."
    )),
    "SRS06" to ("Подушки и ремни" to listOf(
        "Коды в режиме фиксации" to "TCSTATLC и TCSTATLP · наличие текущих и прежних кодов в памяти блока. По этим признакам нельзя оценить исправность системы."
    ))
)

@Composable internal fun EquipmentIndex() {
    Text("Справочник систем Civic FK2",style=MaterialTheme.typography.titleMedium,color=blue)
    Small("Здесь собраны названия и назначение параметров HDS. Прямой опрос этих блоков не выполняется.")
    guides.forEach { (system,guide) ->
        EquipmentGuide(system,"${guide.first} · $system")
        HorizontalDivider()
    }
}

@Composable internal fun EquipmentGuide(system: String,label: String="Что можно проверить") {
    val (title,fields)=guides[system] ?: return
    var open by remember(system) { mutableStateOf(false) }
    TextButton(onClick={ open=true }) { Text(label) }
    if (open) AlertDialog(onDismissRequest={ open=false },title={ Text(title) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Small("Справочник HDS для Civic FK2. Показания блока в отчёте не сохраняются.")
                fields.forEach { (label,body) ->
                    Text(label,style=MaterialTheme.typography.titleMedium,color=blue)
                    Text(body)
                }
            }
        },confirmButton={ TextButton(onClick={ open=false }) { Text("Закрыть") } })
}
