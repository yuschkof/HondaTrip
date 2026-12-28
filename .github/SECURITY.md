# Security and APK verification

[По-русски](#проверка-apk)

## Reporting a security issue

Do not publish vulnerability details, personal trip logs, vehicle IDs, adapter addresses, signing material or credentials. If GitHub offers private vulnerability reporting for this repository, use it. Otherwise ask [the maintainer](https://github.com/yuschkof) for a private contact channel in an issue without disclosing the details. For ordinary bugs use the [issue forms](https://github.com/yuschkof/HondaTrip/issues/new/choose).

## Verify the Android app

1. Download the APK from [official releases](https://github.com/yuschkof/HondaTrip/releases/latest). Compare its SHA-256 with that release's notes.
2. Check the package name and signer. The stable package is `io.hondatrip`. Pull request and debug builds use `io.hondatrip.dev` and a different key. The [pinned certificate digest](../android/signing.sha256) and file hash describe different things.
3. With a JDK and Android SDK Build Tools installed, follow the setup below and use the verifier from the corresponding release tag. For example, for v1.5.0 run `java tools/VerifyApk.java HondaTrip-1.5.0.apk` from the repository root. Stop if verification fails.

The manual GitHub update check needs internet access. Trips and adapter logs are stored locally. The [request filter](../android/app/src/main/java/io/hondatrip/Elm.kt) restricts the Android app to read-only vehicle access.

## Проверка APK

## APK 1.5.0

Скачай [HondaTrip-1.5.0.apk](https://github.com/yuschkof/HondaTrip/releases/download/v1.5.0/HondaTrip-1.5.0.apk) и сверь SHA-256 с [заметками к выпуску](https://github.com/yuschkof/HondaTrip/releases/tag/v1.5.0). Пакет `io.hondatrip`, код версии 8. Из корня репозитория на теге `v1.5.0` выполни `java tools/VerifyApk.java HondaTrip-1.5.0.apk`. В этой версии разрешение `INTERNET` нужно для ручной проверки обновлений в настройках.

## APK 1.4.0

Скачай [HondaTrip-1.4.0.apk](https://github.com/yuschkof/HondaTrip/releases/download/v1.4.0/HondaTrip-1.4.0.apk). Для сверки файла смотри SHA-256 в [заметках к выпуску](https://github.com/yuschkof/HondaTrip/releases/tag/v1.4.0). Пакет `io.hondatrip`, код версии 7. Из корня репозитория на теге `v1.4.0` выполни `java tools/VerifyApk.java HondaTrip-1.4.0.apk`. Проверка сравнит сертификат с закреплённым отпечатком, сверит разрешения и проверит, что отладка отключена.

## APK 1.3.1

Для [предварительной версии 1.3.1](https://github.com/yuschkof/HondaTrip/releases/tag/v1.3.1) используй файл `HondaTrip-1.3.1.apk`. SHA-256 APK приведён в заметках к выпуску. Проверь его отдельно от сертификата. Для проверки подписи выполни `java tools/VerifyApk.java HondaTrip-1.3.1.apk` в окружении, описанном ниже. Пакет `io.hondatrip`, код версии 6.

## APK 1.2.0

Скачай [HondaTrip-1.2.0.apk из предварительного релиза](https://github.com/yuschkof/HondaTrip/releases/tag/v1.2.0). Имя файла осталось от HondaTrip. На телефоне приложение называется H-Shift.

| Что проверяем | Ожидаемое значение |
| --- | --- |
| Пакет и код версии | `io.hondatrip` · `4` |
| SHA-256 файла 1.2.0 | `da79e9a5c5d1e335b5ac7c7f1572c80a290d326273a25c544b37601b512e97a2` |
| SHA-256 сертификата | `6156a838be9839d2fcaedcf6b634af05f963bc13b745fdcc7a6584a8bf823eab` |

Хеш файла меняется от версии к версии. В PowerShell используй `Get-FileHash HondaTrip-1.2.0.apk -Algorithm SHA256`, в Linux — `sha256sum HondaTrip-1.2.0.apk`. Если результат отличается от указанного для этой версии, не устанавливай файл.

Сертификат связывает обновление с установленной версией. Для совместимости сохранён исходный отладочный ключ HondaTrip 1.0.0. У APK 1.2.0 отладка отключена. Отпечаток можно независимо сверить с ранее сохранённым APK через `apksigner verify --print-certs` из Android SDK. Совпадение подписи подтверждает использование того же ключа. Оно само по себе не доказывает безопасность кода.

## Проверка из исходников

Из корня клона на JDK 21 с заданным `ANDROID_HOME` и Android SDK Build Tools 35.0.0 запусти

```sh
java tools/VerifyApk.java HondaTrip-1.2.0.apk
```

[Скрипт](../tools/VerifyApk.java) проверяет подпись через apksigner, сверяет [отпечаток](../android/signing.sha256), пакет, флаг отладки и разрешения готового APK. В списке разрешены подключение к сопряжённому Bluetooth-адаптеру, фоновая служба, уведомления, удержание процессора и внутреннее разрешение AndroidX. В версиях до 1.4.0 включительно нет разрешения на интернет. С кода версии 8 требуется также `INTERNET` для [ручной проверки обновлений](../android/app/src/main/java/io/hondatrip/Updates.kt). Доступ к геолокации и разрешение установки пакетов не используются.

Чтобы сравнить содержимое с локальной сборкой, используй [инструкцию по сборке](../android/README.md#сборка) и исходники той же версии. Для 1.4.0 возьми актуальный `tools/VerifyApk.java` из `main`. На самом теге проверяющий скрипт знает только старое имя JAR-подписи. В Linux и macOS выполни

```sh
(cd android && ./gradlew assembleRelease)
java tools/VerifyApk.java HondaTrip-1.4.0.apk android/app/build/outputs/apk/release/app-release-unsigned.apk
```

В PowerShell для сборки подойдёт `android\gradlew.bat -p android assembleRelease`. На теге `v1.4.0` Windows записывает TSV с CRLF. Для побайтового сравнения с выпуском используй сборку в Linux или исправленный `android/app/assets.gradle` из `main`, который записывает LF на всех платформах.

После проверки сертификата скрипт сравнивает имена и SHA-256 распакованных файлов. Он исключает только один полный комплект добавленных файлов JAR-подписи в `META-INF` — `MANIFEST.MF`, файл `.SF` и одноимённый блок `.RSA`, `.DSA` или `.EC`. Остальные файлы сравниваются без нормализации. Другая версия инструментов может дать расхождения. Проверка не сравнивает метаданные ZIP и не заменяет ревью кода.

## Данные машины

Проверь [запросы к ELM327](../README.md#elm327) и [разрешения приложения](../android/app/src/main/AndroidManifest.xml). При проверке связи создаётся локальный журнал даже без записи поездки. Экспортированные файлы остаются там, куда ты их сохранил. Перед публикацией фрагмента убери время поездки, идентификаторы, адреса устройств и другие личные данные.

## Как сообщить о проблеме

Для обычной ошибки создай [Issue](https://github.com/yuschkof/HondaTrip/issues/new). Укажи версию приложения, Android, модель адаптера, профиль и шаги воспроизведения на стоянке или в режиме повтора.

Если проблема затрагивает безопасность, оставь в Issue только просьбу о приватной связи с [автором](https://github.com/yuschkof). Не публикуй детали уязвимости, ключи, полные журналы и данные автомобиля.
