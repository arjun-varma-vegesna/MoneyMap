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
    val exportExcel: () -> Unit = {},
    val exportCsv: () -> Unit = {},
    val exportQif: () -> Unit = {},
    val importSpreadsheet: () -> Unit = {},
    val openCloudBackup: () -> Unit = {},
    val openAiAdvisor: () -> Unit = {},
    val openEmailTransactions: () -> Unit = {},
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

/** Direct GitHub repository links for the Money Map User Guide and Privacy Policy. */
const val USER_GUIDE_URL = "${com.jlees.mibudget.logic.Feedback.REPO}/blob/master/USER_GUIDE.md"
const val PRIVACY_URL = "${com.jlees.mibudget.logic.Feedback.REPO}/blob/master/PRIVACY.md"
