# UI/UX blueprint

Six bottom tabs: Home, Inventory, Scan, QR Maker, Reports, Settings. No login or forced tutorial.

## Visual rules

- Material 3, deep teal primary, neutral surfaces, 16 dp grid, 16 dp card corners with a thin outline. Light and dark. Do not use dynamic colour, so status colours stay constant.
- Main text at least 14 sp, small notes 12 sp, tab names 11 sp; key quantity large and bold; targets at least 48 dp; layouts survive 200 % font size and 320 dp width.
- Status always has icon, word and colour: green Available, amber Low stock, orange Expiring soon, red Expired, grey Out of stock, purple Damaged or Quarantined. Several may show together.
- Two-column table rows stack label above value below 360 dp or above 1.3× font scale. Long names wrap.

## Shared components

In `ui/components/Components.kt`: `Page, SectionCard, KeyValue, Badges, Field, DateField, Picker, CheckRow, ButtonRow, BigButton, LinkRow, MoreDetails, ConfirmDialog, ErrorText, Empty, ListState`

## Screens

| Screen | Content |
|---|---|
| Home | Receive, Issue and Add item first. Then stat tiles: items, low, zero, expiring, expired, today in/out; each opens its filtered list. Quantity per unit group. An empty database shows Add item, Scan, Make QR |
| Inventory | Search, chips, sort, clear filters, paged item cards (available, held, badges). Batches, locations and packets are on the item page |
| Item detail | Photo, name, code, large quantity, badges, tables; Receive, Issue, Transfer; More: label, quarantine, release, damage, dispose, edit, history, archive. A return starts from the issue entry |
| Item form | Name, unit; More details: category, minimum, code, precision, pack size with confirmation, photo, notes, custom fields |
| Receive | Item (the list opens at once when none is chosen), quantity + unit, date (today), location (Unassigned), expiry or Unknown; More details: supplier, reference, batch, manufactured, packet IDs, custom fields |
| Issue | Quantity + unit, available, recipient, FEFO split shown at once; More details: From (another batch or place), reference, reason. After a scan From is in sight |
| Transfer and held-stock actions | Batch/location bucket, quantity, destination (chosen already when only one other place exists) or required reason; More details: reference, optional reason |
| Confirm dialog | Every batch and place taken from, to, quantity, resulting balance, warnings; one confirm button, disabled while posting |
| History | Paged ledger, filters, operation detail, Undo entry with reason |
| Count | Location, list with counted / not counted, scan to count, variance review, Finish count |
| Scan | Camera with frame, torch, tap to focus, gallery, manual search. Decoding pauses while a result shows |
| Scan result | Item card, badges, Stock / Batch / Location / Other details tables, snapshot toggle, list of changed fields, actions (Issue and Transfer use only the scanned stock); the label ID sits under More details |
| QR Maker | Two large choices: Enter manually, Choose from inventory. Also saved labels and labels for many items |
| Label editor | Preview and problems first; fields with separate Print and In QR ticks, title; size preset, roll or custom mm, paper, copies; More details: start position, margin, gap, text size, logo; decoded text; Save PNG, Save PDF, Share, Bluetooth printer, Print one test label, Print, Save this label for later. Bulk: every label is checked, failing ones are named |
| Reports | Report list in three groups (stock now, movements, checks), filters, paged table; PDF and Excel buttons, each with Save and Share |
| Settings | Language, theme, stock count, history, locations, units, reminders, printer, backup, restore, import, reconcile, licences |

## Walk-throughs

1. Receive a new packet: Home → Add item (name, category, unit, quantity, dates, alert level, remarks) → Save. Optional fields stay collapsed.
2. Issue: Scan → Issue → quantity → see split → Confirm → message "Issue: 5 kg – done".
3. Manual QR: QR Maker → Enter manually → name, quantity, unit → preview → Share or Print. Inventory stays empty.

## Simple and consistent

- One filled main button per page. Rare fields sit behind one More details button, always after the visible fields. An error about such a field opens them.
- Never hidden: the confirm step, expired and held stock, required reasons, the backup warning, label mismatches and errors.
- Dates on the screen read "5 Jan 2027". Files, labels and codes keep 2027-01-05.
- One word per thing in both languages: location, entry, delivery (stock received at one time).

## States and messages

Every screen covers empty, loading, invalid field, permission denied, low storage and save failure. Errors say what happened and what to do, keep the input, and offer retry. Examples: "Only 3 kg is available. Enter 3 kg or less." / "केवल 3 kg उपलब्ध है। 3 kg या कम लिखें।"

## Core bilingual terms

| English | Hindi |
|---|---|
| Home / Inventory / Scan / QR Maker / Reports | होम / स्टॉक / स्कैन / QR बनाएँ / रिपोर्ट |
| Receive / Issue / Transfer / Return | प्राप्त करें / जारी करें / स्थानांतरण / वापसी |
| Available / Held / Low stock / Out of stock | उपलब्ध / रोका हुआ / कम स्टॉक / स्टॉक समाप्त |
| Expiring soon / Expired / Damaged / Quarantined | समाप्ति निकट / अवधि समाप्त / खराब / अलग रखा |
| Quantity / Unit / Batch / Expiry / Location | मात्रा / इकाई / बैच / समाप्ति तिथि / स्थान |
| Printed snapshot • current balance unknown | मुद्रित जानकारी • वर्तमान स्टॉक अज्ञात |
| Confirm / Cancel / More details / Undo entry | पुष्टि करें / रद्द करें / और विवरण / प्रविष्टि पलटें |

All UI text goes in `values/strings.xml` and `values-hi/strings.xml`; lint `MissingTranslation` is an error. QR keys and stored codes stay English.
