# Разработка и проверка

[Инструкции для агента](../AGENTS.md) · [Архитектура](ARCHITECTURE.md) · [Что ещё не подтверждено](PROJECT_STATE.md)

## Окружение

Клонируй весь репозиторий. В Android Studio открой `android/`. Gradle читает `profiles/` и `samples/` уровнем выше. Настрой JDK, Android SDK и `adb` по [инструкции для Android](../android/README.md#сборка). Для совпадения с CI используй JDK 21, SDK Platform 36 и Build Tools 35.0.0.

Версии закреплены в [Gradle Wrapper](../android/gradle/wrapper/gradle-wrapper.properties) и [build.gradle](../android/app/build.gradle). Сейчас это Gradle 8.13, Android Gradle Plugin 8.13.0, Kotlin и Compose Compiler 2.0.21, JVM 17, Activity Compose 1.9.3, Material 3 1.3.1, JUnit 4.13.2. Подключаемые репозитории перечислены в [settings.gradle](../android/settings.gradle).

## Быстрый цикл Android

Команды ниже выполняются из `android/` в PowerShell. В Linux и macOS замени `.\gradlew.bat` на `./gradlew`. Для начала выбери отдельный тест по симптому. Например, чтобы проверить команды, которые видит имитатор ELM, выполни

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "io.hondatrip.CoreTest.readOnlyWireCommands"
```

Для проверки на устройстве собери DEV и посмотри список устройств. Если подключено несколько, добавь `-s SERIAL` после `adb` в командах установки и запуска.

```powershell
.\gradlew.bat :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n io.hondatrip.dev/io.hondatrip.MainActivity
```

У DEV отдельный идентификатор пакета. Класс запуска остаётся в пространстве имён `io.hondatrip`. При конфликте подписей не удаляй существующее приложение с поездками. Используй отдельный тестовый эмулятор.

## Что проверять по изменению

| Область | Первая проверка | Наблюдаемый результат |
| --- | --- | --- |
| ELM, протокол, профиль | [CoreTest](../android/app/src/test/java/io/hondatrip/CoreTest.kt) — `readOnlyWireCommands`, `switchEcusAndReconnect`, `elm`, `allColumns` | На имитаторе разрешены только ожидаемые команды и адреса. На машине отдельно проверь [связь на стоянке](../android/README.md#проверка-на-стоянке) и журнал ELM. |
| Темп опроса, прогрев | [PanelTest](../android/app/src/test/java/io/hondatrip/PanelTest.kt) — `backoffAndLimits`, `planPairsAndCoversAllQueries`, `warmupStates`, `staleWarningsAndRestart` | В повторе сравни состояния прогрева в одинаковых точках записи на разных скоростях. Реальную частоту оценивай по живым ответам. |
| Датчики, панель, тема | [SensorCatalogTest](../android/app/src/test/java/io/hondatrip/SensorCatalogTest.kt) и `PanelTest.groupOrderAndCoverage` | В «Стоянке» найди `24D0`, проверь единицы, поменяй порядок блоков и тему, перезапусти приложение и проверь сохранение. |
| CSV, фон, восстановление | `CoreTest.export`, `CoreTest.migrateTrip` | [Запиши повтор с погашенным экраном](../android/README.md#дома), экспортируй его, импортируй и открой. Повторный импорт того же файла должен распознать копию. |
| Каталог, декодер, образцы | `CoreTest.allColumns` и [четыре проверки Node.js 24](analysis.md#данные-и-воспроизведение) из корня | Сверь декодированные поля с образцами. Для `replay.cjs` нужны JSONL из репозитория, внешние пакеты npm не нужны. |

Обычные тесты используют встроенные образцы. `PanelTest.archiveThermalReplay` дополнительно читает локальные файлы при заданной `HONDA_LOCAL_CSV`. Условия описаны в [руководстве](../android/README.md#скорость-опроса). Не прикладывай личные CSV к коммиту или публичному отчёту.

## Полная проверка сборки

При изменениях, затрагивающих несколько компонентов или выпуск, используй набор задач из [Android CI](../.github/workflows/android-release.yml). Первая команда выполняется в `android/`, проверка APK — в корне.

```powershell
.\gradlew.bat --no-daemon testDebugUnitTest assembleDebug assembleRelease lintDebug
cd ..
java tools/VerifyApk.java --unsigned android/app/build/outputs/apk/release/app-release-unsigned.apk
```

Проверка с `--unsigned` сверяет пакет, флаг отладки и разрешения. Для подписанного файла используй [проверку сертификата и содержимого](../.github/SECURITY.md#проверка-из-исходников). [CodeQL](../.github/workflows/codeql.yml) отдельно анализирует Java/Kotlin при сборке Debug.

## Windows и HIM

[Инструкция Windows](HondaTrip.md) содержит команду сборки GUI и требования к драйверу. Для проверки алгоритма опроса без машины запусти из `windows/` в PowerShell

```powershell
& C:\Windows\Microsoft.NET\Framework\v4.0.30319\csc.exe /nologo /codepage:65001 /platform:x86 /main:ReplayTest /target:exe /out:PollReplay.exe Direct.cs Session.cs Signals.cs PollReplay.cs /r:System.Web.Extensions.dll /resource:../profiles/signals.json,signals.json
if ($LASTEXITCODE -eq 0) { .\PollReplay.exe }
```

[PollReplay](../windows/PollReplay.cs) ищет CSV относительно исполняемого файла и проверяет четыре режима с подставными ответами. Сборка Windows не входит в Android CI.

## Выпуск

Следуй [процедуре владельца](../android/README.md#сборка-на-github-с-пк-или-телефона). Проверь версию и код версии, заметки в [android/releases](../android/releases/) и целевой коммит. Для обычной проверки достаточно локальной сборки или CI на push/PR.

Ручной запуск из `main` владельцем может подписать APK даже при выключенном `publish`. Нужны отдельное согласование и подтверждение окружения `production`. При включённом `publish` текущий workflow создаёт обычный релиз без флага `--prerelease`. Не используй этот вариант для предварительной версии. Не перевыпускай существующий тег.
