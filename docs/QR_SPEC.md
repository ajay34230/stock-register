# STOCK QR v1

## Encoding

UTF-8 text, LF line ends, no trailing newline. Line 1 is exactly `STOCK QR v1`. Each other line is `Key: value`.
Standard QR, UTF-8 ECI only when the text is not ASCII, error correction M, quiet zone at least 4 modules.

Fixed English keys, in this order. Empty fields are omitted.

`Nomenclature, Quantity, Unit, Received, Manufactured, Expiry, Batch, Location, Supplier, Supply Ref, Item ID`, custom fields, `Scope, Reference, Generated`

- Values: escape `\` as `\\` and newline as `\n`. CRLF and CR normalise to LF first. Text is normalised to NFC.
- Quantity: plain decimal, `.` separator, ASCII digits, trailing zeros removed. Dates ISO. Generated is ISO-8601 with offset.
- Custom key: 1–40 characters, no colon or newline, and not equal to a fixed key ignoring case.
- Scope: `Item`, `Batch`, `Receipt`, `Location`, `Packet`, or `Snapshot` for standalone labels.
- Scope defines the quantity: item total; batch, receipt or location balance; packet contents; or typed value. An Item label omits batch, expiry and location. A Batch label prints a date only when all its receipts agree.
- Reference is `label.id`. The same target reuses its label (`targetKey`), so copies keep one identity; each tracked packet has its own.
- The optional ID-only mode is not implemented; every code carries readable fields.
- Supplier, supplier bill and the item's or receipt's own fields are off by default. Notes are never offered. The editor warns that anyone can read the code.
- Name, Scope and Reference are always in the code. A standalone label gets a new Reference when its text changes after it was printed or saved.

## Limits

Encode: 300 characters per value, 20 custom fields, 1200 UTF-8 bytes in total. Exceeding a limit returns an error naming the longest fields; never truncate.
Parse: 4096 bytes, 64 lines.
Density: module size = QR box mm / (modules + 8). Below 0.33 mm warn; below 0.20 mm block. Raster output uses whole dots per module.

The encoder reads each code back. If the standard mask does not read, it tries the other seven masks; all are valid QR codes. If none reads, the label is not printed.

Before a Bluetooth job, the black and white dots at 203 dpi are read back too. In a bulk job every label is checked, and nothing is sent while one fails.

## Parsing

Strip a BOM, normalise line ends, split at the first colon, remove one following space, unescape.

| Input | Result |
|---|---|
| Header `STOCK QR v1`, valid | `Valid(known, unknown fields kept in order)` |
| Header with another version | `UnsupportedVersion(text)` |
| Duplicate key ignoring case, line without colon, bad escape, invalid reference UUID or quantity | `Malformed(reason, text)` |
| Anything else | `PlainText(text)` |

Never throw, open links or write data. Show text with control, zero-width and bidirectional characters made visible.

## Resolution

1. No reference or no local label row → "Printed snapshot • current balance unknown".
2. Local SNAPSHOT label → same snapshot table; no stock link.
3. Linked label: Scope must match the row. Item ID and Batch must equal the current value or an earlier value in `audit_log`. Otherwise `Mismatch`: no linking, no stock actions, offer manual search.
4. A Batch label whose batch name was corrected on every receipt follows the corrected name through `audit_log`.
5. Match → current values, a switch to show the printed values, and a list of changed fields with Printed and Current values. The time the label was made and the last stock entry are shown. If stock is split, list allocations. Never fall back to another batch by name.

Another phone's label can open a new item with its name and unit. If similar items exist, it can open Receive for one of them with the batch and dates. The printed quantity is never copied, and adding stock always needs its own confirmation.

## Required vectors

The example in the master prompt §05; Hindi; colon in value; backslash; literal `\n` versus newline; CRLF; duplicate key; unknown key preserved; v2; empty; 5000 bytes; random bytes; spoofed reference with a different Item ID or Scope.
Exported PNG and rendered PDF must also decode with zxing-cpp and OpenCV, which are independent of the app's encoder.
