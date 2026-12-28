# Money Map: code standard

Kotlin, Jetpack Compose (Material 3 Expressive). Built upon **[mi. Budget](https://github.com/mi-app-hub/mi-budget)**.
Kotlin namespace/package is `com.jlees.mibudget`, while the Android `applicationId` is `com.moneymap.app` (with `.debug`
suffix for debug builds). Code lives in `app/src/main/java/com/jlees/mibudget/`. The developer guide (`docs/DEVELOPMENT.md`)
describes core features.

## 1. A feature is one package

| Package | Owns |
|---|---|
| `data/` | `BudgetRepository` (every write), the Room database (`db/`), backups (`backup/`), `Settings`/`SettingsRepository`, unfinished adds (`PendingAdds`), receipt and icon pictures (`ReceiptStore`, `ReceiptSession`), exchange rates (`FxRepository`), `TempFiles`, `SafetyCopy` |
| `domain/` | the pure rules: `Money`, `Currencies`, matching found payments to saved purchases (`PurchaseMatch`), billing cycles and budget periods (`Periods`), renewals and reminders (`Renewals`), filters and budgets (`PurchaseFilter`), `CategoryTree`, `Refunds`, `Trash`, `MonthNav`, charts (`ChartGeometry`, `ChartBuckets`), the check splitter (`CheckSplit`), subscription prices (`PriceMath`), rates and tips (`Fx`), income (`IncomeMath`), borrows/lends (`DebtLedger`), loans/EMI (`LoanMath`), `BudgetForecast`, `RecurringDetector`, `SpendingInsights`, `DataExport`, `UniversalSpreadsheetIO` |
| `scan/` | on-device OCR (`OcrEngine`), Gemini Nano (`NanoScanner`), the receipt parser and its dates (`ReceiptParser`, `ReceiptDates`), the AI reply (`SmartScanParser`), check items (`ReceiptItems`, `ItemScanner`) |
| `sms/` | payment texts: the inbox reader (`PaymentTextsFinder`), the rules and currency conversion (`PaymentTextRules`), Gemini Nano's reply (`PaymentTextAi`) |
| `statements/` | statement files: reading any kind (`StatementReader`), CSV/OFX/QIF/columns/dates/merchants (`StatementFiles`), the checklist (`StatementReview`), Excel (`Xlsx`), Gemini Nano's reply (`StatementAi`) |
| `icons/` | the offline brand catalog and matcher, and icon settings (`IconRef`) |
| `reminders/` | renewal reminders and auto-logging, as JobScheduler jobs |
| `widget/` | the This Month widget |
| `launcher/` | the Dark and Light launcher entries (`AppIconDark`, `AppIconLight`), targeting `MainActivity`, and the Add Purchase shortcut |
| `update/` | GitHub release checks and installs, What's New |
| `logic/` | the GitHub feedback links (`Feedback`) |
| `ui/` | one package per screen area (`purchases/`, `subscriptions/`, `categories/`, `calendar/`, `scan/`, `sms/`, `statements/`, `settings/`, `tools/`, `trash/`, `onboarding/`, `navigation/`), plus `common/` (the kit), `components/` (shared pieces) and `theme/` |

At the top level: `MainActivity`, `MiApp` (start-up work and the launch sweep) and `AppContainer` (builds the stores;
no DI framework).

## 2. Saved formats are contracts
- The database is Room version 11, its schema exported in `app/schemas`. Migrations 7 → 11 added `incomes`, `debts`,
  `debt_settlements`, `debt_person_interests`, and `loans`. Change it only with a migration from 11 on and a migration test.
- A backup's `data.json` (`data/backup/BackupModels.kt`) changes only by adding fields with defaults. It's read with
  `ignoreUnknownKeys` and `coerceInputValues`, so older and newer files load (`BackupTest`). A backup is a file from
  anywhere: sizes are capped, and every file name in it must be a plain name (`plainName`, `safeIcon`), never a path.
- `settings.json` (`AppSettings`): new fields with defaults; defaults change only through `migrated()` with a test.
- `pending/adds.json` (Resume), `tools/check_split.json` (the check splitter) and `statements/layouts.json` (each bank's
  statement columns) follow the same rules.
- Every file has an owner: a picture goes when its purchase, subscription or unfinished add does, and the launch sweep
  (`MiApp.cleanupStorage`) removes what a crash left behind.

## 3. Stores and pure rules
- Screens observe the repository's Flows through their ViewModel; every write goes through `BudgetRepository`.
- Decisions are pure functions in `domain/` (and `*Rules.kt` beside a screen), with JVM tests. Android code is tested
  with Robolectric against an in-memory database (`BackupTest`, `StoresTest`, `SubscriptionLoggingTest`).
- A test for a bug must fail with the bug put back. Run `./gradlew :app:testDebugUnitTest` before calling anything done.

## 4. Settings
One file per section in `ui/settings/` (`fun xSection(c: SettingsCtx): SettingsSection`), listed under its heading in
`SettingsScreen`. Every row is `SettingsRow(title, keywords)`, its title the row's visible title.

## 5. Privacy
The app's own connections are GitHub (update checks and release notes, `update/`) and, only if the user adds the
daily rate pack, Frankfurter (`data/FxRepository`). Nothing personal is sent. ML Kit runs on the phone and its usage
reporting is removed in the manifest (the `datatransport` services and `ACCESS_NETWORK_STATE`): keep it removed, and
check the merged manifest after an ML Kit update. The rate job has no "needs network" constraint for that reason.
Payment texts (`READ_SMS`) are read on the phone only when asked for, and nothing from them is kept but the purchases
added: no receiver, no notifications. PRIVACY.md lists every connection and permission: keep it true.

## Deliberate exceptions to the mi. standard
- **Room**, not JSON stores: the data needs queries (mi-brand §8 names it).
- **Navigation Compose** for the screens opened from sheets (an editor, the tools, Restore), with the main bar's pages
  as sheets over the start screen. Kept, as moving off it would touch every screen; don't add other libraries.
- **No Pill on the Scan screen and the tools** (Check Splitter, Tip Calculator, Currency Converter): decided by the
  user, 2026-11-29.

## Project rules
- Versioning: MAJOR massive, MINOR significant features, PATCH fixes/QoL. The APK is
  `money-map-<version>-release.apk`, 64-bit only (`arm64-v8a`) with native code compressed (`useLegacyPackaging = true`).
- Do not commit APKs (`*.apk` is git-ignored); attach release APKs to GitHub Releases.
- Launcher entries (`AppIconDark`, `AppIconLight`) target `MainActivity` directly, and `AppIcon.kt` references them by
  the namespace (`com.jlees.mibudget.*`) with `ctx.packageName` so `applicationId` stays independent of `namespace`.
- Configure release signing via a local, git-ignored `keystore.properties` (never commit `keystore.properties` or `*.jks`).
- Commit or push only when asked.
