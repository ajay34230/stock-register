# STATUS

**XV Inventory 1.0.0.** Planning and development are finished, and the fixes from the audit are merged.

**Last checks**: 141 tests, 0 failures, 0 errors; lint 0 errors, 51 warnings, 3 hints. All tests run on a computer. **The app has not been checked on a phone, with a camera or with a printer.**

## What remains

1. **Release key:** version 1.0.0 is signed with the owner's key (certificate SHA-256 `68316b48b6b349df3e789446f57ec867e8ba7b7a63537b4b67c1c3ae3bd4bc89`). The owner holds the key file and password; they are not in this repository. Every update needs the same key. Steps: [docs/RELEASE.md](docs/RELEASE.md).
2. **Phone check:** install, camera scanning, picture from the gallery, file saving, sharing, notifications, restart after a restore, and TalkBack.
3. **Printer check:** size and sharpness on paper, and Bluetooth printing with a TSPL and an ESC/POS printer.
4. **Hindi review** by a native reader.
5. **Known gaps:** the full list is in [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md).

## Decisions

- App ID `com.stockregister.app`; name XV Inventory.
- Entries are never changed. Balances are stored and can always be checked against the entries.
- Expired is worked out from the date and never stored.
- `JobScheduler` is used instead of WorkManager, to keep network permissions out.
- Chosen by the user: six tabs with Settings as a tab; no app lock, PIN, biometrics or backup password for now.
