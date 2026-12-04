# mi. Budget — developer guide

> The user-facing overview is in the main [README](../README.md). This page is for building and working on the code.

mi. Budget is an offline budget tracker in the mi. family, built with Kotlin, Jetpack Compose, and Material 3 Expressive.
Nothing goes to a bank or a server. The only network use is update checks and the optional daily currency-rate updates you can add in Settings → Tools (no personal data is sent; ML Kit's usage reporting is switched off).

## Getting started

1. Open this folder in **Android Studio** (any 2025.1+ release). Let it sync.
   - If sync says a version in `gradle/libs.versions.toml` can't be found, accept Studio's suggested
     version or bump it. These were pinned without network access.
   - The **Material 3 Expressive** APIs live in the `material3` alpha line (see the comment in the TOML).
2. *(Recommended)* Fetch brand logos (this is the only step that uses the network, and only at
   build time on your computer):
   ```
   ./gradlew :app:fetchBrandIcons            # logos for brands that don't have one yet
   ./gradlew :app:fetchBrandIcons -Prefresh  # re-download everything
   ```
   It looks up every brand in `assets/brands.json` (~950) in Simple Icons, then in Iconify's open icon
   sets, and writes `assets/brand_icons.json`. Brands it can't find are listed in
   `app/brand_icons_missing.txt`. To pin one by hand, add `"icon": "prefix:name"` (any id from
   icon-sets.iconify.design) to the brand. Brands without a logo show their category icon, never a letter.
   The **Google Sans Flex** font is committed in `app/src/main/res/font` (SIL OFL, licence in `licenses/`).
   Without it, the app uses the system font.
3. Run on your phone (minSdk 26 / Android 8.0+; Adaptive colours and the widget's wallpaper colours need 12+, and fall back below it).
4. Unit tests: `./gradlew :app:testDebugUnitTest`. They cover the receipt parser, brand matching,
   filters, budget roll-ups, billing math and the subscription editor's rules (`SubscriptionEditRules`), plus
   Robolectric tests against an in-memory database and the app's files: the stores and Undo restores
   (`StoresTest`), backups end to end, including old Budgey backups, newer ones and oversized files (`BackupTest`),
   the payments the app logs by itself (`SubscriptionLoggingTest`), and the App Icon switch (`AppIconTest`). Robolectric runs SDK 35 (`src/test/resources/robolectric.properties`),
   since SDK 36 needs Java 21.

5. *(Optional)* **Gemini Nano** — Settings → Scanner. Standard (Google's ML Kit, built in) is the default.
   Gemini Nano is Google's on-device AI, built into Android on supported phones: mi. Budget detects support
   automatically and only lists it where it works; if Android still has to fetch it, selecting it starts that.
   - The review screen offers **Rescan** (ML Kit reads the photo again) and, on phones with Gemini Nano,
     **Advanced Rescan** (Gemini Nano reads it). The check splitter offers the same two.
   - Gemini Nano only ever sees the untouched photo.
   - Which model (`NanoScanner`, `pickNano`): AICore is asked about the full model, then the fast one, and the best answer
     wins (ready, being fetched, fetchable). A phone without the AICore app is unsupported without asking. A check that
     fails is retried once (15 s each) and counts as "couldn't check", never "unsupported": the row then says so and
     tapping it asks again. Every answer is written to the phone's log under the tag `mi-budget`
     (`adb logcat -s mi-budget`), so "Gemini Nano isn't offered" can be diagnosed. Gemini Nano worked in the debug build but not the
     shrunk release, so the release keeps Google's code (ML Kit, Play services, Firebase components, Guava futures,
     coroutines) unshrunk (`proguard-rules.pro`, about 1.3 MB). When AICore can't be asked, the row says why
     (`nanoProblemLine`) with Android's answer in its details (`nanoProblemDetail`).

> If `./gradlew` says "permission denied", run `chmod +x gradlew` once.

The code standard (packages, saved formats, tests, privacy, project rules) is in [CLAUDE.md](../CLAUDE.md). Two
libraries are deliberate exceptions to the mi. standard's "no frameworks the platform covers": **Room** (the data
needs queries) and **Navigation Compose** (the screens opened from sheets). Pictures are drawn without an image
library (`ui/components/LocalPicture.kt`).

## What's in the app

| Area | Features |
|---|---|
| **Navigation** | The start screen (this month's chart and purchases) and the **main bar** (`ui/common/MainBar.kt`, rules in `MainBarRules`): Library edge button · calendar · **+** (add purchase) · ⋮ (the item menu, `ItemMenu.kt`) · Settings edge button. Swiping the bar's Pill right/left/up brings in the Library, Settings or Calendar as sheets that follow the finger (`SheetHost.kt`: `BarSheets`, `BarSheetHost`), and each sheet's search Pill morphs out of the bar's Pill (`SheetMorph`, `morphToward`) and back. Holding the Pill searches; the month changes by swiping the title or chart. Other pages are mi. sheets (`MiScaffold`) with a search Pill and add FABs (`SheetFabs`). |
| **Tools** | **Check splitter**: scan a receipt or kiosk screen to pull in every item (uses Gemini Nano when it's your scanner and the phone has it, otherwise the text reader), add people, and split **evenly**, by **custom** amounts or percentages, or **by item** (tap who had each item; shared items split evenly). Each person has a **Tip** switch, so the tip is split only between the people who chip in; by item, tax & fees follow what each person ordered and the tip can too. Rows with a count ("5 Burgers $50", "5x", "x5", "(5)", "5 @ 10.00", a QTY column; sizes like "12 oz" are not counts) are split into one item per unit (up to 20; leftover cents go to the first units) — `ReceiptItems.quantityOf` / `splitUnits`. The AI prompt asks for qty explicitly, a count left in the name is picked up, and unit prices are corrected when that makes the items match the subtotal. Every share is rounded **up** to the cent, and the extra is shown. Share the result as text. After a scan there's a photo preview (tap for full screen), **Rescan** (ML Kit reads it again) and, on phones with Gemini Nano, **Advanced Rescan** (Gemini Nano reads it). Progress is saved as you go: leave and come back to **Continue** or **Start fresh**. New people start with an empty name (shown as "Person 2" etc. in results). **Tip calculator**: bill before tax, a 1–50% slider (20% default, shortcuts 10/15/18/20/22/25), and linked **percent** and **amount** boxes — type either and the other follows; *Tip after tax* (off by default) adds a tax box and tips on bill + tax. Tips round up to the cent. **Currency converter** that works fully offline: ~160 currencies of central-bank rates are **built in** (refresh them before a release with `./gradlew :app:fetchFxRates`), and by default the converter never goes online. Settings → Tools has an optional **Daily rate updates** pack (download icon, ~10 KB; delete icon once installed) that keeps the rates current, updating once a day when online. Amounts show without currency prefixes. |
| **Purchases** (start screen) | A large centered chart at the top (5 styles: donut, pie, bars, cumulative trend, rings), with the total spent right under it. For the plain "this month" view it also shows the change vs. the same point last month and how much of your budgets is left (plus a safe daily amount). The chart style button sits on the chart, and the choice applies app-wide and is remembered. Tap a slice to drill into that category, ↑ to go back up. On the donut, pie and rings, **touch & hold** previews a category (donut: in the hole; pie/rings: a floating card; the slice pops out / others fade, and its legend chip lights up); keep holding and slide around the circle (rings: in and out) to preview others. Haptics: a firm tap (`VIRTUAL_KEY`) when picked up, a light tick (`SEGMENT_TICK`, `CLOCK_TICK` before Android 14) on every change. A drag that starts before the hold still scrolls the screen (`slicePicker` in `ui/components/Charts.kt`). Below that: quick date/category filter chips, nudges for free trials and uncategorized purchases, and fixed-size shortcut cards for **Upcoming renewals**, **Budgets** and **Last 7 days** (they open those tabs). Then the date-grouped list with daily totals. Search plus advanced filters: date presets or a custom range, categories (with or without sub-categories), uncategorized only, min/max amount, expenses/refunds, source (manual/scanned/subscription/imported/from messages/from a statement), payment method, has receipt, and sort. Long-press for multi-select, then bulk-categorize or delete (with undo). |
| **Calendar** | A month grid you can swipe or step through with arrows, plus a Today button. Days are shaded by how much you spent, with the day number top-left, a small purchase-count badge top-right (capped at 99+), a soft ↻ mark under it on renewal days (upcoming or logged), and the day's total at the bottom. Tap a day to see its purchases and renewals, or add a purchase on that date. Day purchases use the same row as the Purchases list (`ui/purchases/PurchaseListItem.kt`). |
| **Add / edit purchase** | Live auto-icon from the merchant name; tap the icon to pick **Auto**, any of ~950 logos (each has a name and default category, so picking one also fills those in), **custom text** (up to 3 letters on a color), a **photo** (camera or gallery), or the **category** icon. Category suggestion (what you used last time for that merchant, otherwise the brand's default category). Merchant autocomplete, payment-method chips, refund toggle, receipt image, notes. Asks before saving a purchase without a category. |
| **Scanning** | One **Scan** button opens Android's chooser (camera, Photos, Files…), or use *Share → mi. Budget* from any app. OCR runs on-device with ML Kit's bundled model, on the full-resolution original. The parser knows three kinds of picture: **receipts**, **banking-app screenshots** (uses text size to find the headline amount and merchant, ignores the bank's own name, balances, rewards and "card ending" lines, reads "-$6.45" as a charge, cleans "SQ *", "TST*" etc.), and **fuel pumps / kiosk screens** (SALE / Total Sale, ignores gallons and price-per-gallon, restores a missing decimal point and cross-checks gallons × price). It pulls out the merchant, total, and date, and decides whether it's a **purchase or a subscription** (billing cycle, next billing date, trial end). Then a review screen opens the right editor pre-filled, and the image is attached. Attached images are downscaled to 1600 px and saved as WebP (about 100–250 KB instead of 3–5 MB). **$0 receipts:** a 0.00 counts only on a *Total* line (not subtotal/balance/change) of a receipt that shows a discount, coupon, comp, "free" or a negative amount; then it beats the AI's answer (small models tend to return the item price). The AI prompt says totals are after discounts and can be 0. $0 purchases can be saved. |
| **Payment texts** (`sms/`, `ui/sms/`) | **+ › From Messages** (and the start screen's **Found in Messages** card, counting texts since the list was last opened) lists payment texts from the SMS inbox for 7 days, 30 days or 3 months (`TextRange`), newest first. Needs `READ_SMS` (asked by `rememberSmsAsk`: mi.'s own question, then Android's, then app settings if refused for good) and **Settings › Payment Texts › Read Payment Texts** (off by default; neither in backups). `PaymentTextsFinder` queries the inbox (at most 3,000 messages a look) and keeps nothing; `PaymentTextRules` (pure, `PaymentTextsTest`) reads India UPI/bank, US/UK/EU card and Romanian formats: amount and currency, money out or in, merchant (VPA, "at X", "trf to X", "; X credited"…), card/account last 4, bank, date; OTPs, declines, "will be debited" and collect requests are skipped. Texts the rules can't read but `looksLikePayment` go to Gemini Nano (`PaymentTextAi`, at most 8 per look) when it's the scanner and ready. A text in another currency is converted into the budget's at the converter's rates (`PaymentTextRules.inBudgetCurrency`; a bare "$" is the budget's own dollar), the original shown beside it. Tapping one hands a `ScanDraft` (source `SMS`, bank, last 4) to the purchase editor, which matches the last 4 to a payment method or offers **New Card or Account › Add It**. Money in is offered only as a refund of a matching purchase (`PurchaseMatch.refundFor`, shared with statements: same merchant, within 60 days, not more than was paid) and applied with Undo. Already-added texts (same amount within a day) are dimmed; × dismisses one for good (`paymentTextsDismissed`, 500 kept). A text shared from Messages (`text/plain` SEND) is read the same way, no permission needed. No notifications, no receiver. |
| **Statements** (`statements/`, `ui/statements/`) | **+ › From a Statement** opens any file (`OpenDocument`, `*/*`, up to 30 MB). `StatementKinds.detect` goes by content first: **CSV** (`Csv.parse`: commas, semicolons or tabs, quotes, a BOM), **XLSX** (`Xlsx`: the zip's shared strings and first sheet, read with regexes, no library), **OFX/QFX**, **QIF** read exactly; **PDF** pages (up to 30) drawn with `PdfRenderer` and read by ML Kit (`StatementLines`: a date, a description and the first amount, a trailing balance ignored) or Gemini Nano (`StatementAi`) when it's the scanner and ready; **pictures** the same way; **XLS** asks for .xlsx or CSV. A password PDF asks for its password on Android 15+ (`LoadParams`), older phones for an unlocked copy. Spreadsheet columns are guessed (`StatementTables.guess`: the header is the row before the first with a date and an amount, so account details above it are skipped; dates may be either way round while guessing; a whole 5-digit number is an Excel day), shown for checking (**Use These Columns**), and remembered per bank by their header names (`statements/layouts.json`, 50 kept). The checklist (`StatementReview`) ticks every purchase except ones already saved (same amount within a day, `PurchaseMatch.alreadyAdded`); money in is offered only as a refund of a matching purchase, and two refunds of one purchase add up. A PDF's rows are checked against its printed **Total Debits** (a warning if they differ). **Advanced Rescan** reads it again with Gemini Nano. **Add N Purchases** saves them (source `STATEMENT`) with Undo. Merchants are cleaned (`StatementMerchant.clean`: UPI trails, card numbers, POS/NEFT codes). |
| **Categories / Budgets** | Categories are nested folders, as deep as you like. A folder view shows breadcrumbs, spending, budget progress (a flat 4dp bar), sub-folders, subscriptions and recent purchases. Any category can have a weekly, monthly, quarterly or yearly budget, and a parent's budget includes all of its children. The Budgets view (shown first) lists every budget with "ahead of pace" and "over" states. Comes with 19 default categories (55 counting sub-categories), and "Add from defaults" re-adds any you deleted. Deleting a folder moves its contents up a level, so nothing is lost. |
| **Subscriptions** | Monthly and yearly totals, a "Coming up" row of fixed-size cards (logo, name, price per cycle, "renews in N days", date and category), a free-trial warning, and Active/Paused/Cancelled/All tabs. Cycles can be weekly through yearly or a custom "every N days/weeks/months/years". **Auto-log** (a switch on each subscription) turns each billing date into a purchase so budgets stay accurate (it backfills only from the next due date, never years of history). Each subscription shows its payment history and has a "Log payment" button. **Pause / cancel / resume without touching the past**: stopping records a "stopped on" date, and *Resume on a date…* turns the earlier run into a price-history period, then restarts billing on the chosen date in the same subscription. **Price history**: add earlier periods with their own dates, price and cycle (e.g. a student plan), and past payments are logged at those prices. Choosing *Only future* after a price change also keeps the old price as a history period. **Price = base + fees & taxes = total charged.** Editing the base or the fees recalculates the total; editing the total recalculates the fees. The base price is never overwritten, and the total is what gets logged. **The next payment is calculated automatically** from the start date and cycle (e.g. started Feb 20, monthly → Oct 20). Turn the switch off to set it by hand. **Past payments are backfilled.** A start date in the past logs a purchase for every billing date since then (skipping free-trial dates), and the calendar marks each one. **Editing a subscription syncs its history.** Changes to price, name, category, payment method, icon or schedule are offered for the already-logged auto payments, behind an "Update past payments?" prompt. Choosing *Only future* leaves the past untouched. Payments logged by hand are never changed. **Renewal reminders** are local notifications, checked daily around 9 AM. The lead time is set in Settings (on the day / 1 / 2 / 3 / 7 days before), and each subscription can override it or turn it off. Free trials get at least 2 days' warning. **Free trials:** nothing is billed, shown or auto-logged during a trial. Paid billing starts on the trial's end date and the rhythm counts from there (start Sep 1 + trial to Dec 1 → Dec 1, Jan 1, …), via `Renewals.paidFrom` / `nextPaidDate` (a trial with no end date is never billed; a *future* trial date left on an Active subscription is ignored, and switching a trial to Active before its end clears it). A trial that reaches its end date stays marked as a trial (no silent conversion) so it gets flagged: a **TRIAL_ENDED** notification (once, for trials that ended in the last 30 days), a red card per subscription on the Subscriptions page with **Keep it** (→ Active, end date kept so history knows the trial was free) and **Cancel it…** (opens the editor), "Trial ended … · now paid" in the list, and a nudge on Purchases. Earlier price-history periods are never treated as trial time. |
| **Payment methods** | Saved in Settings › Budgeting › Payment Methods (also in the start screen's ⋮ menu): name, optional last 4 digits, and an icon. Icons use the same picker as purchases: a bank/card/wallet logo (84 of them, listed first), any other logo, a symbol (cash, debit, gift card…), custom text, or your own photo. The icon is auto-picked from the name. Purchases and subscriptions pick from the list (with an "Add payment method" shortcut), so names are never mistyped. New purchases default to the method you last used at that merchant. Purchases can be filtered by method, and each method shows its usage. Old typed names were converted automatically. |
| **Settings** (⚙ on the start screen) | Budget (Budgeting, Notifications, Scanner, Payment Texts, Tools), Appearance (Look & Feel, Pill, Start Screen), Protection (Privacy & Security), Navigation (Gestures), Saved (Recently Deleted), General (Backup & Reset, About). |
| **Settings** | One `@Serializable` `AppSettings` (`data/Settings.kt`) saved as JSON by `SettingsRepository`, with `Choice` enums (saved by `@SerialName`), `sanitized()`, `migrated()` (bump `SETTINGS_VERSION`, add a test), `forBackup()` / `restoredFrom()`. One file per section in `ui/settings/` (`LookAndFeelSettings.kt`…) built from `SettingsKit.kt`; `searchSettings()` is pure and tested. |
| **Icons** | Material Symbols Rounded only: each is a vector drawable `res/drawable/sym_<name>.xml`, named in `ui/common/Symbols.kt` (`Sym.Delete`…). Add one from google/material-design-icons' `symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml` and list it there. |
| **mi. look** | Follows the mi. brand: one Pill (`ui/common/Pill.kt`) instead of a bottom bar and FABs, full-page sheets (`ui/common/Sheet.kt` `MiScaffold`), notices with Undo (`ui/common/Notices.kt`), mi. Motion and haptics (`ui/common/Motion.kt`), a seed-generated colour scheme (materialkolor) with mi.'s seven accents or Adaptive, Pure Black, Corners, and the "You are here" icon: a green wallet whose snap is mi.'s dot. |

## Making a release

1. **Bump the version** at the top of `app/build.gradle.kts`: `appVersionName` (e.g. `"0.2.0"`) and
   `appVersionCode` (+1 every release — Android won't install an APK over one with the same or a higher code).
2. **One-time: create a release key** and keep it safe (back it up — losing it means people can't update):
   ```
   keytool -genkeypair -v -keystore ~/mi-budget-release.jks -alias mibudget -keyalg RSA -keysize 4096 -validity 10000
   ```
   Then create `keystore.properties` in the project root (git-ignored):
   ```
   storeFile=/Users/you/mi-budget-release.jks
   storePassword=…
   keyAlias=mibudget
   keyPassword=…
   ```
   Without it, release builds are signed with the computer's debug key (fine for testing, not for publishing —
   a debug-signed install can't be updated by a properly signed one without uninstalling, which erases data).
3. **Fetch the bundled data, then build** (from the project root):
   ```
   ./gradlew clean
   ./gradlew :app:fetchBrandIcons -Prefresh :app:fetchFxRates
   ./gradlew clean :app:assembleRelease :app:testDebugUnitTest
   ```
4. The APK is **`app/build/outputs/apk/release/mi-budget-<version>-release.apk`** — named from `appVersionName`
   via `base.archivesName` in `app/build.gradle.kts`.
5. **Publish**: commit, tag (`git tag v0.1.1 && git push --tags`), then on GitHub → Releases → *Draft a new
   release* → pick the tag, paste the notes from `docs/releases/`, and attach the APK. Links in those notes must be full URLs
   (`https://github.com/mi-app-hub/mi-budget/blob/master/…`): relative links break on the Releases list page. Add the release to
   [CHANGELOG.md](../CHANGELOG.md).

## Architecture & key decisions (and why)

- **Native Kotlin + Compose.** First-class Material 3 Expressive support. The data/domain layers are
  plain Kotlin (no Android types in `domain/`, `scan/ReceiptParser`, `icons/BrandMatcher`), so a
  move to **Kotlin Multiplatform** later mostly means moving files.
- **Room (SQLite)** for storage. Records use **UUID string IDs** instead of auto-increment ints, which lets
  exports from different phones merge without collisions and re-imports be recognized as duplicates.
- **Money is `Long` cents.** No floating-point drift. Every amount is shown in Settings › Budgeting › Currency (USD by
  default; a searchable page, `ui/settings/CurrencyScreen.kt`, of `Currencies.ALL`: every converter currency Android
  can format, about 150), formatted in the phone's locale by `domain/Money.kt`, which `SettingsRepository` keeps on the
  chosen code. Amounts are stored as plain numbers: changing it relabels, it doesn't convert. Currencies whose cents
  aren't used (`Currencies.WHOLE`: IDR, HUF, COP, TWD, PKR, plus Android's own JPY, KRW, VND, CLP…) show no decimals,
  and typed or scanned amounts follow: "15.000" is fifteen thousand rupiah (`Money.parse(wholeAmounts)`).
- **Filtering happens in memory** rather than through dynamic SQL. For a personal budget (tens of thousands of rows)
  it's instant, and it makes adding new filter types trivial.
- **Budgets live on categories** (`budgetCents` + `budgetPeriod`): categories are folders
  and a budget is optional on any of them.
- **Brand icons** have two parts. `assets/brands.json` (~950 merchants, banks and services with aliases,
  brand colors and default categories) does the matching, offline, and you can edit it. Everyday-word
  names (Target, Ring, Zip, Current…) are marked `strict`, so they only match when they're the whole
  merchant name. `assets/brand_icons.json` holds the logos fetched by the Gradle task from
  [Simple Icons](https://simpleicons.org) (CC0) and Iconify's open icon sets; full-color and outline
  ones are SVGs rendered with AndroidSVG. The matcher handles
  bank-statement noise like `SQ *STARBUCKS #1234` and `AMZN Mktp US*2K4`.
- **Scanning = ML Kit bundled OCR + our own parser.** It rebuilds receipt *rows* from text bounding boxes,
  because OCR often splits "TOTAL" and "23.45" into separate columns. You always get an editable review.
- **Export format** is a `.zip` holding `data.json` (documented, versioned `schemaVersion`) plus
  `receipts/*.jpg`. Dates are ISO strings, money is cents, colors are `#AARRGGBB`, and each category
  carries its full name path. Any future iOS, desktop or web version can read it. See
  `data/backup/BackupModels.kt`.
- **Manual DI** (`AppContainer`) instead of Hilt. That means fewer build plugins for now, and it's easy to swap later.
- `android:allowBackup="false"`: your data only leaves the phone when you export it.

## Project layout

```
app/src/main/java/com/jlees/mibudget/
  data/        Room entities & DAOs, repository, settings (JSON), receipts, defaults, backup/, Storage.kt (crash-safe saves)
  domain/      Money, periods & billing cycles, category tree, filters, budget math (pure Kotlin)
  icons/       Brand catalog + matcher
  scan/        OCR engine (ML Kit), receipt parser, scan draft hand-off
  sms/         Payment texts: the inbox reader (PaymentTextsFinder), the rules, Gemini Nano's reply
  statements/  Statement files: CSV, XLSX, OFX, QIF, PDF and pictures (StatementReader), columns, dates, merchants
  reminders/   Renewal reminder job (JobScheduler) + notifications
  launcher/    The home-screen entry: the App Icon look (an activity-alias each, both opening LaunchActivity, a hand-off
               so switching the icon never closes the app) and the Add Purchase shortcut
  logic/       Feedback.kt: the addresses of the GitHub issue forms in .github/ISSUE_TEMPLATE (Report a Bug, Suggest a Feature)
  ui/          theme/, components/ (charts, avatars, pickers…), navigation/, and one package per section (home, calendar, …)
app/src/main/assets/brands.json   ← add merchants here
```

## Performance notes

- **Judge speed on a release build.** Debug builds of Compose apps are much slower: the app is marked debuggable, R8 and the
  baseline profiles aren't applied, and wireless ADB adds overhead on top. In Android Studio, open **Build Variants** and pick
  `release` (signed with your release key, or this computer's debug key if there isn't one — see below). The release build is a separate app from the debug one
  (`.debug` suffix), so export/import to move data between them.
- Screen data is computed off the main thread (`flowOn(Dispatchers.Default)`), lists use keys and content types, navigation uses
  short 120–180 ms fades instead of the 700 ms default, and chart animations only redraw the canvas.

## Storage & memory rules

Every file the app writes has one owner, and is deleted as soon as its owner is done with it:

| File | Where | Freed when |
|---|---|---|
| Receipt photos | `filesDir/receipts` | Owned by the saved purchase/subscription, the editor session (`data/ReceiptSession.kt`) or an unfinished add (`PendingAdds`). Replacing or removing a photo in the editor deletes the session's copy right away; leaving without saving deletes photos attached during that visit; saving deletes the replaced photo; deleting an item deletes its photo unless another row uses it; bulk-deleted purchases free theirs when the Undo snackbar goes away; Discard on a scan or new item deletes its photo. |
| Icon pictures | `filesDir/icons` | Swept at launch when no purchase, subscription, payment method, category or unfinished add uses them. |
| Camera captures | `cacheDir/camera` | Deleted once copied (scan review, check splitter, editor) or when you pick from Photos instead (`data/TempFiles.kt`). |
| Gemini Nano input | `cacheDir/scan` | Unique name per scan; deleted in `finally` (also on failure or leaving mid-scan). A statement PDF and its page pictures are written here too, and deleted the same way. |
| Statement layouts | `filesDir/statements/layouts.json` | The column layout of each bank's statement, by its header names; the newest 50 kept. Not in backups. |
| Unpacked backup | `cacheDir/import` | Streamed (never read whole into memory); deleted after a successful import, when leaving the import screen, and after the safety restore. |
| Check-split photo | `filesDir/tools` | One kept; others deleted when the screen closes. |
| Erase safety copy | `filesDir/safety` | Kept 7 days after "Erase all data" (pruned at every launch) or until "Delete safety copy now"; never included in phone-to-phone transfers (`res/xml/data_extraction_rules.xml`). |

**Launch sweep** (`MiApp.cleanupStorage`) catches leftovers from crashes or force-stops, but only touches files older than
the app's launch, so something you're adding in the first seconds is never swept. Bitmaps are recycled in `finally` blocks
(OCR passes, model input, Gemini Nano, re-compress), and rendered brand logos live in a 12 MB LRU cache that's cleared when
Android asks the app to trim memory.

## UI conventions

Agreed in the October 2026 consistency pass; new screens should follow them.

- **Top bars**: a plain `TopAppBar` everywhere (no large/centered variants). Back is the
  `AutoMirrored.Rounded.ArrowBack` icon labelled "Back". Tab roots have no back button.
- **Feedback**: mi.'s notice pill (`Notices.show` / `Notices.undo` in `ui/common/Notices.kt`), never a snackbar
  or Toast. Short and past tense ("Exported 120 records", "Deleted Starbucks · Undo"); a ✓ (`done = true`) only for
  good news that finished at once; never a raw error message. Deleting (a purchase, subscription, category or payment method) and refunding happen at once, with Undo, never a question first; deleted purchases and subscriptions wait in Recently Deleted too.
  View models send messages through a `Channel` (not a `SharedFlow`) so none are lost.
- **Confirmations**: `ConfirmDialog`, only for what Undo can't bring back (Empty Recently Deleted, Wipe All Data,
  Reset All Settings, discarding an unsaved new purchase) — a question naming the action as the title ("Delete the
  Safety Copy?"), one sentence on the consequence, the action's verb on the confirm button ("Delete", "Start over",
  never "OK"/"Yes"), red when it destroys something, and "Cancel". Information-only dialogs close
  with "Close" (or "Done" after finishing a task).
- **What a scan read**: always `ScanTextDialog` (selectable, one section per reader).
- **Empty / missing**: `EmptyState` (icon, short title, one-line body, at most one button); a screen
  opened for something that no longer exists shows `ItemNotFound`.
- **Loading**: `LoadingIndicator` for a screen or panel; a 24 dp `CircularProgressIndicator` inside a
  row or button; `ProgressBar` (ui/components/BudgetProgress.kt: flat, 4dp, no animation) for real progress (downloads, budgets).
- **Dates**: `MediumDate` in fields and rows ("Oct 3, 2026"); `dayLabel()` for day headings
  ("Today", "Yesterday", "Friday, October 3", with the year when it isn't this year); "MMMM yyyy"
  for month titles.
- **Money**: always `Money.format` / `Money.parse` (never `String.format`). Refunds are shown as
  "+$12.00" in `primary` (good news).
- **Colour**: only the scheme's roles, never hard-coded: good (a refund) is `primary`, caution (ahead
  of pace) `tertiary`, bad (over budget) `error`; Uncategorized is `outline`. Category colours are for dots, bars and badges; text uses `budgetTextColor` /
  `readableOn` so it stays readable. Never use colour alone to carry meaning (say "ahead of pace").
- **Touch & TalkBack**: anything tappable is at least 48 dp (or relies on Compose's touch-target
  expansion and says so); switch / checkbox rows are a single `toggleable` row; colour choices are
  named (`ColorSwatch`); long-press actions have an `onLongClickLabel`.
- **State**: dialog, sheet and field state uses `rememberSaveable` so rotation keeps it; data classes
  held there are `java.io.Serializable`.
- **Keyboard**: `imePadding()` comes after `consumeWindowInsets(scaffoldPadding)`; text fields that
  are followed by another use `ImeAction.Next`.
- **Navigation**: screens open through `go()` in `AppNav` (ignores double taps); tabs switch with
  `switchTab()`.

## Known gaps / next ideas

- **Feature ideas:** see [FUTURE_IDEAS.md](../FUTURE_IDEAS.md).
- Database is at schema **v7** (exported in `app/schemas`); any schema change needs a `Migration` from 7 in `AppDatabase.kt`, with a test.
