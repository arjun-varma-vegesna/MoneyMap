package com.jlees.mibudget.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.cloud.CLOUD_BACKUP_FOLDER
import com.jlees.mibudget.cloud.CloudBackupFile
import com.jlees.mibudget.cloud.CloudProvider
import com.jlees.mibudget.data.cloud.OAuthPkce
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.ConfirmDialog
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.Notices
import com.jlees.mibudget.ui.common.Sym
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CloudBackupUiState(
    val googleConnected: Boolean = false,
    val oneDriveConnected: Boolean = false,
    val googleClientId: String = "",
    val oneDriveClientId: String = "",
    val lastGoogleBackup: String = "",
    val lastOneDriveBackup: String = "",
    val autoBackupFrequency: com.jlees.mibudget.data.AutoBackupFrequency = com.jlees.mibudget.data.AutoBackupFrequency.OFF,
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val backups: List<CloudBackupFile> = emptyList(),
)

class CloudBackupViewModel(private val c: AppContainer) : ViewModel() {
    val state = MutableStateFlow(CloudBackupUiState())

    init {
        viewModelScope.launch {
            c.settings.settings.collect { s ->
                state.update {
                    it.copy(
                        googleConnected = c.cloudBackup.isGoogleConnected(),
                        oneDriveConnected = c.cloudBackup.isOneDriveConnected(),
                        googleClientId = s.googleClientId,
                        oneDriveClientId = s.oneDriveClientId,
                        lastGoogleBackup = s.lastGoogleDriveBackupAt,
                        lastOneDriveBackup = s.lastOneDriveBackupAt,
                        autoBackupFrequency = s.autoCloudBackup,
                    )
                }
            }
        }
        viewModelScope.launch {
            c.oauthRedirects.collect { uri ->
                runCatching { c.cloudBackup.handleRedirect(uri) }
                    .onSuccess { provider ->
                        if (provider != null) {
                            val label = if (provider == "google") "Google Drive" else "OneDrive"
                            Notices.show("Connected to $label", done = true)
                            refreshState()
                            refreshBackups()
                        }
                    }
                    .onFailure { Notices.show(it.message ?: "Sign-in failed") }
            }
        }
        refreshBackups()
    }

    private fun refreshState() {
        state.update {
            it.copy(
                googleConnected = c.cloudBackup.isGoogleConnected(),
                oneDriveConnected = c.cloudBackup.isOneDriveConnected(),
            )
        }
    }

