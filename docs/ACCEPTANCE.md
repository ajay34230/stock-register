# Acceptance checks

Based on section 09 of `MASTER_PROMPT.txt`. The code was read at commit `c777ae3`. If later commits change a listed file, check that row again.

**Test totals:** 128 tests, 0 failures, 0 errors at commit c777ae3; lint 0 errors, 50 warnings, 3 hints

## How to read the status

| Status | Meaning |
|---|---|
| Automated test | A test checks this. The test exists; see the totals above for its result |
| Code only, not tested | The code is there, but no test checks it |
| Needs a real phone/printer | It can only be confirmed on a device |
| Not applicable | Left out by the user's decision |

All tests run on a computer with Robolectric. **Nothing has been checked on a phone, emulator, camera or printer.** Test classes are in `app/src/test/java/com/stockregister/app`; `ScanUiTest` is in `ScanTest.kt`. Code paths below start at `app/src/main/java/com/stockregister/app`.

The label and report files made by the tests are also checked by `tools/decode_check.py` (zxing-cpp and OpenCV) and `tools/report_check.py` (openpyxl and PyMuPDF). These scripts are run separately; Gradle does not run them.

## Scenarios A to J

### A. First use offline, manual QR

| Check | How it is covered | Status |
|---|---|---|
| Manual QR adds nothing to inventory | `UiTest.manualLabelPreviewsItsTextAndAddsNoStock` | Automated test |
| A wrong quantity blocks printing; leaving with typed text asks first | `LabelTest.wrongQuantityBlocksOutputAndLeavingAsksFirst`, `quantityMustBeANumber` | Automated test |
| A changed label gets a new label ID; a reprint keeps it | `LabelTest.changedLabelGetsANewReferenceAndAReprintKeepsIt`, `sharingOnceUsesUpTheReference` | Automated test |
| Label picture decodes again | `QrTest.renderedLabelsDecodeAndLeaveAQuietZone`; independent decoders with `tools/decode_check.py` | Automated test |
| Codes with 100 different label IDs can all be read | `LabelTest.everyReferenceGivesAReadableCode` | Automated test |
| Save PNG or PDF from the editor screen | `ui/qr/LabelEditor.kt`. The tests press only Share, which makes a PDF | Code only, not tested |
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
| The result shows when the label was made and the last stock entry | `ScanUiTest.printingTimeAndLastEntryAreShown` | Automated test |
| Issue and Transfer after a scan take only the scanned stock | `ScanUiTest.issueAndTransferTakeOnlyTheScannedBatch`, `ScanTest.matchedLabelsOpenFormsForExactlyTheirStock` | Automated test |
| An old label still finds its batch after the batch name is corrected | `LabelTest.batchLabelFollowsACorrectedBatch`. The forms opened from it do not: see gap 2 | Automated test |
| Another phone's label fills Receive with batch and dates, never the quantity | `ScanUiTest.anotherPhonesLabelFillsReceiveWithoutItsQuantity`, `ScanTest.receiveIsFilledOnlyWithBatchAndRealDates` | Automated test |
| "Add as a new item" from another phone's label | `ui/scan/ResultScreen.kt`, `ImportDraft`. Only the text cleaning is tested: `ScanTest.importedTextLosesHiddenCharactersButKeepsHindiJoiners` | Code only, not tested |
| Two real phones and a printed label | Not done | Needs a real phone/printer |

### E. Difficult and hostile QR text

