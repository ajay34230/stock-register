# XV Inventory

<img src="docs/brand/logo-512.png" width="96" alt="XV Inventory logo">

An offline Android app for a store: keep items and stock, scan QR labels, print labels and make reports.
Written in Kotlin with Jetpack Compose and Material 3. English and Hindi.

## What it does

- **Items and stock:** receive, issue, transfer, return, quarantine, release, mark damaged and remove from stock. Batches, expiry dates, locations, suppliers, packet IDs, photos and custom fields.
- **Exact quantities:** kg/g and L/mL are converted exactly. Packets are converted with a pack size that you confirm for the item.
- **Safe records:** entries are never changed. A mistake is undone with a linked opposite entry. Issue takes the earliest expiry first.
- **Stock count:** count one location, scan packets, see differences, then finish the count.
- **QR labels:** type a label by hand, or make one from an item, batch, delivery, location or packet, or for many items at once. Every label is read back before it can be printed. The code holds plain text that a normal QR reader can show.
- **Printing:** several labels per page, common or custom paper sizes, PDF, PNG, Android printing with a test label, and TSPL or ESC/POS Bluetooth printers. **No physical printer has been tested.**
- **Reports:** eleven reports with filters, saved as PDF or Excel (.xlsx).
- **Data:** Excel import with checks before saving, reminders, and backup and restore in one file.

## Privacy

- The app has no internet permission. `AndroidManifest.xml` removes `INTERNET` and `ACCESS_NETWORK_STATE` even if a library asks for them, and `ManifestTest` checks this.
- There is no account, advertising or analytics. Records stay in the app's private storage, and Android cloud backup is off.
- Files leave the app only when you save, share or print them.
- **Backup files are not encrypted, and anyone can read the text in a QR code.** The app has no lock or PIN.
- Permissions: camera (scanning), notifications (reminders), Bluetooth (label printers) and start at boot (reminders).

## Requirements

| | |
|---|---|
| Phone | Android 8.0 (API 26) or newer |
| To build the app | JDK 17 or newer, Android SDK platform 36, build-tools 36.0.0 |
| To run the unit tests | JDK 21. Some tests run on Robolectric's Android 16 image, which needs Java 21 |
| Gradle | Use the included wrapper (8.14.3) |

Library versions are pinned in `gradle/libs.versions.toml`. The first build downloads them, so it needs internet. The installed app does not.

## Build and test

Tell Gradle where the Android SDK is: set `ANDROID_HOME`, or create `local.properties` (not committed) with `sdk.dir=/path/to/android-sdk`.

```
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest    # unit and screen tests on the computer; no phone needed
./gradlew lintDebug            # a missing translation is an error
./gradlew assembleRelease      # see docs/RELEASE.md
```

The tests also write sample files. Two Python scripts open those files with other libraries, so the app does not only check itself:

```
pip install openpyxl zxing-cpp opencv-python-headless pymupdf
python3 -I tools/decode_check.py app/build/qr            # decodes the label PNG and PDF files
python3 -I tools/report_check.py app/build/reports-out   # opens the Excel and PDF reports
```

Screen pictures from the tests are in `app/build/screens`. There are no tests that run on a phone or emulator.

The debug app is called "XV Inventory (Debug)" and has its own ID, `com.stockregister.app.debug`. The release ID is `com.stockregister.app`.

## Project layout

Main code is in `app/src/main/java/com/stockregister/app`:

| Folder | Content |
|---|---|
| `core` | Exact quantities, units and dates |
| `data` | Room database, queries, and item, location and unit records |
| `stock` | Stock entries, earliest-expiry choice, counts and the balance check |
| `qr` | QR text format, encoder, decoder and label matching |
| `print` | Label drawing, page layout, PDF, Android and Bluetooth printing |
| `report` | Reports, PDF table and Excel writer |
| `port` | Excel import, backup and restore |
| `sys` | Photos and reminders |
| `ui` | Screens |

Tests are in `app/src/test`, database schemas in `app/schemas`, and helper scripts in `tools`.

## Documents

- [User guide](docs/USER_GUIDE.md) in English and Hindi
- [Acceptance checks and known gaps](docs/ACCEPTANCE.md)
- [Signed release steps](docs/RELEASE.md)
- [Architecture](docs/ARCHITECTURE.md), [QR format](docs/QR_SPEC.md), [Screen design](docs/UX_BLUEPRINT.md)
- [Original requirements](docs/MASTER_PROMPT.txt), [Status](STATUS.md), [Notes for developers](HANDOFF.md)

## Licences

- AndroidX, Kotlin, kotlinx.coroutines and ZXing core: Apache License 2.0.
- Noto Sans and Noto Sans Devanagari fonts: SIL Open Font License 1.1.

The notices are in `app/src/main/assets/licences` and in the app under Settings, Open source licences.
This repository does not contain a licence for the app's own source code. The owner has not chosen one yet.

## Samples

[docs/samples](docs/samples) holds a label picture, an A4 label sheet (PDF) and the Excel import template. They contain made-up data.
