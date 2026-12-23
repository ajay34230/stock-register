# HANDOFF

Notes for the next person who works on the code. Planning and development are done; `STATUS.md` lists what remains.

## Read in this order
1. `STATUS.md`, then the known gaps in `docs/ACCEPTANCE.md`.
2. The design document for your task: `docs/ARCHITECTURE.md`, `docs/QR_SPEC.md` or `docs/UX_BLUEPRINT.md`.
3. `docs/MASTER_PROMPT.txt`, only the section you need. It holds the original requirements. `docs/PLAN.md` is the finished build plan, kept for reference.

## Scope changes from the user (override the original requirements)
- Keep the app very simple, professional and good-looking.
- Settings is a full sixth bottom tab.
- No app lock, PIN, biometrics or backup password for now. Offline use, no internet and data safety still apply.

## Environment (container is temporary; recheck each time)
Java 21, Gradle 8.14.3 at `/opt/gradle`, 4 CPUs, 15 GB RAM, no `/dev/kvm`. Google Maven, Maven Central and Gradle hosts reachable. Python has openpyxl, zxing-cpp, OpenCV and PyMuPDF; LibreOffice is present.
Android SDK at `/opt/android-sdk`: platform 36, build-tools 36.0.0, platform-tools, emulator. Put `sdk.dir=/opt/android-sdk` in the uncommitted `local.properties`.

If the SDK is missing:
```
mkdir -p /opt/android-sdk/cmdline-tools && cd /opt/android-sdk/cmdline-tools
curl -sSo c.zip https://dl.google.com/android/repository/commandlinetools-linux-17093898_latest.zip
unzip -q c.zip && mv cmdline-tools latest && rm c.zip
yes | latest/bin/sdkmanager --licenses >/dev/null
latest/bin/sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0"
pip install --break-system-packages openpyxl zxing-cpp opencv-python-headless pymupdf
```

Maven Central returns 429 here. Recreate `~/.gradle/init.d/mirror.gradle` (not committed): add `https://maven-central.storage-download.googleapis.com/maven2/` to plugin and dependency repositories, and set `robolectric.dependency.repo.url` / `.id` on Test tasks.
Fonts came from the `fonts-noto-core` apt package.

## Checks
```
./gradlew testDebugUnitTest lintDebug assembleDebug
python3 -I tools/decode_check.py app/build/qr      # after the tests
python3 -I tools/report_check.py app/build/reports-out
```
Screen pictures from the tests are in `app/build/screens`. To add texts, use `tools/strings.py` (stdin lines `key|English|Hindi`).

## Do not miss
- Every stock write goes through `StockService`, with an `opId` made once per form.
- Compare balances inside the transaction, not only on screen.
- Quantities are a Long with six decimals (`Qty`); no Double anywhere.
- Every new text needs English and Hindi.
- Every scanned text is untrusted.
- If the database changes, raise its version and add a migration with a test. Never delete data to upgrade.
- Never weaken a test, claim a check that was not run, or commit a signing key. The repository is public.