| Check | How it is covered | Status |
|---|---|---|
| Hindi, punctuation, multi-line values, unknown fields | `QrTest.escapingHindiColonsAndUnknownFields` | Automated test |
| Long fields are refused, not cut | `QrTest.limitsReportLongFieldsWithoutTruncating` | Automated test |
| Duplicate keys, other versions, malformed and random text | `QrTest.badInputIsClassifiedAndNeverThrows` | Automated test |
| Unknown ID | `QrTest.scenarioD_printedValueStaysAndCurrentDiffers` | Automated test |
| Spoofed reference | `QrTest.spoofedReferenceIsNotLinked` | Automated test |
| Links, commands, hidden characters and false references do nothing | `ScanTest.hostileTextIsNeverLinkedToStock`, `ScanUiTest.hostileTextOnlyShowsAPage`, `LabelTest.invisibleCharactersAreShownButHindiJoinersStay` | Automated test |
| Only the code inside the frame is read | `ScanTest.guideFrameMapsToTheMiddleOfTheImage`, `onlyTheCodeInTheFrameIsRead`, with made-up images and not a camera | Automated test |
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
| A direct issue of quarantined or damaged stock is refused | `StockTest.heldStockIsNeverIssuedEvenWhenAskedForDirectly` | Automated test |
| The form shows every batch and place that will be used | `SimpleTest.issueShowsWhatIsTakenAndKeepsTheRestBehindMoreDetails` | Automated test |
| Return limit; returned stock is held until release | `StockTest.returnsAreLimitedAndQuarantined` | Automated test |
| Uncounted is not zero; stock moved during a count | `StockTest.countKeepsUncountedApartFromZeroAndRechecks`, `countSeesStockThatArrivedOrChangedStatusAfterItBegan`, `typingIntoAnOldCountLineNeverRestoresItsOldExpectedQuantity`; `UiTest.unreadableCountIsNotCounted` | Automated test |
| App stopped in the middle of a stock entry | One database transaction: `stock/StockService.kt`, `post` | Code only, not tested |

### G. Printing

| Check | How it is covered | Status |
|---|---|---|
| Page count and last label inside the page | `QrTest.sheetLayoutPaginatesAndKeepsTheLastLabelInside` | Automated test |
| A4, A3 landscape, A5, custom and roll PDFs are written | `QrTest.pdfSheetsHoldEveryCopy`. Every label is decoded by `tools/decode_check.py`, not by the test | Automated test |
| Page count, sizes, margins and start position | `LabelTest.pageCountMatchesThePlacedLabels`, `labelsMayBeAsLargeAsThePaper`, `millimetresTakeACommaAndWrongValuesAreReported` | Automated test |
| Bulk labels: every label is checked, a bad one is named and removed only on request | `LabelTest.bulkNamesTheFailingLabelAndCountsTheRest`, `addedFieldsAndChoicesReachEveryBulkLabel` | Automated test |
| Paper that differs from the page is refused | `LabelTest.printerPaperMustMatchThePage` tests the comparison, not the Android print window | Automated test |
| PNG decoding, Hindi value inside the code | `QrTest.renderedLabelsDecodeAndLeaveAQuietZone` | Automated test |
| Printed Hindi letters have the right shape | Pictures in `app/build/qr`; needs a person to look | Code only, not tested |
| Bluetooth command bytes | `QrTest.printerCommandsCarryTheRaster` | Automated test |
| The code is read back at the Bluetooth resolution (203 dpi) before sending | `LabelTest.bluetoothSendsOnlyReadableDots` | Automated test |
| Message when a printer fails | `ui/qr/LabelEditor.kt`; `print/Bluetooth.kt`, `send` | Code only, not tested |
| Size, sharpness and scanning on paper | Not done. No printer model is verified | Needs a real phone/printer |

### H. Import, backup, restore

| Check | How it is covered | Status |
|---|---|---|
| Same sheet imported twice; leading zeros; exact quantities | `PortTest.importKeepsZerosAndExactQuantitiesAndRepeatsSafely`, `repeatedImportSurvivesCorrectionsRenamesAndArchiving` | Automated test |
| Bad rows and bad files | `PortTest.anyBadRowBlocksTheWholeImport`, `formulasAndBrokenFilesAreRefused`, `aFloodOfRowsIsRefused`, `hugeExponentInANumberIsRefused` | Automated test |
| Rows whose batch has other dates are pointed out | `ScanTest.importNotesBatchesWithOtherDatesButStillImports` | Automated test |
| Backup round trip; old QR references still work | `PortTest.restoreRoundTripKeepsStockPhotosAndOldReferences` | Automated test |
| The label logo is in the backup | `PortTest.logoOfTheUsualLabelLayoutIsInTheBackup` | Automated test |
| Damaged or hostile backup | `PortTest.damagedOrHostileBackupsLeaveDataAlone` | Automated test |
| Interrupted restore | `PortTest.interruptedRestoreAlwaysEndsInOneCompleteState`, `rollbackKeepsEntriesStillInTheWriteAheadLog`, `interruptedRepairIsFinishedAtTheNextStart` | Automated test |
| Every balance matches the ledger | `Reconciler.mismatches`, checked in most `StockTest` cases and in `PortTest` | Automated test |
| App restarts after a restore | `ui/settings/DataScreens.kt`, `restart` | Needs a real phone/printer |
| Upgrade from an older database | None exists: the database is at version 1 | Code only, not tested |
| Wrong backup password | Left out by the user's decision | Not applicable |

