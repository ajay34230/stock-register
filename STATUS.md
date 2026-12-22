# STATUS

**Phase:** 2, development (Sonnet). **Next action:** PLAN step S10.
**Current role:** Coordinator (stopped). Token usage: no counter available, tracked by step only.

| ID | Step | State | Evidence |
|---|---|---|---|
| P1 | Planning documents | done | `docs/` |
| S1 | Foundation | done | `assembleDebug` OK; ManifestTest passes |
| S2, S3 | Data and stock service | done | 17 unit tests pass, incl. §09 B, C, F and concurrent over-issue |
| S4, S5 | Inventory UI, stock forms, history, counts, settings | done | 21 tests pass incl. 4 UI flow/render tests |
| S6, S7 | QR format, scanner, results, QR Maker | done | QR vectors and UI tests pass; camera not tested on a device |
| S8 | Labels: PNG, PDF, print, Bluetooth | done | `tools/decode_check.py`: PNG and PDF decode; printers untested |
| S9 | Reports, PDF, XLSX | done | ReportTest; `tools/report_check.py` |
| S10–S12 | Development and initial testing (Sonnet) | not started | |
| O1–O4 | Audit and release (Opus) | not started | |

Verification A–J: all not started. App shell only.

## Decisions
- New app "Stock Register", `com.stockregister.app`; repo held only a README.
- Balances are cached and always checkable against an immutable ledger.
- Expired is derived from the date, never stored.
- JobScheduler replaces WorkManager to keep network permissions out.

- User scope change: six tabs with full Settings; app lock and backup encryption dropped.

## Open issues
- No release signing key: delivery will be a debug APK.
- No phone, printer or KVM in this container: physical checks pending.

## Changed paths
`docs/`, `STATUS.md`, `HANDOFF.md`
