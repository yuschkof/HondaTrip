# Как устроен H-Shift

[Инструкции](../AGENTS.md) · [Разработка](DEVELOPMENT.md) · [Обоснование решений](DECISIONS.md)

Android — [один модуль `:app`](../android/settings.gradle). Исходники находятся в [io.hondatrip](../android/app/src/main/java/io/hondatrip/). Для работы на телефоне нужны только приложение и, для живых данных, сопряжённый адаптер. Ноутбук с HIM и Node.js используются отдельно.

## Сеанс на телефоне

```mermaid
flowchart TD
    UI["MainActivity · Compose"] -->|Intent| S["TripService"]
    S -->|connect| P["Polling + Cadence"]
    P -->|запрос| W["Wire · Bluetooth SPP"]
    W -->|ответ ELM327| E["Elm.parse · ISO-TP"]
    E -->|полезные данные| D["Decoder"]
    S -->|play| R["ReplayCursor · позиция повтора"]
    R --> A["Archive.parse · TSV или CSV"]
    A -->|записанный ответ| D
    D -->|показания| T["TripService.accept · Sample"]
    P -->|команды AT и ошибки| T
    T --> J["Journal · файлы в trips"]
    T --> M["ThermalMonitor и статистика"]
    M --> V["Panel"]
    V -->|снимок состояния| UI
```

[MainActivity](../android/app/src/main/java/io/hondatrip/MainActivity.kt) показывает выбор адаптера и профиля, запрашивает разрешения и запускает [TripService](../android/app/src/main/java/io/hondatrip/TripService.kt). Пустой `source` означает Bluetooth, непустой — локальное воспроизведение. Флаг `probe` ограничивает живой сеанс проверкой связи. Кнопка записи управляет отдельным журналом внутри сеанса.

Сервис допускает один сеанс. Обмен и повтор идут в рабочем потоке `HondaTrip`. Сервис показывает уведомление, удерживает `PARTIAL_WAKE_LOCK` и принимает команды записи через очередь. При завершении закрывает сокет и журналы, освобождает блокировку. Типы фоновой службы объявлены в [манифесте](../android/app/src/main/AndroidManifest.xml).

### Живой опрос

В режиме замера [PollTest](../android/app/src/main/java/io/hondatrip/PollTest.kt) собирает статистику после инициализации в течение минуты. Отдельный [CanCheck](../android/app/src/main/java/io/hondatrip/CanCheck.kt) использует подтверждённую скорость шины для того же адаптера в текущем процессе. Приём ATMA исключает одновременный диагностический опрос. В память попадают счётчики идентификаторов, содержимое кадров в журнал не пишется.