### I. Screens and conditions

| Check | How it is covered | Status |
|---|---|---|
| Dark mode | `LayoutTest.dark`, `SimpleTest.formsInTheDark`, `UiTest.darkHomeRenders`. These save pictures; a person must judge the look | Automated test |
| Large text (1.8×) | `LayoutTest.largeText`, `SimpleTest.formsWithLargeText`, `ScanUiTest.resultWithLargeText`, `scanButtonsWithLargeText`, same limit | Automated test |
| Hindi on a small screen (320 dp) | `LayoutTest.smallHindi`, `SimpleTest.formsOnASmallHindiPhone`, `LabelTest.editorOnASmallHindiPhone`, `ScanUiTest.resultOnASmallHindiPhone`, `scanButtonsOnASmallHindiPhone`, same limit | Automated test |
| Words on the main buttons, tabs and Home cards are not cut | `LayoutTest`, `wordsFit`, in the three cases above | Automated test |
| Denied or switched-off notifications | `ReminderTest.deniedPermissionSendsNothingAndMarksNothing`, `notificationsTurnedOffMarkNothing`, `blockedChannelMarksNothing` | Automated test |
| Date changes and used-up stock in reminders | `ReminderTest.dateChangesReportEachWindowOnce`, `usedUpStockIsNotReminded` | Automated test |
| Denied camera | `ui/scan/ScanScreen.kt` | Code only, not tested |
| Typed text after rotation | `UiTest.itemFormKeepsTypedTextWhenThePhoneIsTurnedAndAsksBeforeLeaving`, `unitNameSurvivesTurningThePhone` | Automated test |
| Rotation in the other forms; process restart | `rememberSaveable` and view models | Code only, not tested |
| Low storage | `port/Backup.kt`, `unpack`; other saves show a general message | Code only, not tested |
| TalkBack | Not done | Needs a real phone/printer |
| Offline first launch | Not done | Needs a real phone/printer |
| No network permission | `ManifestTest.mergedManifestHasNoNetworkPermission` (debug build). For the final APK, use step 6 of `RELEASE.md` | Automated test |

### J. Final checks

| Check | How it is covered | Status |
|---|---|---|
| Unit tests | `./gradlew testDebugUnitTest`; result in the totals above | Automated test |
| Lint | `./gradlew lintDebug`; not a test, so its result is recorded in the totals above | Code only, not tested |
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
| 2 | Correct stock actions for the scanned label (06) | After a batch name is corrected, an old batch label still shows the right stock. But Issue and Transfer opened from it (`moveRoute` in `ResultScreen.kt`) and "Scan to count" (`CountService.scan`) still look for the old name and find nothing. The user must choose the stock by hand. Nothing wrong is saved |
| 3 | Room migration tests and upgrade test (09 H) | None. There is one schema version and no migration code yet |
| 4 | Release signing (10) | Ready in the build, but there is no owner key yet, so only a debug APK can be supplied |
| 5 | Hindi everywhere (03) | A native reader has not reviewed the Hindi. The Excel "Info" sheet name and the import template stay English. The first location, "Unassigned", keeps the language used when the app was first opened |

### Stock and records

| # | Requirement | What the code does |
|---|---|---|
| 6 | Warn on likely duplicates (04) | Names that differ only in case, spaces or punctuation give a warning. Other spellings or word order do not: "Basmati Rice" and "Rice Basmati" |
| 7 | Convert confirmed packs; boxes (04) | Only the unit Packet has a pack size. Box and user-made units cannot be converted, so an item in kg cannot be received in boxes |
| 8 | Flag conflicting batch metadata for review (04) | A warning appears while receiving, editing batch details and importing. The conflict is not stored or listed for later |
| 9 | Recipient and issuer (04) | One name field, shown only for Issue. There is no issuer. The return form has no reference, reason or person, uses only the base unit and always returns to the original location |
| 10 | Audit metadata changes (04) | Changes to items, receipts and locations are stored in `audit_log`, but no screen shows them |
| 11 | Archive used records (04) | Items only. Locations have an archive field, but no screen uses it. Units cannot be edited, archived or removed |
| 12 | Count mode (04) | A count lists only stock already recorded at the location. Stock found there but not recorded must be entered as a receipt or transfer |

