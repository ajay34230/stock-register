# Architecture, database and stock rules

Design decisions for `docs/MASTER_PROMPT.txt` (sections cited as §). The master prompt wins on any conflict.

## 1. Stack

Single `:app` module, Kotlin, Compose Material 3, Room, coroutines/Flow, manual DI (`AppGraph`), no DI framework.
Package `com.stockregister.app`; debug uses suffix `.debug` and label "Stock Register (Debug)", so a later release installs beside it. minSdk 26, compileSdk/targetSdk 36, JVM target 17.

| Need | Choice | Reason |
|---|---|---|
| Build | AGP 8.13.2, Gradle 8.14.3 wrapper, Kotlin 2.2.21, KSP 2.2.21-2.0.5 | mutually compatible, stable |
| UI | Compose BOM 2025.12.01, activity 1.12.4, navigation 2.9.8, lifecycle 2.10.0, paging 3.3.6, appcompat 1.7.1 | appcompat supplies in-app Hindi/English switching and FragmentActivity for biometrics |
| Data | Room 2.8.4, coroutines 1.10.2 | |
| Camera and QR | CameraX 1.5.2, ZXing core 3.5.3 | one Apache-2.0 library encodes and decodes, fully bundled |
| Encrypted backup | Tink `AesGcmHkdfStreaming` | key from platform PBKDF2-HMAC-SHA256; authenticated streaming |
| Lock | androidx.biometric 1.1.0, Android Keystore | |
| XLSX | own small streaming writer and SAX reader | Apache POI is too heavy for Android |
| Background work | platform `JobScheduler` | WorkManager merges `ACCESS_NETWORK_STATE` into the manifest |
| Tests | JUnit4, Robolectric 4.16.1, compose ui-test, room-testing | JVM tests; no KVM in the build container |

Fonts: bundle Noto Sans and Noto Sans Devanagari (OFL) so labels and PDFs do not depend on device fonts. Keep the licence files.

## 2. Packages

```
core/    Qty, Units, Dates, Outcome/StockError (pure Kotlin)
data/    entities, DAOs, AppDatabase, Migrations, triggers, Repository
stock/   StockService (the only writer of ledger and balances), Allocation, CountService, Reconciler
qr/      QrPayload (encode/parse), QrCodec (ZXing), LabelResolver, SnapshotCompare
print/   LabelSpec, LabelRenderer, PngExporter, PdfExporter, AndroidPrint, Tspl, EscPos, BluetoothPrinter
report/  ReportSpec, ReportQuery, PdfTable, XlsxWriter
port/    XlsxReader, ImportPlanner, ImportExecutor, BackupWriter, RestoreService
sys/     Reminders (JobService), AppLock, Photos, Prefs
ui/      theme, components, nav, and one package per screen group
```

`core`, `qr/QrPayload`, `stock/Allocation`, `print/Tspl`, `print/EscPos` contain no Android imports.
UI calls `Repository` for reads (Flow/PagingSource) and `StockService` for posting. Services return a sealed result; no exceptions cross into UI. All DB, file and decode work runs on `Dispatchers.IO` or `Default`.
Drafts live in `rememberSaveable`; ViewModels hold loaded data and submit state.

## 3. Quantities

- `Qty` wraps a `Long` in micro-units (scale 6, 1 unit = 1_000_000). Never use Double or Float.
- Parse with BigDecimal; accept Devanagari digits; reject more decimals than the item's precision; never round.
- Per-entry limit: 1_000_000_000 units. All arithmetic uses `addExact`/`multiplyExact` or BigInteger.
- Dimensions: COUNT (Nos, Packet, Box), MASS (kg, g), VOLUME (L, mL), CUSTOM (each user unit is its own dimension).
- Default precision: COUNT and CUSTOM 0; MASS and VOLUME 3. User-defined units may opt in to decimals.
- `base = entered × factor / 1_000_000`; a non-zero remainder is rejected as INEXACT.
- Compatible factors are fixed: g→kg 0.001, kg→g 1000, mL→L 0.001, L→mL 1000. Across dimensions there is none, except packets.
- Packets: need a confirmed item pack size (base units per packet). The factor used is frozen on the receipt and on each movement, so later pack-size edits never alter history.
- Stock is stored once, in base units. Packets are a derived display: `8 packets (20 kg)`, or `7 full packets + 1.5 kg loose`. Packets and contents are never two stocks.
- Issuing packets uses each receipt's own frozen factor and only whole packets available there. Issuing a loose amount from packed stock shows an "opens a sealed packet" explanation before confirmation.
- Home totals are grouped by dimension; kg and g may merge, kg and L never.

