package io.hondatrip

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale
import kotlin.properties.ReadOnlyProperty

@Volatile internal var english = false
internal val uiLocale get() = if (english) Locale.ENGLISH else Locale.forLanguageTag("ru")
internal val decimalSeparator get() = if (english) '.' else ','

// Cached tables must follow configuration changes even if the process stays alive.
internal fun <T> languageValue(build: () -> T): ReadOnlyProperty<Any?, T> {
    val ru = lazy(build)
    val en = lazy(build)
    return ReadOnlyProperty { _, _ -> if (english) en.value else ru.value }
}

class ShiftApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        updateLanguage(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLanguage(newConfig)
    }

    private fun updateLanguage(config: Configuration) {
        val override = languageOverride()
        setLanguage(override.ifEmpty { config.locales[0].language })
    }
}

internal fun Context.languageOverride(): String =
    if (Build.VERSION.SDK_INT >= 33)
        getSystemService(LocaleManager::class.java).applicationLocales.let {
            if (it.isEmpty) "" else it[0].language
        }
    else getSharedPreferences("display", Context.MODE_PRIVATE).getString("language","").orEmpty()

internal fun MainActivity.selectLanguage(tag: String) {
    if (languageOverride()==tag) return
    if (Build.VERSION.SDK_INT >= 33) {
        getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
    } else {
        getSharedPreferences("display",Context.MODE_PRIVATE).edit { putString("language",tag) }
        setLanguage(tag.ifEmpty { application.resources.configuration.locales[0].language })
        recreate()
    }
}

private fun setLanguage(language: String) {
    val previous = english
    english = language != "ru"
    if (previous != english) TripService.instance?.refreshNotification()
}

// Decoder and ELM statuses also occur in older CSV files. Keep the wire and log
// values stable and translate only at the presentation boundary.
internal fun statusText(raw: String): String {
    if (!english) return raw
    if (raw.startsWith("Не подтверждено • "))
        return "Unconfirmed • " + statusText(raw.removePrefix("Не подтверждено • "))
    return when (raw) {
        "Маска PID" -> "PID mask"
        "Обрыв ответа" -> "Truncated response"
        "Неполный ответ" -> "Incomplete response"
        "Адрес OBD" -> "OBD address"
        "Другой PID" -> "Unexpected PID"
        "Неизвестный PID" -> "Unknown PID"
        "Другой ЭБУ" -> "Unexpected ECU"
        "Другой DID" -> "Unexpected DID"
        "Неизвестный ответ" -> "Unknown response"
        "Обороты вне диапазона" -> "RPM out of range"
        "Напряжение TCM" -> "TCM voltage"
        "Ход сцепления" -> "Clutch travel"
        "Нет приглашения ELM" -> "No ELM prompt"
        "Нет адреса CAN" -> "Missing CAN address"
        "Пустой ответ" -> "Empty response"
        "Другой адрес CAN" -> "Unexpected CAN address"
        "Кадр CAN" -> "CAN frame"
        "Лишний кадр" -> "Extra frame"
        "Длина ISO-TP" -> "ISO-TP length"
        "Начало ISO-TP" -> "ISO-TP start"
        "Порядок ISO-TP" -> "ISO-TP sequence"
        "Обрыв кадра" -> "Truncated frame"
        "Тайм-аут ELM" -> "ELM timeout"
        "Обрыв Bluetooth" -> "Bluetooth disconnected"
        "Переполнение ELM" -> "ELM overflow"
        "Некорректная строка CAN" -> "Invalid CAN line"
        "формат" -> "format"
        else -> when {
            raw.startsWith("Отказ ЭБУ ") -> "ECU rejected " + raw.substringAfter("Отказ ЭБУ ")
            raw.startsWith("Неизвестный DID ") -> "Unknown DID " + raw.substringAfter("Неизвестный DID ")
            raw.startsWith("Маска ") -> "Mask " + raw.substringAfter("Маска ")
            raw.startsWith("ELM отказал ") -> "ELM rejected " + raw.substringAfter("ELM отказал ")
            else -> raw
        }
    }
}
