// The home-screen icon's look (Look & Feel › App Icon): the Money Map logo on a pure black background (Dark) or a pure
// white one (Light). Android takes an app's home-screen icon from its launcher entry, so the manifest has one entry per
// look (AppIconDark, AppIconLight, both targeting MainActivity directly for a single seamless opening screen).
package com.jlees.mibudget.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.jlees.mibudget.MainActivity
import com.jlees.mibudget.R
import com.jlees.mibudget.data.AppIconStyle

/** The launcher entry (manifest activity-alias) that shows [style]'s icon (named under the code's package, not the app id). */
fun entryOf(ctx: Context, style: AppIconStyle) = ComponentName(ctx.packageName, "com.jlees.mibudget." + when (style) {
    AppIconStyle.DARK -> "AppIconDark"
    AppIconStyle.LIGHT -> "AppIconLight"
})

/** The entry the launcher shows now: Light by default until Dark has been turned on (matching the manifest default). */
private fun shownEntry(ctx: Context): ComponentName {
    val dark = entryOf(ctx, AppIconStyle.DARK)
    return if (ctx.packageManager.getComponentEnabledSetting(dark) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) dark else entryOf(ctx, AppIconStyle.LIGHT)
}

/** Whether [style]'s launcher entry is effectively enabled right now (DEFAULT is enabled for LIGHT, disabled for DARK). */
private fun isEffectivelyEnabled(pm: PackageManager, ctx: Context, style: AppIconStyle): Boolean =
    when (pm.getComponentEnabledSetting(entryOf(ctx, style))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
        else -> style == AppIconStyle.LIGHT
    }

/**
 * Turns on [style]'s launcher entry and off the other's. The new one goes on first, so mi. Budget always has an icon.
 * Skips redundant PackageManager writes when the effective state already matches (e.g. DARK on first launch).
 */
fun applyAppIcon(ctx: Context, style: AppIconStyle) {
    val pm = ctx.packageManager
    AppIconStyle.entries.sortedBy { it != style }.forEach { s ->
        val want = s == style
        if (isEffectivelyEnabled(pm, ctx, s) != want) {
            pm.setComponentEnabledSetting(
                entryOf(ctx, s),
                if (want) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
    // and the Add Purchase shortcut, under whichever entry is on (Android drops it with the entry it was under)
    ctx.addPurchaseShortcut(style)
}

/** [style]'s icon colours: its near-black or pure white background, and its foreground Money Map wallet-pin drawable. */
fun appIconLook(style: AppIconStyle): Pair<Color, Int> = when (style) {
    AppIconStyle.DARK -> Color(0xFF0D0D0F) to R.drawable.ic_launcher_foreground
    AppIconStyle.LIGHT -> Color(0xFFFFFFFF) to R.drawable.ic_launcher_foreground_light
}

/**
 * An app icon as the home screen shows it, [size] across: [foreground] (a 108dp adaptive-icon layer) on [background],
 * cut to a circle. The layer's 72dp visible part fills the circle, so it's drawn at 1.5 times [size].
 */
@Composable
fun AppIconPreview(foreground: Int, background: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        Image(painterResource(foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}

/** "Add Purchase" on the app icon (long-press it, or drag it to the home screen as an icon of its own), under the
 *  entry the launcher shows. */
fun Context.addPurchaseShortcut(style: AppIconStyle? = null) {
    val sm = getSystemService(ShortcutManager::class.java) ?: return
    val on = style?.let { entryOf(this, it) } ?: shownEntry(this)
    if (sm.dynamicShortcuts.any { it.id == "add_purchase" && it.activity == on }) return
    runCatching {
        sm.dynamicShortcuts = listOf(
            ShortcutInfo.Builder(this, "add_purchase").setShortLabel("Add Purchase").setActivity(on)
                .setIcon(Icon.createWithResource(this, R.drawable.shortcut_add_purchase))
                .setIntent(Intent(MainActivity.ACTION_ADD_PURCHASE, null, this, MainActivity::class.java)).build(),
        )
    }
}
