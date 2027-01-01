<p align="center"><img src="docs/public/icon.png" width="96" alt="Money Map icon: teal map pin with a gold Indian rupee coin" /></p>

<h1 align="center">Money Map</h1>

<p align="center">
  <strong>Track where your money goes — purchases, income, borrows, loans, budgets and subscriptions, private on your phone.</strong>
</p>

<p align="center">
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-477F74?logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white">
  <img alt="Material 3 Expressive" src="https://img.shields.io/badge/Material%203-Expressive-477F74">
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/License-MIT-green.svg"></a>
</p>

**Money Map** is an offline-first personal finance app for Android. Track spending, salary & other income, borrows & lends (with partial/full clearances and monthly interest), bank/personal loans with reducing-balance EMI amortization, subscriptions, budgets, and receipt/SMS/statement imports — all stored privately on your device with no accounts, no ads, and no tracking.

**[Download APK (v1.2.0)](https://github.com/arjun-varma-vegesna/MoneyMap/releases/latest)** · **[User Guide](USER_GUIDE.md)** · **[Connected Setup Guide](CONNECTED_SETUP.md)** · **[Privacy Policy](PRIVACY.md)** · **[Source Code](https://github.com/arjun-varma-vegesna/MoneyMap)**

## Highlights
- **One bar for everything:** A central `+` button adds a purchase, flanked by Calendar, Tools (`⋮`), Library (left), and Settings (right). Swipe the bar right, left, or up to open sheets under your finger; hold it to search.
- **Income (Salary & Other Income):** Track salary, freelance, bonuses, and other income by frequency and account with month/all-time views, kept strictly separate from spending.
- **Borrows & Lends:** Separate *Owed to Me* and *I Owe* ledgers grouped by person, with partial & full clearances (including FIFO lump-sum clearance), settlement history with undo, and optional per-person monthly interest rules.
- **Loans & EMI Amortization:** Track bank and personal loans with reducing-balance EMI calculations, automatic monthly progression as due dates pass, and a full month-by-month amortization schedule.
- **Charts, Insights & Forecasting:** Donut, pie, rings, bars, and trend charts with drill-down, spending insights, budget forecasting, recurring charge detection, and customizable Homepage cards & Library tabs.
- **On-device scanning & imports:** Scan receipts (ML Kit + optional Gemini Nano), read bank/UPI payment texts locally, and import bank statements (CSV, Excel, OFX, QIF, PDF, or images).
- **Excel (.xlsx), CSV, QIF & Full Backups:** Export a 5-sheet Excel workbook (`Purchases`, `Income`, `Borrows_Lends`, `Loans`, `Subscriptions`), formula-safe CSV, QIF, or full `.moneymapdata` backups with receipt photos, and import spreadsheets directly.
- **Built-in Tools:** Calculator, check splitter, tip calculator, offline currency converter (~150 currencies), and a This Month home-screen widget.
- **Cloud Backup (Google Drive & OneDrive):** Manual and automatic (Daily / Weekly) `.moneymapdata` backups in your visible `MoneyMap Backups` folder with OAuth 2.0 PKCE and Android Keystore token encryption.
- **AI Financial Advisor & Home AI Tips Card:** Bring-your-own-key advisor with free-tier presets (Google Gemini, Groq, OpenRouter, custom OpenAI-compatible) that analyzes exact transactions, income, loans/EMIs, subscriptions, and cards.
- **Email Transactions (Gmail & Zoho Mail):** Read-only sync for bank, UPI, card, and receipt emails (including Indian bank alert formats) with **+ › From Email** and duplicate/refund matching.
- **Customizable Start Screen:** Reorder or toggle homepage shortcut cards (including **AI Tips**) from **Settings › Start Screen**.
- **Connected Setup Guide:** See **[CONNECTED_SETUP.md](CONNECTED_SETUP.md)** for free step-by-step setup of Google Drive & Gmail OAuth, OneDrive, Zoho Mail, Groq, Google Gemini, and OpenRouter.
- **Privacy & Personalization:** Defaults to Light (White) + Violet theme and Indian Rupee (INR), with Dark/Pure Black modes, Dark/Light launcher icons, Hide Amounts privacy mode, and Hide From Screenshots (`FLAG_SECURE`).

See every feature and gesture in the **[User Guide](USER_GUIDE.md)**.

## Build from source
Requires Android Studio, or JDK 17+ with the Android SDK.

```bash
git clone https://github.com/arjun-varma-vegesna/MoneyMap.git
cd MoneyMap
./gradlew :app:installDebug         # build and install Money Map on a connected device
./gradlew :app:testDebugUnitTest    # run the unit test suite
```

## Credits & License
Money Map is built upon **[mi. Budget](https://github.com/mi-app-hub/mi-budget)** (MIT License).

Licensed under [MIT](LICENSE). Money Map collects no personal data — see [PRIVACY.md](PRIVACY.md). Bundled assets keep their own licenses: Google Sans Flex (SIL Open Font License) and Material Symbols (Apache 2.0). Brand logos come from [Simple Icons](https://simpleicons.org) (CC0) and open icon sets via [Iconify](https://iconify.design); exchange rates come from [Frankfurter](https://frankfurter.dev).
