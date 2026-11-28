package com.jlees.mibudget

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.AppIconStyle
import com.jlees.mibudget.launcher.applyAppIcon
import com.jlees.mibudget.launcher.entryOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Settings › Look & Feel › App Icon: exactly the chosen home-screen entry is on, and every look has its entry. */
@RunWith(RobolectricTestRunner::class)
class AppIconTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun state(style: AppIconStyle) = ctx.packageManager.getComponentEnabledSetting(entryOf(ctx, style))

    @Test fun switchingShowsOnlyTheChosenIcon() {
        applyAppIcon(ctx, AppIconStyle.LIGHT)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state(AppIconStyle.LIGHT))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(AppIconStyle.DARK))
        applyAppIcon(ctx, AppIconStyle.DARK)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, state(AppIconStyle.DARK))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state(AppIconStyle.LIGHT))
    }

    @Test fun everyLookHasItsEntryAndItOpensTheHandOff() {
        AppIconStyle.entries.forEach {
            val info = ctx.packageManager.getActivityInfo(entryOf(ctx, it), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals("com.jlees.mibudget.launcher.LaunchActivity", info.targetActivity)
        }
    }
}
