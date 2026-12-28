# H-Shift Reference

[English](https://yuschkof.github.io/HondaTrip/?lang=en) · [Русский](https://yuschkof.github.io/HondaTrip/?lang=ru) · [H-Shift for Android](../README.md)

The page is static. Both languages and all search data ship in the HTML. There is no analytics, login, file upload, vehicle access or client-side API dependency. Search runs in the browser. Links such as [P19E7](https://yuschkof.github.io/HondaTrip/?lang=en#faults/i-SHIFT-P19E7) include the module to disambiguate codes.

## Data and interpretation

| Set | Public source | Interpretation |
| --- | --- | --- |
| 241 FK2 signals | [Signal definitions](../profiles/signals.json) | Data offsets start after the group identifier and include the presence mask. Labels and help are paired by key. |
| 11 generic sensors | [Decoder](../android/app/src/main/java/io/hondatrip/Decoder.kt) | Standard OBD-II PID names and units are mirrored in the builder. |
| 24 additional fields | [Diagnostic signals](../profiles/diagnostic-signals.json) | 24D5 stores the last upshift duration for each gear pair in 10 ms steps. R18A2 readings include the fan command, average oil level, low level threshold, VTEC sensor voltage, idle throttle learning, MIL and engine DTC count. |
| Fault entries | [English](../profiles/faults-en.json) · [Русский](../profiles/faults.json) | Same system and code must match in both locales. Catalog coverage exceeds live scan support. |
| Research | [Bilingual articles](guide.json) | Original summaries of service logic, aggregate observations, and limits of the evidence. |
| Interactive i-SHIFT study (RU) | [Template](research.html) · [Snapshot](research.json) · [Simulators](research.js) | Static RPJ and HDS analysis, indexed from both languages. The study has no connection to a vehicle. |

### Interactive study

The guide and home page link to `research.html`. The eight chapters have stable fragment links from `#shifts` through `#tuning`. The labels `seen`, `inferred` and `unknown` separate direct observations, interpretations and missing evidence. Vehicle observations cannot establish the calibration of 3160. Only 3350, 3270 and the two 4050 modes have comparison curves. The 4050 simulation uses the 3360 brake table and the EXTRA maps use the base braking table, as in the original model.

The build uses the checked-in snapshot. To refresh it locally, pass the study directory containing `site_data.json`, `did_ram_map.csv` and `dtc_master_table.txt` to [the importer](import_research.py). It also reads `shifts.csv` from the parent directory. Review the resulting diff before committing. The 210 scatter points contain only the two gears, speed, accelerator percentage and brake flag. The snapshot preserves all 451 DID offsets, including unmapped entries in 24F1, and 77 DTC records. Never add the source recordings, archives or firmware images to the public artifact.

```sh
python site/import_research.py Expanded/HDS-Discovery/RPJ-2018/tcm-firmware-re
```

The friction simulator applies the spread cap after centering. Repeated manual adjustments can therefore produce a sum other than 810. The interface flags this case. The road observations below cover a different analysis of the same vehicle.

### Service logic

This is an independent interpretation of HDS PC 3.104.024. Static analysis followed relative references, callback targets and named status screens in the PC learning wizard. Diagnostic screens were cross-checked with parameter help, 61 i-SHIFT code mappings and calibration bounds. No service operations were run on a vehicle.

- Contact learning uses separate completion bits and numeric range checks. TP1, TP2 and TP3 correspond to long, medium and short-term readings. The dynamic wizard places the friction phase between TP2 and TP3.
- The post-stage exception lists narrow from 29 to 28 to 26 codes, then to P19E7 alone, then no recognized exceptions. The matrix in [app.js](app.js) applies only to this wizard. It does not recommend disregarding any fault.
- The timing estimates are based on repeated timer patterns and two explicitly named five-second selector conditions. Internal status meanings are inferred from control flow. Neither the TCM learning formula nor nonvolatile memory integrity was established.
- Two catalog snapshots (2018 and 2021) agree on 16 RPJ entries and 31 version pairings. Neither provides a 3360 change log. [Honda UK’s transmission note](https://8g.hondaclub.cz/files/service_bulletin/Tips_09.pdf) refers to SJ-04-006-01-UK, HUK00000001377 and SK-04-003-00. Their full texts were unavailable. The [2006 mechanical selection note](https://8g.hondaclub.cz/files/service_bulletin/HUK000000000844.pdf) concerns a different model year.

### Road observations

Eight recordings from one car were analyzed locally. The bilingual guide summarizes aggregate findings. Missing samples were excluded, observations were ordered by receipt time and transitions were never joined across files.

- Among 272 friction readings, there were 265 within-file intervals. General changed in 41. The other three changed together twice at intervals of 18 and 34 seconds between observations. A single shift cannot be identified as the cause.
- The 234 adjacent shifts use a stable starting gear in automatic D, an unchanged adjacent target and a confirmed match. Cancelled or ambiguous requests are excluded. The figure measures sampling coverage, not reliability. A separate exploratory model for shifts from second identified 37 of 41 requests but produced 83 false positives. It is unsuitable for warnings.
- Voltage counts use seven recordings, starting five seconds into each file with engine speed at least 500 rpm. Gear proximity used a ±1.7 s window. The observed associations do not establish causation.

## Build and deploy

From the repository root, use Python 3.10+ and Node.js 20+ for syntax checks. No packages are required.

```sh
python site/build.py Expanded/site-preview v1.5.0
python site/check.py Expanded/site-preview
node --check site/app.js
node --check site/research.js
python -m http.server 8000 --bind 127.0.0.1 --directory Expanded/site-preview
```

Open [the local site](http://127.0.0.1:8000/). The version argument is a stable release tag. Use an empty output directory for a new build. The artifact check rejects unexpected files. GitHub Actions builds only from the public repository with an explicit file list. Local archives, captures and private reports are not inputs.

For the optional [browser checks](test_research.cjs), run `node site/test_research.cjs Expanded/site-preview` with Playwright and Chromium available. Set `CHROME_CHANNEL=chrome` to use installed Chrome. These checks open the generated pages locally, exercise the seven reference cases, all thermal presets and five ramp tables, and check four viewport widths.

[Reference workflow](../.github/workflows/reference.yml) validates changes in pull requests and deploys from main. Publishing a stable release triggers a refresh. Publishing a prerelease skips both the build and deployment because the site links to the latest stable release. Successful manual Android workflow runs also refresh the site to cover releases created with `GITHUB_TOKEN`. Guide articles are reviewed text and need editorial updates when findings change.
