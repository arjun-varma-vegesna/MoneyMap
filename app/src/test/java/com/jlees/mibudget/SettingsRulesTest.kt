package com.jlees.mibudget

import com.jlees.mibudget.data.AppFont
import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.DYNAMIC_ACCENT
import com.jlees.mibudget.data.SETTINGS_VERSION
import com.jlees.mibudget.data.ThemeMode
import com.jlees.mibudget.data.WeekStart
import com.jlees.mibudget.data.backup.SettingsDto
import com.jlees.mibudget.data.backup.applyDto
import com.jlees.mibudget.data.hexColor
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.util.Locale

class SettingsRulesTest {
    @Test fun defaultsAreMoneyMapDefaults() {
        val s = AppSettings()
        assertEquals(ThemeMode.LIGHT, s.themeMode)
        assertEquals("#AF52DE", s.accentColor) // Money Map's default Violet
        assertEquals("INR", s.currency)
        assertEquals(28, s.cornerRadius)
        assertEquals(AppFont.STANDARD, s.font)
        assertTrue(s.hapticFeedback && s.showStatusBar && s.rotateScreen)
    }

    @Test fun sanitizedRepairsDamagedValues() {
        val s = AppSettings(fontScale = 3f, cornerRadius = 7, accentColor = "#123456", reminderDaysBefore = 99,
            searchHistory = List(30) { "q$it" } + "").sanitized()
        assertEquals(1.2f, s.fontScale)
        assertEquals(28, s.cornerRadius)
        assertEquals("#AF52DE", s.accentColor)
        assertEquals(14, s.reminderDaysBefore)
        assertEquals(AppSettings.MAX_SEARCHES, s.searchHistory.size)
        assertEquals(DYNAMIC_ACCENT, AppSettings(accentColor = DYNAMIC_ACCENT).sanitized().accentColor)
    }

    @Test fun totalMovesBelowTheChartOnce() {
        // saved before version 2 with the old default: moved to the new one
        assertEquals(com.jlees.mibudget.data.TotalPlacement.BELOW, AppSettings(settingsVersion = 1, totalPlacement = com.jlees.mibudget.data.TotalPlacement.ABOVE).migrated().totalPlacement)
        // picked Above since: kept
        assertEquals(com.jlees.mibudget.data.TotalPlacement.ABOVE, AppSettings(totalPlacement = com.jlees.mibudget.data.TotalPlacement.ABOVE).migrated().totalPlacement)
        assertEquals(com.jlees.mibudget.data.TotalPlacement.BELOW, AppSettings().totalPlacement)
    }

    @Test fun migratedBringsOldSettingsUpToDate() {
        assertEquals(SETTINGS_VERSION, AppSettings(settingsVersion = 0).migrated().settingsVersion)
        // a migration never changes what the user picked
        val picked = AppSettings(settingsVersion = 0, themeMode = ThemeMode.LIGHT, accentColor = "#FF3B30")
        assertEquals(ThemeMode.LIGHT, picked.migrated().themeMode)
        assertEquals("#FF3B30", picked.migrated().accentColor)
    }

    @Test fun backupsLeaveOutWhatBelongsToThisPhone() {
        val mine = AppSettings(lastWhatsNew = "0.2.0", walkthroughDone = true, sentReminders = setOf("x"), themeMode = ThemeMode.LIGHT)
        val b = mine.forBackup()
        assertEquals("", b.lastWhatsNew)
        assertFalse(b.walkthroughDone)
        assertTrue(b.sentReminders.isEmpty())
        assertEquals(ThemeMode.LIGHT, b.themeMode)
        // restoring keeps this phone's own state
        val here = AppSettings(walkthroughDone = true, lastWhatsNew = "0.2.0")
        val restored = here.restoredFrom(b)
        assertTrue(restored.walkthroughDone)
        assertEquals("0.2.0", restored.lastWhatsNew)
        assertEquals(ThemeMode.LIGHT, restored.themeMode)
    }

    @Test fun resetKeepsHiddenState() {
        val s = AppSettings(themeMode = ThemeMode.DARK, walkthroughDone = true, searchHistory = listOf("coffee")).reset()
        assertEquals(ThemeMode.LIGHT, s.themeMode)
        assertTrue(s.walkthroughDone)
        assertEquals(listOf("coffee"), s.searchHistory)
    }

