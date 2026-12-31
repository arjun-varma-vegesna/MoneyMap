// Every setting, in one serializable class (saved as JSON; see SettingsRepository). Each field has its default; choices
// are enums with a label, saved by a @SerialName that never changes. Defaults change for people who already
// have the app only through migrated() (with a test); new fields need nothing (their default applies).
package com.jlees.mibudget.data

import com.jlees.mibudget.scan.ScanEngine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek


@Serializable enum class ThemeMode(val label: String) {
    @SerialName("light") LIGHT("Light"), @SerialName("dark") DARK("Dark"), @SerialName("system") SYSTEM("System")
}

/** How the app's icon looks on the home screen: the green wallet on near-black, or on a light background. */
@Serializable enum class AppIconStyle(val label: String) {
    @SerialName("dark") DARK("Dark"), @SerialName("light") LIGHT("Light")
}

@Serializable enum class AppFont(val label: String) {
    @SerialName("standard") STANDARD("Standard"), @SerialName("rounded") ROUNDED("Rounded"), @SerialName("system") SYSTEM("System")
}

@Serializable enum class Spacing(val label: String) {
    @SerialName("compact") COMPACT("Compact"), @SerialName("normal") NORMAL("Normal"), @SerialName("airy") AIRY("Airy")
}

@Serializable enum class ListStyle(val label: String) {
    @SerialName("cards") CARDS("Cards"), @SerialName("table") TABLE("Table")
}

/** The places one-line text can pan (Look & Feel › Pan Overflowed Text). */
@Serializable enum class PanArea(val label: String) {
    @SerialName("settings") SETTINGS("Settings"),
    @SerialName("purchases") PURCHASES("Purchases"),
    @SerialName("subscriptions") SUBSCRIPTIONS("Subscriptions"),
    @SerialName("income") INCOME("Income"),
    @SerialName("borrows") BORROWS("Borrows"),
    @SerialName("loans") LOANS("Loans"),
    @SerialName("budgets") BUDGETS("Budgets"),
    @SerialName("deleted") DELETED("Recently Deleted"),
}

@Serializable enum class ChartType(val label: String) {
    @SerialName("donut") DONUT("Donut"), @SerialName("pie") PIE("Pie"), @SerialName("rings") RADIAL("Rings"),
    @SerialName("bars") BARS("Bars"), @SerialName("trend") TREND("Trend"),
}

@Serializable enum class ClockStyle(val label: String) {
    @SerialName("none") NONE("None"), @SerialName("12h") H12("12h"), @SerialName("24h") H24("24h")
}

/** Start Screen › Total: where the amount spent sits, over the chart or under it. */
@Serializable enum class TotalPlacement(val label: String) {
    @SerialName("above") ABOVE("Above"), @SerialName("below") BELOW("Below")
}

@Serializable enum class DatePlacement(val label: String) {
    @SerialName("none") NONE("None"), @SerialName("above") ABOVE("Above"), @SerialName("below") BELOW("Below")
}

@Serializable enum class WeekStart(val label: String, val day: DayOfWeek) {
    @SerialName("sunday") SUNDAY("Sunday", DayOfWeek.SUNDAY), @SerialName("monday") MONDAY("Monday", DayOfWeek.MONDAY)
}

/** Homepage shortcut cards that can be shown, hidden, or reordered in Settings › Start Screen. */
@Serializable enum class HomeCard(val label: String) {
    @SerialName("ai_tips") AI_TIPS("AI Tips"),
    @SerialName("monthly_summary") MONTHLY_SUMMARY("This Month Summary"),
    @SerialName("payment_modes") PAYMENT_MODES("Payment Modes"),
    @SerialName("renewals") RENEWALS("Upcoming Renewals"),
    @SerialName("budgets") BUDGETS("Budgets"),
    @SerialName("week") WEEK("Last 7 Days"),
    @SerialName("income") INCOME("Income"),
    @SerialName("loans") LOANS("Loan EMIs"),
    @SerialName("borrows") BORROWS("Borrows"),
}

