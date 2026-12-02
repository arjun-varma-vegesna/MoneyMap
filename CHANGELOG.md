# Changelog

All notable changes to mi. Budget (called Budgey before 1.0.0). Versions follow [semantic versioning](https://semver.org). Full release notes for each version live in
[docs/releases/](docs/releases/).

## [1.0.2] — 2026-12-01

Gemini Nano in the release, and a smoother gesture walkthrough ([release notes](docs/releases/v1.0.2.md)).

- **Gemini Nano**: worked in the debug build but not the release; the release now keeps Google's ML Kit, Play
  services, Firebase components, Guava futures and coroutines unshrunk (about 1.3 MB). When AICore can't be asked,
  Settings › Scanner says why in plain words, with Android's answer in the details (`nanoProblemLine`).
- **Gesture walkthrough**: the practice purchase uses the app's own swipe row, so swiping it right (refund) or left
  (delete) feels exactly like the real list: a refund marks it refunded, a delete slides it away and it comes back
  for the other swipe. The Pill now morphs smoothly as Library, Settings and the Calendar slide in, the edge buttons
  fade under them, and the sample amounts follow your currency.

## [1.0.1] — 2026-11-30

Gemini Nano on more phones ([release notes](docs/releases/v1.0.1.md)).

- **Gemini Nano**: uses the fast model when a phone only has that one; a check Android can't answer is retried and
  says so (tap to check again) instead of hiding the scanner; phones without AICore are told apart at once. Its
  answers go to the phone's log (`adb logcat -s mi-budget`). ML Kit GenAI 1.0.0-beta5; the release build keeps the
  library unshrunk.

## [1.0.0] — 2026-11-28

Budgey becomes **mi. Budget** ([release notes](docs/releases/v1.0.0.md)).

- **mi. design**: one main bar at the bottom (+ asks Scan or Add Manually; swipe right for the Library, left for
  Settings, up for the Calendar, each following the finger; hold to search), full-page sheets, mi. theme, accents,
  icon and wording.
- **Refunds**: full or partial; refunded purchases stay in history but don't count toward budgets.
- **Recently Deleted** (30 days), swipe rows (refund / delete with Undo), This Month widget, Hide From
  Screenshots, in-app updates and What's New, gesture walkthrough, Dark or Light app icon, an Add Purchase
  launcher shortcut, More mi. Apps in About.
- **A purchase's own buttons** (Delete, Refund, Edit) in the bar, swipe right to go back; editors, tools and cards
  in the Settings-style form kit, following the Corners setting.
- **Scanning**: Rescan (ML Kit) and Advanced Rescan (Gemini Nano); Vision AI's downloadable model removed.
- **Currency** (US dollars by default, or any of 20 others), **Start Screen › Total** (below the chart by default),
  Report a Bug / Suggest a Feature (GitHub
  issue forms).
- **Charts**: minimum segment size on donut and pie, "Other" for the smallest, rings show share of all spending.
- Android 8.0+ (minSdk 26), JobScheduler instead of WorkManager, English-only resources: the APK went from about
  20 MB to under 10 MB. Crash-safe saves, a damaged settings file kept aside, backups size-checked and read
  forward-compatibly; Robolectric tests for stores, backups and the app icon.
- Settings to the mi. standard (sections, words and order), saved as JSON; new Look & Feel, Pill, Start Screen and
  Gestures settings; Material Symbols Rounded only; mi. dialogs, menus, fields and bottom panels.
- New package (`com.jlees.mibudget`), database v7 (no older versions to migrate).

## [0.1.1] — 2026-10-05

Fixes from the October 2026 code audit.

- **Money & dates**: decimal commas ("4,5", "1.234,56"), negatives in parentheses, and grouped thousands
  are read correctly; yearly totals no longer drift by a few cents; compact amounts round instead of
  truncating.
- **Scanning**: dates follow your phone's day/month order; words like "Decaf" or "Mayo" aren't dates;
  dashes aren't minus signs; refunds are recognised and saved as refunds; suggested tips don't become
  the tip; tilted photos are straightened; Cancel and "Try again" on the scan screen; scan results
  survive Android closing the app in the background; the AI model stays loaded while the camera is open.
- **Subscriptions**: saving is all-or-nothing; "renews today" reminders aren't skipped; hand-set
  payment dates are kept; the "Every N" field can be cleared and retyped; earlier price periods can use
  a custom cycle; rotating during "Update past payments?" no longer gets stuck.
- **Notifications**: Budgey asks once when you add your first subscription, says when notifications
  are blocked, and a tap after "Don't allow" opens system settings.
- **Purchases**: bulk actions only touch the purchases you can see; "Clear all" keeps the category the
  list was opened for; custom date ranges read "from Mar 3 to Apr 2"; typing in search stays smooth.
- **Backups**: all settings are included; damaged rows are skipped and counted; "Undo erase" restores
  exactly; the safety copy can be deleted early and never goes to a new phone.
- **Everywhere**: deleted items open as "This purchase is gone" instead of a blank screen; a negative
  trend chart has a zero line; readable budget and refund colours; date fields, colour swatches and
  switch rows work with TalkBack; dialogs and sheets keep what you typed when the phone rotates; no
  white flash for dark-theme users; the selected tab stays right and re-tapping it goes to its top.

## [0.1.0] — 2026-10-04

First public release.

- **Purchases**: overview chart (donut, pie, bars, trend, rings) with drill-down and touch-and-hold previews,
  automatic merchant logos, read-only previews, ⟲ Resume for half-finished adds, search, filters, bulk edit
  with undo.
- **Scanning**: on-device receipt / screenshot / pump-screen reading with ML Kit and Budgey's parser;
  optional on-device AI (Gemini Nano, Vision AI); View text, Rescan and Advanced Rescan; $0 totals for
  fully discounted receipts.
- **Budgets & categories**: nested folders with weekly / monthly / quarterly / yearly budgets that roll up.
- **Subscriptions**: totals, upcoming renewals, reminders, automatic payment logging, price history,
  pause / cancel / resume, and free trials that bill only after they end (with an ended-trial warning).
- **Calendar**: spending heat map, purchase counts, renewal marks, day lists.
- **Tools**: check splitter (even, custom or by item; multi-unit rows split per unit), tip calculator,
  offline currency converter.
- **Data**: everything stays on the phone; export / import as a `.zip` with receipt photos; safety copy
  before erasing.

[0.1.1]: docs/releases/v0.1.1.md
[0.1.0]: docs/releases/v0.1.0.md
