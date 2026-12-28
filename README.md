<p align="center"><img src="docs/screenshots/h-shift.svg" width="72" alt=""></p>
<h1 align="center">H-Shift</h1>
<p align="center">
  <strong>See what the engine and i-SHIFT gearbox are doing together</strong><br>
  Honda Civic 5D FK2 · Android 8+ · Bluetooth Classic ELM327
</p>

<p align="center">
  <a href="https://github.com/yuschkof/HondaTrip/releases/latest"><img src="https://img.shields.io/github/v/release/yuschkof/HondaTrip?label=Android&amp;color=bb245d" alt="Android release"></a>
  <a href="https://github.com/yuschkof/HondaTrip/actions/workflows/android-release.yml"><img src="https://github.com/yuschkof/HondaTrip/actions/workflows/android-release.yml/badge.svg?branch=main" alt="Android CI"></a>
  <a href="https://github.com/yuschkof/HondaTrip/actions/workflows/reference.yml"><img src="https://github.com/yuschkof/HondaTrip/actions/workflows/reference.yml/badge.svg?branch=main" alt="Reference CI"></a>
  <a href="https://github.com/yuschkof/HondaTrip/actions/workflows/codeql.yml"><img src="https://github.com/yuschkof/HondaTrip/actions/workflows/codeql.yml/badge.svg?branch=main" alt="CodeQL"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/code-MIT-195ca3" alt="MIT"></a>
</p>

<p align="center">
  <strong><a href="https://github.com/yuschkof/HondaTrip/releases/latest">Download APK</a></strong> &nbsp; · &nbsp;
  <strong><a href="https://yuschkof.github.io/HondaTrip/?lang=en">Interactive reference</a></strong> &nbsp; · &nbsp;
  <a href="#elm327">What the app sends</a> &nbsp; · &nbsp;
  <a href="README.ru.md">Русский</a>
</p>

<p align="center">
  <a href="docs/screenshots/en-civic.png"><img width="23%" src="docs/screenshots/en-civic.png" alt="Civic dashboard during recording with simulated sensor readings"></a>
  <a href="docs/screenshots/en-connect.png"><img width="23%" src="docs/screenshots/en-connect.png" alt="ELM327 connection and demo drives"></a>
  <a href="docs/screenshots/en-read.png"><img width="23%" src="docs/screenshots/en-read.png" alt="Requested and actual clutch position during replay"></a>
  <a href="docs/screenshots/en-learning.png"><img width="23%" src="docs/screenshots/en-learning.png" alt="Learned contact points and friction coefficients"></a>
</p>
<p align="center"><sub>H-Shift 1.5.0 · Pixel 9 emulator · Civic dashboard recording simulated data</sub></p>

## Take a demo drive

**No car or adapter required.** Open **D/R manoeuvres**, seek to **00:58** and choose **Sensors → Gearbox**. Compare the clutch position requested by the transmission with the actual position. Open **Analysis → i-SHIFT learning** to see the three contact points and friction coefficients. The screenshots above use the Android emulator.

H-Shift records engine and transmission readings on your phone. Mark a moment, replay it at your own pace or export a CSV. The app works offline. It contacts GitHub when you manually check for updates.

