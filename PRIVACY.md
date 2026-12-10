# Money Map Privacy Policy

*Last updated: December 10, 2026*

**Money Map** collects no personal data. There are no user accounts, no cloud sync, no ads, no analytics, and no crash reporters, and Money Map has no servers of its own.

## What stays on your device

Everything you enter or import into Money Map is stored exclusively in the app's private storage on your phone and nowhere else:

- **Purchases & Refunds:** Merchant names, amounts, dates, notes, categories, payment methods, and attached receipt photos.
- **Income:** Salary and other income records, frequencies, accounts, and notes.
- **Borrows & Lends:** Person names, amounts owed to you or by you, reasons, partial/full settlement history, and monthly interest rules.
- **Loans:** Bank and personal loan principals, interest rates, tenures, EMI figures, cleared-month counts, and amortization schedules.
- **Subscriptions & Budgets:** Recurring plans, free-trial dates, price history, categories, and budget limits.
- **Tools & Preferences:** Check splits (and any split photos), custom payment/merchant icons, app settings, privacy toggles, and local search history.

### Local Backups, Exports & Deletion
- **Backups & Spreadsheets:** Full `.moneymapdata` backups (plus legacy `.mibudgetdata` restores), multi-sheet Excel (`.xlsx`) workbooks, formula-safe CSV exports, and QIF exports are generated locally on your device and saved only where you choose using Android's system file picker. Importing `.moneymapdata`, `.mibudgetdata`, `.xlsx`, `.csv`, `.ofx`, `.qif`, `.pdf`, or image files happens completely offline on your phone.
- **On-device scanning:** Receipts, bank statements, and payment texts are parsed locally on your phone (including by Google ML Kit text recognition with usage reporting disabled, and optional on-device Gemini Nano on supported Android devices).
- **Recently Deleted & Safety Copy:** Deleted purchases and subscriptions wait locally in Recently Deleted until automatically purged on your chosen schedule. If you use *Wipe All Data*, a local safety copy is kept on the phone for 7 days unless you delete it immediately.
- **Screen Privacy:** Enabling *Hide From Screenshots* applies Android's `FLAG_SECURE` to block screenshots and hide Money Map's preview in Recents; *Hide Amounts* masks amounts on screen locally.

## Network connections Money Map makes

Money Map goes online only for these optional tasks, sending no personal or financial data:

- **Update checks** (GitHub, `api.github.com` / `github.com`): Checks `https://github.com/arjun-varma-vegesna/MoneyMap` for a newer release when the app opens (at most every 12 hours) or when you tap *Check for Updates*, and downloads an APK only if you choose to install it.
- **Currency exchange rates** (Frankfurter, `api.frankfurter.dev`): Only if you enable the optional daily currency-rate update pack in **Settings › Tools**.

ML Kit's transport/usage reporting services are explicitly removed from the app manifest so text recognition sends nothing. When you use either network feature above, GitHub or Frankfurter receives standard web request metadata (such as your IP address) under their own privacy policies.

## Permissions

- **Notifications (`POST_NOTIFICATIONS`):** Requested only when you turn on renewal reminders. Used solely for local on-device subscription/trial reminders.
- **SMS — Read Only (`READ_SMS`):** Optional and off by default. Requested only if you enable **Settings › Payment Texts** or open **From Messages**. Money Map reads messages locally on your phone for your chosen time window to suggest bank/UPI purchases; other messages are ignored and never stored or transmitted. Money Map never sends SMS. You can turn this off at any time in Settings or Android app permissions.
- **Camera:** Used through Android's system camera picker when scanning a receipt or attaching a photo; Money Map does not access the camera directly in the background.
- **Internet (`INTERNET`):** Used only for the optional GitHub update check and optional Frankfurter exchange-rate fetch described above.
- **Install Packages (`REQUEST_INSTALL_PACKAGES`):** Used only when you explicitly choose to install a downloaded app update; Android always prompts for confirmation.

## Children

Money Map is not directed at children and collects no personal data from anyone.

## Changes and contact

Updates to this policy are published directly with the app's source code at [https://github.com/arjun-varma-vegesna/MoneyMap](https://github.com/arjun-varma-vegesna/MoneyMap).

For questions, bug reports, or feature suggestions, open an issue at [https://github.com/arjun-varma-vegesna/MoneyMap/issues](https://github.com/arjun-varma-vegesna/MoneyMap/issues). Using **Settings › About › Report a Bug** or **Suggest a Feature** simply opens a pre-filled GitHub issue form in your browser; nothing is submitted unless you choose to post it.
