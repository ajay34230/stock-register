# Acceptance checks

Based on section 09 of `MASTER_PROMPT.txt`. The code was read at commit `2c19c53`. If later commits change a listed file, check that row again.

**Test totals:** TEST_TOTALS

## How to read the status

| Status | Meaning |
|---|---|
| Automated test | A test checks this. The test exists; see the totals above for its result |
| Code only, not tested | The code is there, but no test checks it |
| Needs a real phone/printer | It can only be confirmed on a device |
| Not applicable | Left out by the user's decision |

All tests run on a computer with Robolectric. **Nothing has been checked on a phone, emulator, camera or printer.** Test classes are in `app/src/test/java/com/stockregister/app`. Code paths below start at `app/src/main/java/com/stockregister/app`.

The label and report files made by the tests are also checked by `tools/decode_check.py` (zxing-cpp and OpenCV) and `tools/report_check.py` (openpyxl and PyMuPDF). These scripts are run separately; Gradle does not run them.

## Scenarios A to J

### A. First use offline, manual QR

| Check | How it is covered | Status |
|---|---|---|
| Manual QR adds nothing to inventory | `UiTest.manualLabelPreviewsItsTextAndAddsNoStock` | Automated test |
| Label picture decodes again | `QrTest.renderedLabelsDecodeAndLeaveAQuietZone`; independent decoders with `tools/decode_check.py` | Automated test |
| Save PNG or PDF from the editor screen | `ui/qr/LabelEditor.kt`, `export` | Code only, not tested |
| Fresh install in airplane mode | No network permission: `ManifestTest.mergedManifestHasNoNetworkPermission`. Install not done | Needs a real phone/printer |
| Ordinary QR reader on a second phone | Not done | Needs a real phone/printer |

### B. Packets: receive, issue, transfer, reverse

| Check | How it is covered | Status |
|---|---|---|
| 10 × 2.5 kg, issue 2, transfer 3, total 20 kg, reverse once | `StockTest.scenarioB_packetsIssueTransferReverse` | Automated test |
| Second reversal is blocked | Same test | Automated test |
| A reversal that would break later stock is blocked | `StockTest.reversalCannotBreakLaterStock` | Automated test |

### C. Exact volumes and refusals

| Check | How it is covered | Status |
|---|---|---|
| 1.25 L minus 250 mL is exactly 1 L | `StockTest.scenarioC_exactVolumesAndRejections` | Automated test |
| Fractional Nos, wrong conversion and zero receipt refused | Same test; `QtyTest.convertsOnlyCompatibleUnits` | Automated test |
| Negative numbers refused | `QtyTest.rejectsBadInput` | Automated test |
| Zero or negative issue, transfer or return refused | `stock/StockService.kt`, `move` and `returnIssued` | Code only, not tested |
| Two issues at the same time cannot go negative | `StockTest.simultaneousOverIssueCannotGoNegative` | Automated test |
| The same form sent twice posts once | `StockTest.doubleSubmitPostsOnce` | Automated test |

### D. Printed 25 kg, now 20 kg

| Check | How it is covered | Status |
|---|---|---|
| Printed text stays 25; current value is 20 and marked changed | `QrTest.scenarioD_printedValueStaysAndCurrentDiffers` | Automated test |
| Another device finds no matching record | Same test, with a second empty database | Automated test |
| Result screen shows 20 kg; scanning changes no stock | `UiTest.scannedLabelShowsCurrentStockBesidePrintedAndChangesNothing` (one scan) | Automated test |
| Banner and import draft on the second device's screen | `ui/scan/ResultScreen.kt`, `ResultScreen` and `ImportDraft` | Code only, not tested |
| Two real phones and a printed label | Not done | Needs a real phone/printer |

### E. Difficult and hostile QR text

| Check | How it is covered | Status |
|---|---|---|
| Hindi, punctuation, multi-line values, unknown fields | `QrTest.escapingHindiColonsAndUnknownFields` | Automated test |
| Long fields are refused, not cut | `QrTest.limitsReportLongFieldsWithoutTruncating` | Automated test |
| Duplicate keys, other versions, malformed and random text | `QrTest.badInputIsClassifiedAndNeverThrows` | Automated test |
| Unknown ID | `QrTest.scenarioD_printedValueStaysAndCurrentDiffers` | Automated test |
| Spoofed reference | `QrTest.spoofedReferenceIsNotLinked` | Automated test |
| Packet scanned twice in a count | `StockTest.scanningDuringACountNeverCountsAPacketTwice` | Automated test |
| Damaged or partly covered QR picture | `qr/QrCodec.kt`, `decode` returns no text | Code only, not tested |
| Mixed batches: no single date or place is invented | `qr/Labels.kt`, `fields` | Code only, not tested |