| What are you looking for? | Start here |
| --- | --- |
| A clutch that gets hot in traffic | [Clutch temperature](https://yuschkof.github.io/HondaTrip/?lang=en#signals/TCM_CLTMP) and [heat during manoeuvres](https://yuschkof.github.io/HondaTrip/?lang=en#guide/heat) |
| A fault code from a scan | [Look up a code by module](https://yuschkof.github.io/HondaTrip/?lang=en#faults) or try [P19E7](https://yuschkof.github.io/HondaTrip/?lang=en#faults/i-SHIFT-P19E7) |
| An explanation of clutch learning | [Contact points](https://yuschkof.github.io/HondaTrip/?lang=en#guide/learning) and [stage-specific HDS checks](https://yuschkof.github.io/HondaTrip/?lang=en#guide/exceptions) |
| A shift that felt slow | [What the sample rate can tell you](https://yuschkof.github.io/HondaTrip/?lang=en#guide/shifts) |

On the FK2 with the R18A2 engine, **Analysis → Engine** shows the Check Engine light, engine DTC count, idle throttle learning and fan command. Compare the current and average oil levels with the low level threshold, or check VTEC oil pressure alongside the sensor voltage. These readings use existing replies and add no CSV columns.

The [bilingual reference](https://yuschkof.github.io/HondaTrip/?lang=en) includes 276 parameters, 2,267 fault entries and 13 guides. Lookups run in your browser. The catalog covers more modules than the app can query directly.

## Connect your car

1. Get the APK from [the latest stable release](https://github.com/yuschkof/HondaTrip/releases/latest). Check the file against the SHA-256 in the release notes. [APK verification](.github/SECURITY.md).
2. While parked, pair a **Bluetooth Classic SPP** ELM327 in Android and close other apps using the adapter. BLE and Wi-Fi adapters are unsupported.
3. Choose **Honda FK2** for the European 2007 Civic 5D with the R18A2 engine and i-SHIFT. Other vehicles can try **OBD-II** for supported standard parameters. The FK2 name alone does not establish compatibility.
4. Turn on the ignition and check the connection while parked. Review which modules replied. Configure the dashboard before driving. Connect for live readings and start recording if you want a saved trip.

### What you can inspect

- **Dashboard** · Choose Civic or Detailed, arrange sensor groups and follow oil, coolant, gear, slip, fuel mixture and clutch temperature. The warm-up indicator is an estimate.
- **Replay** · Seek to a timestamp, change playback speed, add bookmarks and review the clutch trace. Missing data stays missing. The interval between samples is not the duration of a shift.
- **Analysis** · Check learning status, compare imported HDS reports, inspect electrical and climate readings, or look up a code. Shift timing registers are provisional. ABS and VSA data come indirectly from the transmission.
- **Settings** · Choose English or Russian, change polling priorities and check for stable updates. [Obtainium](https://github.com/ImranR98/Obtainium) users can track this repository.

<a id="elm327"></a>
## What the app sends over ELM327

**Read-only vehicle access.** H-Shift does not clear faults, code modules, actuate hardware, run clutch learning or flash firmware. A clutch command on a chart is the target set by the transmission itself. Replay never sends data from a file to the car.

| Destination | Example | Purpose |
| --- | --- | --- |
| Adapter | `ATZ` | Restarts the adapter only |
| Engine | `01 0C` | Reads engine speed |
| OBD-II | `03` | Requests stored codes on demand |
| Identification | `09 02` | Checks VIN support and reads the vehicle ID on normal connection. The full VIN is not saved. |
| Readiness and freeze frame | `01 01`, `02 02 00` | Optional checks while parked outside recording |
| FK2 transmission | `22 24 D0` | Reads the clutch group. A positive response begins with `62 24 D0`. |

The normal connection, stored-code scan and optional OBD reports are separate operations. The enhanced OBD checks were tested on a simulator and still need confirmation on the vehicle. Direct i-SHIFT and ABS fault reads are unverified. The optional passive CAN check does not poll sensors or store raw frames.

<details>
<summary><strong>Adapter settings, supported requests and protocol limits</strong></summary>

### Adapter setup

| Commands | Purpose |
| --- | --- |
| `ATZ` → `ATE0` → `ATL0` → `ATS0` → `ATH1` | Reset adapter, disable echo, line feeds and spaces, show headers |
| `ATCAF1`, `ATCFC1` | CAN formatting and automatic flow control for ISO-TP |
| `ATSP0`, then `ATDPN` | Detect the protocol and read it after the initial queries. Polling continues for CAN protocols 6–9. |
| `ATCP18`, `ATSHDA10F1`, `ATCRA18DAF110` | Engine request header and response filter for ECU 10 |
| `ATSHDA1EF1`, `ATCRA18DAF11E` | i-SHIFT header and filter |

The first engine request uses standard OBD addressing. The app derives the ECU address for directed reads from the 29-bit reply. If the adapter rejects Honda addressing, H-Shift restores adapter defaults with `ATD`, reapplies `ATE0 ATL0 ATS0 ATH1 ATCAF1` and selects `ATSP7` or `ATSP9` for OBD-only polling.

### Standard OBD-II

| Requests | Data |
| --- | --- |
| `010C`, `0100` | Initial RPM and support mask. Supported fields are then read individually. |
| `0104`, `0105`, `0106`, `0107` | Engine load, coolant and fuel trims |
| `010B`, `010C`, `010D`, `010E`, `010F`, `0110`, `0111` | Intake pressure, RPM, speed, timing, air temperature, air flow and throttle |
| `03` | Stored codes from the selected ECU. The reply starts with `43`. |
| `0900`, `0902` | VIN support and identification. Skipped for connection checks, benchmarking and passive CAN. |
| `0900`, `0904`, `0906` | Calibration IDs and CVNs on request |
| `0100`, `0120`, `0140` → `0101`, `0141`, `0121`, `0130`, `0131`, `014D`, `014E` | Support masks, MIL, readiness and counters |
| `020000`, `020200` → `020400`, `020500`, `020600`, `020700`, `020B00`, `020C00`, `020D00`, `020F00`, `021000`, `021100` | Supported data from the first freeze frame when the ECU reports a cause |

### Honda FK2 on 29-bit CAN

The connection check retries supported RPM and probes `2224D0`, `222480`, `222490`, `222610` and `222663`. Only a normal connection continues with repeated reads.

| Module | Permitted group reads |
| --- | --- |
| i-SHIFT | `222480` `222481` `222490` `2224D0` `2224D1` `2224D2` `2224D3` `2224D5` |
| PGM-FI | `222610` `222611` `222612` `222613` `222660` `222661` `222662` `222663` `222664` `222665` `222666` `222668` `22266F` `222670` |

[Request filter](android/app/src/main/java/io/hondatrip/Elm.kt) · [Polling](android/app/src/main/java/io/hondatrip/Polling.kt) · [Tests](android/app/src/test/java/io/hondatrip/CoreTest.kt) · [Vehicle profile](profiles/honda-fk2-ishift.json)

</details>

After disconnecting, export the ELM log from Trips. `request_hex` is the adapter request and `elm_raw` is the response. The log includes the connection check, but excludes the separate identification, enhanced OBD and freeze-frame exchanges. Review timestamps and identifiers before sharing any export.

## Build and contribute

Clone the whole repository. Open `android/` in Android Studio or set `JAVA_HOME` and `ANDROID_HOME` for JDK 17 or 21, Android SDK Platform 36 and Build Tools 35.0.0.

```sh
cd android
./gradlew testDebugUnitTest assembleDebug lintDebug
```

On Windows, use `.\gradlew.bat`. The debug package is `io.hondatrip.dev` and installs alongside `io.hondatrip`. Release signing is separate. [Release history](https://github.com/yuschkof/HondaTrip/releases) · [Signing certificate](android/signing.sha256)

| Directory | Contents |
| --- | --- |
| [android](android/README.md) | Kotlin and Compose app, vehicle connection, dashboard and replay |
| [site](site/README.md) | Static bilingual reference, evidence and publishing workflow |
| [profiles](profiles/) | Vehicle definitions, sensor help and fault catalogs |
| [windows](docs/HondaTrip.md) | Separate Windows logger for HIM |
| [tools](tools/) and [samples](samples/) | Decoders, APK verifier and regression fixtures |

[Contributing](CONTRIBUTING.md) · [Report a bug](https://github.com/yuschkof/HondaTrip/issues/new/choose) · [Architecture (RU)](docs/ARCHITECTURE.md) · [Developer guide (RU)](docs/DEVELOPMENT.md)

## License

Original project code is available under the [MIT License](LICENSE). Third-party components, diagnostic data, trademarks, images and recordings are outside this grant. H-Shift is an independent project with no affiliation to Honda Motor Co.