/** How long deleted purchases and subscriptions stay in Recently Deleted. */
@Serializable enum class KeepDeleted(val label: String, val days: Long) {
    @SerialName("week") WEEK("1 Week", 7), @SerialName("month") MONTH("30 Days", 30), @SerialName("quarter") QUARTER("90 Days", 90)
}

@Serializable enum class AutoBackupFrequency(val label: String) {
    @SerialName("off") OFF("Off"),
    @SerialName("daily") DAILY("Daily"),
    @SerialName("weekly") WEEKLY("Weekly"),
}

/** The accent setting's value for Adaptive (the wallpaper's colours). Otherwise the seed's "#RRGGBB". */
const val DYNAMIC_ACCENT = "dynamic"
/** Money Map's default accent: Violet. */
const val APP_ACCENT = "#AF52DE"
const val SETTINGS_VERSION = 3

@Serializable
data class AppSettings(
    // ---- Look & Feel
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val appIcon: AppIconStyle = AppIconStyle.LIGHT,
    val pureBlack: Boolean = false,
    val accentColor: String = APP_ACCENT,
    val fontScale: Float = 1f,
    val font: AppFont = AppFont.STANDARD,
    val panLongText: Boolean = false,
    val panAreas: Set<PanArea> = setOf(PanArea.SETTINGS),
    val cornerRadius: Int = 28,
    val uiPadding: Spacing = Spacing.NORMAL,
    val listStyle: ListStyle = ListStyle.CARDS,
    val showStatusBar: Boolean = true,
    val rotateScreen: Boolean = true,
    val hapticFeedback: Boolean = true,
    // ---- The Pill
    val recentSearches: Boolean = true,
    // ---- Start screen
    val chartType: ChartType = ChartType.DONUT,
    val totalPlacement: TotalPlacement = TotalPlacement.BELOW,
    val clock: ClockStyle = ClockStyle.NONE,
    val date: DatePlacement = DatePlacement.NONE,
    // ---- Gestures
    val longPressSearch: Boolean = true,
    val swipeMonths: Boolean = true,
    // ---- Budget
    val weekStart: WeekStart = WeekStart.SUNDAY,
    /** The currency every amount is shown in (an ISO code from [AppSettings.CURRENCIES]). */
    val currency: String = "INR",
    val nudgeUncategorized: Boolean = true,
    val renewalReminders: Boolean = true,
    /** Days before a renewal to notify (0 = on the day). */
    val reminderDaysBefore: Int = 1,
    /** Notify when a category budget reaches [budgetAlertThresholdPct]% or 100%. */
    val budgetAlerts: Boolean = false,
    /** Percentage threshold for early budget alerts (e.g. 75, 80, 90). */
    val budgetAlertThresholdPct: Int = 80,
    val scanEngine: ScanEngine = ScanEngine.STANDARD,
    /** Custom user-added income types (e.g. "Dividends", "YouTube") and hidden built-in types. */
    val customIncomeTypes: List<String> = emptyList(),
    val hiddenIncomeTypes: List<String> = emptyList(),
    /** Bottom-left Library tabs hidden by the user (LibraryPage.name values). */
    val hiddenLibraryTabs: Set<String> = emptySet(),
    /** Homepage shortcut cards hidden by the user. */
    val hiddenHomeCards: Set<HomeCard> = emptySet(),
    /** Display order for Homepage shortcut cards (defaults to AI Tips first). */
    val homeCardOrder: List<HomeCard> = HomeCard.entries.toList(),
    // ---- Saved
    val keepDeleted: KeepDeleted = KeepDeleted.MONTH,
    // ---- Privacy & Security
    val hideFromScreenshots: Boolean = false,
    /** Privacy mode: mask monetary amounts on screen (••••) until toggled off. */
    val hideAmounts: Boolean = false,
    /**
     * Settings › Budget › Payment Texts: bank and payment texts on this phone are read and offered as purchases. Needs
     * SMS permission, so it's off until asked for (the switch, or From Messages in the + menu).
     */
    val readPaymentTexts: Boolean = false,

    // ---- Not settings you see (state kept with them; the ones that belong to one phone stay out of backups)
    val settingsVersion: Int = SETTINGS_VERSION,
    /** Past searches in the Pill, newest first. */
    val searchHistory: List<String> = emptyList(),
    /** The version whose What's New was last shown ("" = never: a new install, which gets the walkthrough). */
    val lastWhatsNew: String = "",
    val walkthroughDone: Boolean = false,
    /** When an update check last found nothing new (the next waits 12 hours). */
    val lastUpdateCheck: Long = 0,
    val defaultsSeeded: Boolean = false,
    /** Keys of renewal reminders already shown (so each fires once). */
    val sentReminders: Set<String> = emptySet(),
    /** Keys of budget threshold alerts already shown (so each fires once per period & level). */
    val sentBudgetAlerts: Set<String> = emptySet(),
    /** Normalized merchant names dismissed from the Recurring-Charge Detector. */
    val dismissedRecurringMerchants: Set<String> = emptySet(),
    /** When the Payment Texts list was last opened: the start screen's "Found in Messages" counts texts since. */
    val paymentTextsSeenAt: Long = 0,
    /** Payment texts dismissed from the list (one id per text), so they aren't offered again; the most recent 500. */
    val paymentTextsDismissed: Set<String> = emptySet(),
    // ---- Cloud Backup (OAuth client IDs are non-secret; tokens live in KeystoreSecretStore)
    val googleClientId: String = "",
    val oneDriveClientId: String = "",
    val lastGoogleDriveBackupAt: String = "",
    val lastOneDriveBackupAt: String = "",
    val autoCloudBackup: AutoBackupFrequency = AutoBackupFrequency.OFF,
    // ---- AI Financial Advisor (API key lives in KeystoreSecretStore)
    val aiProvider: com.jlees.mibudget.ai.AiProvider = com.jlees.mibudget.ai.AiProvider.GEMINI,
    val aiModel: String = "gemini-2.5-flash",
    val aiCustomBaseUrl: String = "",
    // ---- Email Transactions (Gmail & Zoho Mail; tokens live in KeystoreSecretStore)
    val zohoClientId: String = "",
    val zohoRegion: com.jlees.mibudget.email.ZohoRegion = com.jlees.mibudget.email.ZohoRegion.IN,
    val emailTransactionsDismissed: Set<String> = emptySet(),
) {
    val firstDayOfWeek: DayOfWeek get() = weekStart.day

    /** Effective homepage card order, preserving user ordering while including any new cards. */
    fun resolvedHomeCardOrder(): List<HomeCard> {
        val unique = homeCardOrder.distinct()
        val missing = HomeCard.entries.filterNot { it in unique }
        return unique + missing
    }

    /** Damaged or hand-edited values (an import) back in range. */
    fun sanitized() = copy(
        fontScale = (Math.round(fontScale.coerceIn(0.8f, 1.2f) * 10) / 10f),
        cornerRadius = cornerRadius.takeIf { it in CORNER_CHOICES } ?: 28,
        accentColor = when {
            accentColor == DYNAMIC_ACCENT -> DYNAMIC_ACCENT
            accentColor.uppercase() in ACCENTS -> accentColor.uppercase()
            else -> APP_ACCENT
        },
        reminderDaysBefore = reminderDaysBefore.coerceIn(0, 14),
        budgetAlertThresholdPct = budgetAlertThresholdPct.coerceIn(50, 100),
        currency = currency.uppercase().takeIf { it in CURRENCIES } ?: "INR",
        searchHistory = searchHistory.filter { it.isNotBlank() }.take(MAX_SEARCHES),
        sentReminders = sentReminders.toList().takeLast(300).toSet(),
        sentBudgetAlerts = sentBudgetAlerts.toList().takeLast(300).toSet(),
        dismissedRecurringMerchants = dismissedRecurringMerchants.filter { it.isNotBlank() }.takeLast(200).toSet(),
        paymentTextsDismissed = paymentTextsDismissed.toList().takeLast(500).toSet(),
        emailTransactionsDismissed = emailTransactionsDismissed.toList().takeLast(500).toSet(),
    )

    /** Upgrades settings saved by an older version (each step bumps [settingsVersion]). */
    fun migrated(): AppSettings {
        var s = this
        // when a default or a stored value changes: if (s.settingsVersion < N) s = s.copy(…, settingsVersion = N)
        // 2: Start Screen › Total's default moved to Below (the chart first); it was Above only in builds before any release
        if (s.settingsVersion < 2) s = s.copy(totalPlacement = TotalPlacement.BELOW, settingsVersion = 2)
        // 3: Default list style moved to rounded Cards across Homepage, Subscriptions & all sections
        if (s.settingsVersion < 3) s = s.copy(listStyle = ListStyle.CARDS, settingsVersion = 3)
        if (s.settingsVersion < SETTINGS_VERSION) s = s.copy(settingsVersion = SETTINGS_VERSION)
        return s
    }

    /** Without what belongs to this phone only, for a backup. */
    fun forBackup() = copy(
        lastWhatsNew = "", walkthroughDone = false, lastUpdateCheck = 0,
        defaultsSeeded = false, sentReminders = emptySet(), sentBudgetAlerts = emptySet(),
        dismissedRecurringMerchants = emptySet(),
        readPaymentTexts = false, paymentTextsSeenAt = 0, paymentTextsDismissed = emptySet(),
        lastGoogleDriveBackupAt = "", lastOneDriveBackupAt = "",
        emailTransactionsDismissed = emptySet(),
    )

    /** An imported backup's settings, keeping this phone's own state. */
    fun restoredFrom(b: AppSettings) = b.sanitized().migrated().copy(
        lastWhatsNew = lastWhatsNew, walkthroughDone = walkthroughDone, lastUpdateCheck = lastUpdateCheck,
        defaultsSeeded = defaultsSeeded, sentReminders = sentReminders, sentBudgetAlerts = sentBudgetAlerts,
        dismissedRecurringMerchants = dismissedRecurringMerchants,
        readPaymentTexts = readPaymentTexts, paymentTextsSeenAt = paymentTextsSeenAt, paymentTextsDismissed = paymentTextsDismissed,
        googleClientId = googleClientId.ifBlank { b.googleClientId },
        oneDriveClientId = oneDriveClientId.ifBlank { b.oneDriveClientId },
        zohoClientId = zohoClientId.ifBlank { b.zohoClientId },
        emailTransactionsDismissed = emailTransactionsDismissed,
    )

    /** Reset All Settings: defaults, keeping what isn't a setting you see. */
    fun reset() = AppSettings().copy(
        searchHistory = searchHistory, lastWhatsNew = lastWhatsNew,
        walkthroughDone = walkthroughDone, lastUpdateCheck = lastUpdateCheck, defaultsSeeded = defaultsSeeded,
        sentReminders = sentReminders, sentBudgetAlerts = sentBudgetAlerts,
        dismissedRecurringMerchants = dismissedRecurringMerchants, scanEngine = scanEngine,
        paymentTextsSeenAt = paymentTextsSeenAt, paymentTextsDismissed = paymentTextsDismissed,
    )

    companion object {
        /** The accent swatches, in the order the picker shows them (after Adaptive). Money Map's Violet is the default. */
        val ACCENTS = listOf("#8E8E93", "#3D9BFF", "#34C759", "#FF3B30", "#FF9500", "#FFCC00", "#AF52DE")
        val ACCENT_NAMES = listOf("Gray", "Blue", "Green", "Red", "Orange", "Yellow", "Violet")
        const val GRAY_ACCENT = "#8E8E93"
        const val MAX_SEARCHES = 10
        /** The currencies Settings › Budgeting › Currency offers (ISO codes): every one in [com.jlees.mibudget.domain.Currencies]. */
        val CURRENCIES = com.jlees.mibudget.domain.Currencies.ALL
    }
}

/** The Corners setting's choices (dp). */
val CORNER_CHOICES = listOf(0, 12, 28)

/** "#RRGGBB" → ARGB, Money Map's Violet when it isn't a colour. */
fun hexColor(hex: String?): Long {
    val h = hex?.removePrefix("#") ?: return 0xFFAF52DE
    if (h.length != 6 || !h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return 0xFFAF52DE
    return h.toLongOrNull(16)?.let { 0xFF000000 or it } ?: 0xFFAF52DE
}