### F. Expiry, order, limits and counts

| Check | How it is covered | Status |
|---|---|---|
| Expiry today is usable, yesterday is not; undated stock comes last; earliest expiry first | `StockTest.expiryBoundaryAndFefo` | Automated test |
| FIFO for equal expiry and for undated stock | `stock/Allocation.kt`, `order` | Code only, not tested |
| Low-stock boundary | `StockTest.lowStockBoundary` | Automated test |
| Expired stock cannot be issued | `StockTest.expiredAndHeldStockCannotBeIssuedNormally` | Automated test |
| A direct issue of quarantined or damaged stock is refused | `stock/StockService.kt`, `move`. The test above covers only expired stock | Code only, not tested |
| Return limit; returned stock is held until release | `StockTest.returnsAreLimitedAndQuarantined` | Automated test |
| Uncounted is not zero; stock moved during a count | `StockTest.countKeepsUncountedApartFromZeroAndRechecks`, `countSeesStockThatArrivedOrChangedStatusAfterItBegan`, `typingIntoAnOldCountLineNeverRestoresItsOldExpectedQuantity`; `UiTest.unreadableCountIsNotCounted` | Automated test |
| App stopped in the middle of a stock entry | One database transaction: `stock/StockService.kt`, `post` | Code only, not tested |

### G. Printing

| Check | How it is covered | Status |
|---|---|---|
| Page count and last label inside the page | `QrTest.sheetLayoutPaginatesAndKeepsTheLastLabelInside` | Automated test |
| A4, A3 landscape, A5, custom and roll PDFs are written | `QrTest.pdfSheetsHoldEveryCopy`. Every label is decoded by `tools/decode_check.py`, not by the test | Automated test |
| PNG decoding, Hindi value inside the code | `QrTest.renderedLabelsDecodeAndLeaveAQuietZone` | Automated test |
| Printed Hindi letters have the right shape | Pictures in `app/build/qr`; needs a person to look | Code only, not tested |
| Bluetooth command bytes | `QrTest.printerCommandsCarryTheRaster` | Automated test |
| Message when a printer fails | `ui/qr/LabelEditor.kt`; `print/Bluetooth.kt`, `send` | Code only, not tested |
| Size, sharpness and scanning on paper | Not done. No printer model is verified | Needs a real phone/printer |

### H. Import, backup, restore

| Check | How it is covered | Status |
|---|---|---|
| Same sheet imported twice; leading zeros; exact quantities | `PortTest.importKeepsZerosAndExactQuantitiesAndRepeatsSafely`, `repeatedImportSurvivesCorrectionsRenamesAndArchiving` | Automated test |
| Bad rows and bad files | `PortTest.anyBadRowBlocksTheWholeImport`, `formulasAndBrokenFilesAreRefused`, `aFloodOfRowsIsRefused`, `hugeExponentInANumberIsRefused` | Automated test |
| Backup round trip; old QR references still work | `PortTest.restoreRoundTripKeepsStockPhotosAndOldReferences` | Automated test |
| Damaged or hostile backup | `PortTest.damagedOrHostileBackupsLeaveDataAlone` | Automated test |
| Interrupted restore | `PortTest.interruptedRestoreAlwaysEndsInOneCompleteState`, `rollbackKeepsEntriesStillInTheWriteAheadLog`, `interruptedRepairIsFinishedAtTheNextStart` | Automated test |
| Every balance matches the ledger | `Reconciler.mismatches`, checked in most `StockTest` cases and in `PortTest` | Automated test |
| App restarts after a restore | `ui/settings/DataScreens.kt`, `restart` | Needs a real phone/printer |
| Upgrade from an older database | None exists: the database is at version 1 | Code only, not tested |
| Wrong backup password | Left out by the user's decision | Not applicable |

### I. Screens and conditions

