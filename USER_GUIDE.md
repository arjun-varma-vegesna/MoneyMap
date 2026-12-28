# Money Map — User Guide

Everything in **Money Map** stays privately on your phone — no accounts, no cloud sync, no ads, and no tracking. This guide covers every gesture, core screen, and newly added feature in Money Map.

---

## Table of Contents

1. [The Main Bar & Gestures](#1-the-main-bar--gestures)
2. [Purchases, Refunds & Scanning](#2-purchases-refunds--scanning)
3. [Charts & Start Screen Customization](#3-charts--start-screen-customization)
4. [Income (Salary & Other Income)](#4-income-salary--other-income)
5. [Borrows & Lends (with Clearances & Monthly Interest)](#5-borrows--lends-with-clearances--monthly-interest)
6. [Loans (Bank & Personal EMI Tracker)](#6-loans-bank--personal-emi-tracker)
7. [Subscriptions & Free Trials](#7-subscriptions--free-trials)
8. [Categories, Budgets & Forecasting](#8-categories-budgets--forecasting)
9. [Calendar](#9-calendar)
10. [Tools (Calculator, Check Splitter, Tip & Currency)](#10-tools-calculator-check-splitter-tip--currency)
11. [Excel (.xlsx), CSV, QIF & Full Backups](#11-excel-xlsx-csv-qif--full-backups)
12. [Privacy & Appearance](#12-privacy--appearance)

---

## 1. The Main Bar & Gestures

Money Map opens on **This Month**: your spending chart, monthly summary, shortcut cards, and purchases list. Navigation lives in one bottom bar built for one-handed use:

- **Center `+` Button:** Add a purchase manually, **Scan Receipt**, import **From Messages** (bank/UPI payment texts), or import **From a Statement** (CSV, Excel, OFX, QIF, PDF, or photo).
- **Left of `+` (Calendar):** Opens the monthly Calendar sheet.
- **Right of `+` (Tools / Menu):** Opens quick access to Search, Filters, **Calculator**, Check Splitter, Currency Converter, Tip Calculator, Budgets, Payment Methods, and CSV export.
- **Far Left (Library):** Opens the swipeable Library sheet with tabs for **Subscriptions**, **Income**, **Borrows**, **Loans**, and **Budgets**.
- **Far Right (Settings):** Opens Settings.

### Gestures
- **Swipe the bottom bar right:** Opens the **Library** sheet following your finger.
- **Swipe the bottom bar left:** Opens **Settings**.
- **Swipe the bottom bar up:** Opens the **Calendar**.
- **Hold the bottom bar:** Turns the bar into an instant purchase search field.
- **Swipe the month title or chart sideways:** Move to the previous or next month.
- **Swipe a Library sheet sideways:** Switch smoothly between Subscriptions, Income, Borrows, Loans, and Budgets.
- **Swipe a purchase/subscription action bar (`Delete | Refund | Edit`) right:** Slides the page back under your finger.
- **Need a refresher?** Open **Settings › About › Gesture Walkthrough** for an interactive hands-on tour.

---

## 2. Purchases, Refunds & Scanning

- **Smart autofill:** As you type a merchant name, Money Map matches brand logos and suggests the category and payment method you used there before.
- **Purchase actions:** Tap any purchase to view its summary. The bottom bar morphs into **Delete**, **Refund**, and **Edit**.
- **Full or partial refunds:** Tap **Refund** on a purchase (or swipe it right in the list) to refund all or part of it. Refunded purchases stay in history while only the unrefunded portion counts toward budgets and charts.
- **Swipe to delete & Bulk edit:** Swipe left on a purchase to move it to **Recently Deleted** (with Undo). Long-press a purchase to select multiple entries for bulk categorization or deletion.
- **Scan Receipt / Screenshot:** Reads receipts, banking screenshots, and fuel pumps on-device using ML Kit OCR (plus Gemini Nano on supported phones).
- **From Messages (Payment Texts):** Enable in **Settings › Payment Texts** (read-only SMS permission, never sent off-device) to detect bank and UPI transaction texts and add them in one tap.
- **From a Statement:** Import CSV, Excel (`.xlsx`), OFX, QIF, PDF, or statement photos. Duplicates are automatically unchecked, and refunds are matched to original charges.

---

## 3. Charts & Start Screen Customization

- **Five chart styles:** Switch between **Donut**, **Pie**, **Rings**, **Bars**, and **Trend** right on the chart (or in **Settings › Start Screen › Chart**).
- **Drill down & touch preview:** Tap a category slice to inspect its subcategories; touch and hold a slice and drag around to preview exact figures with haptic ticks.
- **Customize Homepage Cards:** Go to **Settings › Start Screen › Homepage Cards** to show or hide individual shortcut cards on the Home screen:
  - *Monthly Summary*, *Payment Modes*, *Upcoming Renewals*, *Budgets*, *Last 7 Days*, *Income*, *Loans*, and *Borrows*.
- **Customize Bottom-Left Menu Tabs:** Go to **Settings › Start Screen › Bottom-Left Menu Tabs** to show or hide any Library tab (*Subscriptions*, *Income*, *Borrows*, *Loans*, *Budgets*) — at least one tab always stays enabled.
- **Layout options:** Place the monthly total above or below the chart, and enable an optional 12/24-hour clock and date header.

---

## 4. Income (Salary & Other Income)

Keep salary, freelance work, bonuses, and side income organized in a dedicated ledger that stays **strictly separate from spending and borrows**.

1. Open **Library** (tap the bottom-left icon or swipe the bar right) and switch to the **Income** tab (or tap the **Income** homepage card).
2. Tap **`+`** to add an income entry:
   - Enter the **Title / Source** (e.g., *Monthly Salary*, *Freelance Design*) and **Amount**.
   - Choose an **Income Type** (Salary, Bonus, Freelance, Investment, Gift, Other) and **Frequency** (One-time, Weekly, Bi-weekly, Monthly, Yearly).
   - Pick the **Date**, optional **Account / Payment Method**, and **Note**.
3. **Month vs. All-Time view:** Toggle between the current month's totals and your all-time income breakdown.
4. **Search, sort & export:** Filter income entries from the bottom search pill, sort by date or amount, delete with Undo, or export directly to CSV / Excel.

---

## 5. Borrows & Lends (with Clearances & Monthly Interest)

Track money **Owed to Me** (people who borrowed from you) and **I Owe** (money you borrowed), completely isolated from your spending budgets and income.

### Adding an Entry
1. Open **Library › Borrows** (or tap the **Borrows** homepage card).
2. Switch between **Owed to Me** and **I Owe** at the top, then tap **`+`**.
3. Enter the **Person's Name**, **Amount**, **Date**, **Reason** (using quick presets or custom text), and optional **Note**.

### Per-Person Cards & Partial / Full Clearances
- Entries are grouped by person so you always see each person's total principal, cleared amount, and exact remaining balance.
- **Clear partially or in full:** Tap a person's card or entry and choose **Clear / Settle**. Enter any partial payment or tap **Full** — Money Map automatically subtracts the cleared amount from the remaining balance and logs a timestamped settlement entry.
- **Lump-sum FIFO clearance:** Recording a single lump-sum payment for a person with multiple open borrows automatically applies the payment oldest-first (FIFO) across their open entries.
- **Clearance History & Undo:** View every partial/full settlement on the person's ledger and undo a settlement if recorded by mistake.

### Monthly Interest Rules
- Open a person's card in **Borrows** to attach an optional **Monthly Interest** rule (percentage per month or fixed monthly amount, with a start date).
- Money Map automatically calculates complete elapsed months, monthly interest charge, accrued interest, and total payable/receivable without mutating your original principal.

---

## 6. Loans (Bank & Personal EMI Tracker)

Manage home loans, auto loans, personal loans, and EMIs with an automatic reducing-balance amortization engine.

1. Open **Library › Loans** (or tap the **Loans** homepage card) and tap **`+`**.
2. Enter:
   - **Loan Name & Lender** (e.g., *Home Loan — HDFC*)
   - **Principal Amount**
   - **Annual Interest Rate (%)**
   - **Tenure** (years and/or months)
   - **First EMI / Start Date**
   - **Monthly EMI:** Automatically calculated using the standard bank reducing-balance formula `EMI = P × r × (1+r)^n / ((1+r)^n − 1)`, or override it with your lender's exact EMI.
3. **Automatic Monthly Progression:** As each monthly due date passes, Money Map automatically advances the cleared EMI count and recalculates remaining principal, principal paid, interest paid, estimated remaining interest, and next payment date. You can also manually adjust cleared months if you prepaid EMIs.
4. **Full Amortization Schedule:** Tap any loan to inspect its month-by-month bank statement showing opening balance, EMI, principal vs. interest split, closing principal, and cleared status for every month until payoff.

---

## 7. Subscriptions & Free Trials

- Open **Library › Subscriptions** to see monthly and yearly recurring totals, upcoming renewal reminders, and free-trial warnings before billing starts.
- Enable **Auto-log Payments** on a subscription to automatically add each charge to your purchases on its billing date.
- Pause, cancel, or resume subscriptions while preserving historical price periods.

---

## 8. Categories, Budgets & Forecasting

- Open **Library › Budgets** to create nested categories and set weekly, monthly, quarterly, or yearly budgets that roll up into parent categories.
- **Budget Forecast & Safe Daily Spend:** Money Map projects end-of-month spending pace and calculates how much is safe to spend each remaining day in the period.
- **Spending Insights & Recurring Detector:** Highlights spending changes vs. last month, top categories, and repeated merchant charges that look like untracked subscriptions.

---

## 9. Calendar

- Tap the **Calendar** button (or swipe the bottom bar up) to view a daily spending heat map shaded by spend volume, complete with renewal indicators.
- Tap any day to view or add purchases for that date.

---

## 10. Tools (Calculator, Check Splitter, Tip & Currency)

Open the **Tools (`⋮`)** button next to `+` on the main bar:

- **Calculator:** Built-in quick calculator supporting `+`, `−`, `×`, `÷`, `%`, live result preview as you type, and one-tap copy of the result to your clipboard.
- **Check Splitter:** Split group bills evenly or item-by-item (with tax, tip, and photo attachment) and share a clean summary.
- **Tip Calculator:** Quickly compute tip percentages and per-person totals.
- **Currency Converter:** Offline currency converter across ~150 currencies; optionally enable daily exchange-rate updates (via Frankfurter / ECB) in **Settings › Tools**.

---

## 11. Excel (.xlsx), CSV, QIF & Full Backups

Open **Settings › Backup & Reset**:

- **Back Up / Restore (`.moneymapdata`):** Saves **everything** — purchases, receipt photos, subscriptions, income, borrows & lends (with settlements and interest rules), loans, categories, budgets, payment methods, and settings — into a portable `.moneymapdata` file you keep anywhere (older `.mibudgetdata` backups still import seamlessly).
- **Export Excel (`.xlsx`):** Generates a multi-sheet Excel workbook with five separate tabs: `Purchases`, `Income`, `Borrows_Lends`, `Loans`, and `Subscriptions`.
- **Export CSV (All Data):** Generates a UTF-8 formula-safe CSV containing all five data types in one spreadsheet.
- **Import Excel / CSV:** Import purchases, salary/income, borrows, and loans directly from `.xlsx` or `.csv` files.
- **Export QIF:** Standard Quicken Interchange Format for YNAB, Actual Budget, GnuCash, and Firefly III.
- **Recently Deleted & 7-Day Safety Copy:** Deleted items wait in **Settings › Recently Deleted** before permanent purge, and **Wipe All Data** keeps a local 7-day safety copy in case it was accidental.

---

## 12. Privacy & Appearance

- **Theme & Opening Screen:** Defaults to **Light** (White) with **Violet** accent and **Indian Rupee (INR)**. Choose **Light**, **Dark**, or **Follow System** (plus **Pure Black** for OLED) in **Settings › Look & Feel** — Money Map launches cleanly on a solid white or black background matching your theme.
- **App Icon:** Switch between **Dark** (black) and **Light** (white) home-screen icons in **Settings › Look & Feel › App Icon**.
- **Privacy Mode (Hide Amounts):** Mask displayed currency amounts when using the app in public.
- **Hide From Screenshots:** Enable in **Settings › Privacy & Security** to block screenshots and blank the app preview in Android Recents.