## 4. Schema (Room, version 1, exported schemas committed)

UUID TEXT primary keys. Calendar dates are ISO `yyyy-MM-dd` TEXT; instants are epoch millis. Foreign keys RESTRICT.

| Table | Columns (beyond `id`) |
|---|---|
| item | code UNIQUE NOCASE, name, category, baseUnit, precision, minMicro, packMicro?, photo?, notes, customJson, archived, createdAt, updatedAt |
| location | name UNIQUE NOCASE, store, room, rack, shelf, bin, archived. Seed `Unassigned` with a fixed UUID |
| unit | code UNIQUE, dimension, allowsDecimal, builtIn |
| receipt | itemId, receivedDate, supplier, reference, batch, mfgDate?, expiryDate?, enteredMicro, enteredUnit, factorMicro, baseMicro, customJson, createdAt, updatedAt |
| packet | receiptId, serial, contentMicro; UNIQUE(receiptId, serial) |
| stock_op | type, at, localDate, reference, party, reason, reversesOpId? UNIQUE, countId? |
| movement | seq INTEGER autoincrement PK, id UNIQUE, opId, itemId, receiptId, packetId?, qtyMicro > 0, enteredMicro, enteredUnit, factorMicro, fromLocationId?, fromStatus?, toLocationId?, toStatus?, issueMovementId? |
| balance | PK(receiptId, locationId, packetKey, status), itemId, qtyMicro ≥ 0. `packetKey` is '' when untracked |
| count_session | locationId, state DRAFT/POSTED/CANCELLED, startSeq, createdAt, postedOpId? |
| count_line | sessionId, receiptId, packetKey, status, expectedMicro, countedMicro? (null = not counted) |
| label | kind ITEM/BATCH/RECEIPT/LOCATION/PACKET/SNAPSHOT, itemId?, receiptId?, locationId?, packetId?, batch?, targetKey UNIQUE?, payload?, createdAt |
| template | name, specJson, updatedAt |
| audit_log | at, entity, entityId, field, oldValue, newValue |
| alert_state | recordId, kind, threshold, shownAt; PK(recordId, kind, threshold) |
| import_log | fileSha256, rowKey UNIQUE, at |
| setting | key PK, value (language, theme, reminder days, printer; never lock secrets) |

Indexes: item(name), item(category), receipt(itemId, expiryDate), receipt(batch), receipt(supplier), movement(opId), movement(itemId, seq), movement(receiptId), movement(issueMovementId), stock_op(localDate, type), balance(itemId), balance(locationId), label(itemId).

SQLite triggers, created in both `onCreate` and migrations, abort UPDATE and DELETE on `movement` and `stock_op`. Used master records are archived, never deleted. Destructive migration is forbidden.

## 5. Posting rules

A movement subtracts from its `from` bucket and adds to its `to` bucket. A null side is outside the store. Stored statuses: AVAILABLE, QUARANTINE, DAMAGED. Expired is derived, so no nightly job moves stock: `expiryDate < today`. Stock is valid through its expiry date.

| Operation | From → To | Notes |
|---|---|---|
| RECEIVE | ∅ → AVAILABLE | expired receipts allowed after warning; derived expiry isolates them |
| ISSUE | AVAILABLE → ∅ | not expired |
| RETURN | ∅ → QUARANTINE | linked by `issueMovementId`; ≤ issued minus net returned |
| TRANSFER | same status, A → B | A ≠ B; expired stock may be moved, stays expired |
| QUARANTINE | AVAILABLE → QUARANTINE | |
| RELEASE | QUARANTINE/DAMAGED → AVAILABLE | reason required; blocked when expired |
| DAMAGE | AVAILABLE/QUARANTINE → DAMAGED | reason required; still on hand |
| DISPOSE | any held or expired bucket → ∅ | reason required |
| COUNT_ADJUST | ∅ ↔ counted bucket | only by an approved count |
| REVERSAL | each original movement mirrored | reason required; original op unchanged |