    @Test fun savedNamesNeverChange() {
        // the JSON uses each choice's @SerialName, so renaming a label never loses a setting
        val json = Json { encodeDefaults = true }
        val text = json.encodeToString(AppSettings.serializer(), AppSettings(themeMode = ThemeMode.SYSTEM, chartType = ChartType.RADIAL))
        assertTrue(text.contains("\"themeMode\":\"system\""))
        assertTrue(text.contains("\"chartType\":\"rings\""))
        val back = Json { ignoreUnknownKeys = true }.decodeFromString(AppSettings.serializer(), "{\"themeMode\":\"light\",\"futureSetting\":1}")
        assertEquals(ThemeMode.LIGHT, back.themeMode)
    }

    @Test fun budgeyBackupSettingsMapOver() {
        val s = AppSettings().applyDto(SettingsDto(themeMode = "LIGHT", seedColor = "#FF3F9B3A", amoled = true, firstDayOfWeek = "MONDAY",
            font = "GOOGLE_SANS_FLEX", roundedFont = true, textSize = "LARGE", chartType = "RADIAL"))
        assertEquals(ThemeMode.LIGHT, s.themeMode)
        assertEquals("#AF52DE", s.accentColor) // a budgie green isn't a Money Map accent: kept as it was
        assertTrue(s.pureBlack)
        assertEquals(WeekStart.MONDAY, s.weekStart)
        assertEquals(DayOfWeek.MONDAY, s.firstDayOfWeek)
        assertEquals(AppFont.ROUNDED, s.font)
        assertEquals(1.1f, s.fontScale)
        assertEquals(ChartType.RADIAL, s.chartType)
        assertEquals("#3D9BFF", AppSettings().applyDto(SettingsDto(seedColor = "#FF3D9BFF")).accentColor)
        assertEquals(DYNAMIC_ACCENT, AppSettings().applyDto(SettingsDto(dynamicColor = true)).accentColor)
    }

    @Test fun hexColorFallsBackToViolet() {
        assertEquals(0xFF3D9BFF, hexColor("#3D9BFF"))
        assertEquals(0xFFAF52DE, hexColor("nonsense"))
        assertEquals(0xFFAF52DE, hexColor(null))
    }

    @Test fun currencyIsInrUnlessAKnownOneIsPicked() {
        assertEquals("INR", AppSettings().currency)
        assertEquals("EUR", AppSettings(currency = "eur").sanitized().currency)
        assertEquals("INR", AppSettings(currency = "XYZ").sanitized().currency) // damaged or hand-edited file
    }

    @Test fun amountsFollowTheCurrencySetting() {
        val locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            com.jlees.mibudget.domain.Money.currencyCode = "EUR"
            assertEquals("€1,234.50", com.jlees.mibudget.domain.Money.format(123_450))
            assertEquals("1234.50", com.jlees.mibudget.domain.Money.toInput(123_450))
            // yen has no cents: whole amounts, in the field too
            com.jlees.mibudget.domain.Money.currencyCode = "JPY"
            assertEquals("¥1,235", com.jlees.mibudget.domain.Money.format(123_450))
            assertEquals("¥1,235", com.jlees.mibudget.domain.Money.formatCompact(123_450))
            assertEquals("0", com.jlees.mibudget.domain.Money.zeroInput())
            com.jlees.mibudget.domain.Money.currencyCode = "USD"
            assertEquals("$1,234.50", com.jlees.mibudget.domain.Money.format(123_450))
            assertEquals("0.00", com.jlees.mibudget.domain.Money.zeroInput())
        } finally {
            com.jlees.mibudget.domain.Money.currencyCode = "INR"
            Locale.setDefault(locale)
        }
    }

    /** 1.1.0: reading payment texts needs SMS permission, so it's off until asked; a backup never turns it on elsewhere. */
    @Test fun paymentTextsAreOffAndStayOnThisPhone() {
        assertFalse(AppSettings().readPaymentTexts)
        val mine = AppSettings(readPaymentTexts = true, paymentTextsSeenAt = 5, paymentTextsDismissed = setOf("a"))
        val backedUp = mine.forBackup()
        assertFalse(backedUp.readPaymentTexts); assertTrue(backedUp.paymentTextsDismissed.isEmpty())
        // restoring onto a phone keeps that phone's own reading and list
        val restored = AppSettings(readPaymentTexts = false).restoredFrom(mine)
        assertFalse(restored.readPaymentTexts)
        assertEquals(setOf("x"), AppSettings(paymentTextsDismissed = setOf("x")).restoredFrom(mine).paymentTextsDismissed)
    }
}
