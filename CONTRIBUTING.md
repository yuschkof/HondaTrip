# Contributing to H-Shift

English and Russian reports are welcome. Можно писать по-русски.

## Start with evidence

Use the [issue forms](https://github.com/yuschkof/HondaTrip/issues/new/choose) for reproducible bugs, adapter compatibility and reference corrections. Try the built-in demo first. If the problem only occurs on a vehicle, describe the environment and summarize the readings.

**Keep personal data private.** Do not post a VIN, registration, Bluetooth address, private trips, raw captures, signing files, proprietary diagnostics or firmware. Review the [security policy](.github/SECURITY.md) for sensitive reports. Never operate a phone while driving.

## Changes

1. Branch from `main` and keep one fix or feature per pull request. Describe the expected behaviour, what changed and what remains unverified.
2. Keep ECU access read-only. Do not bypass the request filter, add active routines or transmit data from imported files. Distinguish an absent measurement from zero.
3. Keep existing sensor keys, settings and CSV columns compatible. Edit the [profiles](profiles/) instead of generated tables. Match codes by module and code. Update both locales and distinguish observed results from hypotheses.
4. Include only material you have the right to share. Original code contributions are submitted under [MIT](LICENSE).
5. Add a regression test or a reproducible check. For UI work include screenshots with demo data only. Check both languages and large text.

## Checks

| Area | Run |
| --- | --- |
| Android | From `android/` run `./gradlew testDebugUnitTest assembleDebug lintDebug`. Windows uses `.\gradlew.bat`. See [setup](README.md#build-and-contribute). |
| Reference or profiles | Follow the [static build and validation steps](site/README.md#build-and-deploy). Check a code, a parameter and a guide in both languages. |
| Documentation | Follow changed links, preview Markdown and run `git diff --check`. |
| Vehicle data | Use existing test fixtures and [offline checks](docs/analysis.md). Never include an unredacted personal log. |

[Development guide in Russian](docs/DEVELOPMENT.md) · [Architecture](docs/ARCHITECTURE.md) · [Russian README](README.ru.md)