`StockService.post(opId, request)`:
1. Validate the pure request (positive quantity, exact conversion, dates, locations).
2. Open one Room write transaction. If `opId` exists return `AlreadyPosted`; the form creates `opId` once, so double taps are harmless.
3. Re-read balances and compare with the plan shown to the user. If the allocation no longer fits, return `Stale` with a fresh plan and post nothing.
4. Insert op and movements, update balances with exact arithmetic. Any negative result rolls back everything.

Reversal: reject if already reversed (UNIQUE `reversesOpId`), if the target is itself a reversal, if an issue has net returns, or if a destination bucket no longer holds the quantity.

Definitions:
- on hand = all buckets; held = QUARANTINE + DAMAGED + expired AVAILABLE, each bucket counted once; available = the rest.
- zero stock: available = 0. Low stock: min > 0 and 0 < available ≤ min.
- expiring soon: on hand > 0 and today ≤ expiry ≤ today + largest reminder threshold (30).
- today's receipts and issues exclude reversed operations; the ledger shows both sides.

Allocation order: dated stock by earliest expiry, then received date, then createdAt, then id; undated stock last in FIFO order. The user sees the split and may choose another eligible batch.

Metadata: editing a receipt or item writes `audit_log`. Quantity, base unit and frozen factors cannot be edited once movements exist. The same item and batch with different expiry or manufacture dates raises a review flag, not a block.

Counts: snapshot expected values and the current `seq`. On approval, any later movement touching a counted bucket forces a refresh. Uncounted lines post nothing; a counted zero posts the full variance. A packet scanned twice is ignored with a notice.

Reconciler: recompute every bucket from `movement` and compare with `balance`. Run after restore, after migration and from Settings.

## 6. Backup and restore

File: ZIP with `manifest.json` (format, schema, counts, SHA-256 per entry), `stock.db`, `photos/*`. The DB snapshot is produced by copying tables in one read transaction, so it is consistent.
Encrypted wrapper: magic `STKBK1`, 16-byte salt, iteration count (600_000), then the Tink stream. A lost password cannot be recovered; the UI says so.

Restore:
1. Copy to staging. Enforce entry count, size, ratio and path limits. Verify hashes.
2. Reject a newer schema. Allow only known tables; drop foreign triggers and views, then recreate ours. Let Room migrate the staged copy.
3. Run `integrity_check`, `foreign_key_check` and the reconciler. Show counts and ask for confirmation.
4. Write a swap journal, close the DB, keep the live DB and photos as rollback, move staging into place, reopen, reconcile. On failure put the originals back.
5. On start, an unfinished journal is resolved to one complete state. Then relaunch the activity and recalculate alerts.

## 7. Import and export

- XLSX template sheets: Items (master data), Opening Stock, Instructions with an example that import ignores. Mapping is automatic by header with manual override.
- Read codes and quantities as text or exact decimal strings, preserving leading zeros. Reject formulas, DOCTYPE, macros, oversized or malformed files.
- Import commits in one transaction through `StockService`. `rowKey` in `import_log`, plus a natural-key check against receipts, makes repeats safe.
- Exports write text as inline strings and quantities as numeric cells with a unit column. Text beginning with `= + - @`, tab or CR gets quote-prefix style protection.

## 8. Privacy

- Only CAMERA, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, USE_BIOMETRIC and BLUETOOTH_CONNECT (plus BLUETOOTH up to API 30). `INTERNET` and `ACCESS_NETWORK_STATE` carry `tools:node="remove"`; a test checks the merged manifest.
- `allowBackup=false` with data extraction rules excluding everything. Sharing uses FileProvider on one cache folder.
- PIN: PBKDF2 verifier wrapped by a Keystore key, in a separate preferences file outside backups. Five failures start an increasing lockout. Recovery uses the device screen lock; if none exists, clear app data and restore a backup. While enabled, set FLAG_SECURE and hide notification detail.
