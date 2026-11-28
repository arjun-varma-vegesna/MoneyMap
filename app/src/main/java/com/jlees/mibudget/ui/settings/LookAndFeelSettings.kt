// Settings › Look & Feel: colours, text, layout and haptics.
package com.jlees.mibudget.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.DYNAMIC_ACCENT
import com.jlees.mibudget.data.PanArea
import com.jlees.mibudget.data.ThemeMode
import com.jlees.mibudget.data.hexColor
import com.jlees.mibudget.ui.common.Sym

fun lookAndFeelSection(c: SettingsCtx): SettingsSection {
    val s = c.s
    return SettingsSection("look", "Look & Feel", Sym.Palette, "Colors, UI and haptics", buildList {
        add(SettingsHeading("Colors"))
        add(SettingsRow("Theme", "light dark system mode") {
            ChoiceItem(Sym.Routine, "Theme", null, ThemeMode.entries.map { it to it.label }, s.themeMode) { m -> c.set { it.copy(themeMode = m) } }
        })
        // Pure Black only matters in dark: hidden in Light
        if (s.themeMode != ThemeMode.LIGHT) add(SettingsRow("Pure Black", "oled amoled black dark battery") {
            SwitchItem(Sym.Contrast, "Pure Black", "True black backgrounds in dark mode", s.pureBlack) { v -> c.set { it.copy(pureBlack = v) } }
        })
        add(SettingsRow("Accent Color", "colour wallpaper material you dynamic adaptive green") {
            // Adaptive (the wallpaper's colours) first, on Android 12+ only (before that Android has none); then mi.'s seeds
            val adaptive = android.os.Build.VERSION.SDK_INT >= 31
            val swatches = (if (adaptive) listOf(Triple(MaterialTheme.colorScheme.tertiaryContainer, "Adaptive", Sym.Wallpaper)) else emptyList()) +
                AppSettings.ACCENTS.mapIndexed { i, hex -> Triple(Color(hexColor(hex)), AppSettings.ACCENT_NAMES[i], null) }
            val first = if (adaptive) 1 else 0
            // (Adaptive kept from a newer phone, on an older one: the app's own colour is shown chosen)
            val chosen = if (s.accentColor == DYNAMIC_ACCENT) (if (adaptive) 0 else AppSettings.ACCENTS.indexOf(com.jlees.mibudget.data.APP_ACCENT)) else AppSettings.ACCENTS.indexOf(s.accentColor.uppercase()) + first
            Item(Sym.Palette, "Accent Color", if (adaptive) "Based on your wallpaper, or choose your own" else null, below = {
                SwatchRow(swatches, chosen) { i -> c.set { it.copy(accentColor = if (adaptive && i == 0) DYNAMIC_ACCENT else AppSettings.ACCENTS[i - first]) } }
            })
        })
        add(SettingsRow("App Icon", "home screen launcher icon light dark logo") {
            Item(Sym.Apps, "App Icon", "How mi. Budget looks on your home screen", below = {
                AppIconChoice(s.appIcon) { v -> c.set { it.copy(appIcon = v) } }
            })
        })
        add(SettingsHeading("Text"))
        add(SettingsRow("Font Size", "text scale app larger smaller") {
            SliderItem(Sym.FormatSize, "Font Size", "UI font size throughout mi. Budget", s.fontScale, 0.8f, 1.2f) { v -> c.set { it.copy(fontScale = v) } }
        })
        add(SettingsRow("Font", "typeface rounded system google sans flex") {
            ChoiceItem(Sym.FontDownload, "Font", null, com.jlees.mibudget.data.AppFont.entries.map { it to it.label }, s.font) { f -> c.set { it.copy(font = f) } }
        })
        add(SettingsHeading("Overflowed Text"))
        add(SettingsRow("Pan Overflowed Text", "pan long text scroll marquee overflow cut off ellipsis slide names") {
            SwitchItem(Sym.ArrowForward, "Pan Overflowed Text", "Text that doesn't fit slides to show the rest", s.panLongText) { v -> c.set { it.copy(panLongText = v) } }
        })
        // where it pans: only shown with Pan Overflowed Text on
        if (s.panLongText) PanArea.entries.forEach { area ->
            add(SettingsRow(area.label, "pan overflowed long text scroll marquee ${area.label.lowercase()}") {
                val icon = when (area) {
                    PanArea.SETTINGS -> Sym.Settings; PanArea.PURCHASES -> Sym.ReceiptLong; PanArea.SUBSCRIPTIONS -> Sym.Autorenew
                    PanArea.BUDGETS -> Sym.Savings; PanArea.DELETED -> Sym.RestoreFromTrash
                }
                SwitchItem(icon, area.label, null, area in s.panAreas) { on -> c.set { it.copy(panAreas = if (on) it.panAreas + area else it.panAreas - area) } }
            })
        }
        add(SettingsHeading("Layout"))
        add(SettingsRow("Corners", "radius shape round square") {
            ChoiceItem(Sym.RoundedCorner, "Corners", null, listOf(0 to "Square", 12 to "Soft", 28 to "Round"), s.cornerRadius) { r -> c.set { it.copy(cornerRadius = r) } }
        })
        add(SettingsRow("List Spacing", "spacing density padding compact airy") {
            ChoiceItem(Sym.DensityMedium, "List Spacing", "How much space between list items", com.jlees.mibudget.data.Spacing.entries.map { it to it.label }, s.uiPadding) { v -> c.set { it.copy(uiPadding = v) } }
        })
        add(SettingsRow("List Style", "table cards rows plain flat purchases subscriptions layout") {
            ChoiceItem(Sym.List, "List Style", "How your lists look", com.jlees.mibudget.data.ListStyle.entries.map { it to it.label }, s.listStyle) { v -> c.set { it.copy(listStyle = v) } }
        })
        add(SettingsRow("Rows at Once", "rows loaded at once lazy loading chunk batch performance smooth long lists more scroll") {
            val chunks = com.jlees.mibudget.data.LIST_CHUNKS
            StepSliderItem(
                Sym.List, "Rows at Once", "Long lists load this many rows at a time, and more as you scroll",
                chunks.indexOf(s.listChunk).coerceAtLeast(0), chunks.indices, label = { "${chunks[it]} rows" },
                onChange = { i -> c.set { it.copy(listChunk = chunks[i]) } },
            )
        })
        add(SettingsRow("Status Bar", "clock battery immersive full screen") {
            SwitchItem(Sym.BatteryChargingFull, "Status Bar", null, s.showStatusBar) { v -> c.set { it.copy(showStatusBar = v) } }
        })
        add(SettingsRow("Rotate Screen", "landscape portrait orientation sideways auto rotate lock") {
            SwitchItem(Sym.ScreenRotation, "Rotate Screen", "Turn mi. Budget sideways with your phone", s.rotateScreen) { v -> c.set { it.copy(rotateScreen = v) } }
        })
        add(SettingsHeading("Feedback"))
        add(SettingsRow("Gesture Haptics", "haptic feedback vibration vibrate haptics touch feel") {
            SwitchItem(Sym.Vibration, "Gesture Haptics", "Haptic feedback when gestures are performed", s.hapticFeedback) { v -> c.set { it.copy(hapticFeedback = v) } }
        })
    })
}

/**
 * The App Icon looks side by side, each the icon as the home screen shows it (AppIconPreview), over its label; the
 * picked one has a ring in the accent (a gap of the row's own colour between) and a bold accent label.
 */
@androidx.compose.runtime.Composable
private fun AppIconChoice(chosen: com.jlees.mibudget.data.AppIconStyle, onPick: (com.jlees.mibudget.data.AppIconStyle) -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
        com.jlees.mibudget.data.AppIconStyle.entries.forEach { style ->
            val on = style == chosen
            val (bg, fg) = com.jlees.mibudget.launcher.appIconLook(style)
            androidx.compose.foundation.layout.Column(
                Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onPick(style) }
                    .padding(8.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                androidx.compose.foundation.layout.Box(
                    Modifier.size(68.dp).border(3.dp, if (on) cs.primary else Color.Transparent, androidx.compose.foundation.shape.CircleShape),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) { com.jlees.mibudget.launcher.AppIconPreview(fg, bg, 56.dp) }
                androidx.compose.material3.Text(
                    style.label, Modifier.padding(top = 6.dp), fontSize = 13.sp,
                    fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                    color = if (on) cs.primary else cs.onSurfaceVariant,
                )
            }
        }
    }
}
