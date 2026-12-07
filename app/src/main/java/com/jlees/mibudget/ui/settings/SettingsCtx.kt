package com.jlees.mibudget.ui.settings

import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.FxRepository
import com.jlees.mibudget.ui.components.NotificationPermissionState

/**
 * What the sections need to build their rows: the settings, the ViewModel, where rows lead, and the confirmations
 * SettingsScreen shows for them (anything Undo can't bring back is asked first).
 */
class SettingsCtx(
    val s: AppSettings,
    val vm: SettingsViewModel,
    val permission: NotificationPermissionState,
    val engines: List<EngineRow>,
    val nanoMessage: String?,
    val nanoSupported: Boolean?,
    val fx: FxRepository.Rates?,
    val fxBusy: Boolean,
    val counts: DataCounts,
    val safety: SafetyBackupInfo?,
    val trashCount: Int,
    // where rows lead
    val openPaymentMethods: () -> Unit,
    val openCurrency: () -> Unit,
    val openImport: () -> Unit,
    val openRecentlyDeleted: () -> Unit,
    val replayWalkthrough: () -> Unit,
    val exportBackup: () -> Unit,
    val exportCsv: () -> Unit = {},
    val exportQif: () -> Unit = {},
    val openUrl: (String) -> Unit,
    // confirmations
    val askResetSettings: () -> Unit,
    val askWipe: () -> Unit,
    val askEmptyTrash: () -> Unit,
    /** The rate update pack goes at once (it can always be downloaded again: nothing to confirm). */
    val deleteFx: () -> Unit,
    /** Keep Deleted Items picked (a shorter time asks first when it would delete things). */
    val chooseKeepDeleted: (com.jlees.mibudget.data.KeepDeleted) -> Unit,
    val askRestoreSafety: () -> Unit,
    val askDeleteSafety: () -> Unit,
) {
    fun set(f: (AppSettings) -> AppSettings) { vm.update(f) }
}

/** The docs site (docs/ in the repo, on GitHub Pages): the User Guide and the Privacy Policy open here. */
const val DOCS_URL = "https://mi-app-hub.github.io/mi-budget"
