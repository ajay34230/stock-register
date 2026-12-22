# Sequential implementation plan

One role at a time. Each step ends with its checks passing, a commit, a push and a STATUS.md update. Do not start a dependent step on a failed check.

## Phase 1 — planning (Opus)
P1. Architecture, schema, stock and QR rules, UX, plan, handoff.

## Phase 2 — development and initial testing (Sonnet)

| Step | Role | Work | Done when |
|---|---|---|---|
| S1 | 04 Foundation | Gradle project, version catalog, wrapper, manifest, theme, five-tab navigation shell, both string files, fonts, licences | `assembleDebug` succeeds; merged manifest has no network permission |
| S2 | 05 Data | `core`, entities, DAOs, triggers, exported schema | Qty/Units tests and DAO tests pass |
| S3 | 05 Data | StockService, Allocation, reversal, returns, counts, Reconciler | §09 B, C, F tests and concurrent over-issue test pass |
| S4 | 06 UI | Components, Home, Inventory, item and location/unit management | Compose tests: add item, search, filters |
| S5 | 06 UI | Receive, Issue, Transfer, More actions, confirm sheet, history, counts | Compose flows for scenario B pass; double tap posts once |
| S6 | 07 QR | Payload, codec, labels, resolver, compare | All vectors in QR_SPEC pass; §09 D, E tests |
| S7 | 07 QR | Scan, gallery, result tables, import draft, QR Maker editor | Scanning never changes stock in tests |
| S8 | 08 Print | Renderer, PNG, PDF, sheets, print adapter, TSPL, ESC/POS, Bluetooth | §09 A, G files decode with two independent decoders |
| S9 | 09 Reports | All reports, filters, PDF table, XLSX writer | openpyxl reads exact values; injection test passes |
| S10 | 09 Portability | XLSX template and import, backup, restore, rollback | §09 H tests, including kill points in restore |
| S11 | 10 Reliability | Reminders, app lock, permissions, storage errors | Dedup, lockout and denied-permission tests pass |
| S12 | 11 QA (initial) | Full unit suite, lint, debug APK, defect list in STATUS.md | Results recorded honestly |

Then STOP and display: "SONNET DEVELOPMENT COMPLETE. Please switch to Claude Opus and type CONTINUE."

## Phase 3 — audit and release (Opus)

| Step | Role | Work |
|---|---|---|
| O1 | 10 Audit | Review posting, restore, parser, import, manifest and lock code for defects |
| O2 | 11 QA | §09 A–J with evidence; 10,000 items / 50,000 movements benchmark; emulator run if it boots |
| O3 | 11 QA | Fix, optimise, retest; Hindi, dark, large font, small screen screenshots |
| O4 | 12 Release | §10 deliverables: APK, checksum, signature check, sample QR PNG, A4 PDF, XLSX template, test report, user guide, licences |

## Requirement map

| Prompt section | Steps | Scenario | Steps |
|---|---|---|---|
| 03 Simplicity | S1, S4, S5 | A | S8, O2 |
| 04 Stock rules | S2, S3, S5 | B, C, F | S3, S5 |
| 05 QR labels | S6, S7 | D, E | S6, S7 |
| 06 Scanner | S7 | G | S8 |
| 07 Print, reports, recovery | S8, S9, S10 | H | S10 |
| 08 Alerts, privacy, speed | S11, O2 | I | S11, O2, O3 |
| 10 Delivery | O4 | J | S12, O4 |

## Main risks

| Risk | Handling |
|---|---|
| No KVM, so an emulator is very slow and may not boot | Robolectric first; try `system-images;android-30;default;x86_64` with `-accel off` in O2; otherwise mark device checks pending |
| `PdfDocument` may not work under Robolectric | Probe early in S8. If unsupported, keep the renderer shared with PNG and verify PDFs on an emulator |
| No release key | Deliver a marked debug APK; explain the signing step |
| Debug key differs per container, so a new debug APK may not update an installed one | Warn the user to back up first; ask for a stable key before real use |
| No physical printer or phone | Mark pending; never claim compatibility |