    fun setAutoBackupFrequency(freq: com.jlees.mibudget.data.AutoBackupFrequency) = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(autoCloudBackup = freq) }
        com.jlees.mibudget.cloud.CloudAutoBackupJob.schedule(c.context, freq)
        Notices.show(
            if (freq == com.jlees.mibudget.data.AutoBackupFrequency.OFF) "Automatic backup turned off"
            else "Automatic backup set to ${freq.label}",
            done = true,
        )
    }

    fun saveClientId(provider: CloudProvider, value: String) = viewModelScope.launch(c.failures) {
        c.settings.update {
            when (provider) {
                CloudProvider.GOOGLE_DRIVE -> it.copy(googleClientId = value.trim())
                CloudProvider.ONE_DRIVE -> it.copy(oneDriveClientId = value.trim())
            }
        }
    }

    fun beginAuth(provider: CloudProvider, onOpenUrl: (String) -> Unit) = viewModelScope.launch {
        runCatching {
            val s = c.settings.current()
            when (provider) {
                CloudProvider.GOOGLE_DRIVE -> c.cloudBackup.startGoogleAuth(s.googleClientId, includeGmail = true)
                CloudProvider.ONE_DRIVE -> c.cloudBackup.startOneDriveAuth(s.oneDriveClientId)
            }
        }.onSuccess(onOpenUrl)
            .onFailure { Notices.show(it.message ?: "Couldn't start sign-in") }
    }

    fun disconnect(provider: CloudProvider) {
        c.cloudBackup.disconnect(provider)
        state.update {
            it.copy(
                googleConnected = c.cloudBackup.isGoogleConnected(),
                oneDriveConnected = c.cloudBackup.isOneDriveConnected(),
                backups = it.backups.filterNot { b -> b.provider == provider },
            )
        }
        Notices.show("Disconnected ${provider.label}")
    }

    fun backupNow(provider: CloudProvider) = viewModelScope.launch {
        state.update { it.copy(busy = true, statusMessage = "Uploading to ${provider.label}…") }
        runCatching { c.cloudBackup.backupNow(provider) }
            .onSuccess {
                Notices.show("Backed up to ${provider.label}", done = true)
                refreshBackups()
            }
            .onFailure { Notices.show(it.message ?: "Backup failed") }
        state.update { it.copy(busy = false, statusMessage = null) }
    }

    fun refreshBackups() = viewModelScope.launch {
        val list = mutableListOf<CloudBackupFile>()
        if (c.cloudBackup.isGoogleConnected()) {
            runCatching { c.cloudBackup.listBackups(CloudProvider.GOOGLE_DRIVE) }
                .onSuccess { list += it }
        }
        if (c.cloudBackup.isOneDriveConnected()) {
            runCatching { c.cloudBackup.listBackups(CloudProvider.ONE_DRIVE) }
                .onSuccess { list += it }
        }
        state.update { it.copy(backups = list.sortedByDescending { f -> f.modifiedAt }) }
    }

    fun restore(file: CloudBackupFile) = viewModelScope.launch {
        state.update { it.copy(busy = true, statusMessage = "Restoring ${file.name}…") }
        runCatching { c.cloudBackup.restoreBackup(file) }
            .onSuccess { Notices.show("Restored from ${file.provider.label}", done = true) }
            .onFailure { Notices.show(it.message ?: "Restore failed") }
        state.update { it.copy(busy = false, statusMessage = null) }
    }

    fun delete(file: CloudBackupFile) = viewModelScope.launch {
        state.update { it.copy(busy = true, statusMessage = "Deleting backup…") }
        runCatching { c.cloudBackup.deleteBackup(file) }
            .onSuccess {
                state.update { s -> s.copy(backups = s.backups.filterNot { it.id == file.id && it.provider == file.provider }) }
                Notices.show("Deleted backup", done = true)
            }
            .onFailure { Notices.show(it.message ?: "Delete failed") }
        state.update { it.copy(busy = false, statusMessage = null) }
    }
}

