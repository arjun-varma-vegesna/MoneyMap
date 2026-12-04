# mi. Budget: code standard

Kotlin, Jetpack Compose (Material 3 Expressive). Code is in `app/src/main/java/com/jlees/mibudget/`. It follows the
mi. brand standard (the `mi-brand` skill); the shared kit (`ui/common/`, `ui/settings/SettingsKit.kt`, `ui/theme/`
with `UiConfig`/`LocalUi`, `Sym` with `res/drawable/sym_*.xml`, `update/`) is copied from mi-notes until it moves to a
shared `mi-design` library. Fix a kit file here and note it in the commit; it's copied to the other apps when they're
worked on. The developer guide (`docs/DEVELOPMENT.md`) describes every feature.

## 1. A feature is one package

| Package | Owns |
|---|---|
| `data/` | `BudgetRepository` (every write), the Room database (`db/`), backups (`backup/`), `Settings`/`SettingsRepository`, unfinished adds (`PendingAdds`), receipt and icon pictures (`ReceiptStore`, `ReceiptSession`), exchange rates (`FxRepository`), `TempFiles`, `SafetyCopy` |
| `domain/` | the pure rules: `Money`, `Currencies`, matching found payments to saved purchases (`PurchaseMatch`), billing cycles and budget periods (`Periods`), renewals and reminders (`Renewals`), filters and budgets (`PurchaseFilter`), `CategoryTree`, `Refunds`, `Trash`, `MonthNav`, charts (`ChartGeometry`, `ChartBuckets`), the check splitter (`CheckSplit`), subscription prices (`PriceMath`), rates and tips (`Fx`) |
| `scan/` | on-device OCR (`OcrEngine`), Gemini Nano (`NanoScanner`), the receipt parser and its dates (`ReceiptParser`, `ReceiptDates`), the AI reply (`SmartScanParser`), check items (`ReceiptItems`, `ItemScanner`) |
| `sms/` | payment texts: the inbox reader (`PaymentTextsFinder`), the rules and currency conversion (`PaymentTextRules`), Gemini Nano's reply (`PaymentTextAi`) |
| `statements/` | statement files: reading any kind (`StatementReader`), CSV/OFX/QIF/columns/dates/merchants (`StatementFiles`), the checklist (`StatementReview`), Excel (`Xlsx`), Gemini Nano's reply (`StatementAi`) |
| `icons/` | the offline brand catalog and matcher, and icon settings (`IconRef`) |
| `reminders/` | renewal reminders and auto-logging, as JobScheduler jobs |
| `widget/` | the This Month widget |
| `launcher/` | the Dark and Light launcher entries, `LaunchActivity` they open, and the Add Purchase shortcut |
| `update/` | GitHub release checks and installs, What's New |
| `logic/` | the GitHub feedback links (`Feedback`) |
| `ui/` | one package per screen area (`purchases/`, `subscriptions/`, `categories/`, `calendar/`, `scan/`, `sms/`, `statements/`, `settings/`, `tools/`, `trash/`, `onboarding/`, `navigation/`), plus `common/` (the kit), `components/` (shared pieces) and `theme/` |

At the top level: `MainActivity`, `MiApp` (start-up work and the launch sweep) and `AppContainer` (builds the stores;
no DI framework).

## 2. Saved formats are contracts
- The database is Room version 7, its schema exported in `app/schemas`. Change it only with a migration from 7 on and
  a migration test.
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
- The in-app logo is drawn in the text colour; the app's green (`#34C759`) is the launcher icon's and the default accent.
- Versioning: MAJOR massive, MINOR significant features, PATCH fixes/QoL. The APK is
  `mi-budget-<version>-release.apk`, 64-bit only (`arm64-v8a`) with its native code compressed.
- Test on the `mi_budget` emulator (port 5600, `ANDROID_SERIAL=emulator-5600`, Homebrew's `adb`) only for quick checks,
  and shut it down afterwards; never the user's phone.
- Launcher entries open `LaunchActivity`, never `MainActivity` (launcher/AppIcon.kt says why).
- Commit or push only when asked. Never commit `keystore.properties` or `*.jks`.
