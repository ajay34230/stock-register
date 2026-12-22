# STATUS

**Phase:** 2 complete (Sonnet). **Next action:** PLAN step O1, after the user switches to Opus and types CONTINUE.
Token usage: no counter available, tracked by step only.

| ID | Step | State | Evidence |
|---|---|---|---|
| P1 | Planning documents | done | `docs/` |
| S1 | Foundation | done | `assembleDebug` OK; ManifestTest passes |
| S2, S3 | Data and stock service | done | 17 unit tests pass, incl. §09 B, C, F and concurrent over-issue |
| S4, S5 | Inventory UI, stock forms, history, counts, settings | done | 21 tests pass incl. 4 UI flow/render tests |
| S6, S7 | QR format, scanner, results, QR Maker | done | QR vectors and UI tests pass; camera not tested on a device |
| S8 | Labels: PNG, PDF, print, Bluetooth | done | `tools/decode_check.py`: PNG and PDF decode; printers untested |
| S9 | Reports, PDF, XLSX | done | ReportTest; `tools/report_check.py` |
| S10 | Excel template and import, backup, restore | done | PortTest: exact quantities, repeat import, hostile files, restore killed at each step |
| S11 | Reminders | done | ReminderTest: once per window, denied permission |
| S12 | Suite, lint, debug APK | done | 44 tests, 0 failures; lint 0 errors, warnings remain; `assembleDebug` OK |
| O1–O4 | Audit and release (Opus) | not started | |

Verification §09 A–J: not formally run; that is O2. Unit and UI tests cover parts of it on the JVM (Robolectric) only.

## Decisions
- New app "Stock Register", `com.stockregister.app`; repo held only a README.
- Balances are cached and always checkable against an immutable ledger.
- Expired is derived from the date, never stored.
- JobScheduler replaces WorkManager to keep network permissions out.

- User scope change: six tabs with full Settings; app lock and backup encryption dropped.

## Open issues (for the audit)
Never run on a phone or emulator:
- Camera scanning, torch and tap focus; gallery decode.
- Android print dialog, share sheet, file pickers.
- Bluetooth printing (TSPL, ESC/POS): no printer.
- Daily reminder job, notification display, app restart after restore.

Not done or weak:
- No release signing key: debug APK only. Its key exists only in this container.
- 10,000 item / 50,000 movement benchmark not run.
- Reports, ledger and import preview load all rows into memory.
- ID-only QR mode not implemented.
- Bulk labels: all packets of one item only, no selection.
- Import skips items that already exist; it does not update them.
- PDF text is not selectable (pages are images).
- Hindi wording not reviewed by a native reader.
- Lint: dependency-version, plural and KTX warnings.
- User guide, test report and licence list still to write (O4).
- No master-prompt requirement-by-requirement check yet (O1).

## Changed paths
`app/`, `tools/`, `docs/`, `STATUS.md`, `HANDOFF.md`