@Composable
fun CloudBackupScreen(
    onBack: () -> Unit,
    vm: CloudBackupViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val st by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var googleIdInput by remember(st.googleClientId) { mutableStateOf(st.googleClientId) }
    var oneDriveIdInput by remember(st.oneDriveClientId) { mutableStateOf(st.oneDriveClientId) }
    var restoreTarget by remember { mutableStateOf<CloudBackupFile?>(null) }
    var deleteTarget by remember { mutableStateOf<CloudBackupFile?>(null) }

    val openBrowser: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Notices.show("No browser available for sign-in") }
    }

    MiScaffold(title = "Cloud Backup", onBack = onBack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Backups folder: \"$CLOUD_BACKUP_FOLDER\"",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Uses your own OAuth Client IDs (OAuth 2.0 PKCE). Tokens are encrypted with Android Keystore and never leave your phone except to talk directly to Google or Microsoft.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(OAuthPkce.REDIRECT_URI))
                                Notices.show("Copied redirect URI", done = true)
                            },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Icon(Sym.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Redirect URI: ${OAuthPkce.REDIRECT_URI}")
                        }
                    }
                }
            }

            if (st.busy) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(st.statusMessage ?: "Working…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Automatic Backup Card
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Automatic Cloud Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Automatically backs up your data in the background to all connected cloud accounts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        com.jlees.mibudget.ui.common.ConnectedChoice(
                            com.jlees.mibudget.data.AutoBackupFrequency.entries.map { it to it.label },
                            st.autoBackupFrequency,
                            Modifier.fillMaxWidth(),
                        ) { vm.setAutoBackupFrequency(it) }
                    }
                }
            }

            // Google Drive Card
            item {
                CloudProviderCard(
                    title = "Google Drive",
                    subtitle = if (st.googleConnected) {
                        "Connected" + (st.lastGoogleBackup.takeIf { it.isNotBlank() }?.let { " · Last: ${it.take(10)}" } ?: "")
                    } else "Not connected · also enables Gmail read-only if approved",
                    connected = st.googleConnected,
                    clientIdValue = googleIdInput,
                    clientIdLabel = "Google OAuth Client ID",
                    onClientIdChange = { googleIdInput = it },
                    onSaveClientId = { vm.saveClientId(CloudProvider.GOOGLE_DRIVE, googleIdInput) },
                    onConnect = {
                        vm.saveClientId(CloudProvider.GOOGLE_DRIVE, googleIdInput)
                        vm.beginAuth(CloudProvider.GOOGLE_DRIVE, openBrowser)
                    },
                    onDisconnect = { vm.disconnect(CloudProvider.GOOGLE_DRIVE) },
                    onBackup = { vm.backupNow(CloudProvider.GOOGLE_DRIVE) },
                    busy = st.busy,
                )
            }

            // OneDrive Card
            item {
                CloudProviderCard(
                    title = "OneDrive",
                    subtitle = if (st.oneDriveConnected) {
                        "Connected" + (st.lastOneDriveBackup.takeIf { it.isNotBlank() }?.let { " · Last: ${it.take(10)}" } ?: "")
                    } else "Not connected",
                    connected = st.oneDriveConnected,
                    clientIdValue = oneDriveIdInput,
                    clientIdLabel = "Microsoft (Entra ID) Client ID",
                    onClientIdChange = { oneDriveIdInput = it },
                    onSaveClientId = { vm.saveClientId(CloudProvider.ONE_DRIVE, oneDriveIdInput) },
                    onConnect = {
                        vm.saveClientId(CloudProvider.ONE_DRIVE, oneDriveIdInput)
                        vm.beginAuth(CloudProvider.ONE_DRIVE, openBrowser)
                    },
                    onDisconnect = { vm.disconnect(CloudProvider.ONE_DRIVE) },
                    onBackup = { vm.backupNow(CloudProvider.ONE_DRIVE) },
                    busy = st.busy,
                )
            }

            // Cloud Backups List
            if (st.googleConnected || st.oneDriveConnected) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Saved Cloud Backups", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = vm::refreshBackups) { Icon(Sym.Refresh, "Refresh backups") }
                    }
                }
                if (st.backups.isEmpty()) {
                    item {
                        Text(
                            "No backups found yet. Tap Back Up Now above to save your first cloud backup.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(st.backups, key = { "${it.provider.name}:${it.id}" }) { file ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Sym.Cloud, null, tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    val sizeKb = (file.sizeBytes / 1024L).coerceAtLeast(1L)
                                    Text(
                                        "${file.provider.label} · ${sizeKb} KB · ${file.modifiedAt.take(10)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { restoreTarget = file }, enabled = !st.busy) { Text("Restore") }
                                IconButton(onClick = { deleteTarget = file }, enabled = !st.busy) {
                                    Icon(Sym.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    restoreTarget?.let { target ->
        ConfirmDialog(
            title = "Restore Cloud Backup?",
            text = "Restore ${target.name} from ${target.provider.label}? Existing data with matching IDs will be replaced.",
            confirmLabel = "Restore",
            onConfirm = { vm.restore(target); restoreTarget = null },
            onDismiss = { restoreTarget = null },
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "Delete Cloud Backup?",
            text = "Permanently delete ${target.name} from ${target.provider.label}?",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(target); deleteTarget = null },
            onDismiss = { deleteTarget = null },
            destructive = true,
        )
    }
}

@Composable
private fun CloudProviderCard(
    title: String,
    subtitle: String,
    connected: Boolean,
    clientIdValue: String,
    clientIdLabel: String,
    onClientIdChange: (String) -> Unit,
    onSaveClientId: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onBackup: () -> Unit,
    busy: Boolean,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    if (connected) Sym.Cloud else Sym.CloudOff,
                    null,
                    tint = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedTextField(
                value = clientIdValue,
                onValueChange = onClientIdChange,
                label = { Text(clientIdLabel) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (connected) {
                    Button(onClick = onBackup, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Icon(Sym.Upload, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("Back Up Now")
                    }
                    OutlinedButton(onClick = onDisconnect, enabled = !busy) { Text("Disconnect") }
                } else {
                    OutlinedButton(onClick = onSaveClientId, enabled = !busy) { Text("Save ID") }
                    Button(onClick = onConnect, enabled = !busy && clientIdValue.isNotBlank(), modifier = Modifier.weight(1f)) {
                        Text("Connect")
                    }
                }
            }
        }
    }
}