| Check | How it is covered | Status |
|---|---|---|
| Dark mode | `LayoutTest.dark`, `UiTest.darkHomeRenders`. These save pictures; a person must judge the layout | Automated test |
| Large text (1.8×) | `LayoutTest.largeText`, same limit | Automated test |
| Hindi on a small screen (320 dp) | `LayoutTest.smallHindi`, same limit | Automated test |
| Denied notifications | `ReminderTest.deniedPermissionSendsNothingAndMarksNothing` | Automated test |
| Denied camera | `ui/scan/ScanScreen.kt` | Code only, not tested |
| Rotation and process restart | `rememberSaveable` and view models in the forms | Code only, not tested |
| Low storage | `port/Backup.kt`, `unpack`; other saves show a general message | Code only, not tested |
| TalkBack | Not done | Needs a real phone/printer |
| Offline first launch | Not done | Needs a real phone/printer |
| No network permission | `ManifestTest.mergedManifestHasNoNetworkPermission` (debug build). For the final APK, use step 6 of `RELEASE.md` | Automated test |

### J. Final checks

| Check | How it is covered | Status |
|---|---|---|
| Unit tests | `./gradlew testDebugUnitTest`; result in the totals above | Automated test |
| Lint | `./gradlew lintDebug`; not a test, so its result must be recorded separately | Code only, not tested |
| APK signature and contents | `apksigner` and `aapt2`, step 6 of `RELEASE.md`; not run for this document | Code only, not tested |
| Install and launch, device tests | There is no `androidTest` folder | Needs a real phone/printer |

## Left out or changed by the user

- App lock, PIN and biometric unlock are left out for now. Hiding notification details while the app is locked goes with them.
- Backup passwords are left out for now. Backups are not encrypted, and the app says so.
- Settings is a sixth bottom tab instead of an icon with five tabs.

## Missing or only partly met

Found by reading the code. "High" means that a user could be misled or lose work, or that a main requirement is absent.

### High

| # | Requirement | What the code does |
|---|---|---|
| 1 | Device, camera and printer checks (09) | None done. No `androidTest` code exists |
| 2 | Never drop data silently; preview every label (05, 07) | With several labels, only the **first** is previewed and decoded. In `LabelEditor.kt`, `allSpecs` skips any other label whose text is too long, without a message, while the page count still includes it |
| 3 | Show when the label was generated and the last local update (06) | For a matching label, `Labels.fields` fills Generated with the **present time**, so the current view shows the scan time as "Generated". The last update time is not shown at all |
| 4 | Correct stock actions for the scanned label (06) | In `ResultScreen.kt`, Receive, Issue and Transfer pass only the item. A scanned batch or packet is not chosen in the form, which starts on "Automatic". `MoveScreen` accepts a scope, but nothing sends one |
| 5 | Reviewed import from another phone's label (06) | `ImportDraft` copies only the name and unit. Batch, dates, supplier, location and custom fields must be typed again. `ReceiveScreen` accepts batch and dates, but nothing sends them |
| 6 | Reports and labels must not cut text silently (05, 07) | `report/PdfTable.kt` cuts a cell after 4 lines with "…" and does not wrap long filter lines. Excel files hold the full text |
| 7 | Room migration tests and upgrade test (09 H) | None. There is one schema version and no migration code yet |

### Stock and records

| # | Requirement | What the code does |
|---|---|---|
| 8 | Warn on likely duplicates (04) | `ItemDao.byName` finds only the same name, ignoring case. "Basmati Rice" and "Rice Basmati" give no warning |
| 9 | Convert confirmed packs; boxes (04) | Only the unit Packet has a pack size. Box and user-made units cannot be converted, so an item in kg cannot be received in boxes |
| 10 | Flag conflicting batch metadata for review (04) | A warning appears only while receiving. The conflict is not stored or listed, and editing batch details does not check it |
| 11 | Recipient and issuer (04) | One name field, shown only for Issue. There is no issuer. The return form has no reference, reason or person, uses only the base unit and always returns to the original location |
| 12 | Audit metadata changes (04) | Changes to items, receipts and locations are stored in `audit_log`, but no screen shows them |
| 13 | Archive used records (04) | Items only. Locations have an archive field, but no screen uses it. Units cannot be edited, archived or removed |
| 14 | Count mode (04) | A count lists only stock already recorded at the location. Stock found there but not recorded must be entered as a receipt or transfer |

