# HANDOFF

## Read in this order
1. `STATUS.md` — where work stopped.
2. `docs/PLAN.md` — the next step only.
3. The design section that step needs: `docs/ARCHITECTURE.md`, `docs/QR_SPEC.md` or `docs/UX_BLUEPRINT.md`.
4. `docs/MASTER_PROMPT.txt` — only the section cited. It wins on conflict.

## User's model switching rule
1. Opus: Phase 1 planning only. Done.
2. Stop until the user confirms the switch by typing CONTINUE. Never assume a switch happened.
3. Sonnet: steps S1–S12, without repeating planning. Then stop and ask for Opus.
4. Opus: steps O1–O4.

## Scope changes from the user (override the master prompt)
- Keep it very simple, professional, with a beautiful interface.
- Settings is a full sixth bottom tab.
- No authorisation or security features for now: no app lock, PIN, biometrics or backup password. Offline, no-internet and data-integrity rules still apply.

## Working rules
- One role at a time; no parallel agents. Handoffs at most 100 words.
- Commit and push after each step to `ccr-3feefbe7-fumlhr`. No pull request unless asked.
- Targeted tests while building; log excerpts at most 40 lines; change approach after two failures of the same fault.
- Run independent slow checks at the same time in one call, with total Gradle workers at most 4.
- Never fake results, delete a database to fix an upgrade, weaken a test, or commit signing keys.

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
Screenshots from UiTest land in `app/build/screens`. New strings: `tools/strings.py` (stdin `key|English|Hindi`).

## Do not miss
- Every stock write goes through `StockService`, with an `opId` made once per form.
- Compare balances inside the transaction, not only on screen.
- `Qty` is a Long at scale 6; no Double anywhere.
- Every new string needs English and Hindi.