### QR and scanning

| # | Requirement | What the code does |
|---|---|---|
| 13 | Reviewed import from another phone's label (06) | For an existing item, Receive is filled with the batch and dates. A new item gets only the name and unit. Supplier, location and custom fields must always be typed again |
| 14 | Show quantity scope explicitly (05) | Scope ("For") is always in the code and can be printed, but its Print tick is off at first |
| 15 | Choose font and layout (05) | Text size only. There is no font choice, and text beside or below the code is decided by the label shape. Fields cannot be reordered |
| 16 | Field / Printed / Current table (06) | Changed fields are always stacked, never a table on wide screens. Unchanged fields are not in the comparison |
| 17 | Location split into store, room, rack, shelf and bin (06) | One line of text |
| 18 | Collapsible optional sections; Edit details (06) | Only the label ID is behind "More details". There is no Edit button, only "Open item" |
| 19 | Bulk labels for batches (05) | Bulk works for up to 200 items, for all deliveries of one item and for all packets of one item. There is no bulk choice of batches |

### Printing, reports and import

| # | Requirement | What the code does |
|---|---|---|
| 20 | Preview actual size and page count (07) | One label is shown, scaled to the screen. There is a page count, but no page picture and no actual-size view. In a bulk job only the first label is shown; the others are checked and named if they fail |
| 21 | Retry (07) | There is a test label button, but no retry button. The app shows a message and the user prints again. The test label button uses Android printing, not Bluetooth |
| 22 | Thermal and label sheet presets (07) | Two roll sizes and four other label sizes. There are no named sheet products. The TSPL gap is always 2 mm |
| 23 | Validation preview for import (07) | Shows counts, row errors and rows with other batch dates, not the rows to be added |
| 24 | Import coverage (07) | No custom fields, decimal places or photos. Existing items are not updated. Sheet names and headers are English |
| 25 | Stream large exports (07, 08) | The writers stream, but `Reports.build` first loads all rows into memory |
| 26 | Backup includes settings (07) | Theme, reminders, printer and label layout are included. The app language is stored by Android and is not |

### Reminders, performance and access

| # | Requirement | What the code does |
|---|---|---|
| 27 | Recalculate alerts after transactions, date changes and restore (08) | Checked by a daily job, by "Check now" and when the app opens. Not checked at once after a stock entry or a date change. Off until the user turns it on |
| 28 | In-app alerts when notifications are denied (08) | Home cards show low, expiring and expired stock. There is no separate alert list. The Home window is always 30 days |
| 29 | Page long lists (08) | Inventory and history are paged. Count lines, bulk item choice, locations and an item's batches load completely. Home loads all item totals |
| 30 | Measure on available hardware (08) | `BenchmarkTest.largeRegisterStaysUsable` uses 10,000 items and 50,000 movements on a computer, not a phone. Memory is not measured |
| 31 | Photo thumbnails (08) | Photos are stored at up to 1024 pixels. No smaller copy is made, and small pictures decode the full file |
| 32 | TalkBack (03) | Tick boxes are joined to their words and the label preview has a description, but nobody has used the app with TalkBack |
| 33 | Expand items inside Inventory (03) | Batches, places and packets are on the item page, not in the list |

### Delivery and structure

| # | Requirement | What the code does |
|---|---|---|
| 34 | Sample QR PNG, A4 PDF and Excel template (10) | The tests make them in `app/build/qr` and `app/build/reports-out`. They are not stored in the repository |
| 35 | Dependency licences (10) | Groups and links are listed. There are no versions, no full Apache text and no separate list of indirect libraries |
| 36 | ViewModels and a thin repository (01) | Two small view models. Most screens read the database directly |
