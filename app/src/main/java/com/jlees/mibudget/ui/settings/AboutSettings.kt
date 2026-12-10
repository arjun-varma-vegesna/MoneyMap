// Settings › About: updates, help, feedback, privacy, source code, and credits.
package com.jlees.mibudget.ui.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.BuildConfig
import com.jlees.mibudget.ui.common.Sym

private const val UPSTREAM_MI_BUDGET_URL = "https://github.com/mi-app-hub/mi-budget"

fun aboutSection(c: SettingsCtx, checkForUpdates: () -> Unit): SettingsSection {
    val version = BuildConfig.VERSION_NAME
    return SettingsSection("about", "About", Sym.Info, "Updates, help, feedback, credits", listOf(
        SettingsHeading("Money Map"),
        SettingsRow("Check for Updates", "update github new version") {
            Item(Sym.RestartAlt, "Check for Updates", "Money Map $version", onClick = checkForUpdates)
        },
        SettingsHeading("Help & Feedback"),
        SettingsRow("Gesture Walkthrough", "gestures tour pill help tutorial") {
            Item(Sym.Toolbar, "Gesture Walkthrough", "Try every swipe, step by step", onClick = c.replayWalkthrough)
        },
        SettingsRow("User Guide", "help manual how to guide income borrows loans calculator export") {
            Item(Sym.Help, "User Guide", "Every gesture, feature, tool and setting", onClick = { c.openUrl(USER_GUIDE_URL) }, trailing = { OpenInNew() })
        },
        // GitHub issue forms (.github/ISSUE_TEMPLATE) with the version filled in; nothing is sent until it's submitted there
        SettingsRow("Report a Bug", "feedback issue bug report problem crash broken github") {
            Item(Sym.BugReport, "Report a Bug", "Tell us what isn't working, on GitHub", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.bugReport(BuildConfig.VERSION_NAME)) }, trailing = { OpenInNew() })
        },
        SettingsRow("Suggest a Feature", "feedback feature request idea suggestion github") {
            Item(Sym.Star, "Suggest a Feature", "Share an idea for Money Map, on GitHub", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.featureRequest(BuildConfig.VERSION_NAME)) }, trailing = { OpenInNew() })
        },
        SettingsHeading("Legal & Credits"),
        SettingsRow("Privacy Policy", "data personal tracking privacy") {
            Item(Sym.Shield, "Privacy Policy", "Money Map collects no personal data", onClick = { c.openUrl(PRIVACY_URL) }, trailing = { OpenInNew() })
        },
        SettingsRow("Source Code", "github open source license mit") {
            Item(Sym.Code, "Source Code", "github.com/arjun-varma-vegesna/MoneyMap", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.REPO) }, trailing = { OpenInNew() })
        },
        SettingsRow("Exchange Rates", "currency frankfurter ecb data") {
            Item(Sym.CurrencyExchange, "Exchange Rates", "Frankfurter: the European Central Bank and other central banks")
        },
        SettingsRow("Brand Logos", "logos icons merchants simple icons iconify") {
            val stats by c.vm.brandStats.collectAsState()
            val counts = stats?.let { (brands, withLogos) -> "$brands brands, $withLogos with logos: " } ?: ""
            Item(Sym.Storefront, "Brand Logos", "${counts}Simple Icons (CC0) and Iconify open icon sets. Trademarks belong to their owners.")
        },
        SettingsRow("Credits", "licenses open source font icons mi budget original") {
            ExpandItem(Sym.Info, "Credits", "Open-source projects Money Map is built with", null) {
                OptionRow(
                    "mi. Budget (Original Project)",
                    detail = "$UPSTREAM_MI_BUDGET_URL · MIT License",
                ) { c.openUrl(UPSTREAM_MI_BUDGET_URL) }
                CreditLine("Google Sans Flex", "SIL Open Font License")
                CreditLine("Material Symbols", "Google · Apache 2.0")
                CreditLine("Jetpack Compose and AndroidX", "Google · Apache 2.0")
                CreditLine("materialkolor", "Jordon de Hoog · MIT")
                CreditLine("ML Kit Text Recognition", "Google")
                CreditLine("Gemini Nano (ML Kit GenAI)", "Google, on phones that have it")
                CreditLine("AndroidSVG", "Paul LeBeau · Apache 2.0")
                CreditLine("Kotlin and kotlinx", "JetBrains · Apache 2.0")
            }
        },
    ))
}

/** The mark at the end of a row that opens something outside the app (a GitHub form, a repository page). */
@Composable
private fun OpenInNew() = Icon(Sym.OpenInNew, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
