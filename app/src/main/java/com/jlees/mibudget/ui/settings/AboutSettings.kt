// Settings › About: updates, help, feedback, credits.
package com.jlees.mibudget.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.BuildConfig
import com.jlees.mibudget.R
import com.jlees.mibudget.ui.common.Sym

fun aboutSection(c: SettingsCtx, checkForUpdates: () -> Unit): SettingsSection {
    val version = BuildConfig.VERSION_NAME
    return SettingsSection("about", "About", Sym.Info, "Updates, help, feedback, credits", listOf(
        SettingsHeading("mi. Budget"),
        SettingsRow("Check for Updates", "update github new version") {
            Item(Sym.RestartAlt, "Check for Updates", "mi. Budget $version", onClick = checkForUpdates)
        },
        SettingsHeading("Help & Feedback"),
        SettingsRow("Gesture Walkthrough", "gestures tour pill help tutorial") {
            Item(Sym.Toolbar, "Gesture Walkthrough", "Try every swipe, step by step", onClick = c.replayWalkthrough)
        },
        SettingsRow("User Guide", "help manual how to") {
            Item(Sym.Help, "User Guide", "Every gesture, tool and setting", onClick = { c.openUrl("$DOCS_URL/user/") })
        },
        // GitHub issue forms (.github/ISSUE_TEMPLATE) with the version filled in; nothing is sent until it's submitted there
        SettingsRow("Report a Bug", "feedback issue bug report problem crash broken github") {
            Item(Sym.BugReport, "Report a Bug", "Tell us what isn't working, on GitHub", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.bugReport(BuildConfig.VERSION_NAME)) }, trailing = { OpenInNew() })
        },
        SettingsRow("Suggest a Feature", "feedback feature request idea suggestion github") {
            Item(Sym.Star, "Suggest a Feature", "Share an idea for mi. Budget, on GitHub", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.featureRequest(BuildConfig.VERSION_NAME)) }, trailing = { OpenInNew() })
        },
        // the other mi. apps, folded into one row that opens to show them
        SettingsRow("More mi. Apps", "other apps family " + MI_APPS.joinToString(" ") { "${it.name} ${it.keywords}" }) {
            val names = MI_APPS.map { it.name.removePrefix("mi. ") }
            ExpandItem(Sym.Apps, "More mi. Apps", names.dropLast(1).joinToString(", ") + " and " + names.last(), null) {
                MI_APPS.forEach { AppItem(it) }
            }
        },
        SettingsHeading("Legal & Credits"),
        SettingsRow("Privacy Policy", "data personal tracking") {
            Item(Sym.Shield, "Privacy Policy", "mi. Budget collects no personal data", onClick = { c.openUrl("$DOCS_URL/privacy/") })
        },
        SettingsRow("Source Code", "github open source license mit") {
            Item(Sym.Code, "Source Code", "github.com/mi-app-hub/mi-budget", onClick = { c.openUrl(com.jlees.mibudget.logic.Feedback.REPO) })
        },
        SettingsRow("Exchange Rates", "currency frankfurter ecb data") {
            Item(Sym.CurrencyExchange, "Exchange Rates", "Frankfurter: the European Central Bank and other central banks")
        },
        SettingsRow("Brand Logos", "logos icons merchants simple icons iconify") {
            val stats by c.vm.brandStats.collectAsState()
            val counts = stats?.let { (brands, withLogos) -> "$brands brands, $withLogos with logos: " } ?: ""
            Item(Sym.Storefront, "Brand Logos", "${counts}Simple Icons (CC0) and Iconify open icon sets. Trademarks belong to their owners.")
        },
        SettingsRow("Credits", "licenses open source font icons") {
            ExpandItem(Sym.Info, "Credits", "Open-source projects mi. Budget is built with", null) {
                CreditLine("Google Sans Flex", "SIL Open Font License")
                CreditLine("Material Symbols", "Google · Apache 2.0")
                CreditLine("Jetpack Compose and AndroidX", "Google · Apache 2.0")
                CreditLine("materialkolor", "Jordon de Hoog · MIT")
                CreditLine("ML Kit Text Recognition", "Google")
                CreditLine("Gemini Nano (ML Kit GenAI)", "Google, on phones that have it")
                CreditLine("Coil", "Coil Contributors · Apache 2.0")
                CreditLine("AndroidSVG", "Paul LeBeau · Apache 2.0")
                CreditLine("Kotlin and kotlinx", "JetBrains · Apache 2.0")
            }
        },
    ))
}

/** One of the other mi. apps (mi-brand's family registry): its icon, name, one line, package and site. */
private class FamilyApp(val name: String, val icon: Int, val line: String, val pkg: String, val slug: String, val keywords: String)

// Every other mi. app, released or on its way: each one's site goes live with it, and its row works as soon as it does.
private val MI_APPS = listOf(
    FamilyApp("mi. Browser", R.drawable.ic_family_browser, "A simple, private browser built around one Pill", "com.jlees.mibrowser", "mi-browser", "browser web internet"),
    FamilyApp("mi. Notes", R.drawable.ic_family_notes, "Notes in folders on one calm page", "com.jlees.minotes", "mi-notes", "notes writing"),
    FamilyApp("mi. Edits", R.drawable.ic_family_edits, "A simple, private video and audio editor", "com.jlees.miedits", "mi-edits", "edits video audio editor"),
    FamilyApp("mi. Sports", R.drawable.ic_family_sports, "Live scores for the teams, players and leagues you follow", "com.jlees.misports", "mi-sports", "sports scores teams"),
    FamilyApp("mi. Weather", R.drawable.ic_family_weather, "Every detail of the weather where you are, all inside the app", "com.jlees.miweather", "mi-weather", "weather forecast"),
)

/** Opens the app if it's installed (the manifest's <queries> lets Android 11+ see it), else its site. */
@Composable
private fun AppItem(app: FamilyApp) {
    val ctx = LocalContext.current
    // its own launcher icon, as the home screen shows it
    OptionRow(app.name, leading = { com.jlees.mibudget.launcher.AppIconPreview(app.icon, Color(0xFF0D0D0F), 36.dp) }, detail = app.line) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(app.pkg)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://mi-app-hub.github.io/${app.slug}/"))
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

/** The mark at the end of a row that opens something outside the app (a GitHub form, a website). */
@Composable
private fun OpenInNew() = Icon(Sym.OpenInNew, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