### QR and scanning

| # | Requirement | What the code does |
|---|---|---|
| 15 | Show quantity scope explicitly (05) | Scope is always in the code, but the editor hides it and it is not printed on the label. The user cannot turn it on |
| 16 | Choose font and layout (05) | Text size only. There is no font choice, and text beside or below the code is decided by the label shape. Fields cannot be reordered |
| 17 | Custom fields in labels (05) | An item's or receipt's own custom fields are not offered. They must be typed again for the label |
| 18 | Field / Printed / Current table (06) | Changed fields are always stacked, never a table on wide screens. Unchanged fields are not in the comparison |
| 19 | Location split into store, room, rack, shelf and bin (06) | One line of text |
| 20 | Collapsible optional sections; Edit details (06) | Sections are always open. There is no Edit button, only "Open item" |
| 21 | Bulk labels for batches (05) | Bulk works for items, for all receipts of one item and for all packets of one item. There is no bulk choice of batches |

### Printing, reports and import

| # | Requirement | What the code does |
|---|---|---|
| 22 | Preview actual size and page count (07) | One label is shown, scaled to the screen. There is a page count, but no page picture and no actual-size view |
| 23 | Test label and retry (07) | No "Print test label" button and no retry button. The app shows a message and the user prints again |
| 24 | Check the code at the intended print resolution (07) | Preview is checked at 300 dpi. Bluetooth prints at 203 dpi without a new check |
| 25 | Thermal and label sheet presets (07) | One roll choice (one label per page) and four label sizes. There are no named sheet products. The TSPL gap is always 2 mm |
| 26 | Validation preview for import (07) | Shows counts and row errors, not the rows to be added |
| 27 | Import coverage (07) | No custom fields, decimal places or photos. Existing items are not updated. Sheet names and headers are English |
| 28 | Stream large exports (07, 08) | The writers stream, but `Reports.build` first loads all rows into memory |
| 29 | Backup includes settings (07) | Theme, reminders and printer are included. The app language is stored by Android and is not |

### Reminders, performance and access

| # | Requirement | What the code does |
|---|---|---|
| 30 | Recalculate alerts after transactions, date changes and restore (08) | Checked by a daily job, by "Check now" and when the app opens. Not checked after a stock entry or a date change. Off until the user turns it on |
| 31 | In-app alerts when notifications are denied (08) | Home cards show low, expiring and expired stock. There is no separate alert list. The Home window is always 30 days |
| 32 | Page long lists (08) | Inventory and history are paged. Count lines, bulk item choice, locations and an item's batches load completely. Home loads all item totals |
| 33 | Measure on available hardware (08) | `BenchmarkTest.largeRegisterStaysUsable` uses 10,000 items and 50,000 movements on a computer, not a phone. Memory is not measured |
| 34 | Photo thumbnails (08) | Photos are stored at up to 1024 pixels. No smaller copy is made, and small pictures decode the full file |
| 35 | TalkBack labels (03) | In `LabelEditor.kt`, `ItemForm.kt`, `SettingsScreens.kt` (Units) and `ResultScreen.kt`, tick boxes or switches are separate from their words. The label preview has no description |
| 36 | Preserve typed text (03) | `ItemForm` and `LabelEditor` do not warn before leaving with typed text. The batch-details dialog and the new-unit form lose text on rotation |
| 37 | Hindi everywhere (03) | "Unassigned", the Excel "Info" sheet and the import template stay English. A native reader has not reviewed the Hindi |
| 38 | Expand items inside Inventory (03) | Batches, places and packets are on the item page, not in the list |

### Delivery and structure

| # | Requirement | What the code does |
|---|---|---|
| 39 | Sample QR PNG, A4 PDF and Excel template (10) | The tests make them in `app/build/qr` and `app/build/reports-out`. They are not stored in the repository |
| 40 | Dependency licences (10) | Groups and links are listed. There are no versions, no full Apache text and no separate list of indirect libraries |
| 41 | ViewModels and a thin repository (01) | Two small view models. Most screens read the database directly |
| 42 | Release signing (10) | Ready in the build, but there is no owner key yet, so only a debug APK can be supplied |