1. [Polling](../android/app/src/main/java/io/hondatrip/Polling.kt) настраивает ELM, определяет CAN и поддерживаемые PID. Группы Honda доступны в профиле FK2 при 29-битной адресации. [Список команд и условия перехода на OBD-II](../README.md#elm327).
2. [Cadence](../android/app/src/main/java/io/hondatrip/Cadence.kt) задаёт план и паузы. `Rotation` в [Decoder.kt](../android/app/src/main/java/io/hondatrip/Decoder.kt) пропускает отключённые запросы. Сервис собирает время между ответами групп по отдельности.
3. Для каждого диагностического запроса проверяется `allowed`. [Wire и Elm](../android/app/src/main/java/io/hondatrip/Elm.kt) обмениваются строками с адаптером, собирают кадры ISO-TP и проверяют адрес. Декодер сверяет ответ с запросом, для Honda проверяет маску и преобразует байты в значения.
4. `Sample` содержит времена, запрос, исходный ответ, статус и необязательный результат декодирования. При ошибке группы её значения убираются с панели. Диагностическая запись сохраняет и неудачные попытки.

### Диагностика и история

В обычном сеансе [VehicleSession](../android/app/src/main/java/io/hondatrip/VehicleSession.kt) передаёт задачу потоку опроса. Идентификация выполняется после определения CAN. Расширенная проверка и первый стоп-кадр запускаются пользователем между циклами. [VehicleObd](../android/app/src/main/java/io/hondatrip/VehicleObd.kt) разбирает ответ выбранного ЭБУ. Эти транзакции не создают `Sample`, поэтому исходные ответы и их фрагменты не попадают в журнал ELM и CSV. Запрос сохранённых кодов `03` проходит через журнал ELM и отдельно от телеметрии.

[Импорт HDS](../android/app/src/main/java/io/hondatrip/HdsReports.kt) читает AHC и DTC из выбранных файлов. [История](../android/app/src/main/java/io/hondatrip/HdsHistory.kt) записывает нормализованные проверки через `AtomicFile` в `noBackupFilesDir`. Источник, состав блоков и локальный отпечаток VIN ограничивают выбор предыдущей проверки. Импорт не обращается к адаптеру.

### Панель и время

`TripService.publish()` создаёт снимок `Panel`. Compose читает его примерно каждые 100 мс на активной панели и 250 мс в остальных случаях. Этот интервал не определяет частоту запросов ELM. [Dashboard](../android/app/src/main/java/io/hondatrip/Dashboard.kt) и [Instrument](../android/app/src/main/java/io/hondatrip/Instrument.kt) рисуют панель, [Sensors](../android/app/src/main/java/io/hondatrip/Sensors.kt) использует [SensorCatalog](../android/app/src/main/java/io/hondatrip/SensorCatalog.kt) для группировки и поиска. В `SharedPreferences("display")` хранятся тема, темп, приоритет опроса и [раскладка блоков](../android/app/src/main/java/io/hondatrip/LayoutEditor.kt).

- В живом сеансе задержки измеряются по монотонным часам. Для сопоставления с другими записями сохраняется UTC. Разница между ответами `2480` и `2610` не измеряет длительность переключения.
- Для меток передач отдельный поток читает архив до конца или до 5000 меток без изменения показаний. В повторе [ReplayCursor](../android/app/src/main/java/io/hondatrip/Replay.kt) читает строки до выбранного момента включительно. График, частоты, возраст показаний и [ThermalMonitor](../android/app/src/main/java/io/hondatrip/Warmup.kt) используют время исходных ответов. Скорость меняет только продвижение по записи.
- При переходе вперёд сервис обрабатывает пропущенные ответы без задержек. При переходе назад он очищает состояние повтора и восстанавливает его с начала файла. Так сохраняется история прогрева и ошибок без загрузки всего CSV в память. Пока пишется фрагмент, сервис блокирует перемотку, чтобы сохранить порядок ответов.

### Хранение и импорт

[Journal](../android/app/src/main/java/io/hondatrip/Journal.kt) пишет в `filesDir/trips`. Журнал ELM открывается при подключении. Запись поездки начинается по действию пользователя и пропускает AT-команды и `0100`. При штатном завершении `.part` становится `.csv`. Без активного сеанса `Journal.recover` восстанавливает целые строки, сохраняя оборванный оригинал как `.partial`.

[TripImport](../android/app/src/main/java/io/hondatrip/TripImport.kt) проверяет размер, заголовок, профиль первой строки и декодируемость успешных ответов. Для выявления дубликатов используется часть SHA-256 файла. Импортированный CSV доступен для повтора и локального расчёта сводки FK2. [Формат и категории файлов](../android/README.md#журнал).

### Дневник автомобиля

При обычном подключении FK2 [HealthCollector](../android/app/src/main/java/io/hondatrip/HealthJournal.kt) получает декодированные ответы и передаёт их в [DiaryStats](../android/app/src/main/java/io/hondatrip/DiaryStats.kt). Разбор FK2 CSV использует тот же сборщик. Состояние регистров 24D5 отслеживает ShiftHistory. Времена эпизодов относятся к получению ответа. Отсутствующий ответ сбрасывает контекст своей группы.

[DiaryStore](../android/app/src/main/java/io/hondatrip/DiaryStore.kt) хранит сводки и отметки в SQLite в noBackupFilesDir. Ключ сводки состоит из автомобиля и идентификатора сеанса. Примерно раз в две минуты поступления ответов сохраняется неполная версия. Завершение сеанса обновляет ту же строку. В одной сводке остаются до 512 последних эпизодов и ссылки на интервалы отдельных CSV. Повтор открывает исходную запись локально. Воспроизведение не добавляет поездку.

При первом открытии транзакция переносит старый health-journal.bin в профиль Civic FK2. Исходник сохраняется. Формат сводок v3 читает v1 и v2. Разбор сохранённых CSV может дополнить старые сводки. [DiaryTrends](../android/app/src/main/java/io/hondatrip/DiaryTrends.kt) исключает старый формат и неполные сеансы из сравнений. [Сценарии дневника](../android/README.md#дневник-деградации).

## Откуда берутся данные для APK

```mermaid
flowchart LR
    P["profiles · профиль FK2 и signals.json"] --> G["Gradle · tripAssets"]
    C["samples/trips · CSV"] --> G
    R["samples/replay · JSONL"] --> G
    G --> D["catalog.tsv"]
    G --> A["parking.tsv и shift.tsv"]
    D --> K["Android и JUnit"]
    A --> K
    P -->|signals.json| N["Node.js · контроль декодера"]
    R --> N
    C --> N
    P -->|signals.json| H["Windows · ресурс сборки"]
```

[assets.gradle](../android/app/assets.gradle) привязывает `tripAssets` к `preBuild` и задачам `Test`. Результаты находятся в `android/app/build/generated/tripAssets/`. Для изменения состава сигналов сверяй [профиль](../profiles/honda-fk2-ishift.json), [каталог](../profiles/signals.json), маски в декодере и тесты. Встроенные записи содержат времена и ответы. Архивные запросы не исполняются.

[Windows/HIM](HondaTrip.md) использует [Direct.cs](../windows/Direct.cs) для обмена через драйвер, [Session.cs](../windows/Session.cs) для опроса и [Signals.cs](../windows/Signals.cs) для декодирования. [Инструменты Node.js](analysis.md) восстанавливают контрольные записи и позволяют сравнить результаты. Сырые захваты USB для обычной сборки не требуются.
