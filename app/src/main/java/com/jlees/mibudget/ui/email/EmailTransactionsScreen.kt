package com.jlees.mibudget.ui.email

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.cloud.CloudProvider
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.email.EmailProvider
import com.jlees.mibudget.email.FoundEmailTransaction
import com.jlees.mibudget.email.ZohoRegion
import com.jlees.mibudget.sms.toScanDraft
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.BoneRows
import com.jlees.mibudget.ui.common.ConnectedChoice
import com.jlees.mibudget.ui.common.EmptyLine
import com.jlees.mibudget.ui.common.MiListRow
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.Notices
import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.components.ItemIcon
import com.jlees.mibudget.ui.components.dayLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class EmailRange(val label: String, val days: Long) {
    WEEK("7 Days", 7),
    MONTH("30 Days", 30),
    QUARTER("3 Months", 91),
}

data class EmailTransactionsUiState(
    val gmailConnected: Boolean = false,
    val zohoConnected: Boolean = false,
    val googleClientId: String = "",
    val zohoClientId: String = "",
    val zohoRegion: ZohoRegion = ZohoRegion.IN,
    val range: EmailRange = EmailRange.MONTH,
    val providerFilter: EmailProvider? = null,
    val loading: Boolean = false,
    val items: List<FoundEmailTransaction> = emptyList(),
    val scannedCount: Int? = null,
    val sampleSubjects: List<String> = emptyList(),
    val lastError: String? = null,
    val showSetup: Boolean = false,
)

class EmailTransactionsViewModel(private val c: AppContainer) : ViewModel() {
    val state = MutableStateFlow(EmailTransactionsUiState())

    init {
        viewModelScope.launch {
            c.settings.settings.collect { s ->
                val gmail = c.emailTransactions.isGmailConnected()
                val zoho = c.emailTransactions.isZohoConnected()
                state.update {
                    it.copy(
                        gmailConnected = gmail,
                        zohoConnected = zoho,
                        googleClientId = s.googleClientId,
                        zohoClientId = s.zohoClientId,
                        zohoRegion = s.zohoRegion,
                        showSetup = it.showSetup || (!gmail && !zoho),
                    )
                }
            }
        }
        viewModelScope.launch {
            c.oauthRedirects.collect { uri ->
                runCatching { c.emailTransactions.handleRedirect(uri) }
                    .onSuccess { provider ->
                        if (provider != null) {
                            Notices.show("Connected $provider email", done = true)
                            refreshConnections()
                            load()
                        }
                    }
                    .onFailure { Notices.show(it.message ?: "Email sign-in failed") }
            }
        }
        if (c.emailTransactions.isGmailConnected() || c.emailTransactions.isZohoConnected()) {
            load()
        }
    }

    private fun refreshConnections() {
        state.update {
            it.copy(
                gmailConnected = c.emailTransactions.isGmailConnected(),
                zohoConnected = c.emailTransactions.isZohoConnected(),
                showSetup = false,
            )
        }
    }

    fun toggleSetup() = state.update { it.copy(showSetup = !it.showSetup) }

    fun setRange(r: EmailRange) {
        if (r != state.value.range) {
            state.update { it.copy(range = r) }
            load()
        }
    }

    fun setProviderFilter(p: EmailProvider?) {
        state.update { it.copy(providerFilter = p) }
        load()
    }

    fun setZohoRegion(r: ZohoRegion) = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(zohoRegion = r) }
    }

    fun saveClientIds(googleId: String, zohoId: String) = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(googleClientId = googleId.trim(), zohoClientId = zohoId.trim()) }
    }

    fun connectGmail(clientId: String, onOpenUrl: (String) -> Unit) = viewModelScope.launch {
        c.settings.update { it.copy(googleClientId = clientId.trim()) }
        runCatching { c.emailTransactions.startGmailAuth(clientId.trim()) }
            .onSuccess(onOpenUrl)
            .onFailure { Notices.show(it.message ?: "Couldn't start Gmail sign-in") }
    }

    fun connectZoho(clientId: String, region: ZohoRegion, onOpenUrl: (String) -> Unit) = viewModelScope.launch {
        c.settings.update { it.copy(zohoClientId = clientId.trim(), zohoRegion = region) }
        runCatching { c.emailTransactions.startZohoAuth(clientId.trim(), region) }
            .onSuccess(onOpenUrl)
            .onFailure { Notices.show(it.message ?: "Couldn't start Zoho sign-in") }
    }

    fun disconnectGmail() {
        c.cloudBackup.disconnect(CloudProvider.GOOGLE_DRIVE)
        state.update { it.copy(gmailConnected = false, items = it.items.filterNot { tx -> tx.provider == EmailProvider.GMAIL }) }
        Notices.show("Disconnected Gmail / Google")
    }

    fun disconnectZoho() {
        c.emailTransactions.disconnectZoho()
        state.update { it.copy(zohoConnected = false, items = it.items.filterNot { tx -> tx.provider == EmailProvider.ZOHO_MAIL }) }
        Notices.show("Disconnected Zoho Mail")
    }

    fun load() = viewModelScope.launch {
        if (!c.emailTransactions.isGmailConnected() && !c.emailTransactions.isZohoConnected()) {
            state.update { it.copy(items = emptyList(), loading = false) }
            return@launch
        }
        state.update { it.copy(loading = true) }
        runCatching {
            c.emailTransactions.fetchTransactions(state.value.range.days, state.value.providerFilter)
        }.onSuccess { res ->
            val errMsg = res.errors.takeIf { it.isNotEmpty() }?.joinToString("; ")
            state.update {
                it.copy(
                    items = res.transactions,
                    scannedCount = res.scannedCount,
                    sampleSubjects = res.sampleSubjects,
                    lastError = errMsg,
                    loading = false,
                )
            }
            if (errMsg != null) Notices.show(errMsg)
        }.onFailure { err ->
            state.update { it.copy(loading = false, lastError = err.message) }
            Notices.show(err.message ?: "Couldn't fetch email transactions")
        }
    }

    fun prepare(item: FoundEmailTransaction) {
        c.scanDraft.set(item.tx.toScanDraft("${item.subject}\n${item.bodyPreview}", c.brands))
    }

    fun dismiss(item: FoundEmailTransaction) {
        state.update { it.copy(items = it.items.filterNot { f -> f.id == item.id }) }
        viewModelScope.launch(c.failures) {
            c.settings.update { it.copy(emailTransactionsDismissed = it.emailTransactionsDismissed + item.id) }
        }
    }

    fun applyRefund(item: FoundEmailTransaction) {
        val p = item.refundOf ?: return
        viewModelScope.launch(c.failures) {
            val latest = c.repository.activePurchase(p.id) ?: return@launch
            val nextRefund = (latest.refundedCents + item.tx.amountCents).coerceAtMost(latest.amountCents)
            c.repository.refundPurchase(latest, nextRefund)
            Notices.show("Refund applied to ${latest.merchant}", done = true)
            load()
        }
    }
}

@Composable
fun EmailTransactionsScreen(
    onBack: () -> Unit,
    onEdit: () -> Unit,
    vm: EmailTransactionsViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val st by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var googleDraft by remember(st.googleClientId) { mutableStateOf(st.googleClientId) }
    var zohoDraft by remember(st.zohoClientId) { mutableStateOf(st.zohoClientId) }

    val openBrowser: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Notices.show("No browser available for sign-in") }
    }

    MiScaffold(
        title = "Email Txns",
        onBack = onBack,
        actions = {
            if (st.gmailConnected || st.zohoConnected) {
                IconButton(onClick = vm::load) { Icon(Sym.Refresh, "Refresh emails") }
            }
            IconButton(onClick = vm::toggleSetup) { Icon(Sym.Tune, "Email accounts") }
        },
    ) { padding ->
        val cs = MaterialTheme.colorScheme
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 20.dp,
            ),
        ) {
            if (st.showSetup) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Gmail (Read-Only)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            OutlinedTextField(
                                value = googleDraft,
                                onValueChange = { googleDraft = it },
                                label = { Text("Google OAuth Client ID (shared with Drive)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (st.gmailConnected) {
                                    OutlinedButton(onClick = vm::disconnectGmail) { Text("Disconnect Gmail") }
                                } else {
                                    Button(
                                        onClick = { vm.connectGmail(googleDraft, openBrowser) },
                                        enabled = googleDraft.isNotBlank(),
                                    ) { Text("Connect Gmail") }
                                }
                            }
                        }
                    }
                }
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Zoho Mail (Read-Only)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ZohoRegion.entries.forEach { region ->
                                    FilterChip(
                                        selected = st.zohoRegion == region,
                                        onClick = { vm.setZohoRegion(region) },
                                        label = { Text(region.label) },
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = zohoDraft,
                                onValueChange = { zohoDraft = it },
                                label = { Text("Zoho OAuth Client ID") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (st.zohoConnected) {
                                    OutlinedButton(onClick = vm::disconnectZoho) { Text("Disconnect Zoho") }
                                } else {
                                    Button(
                                        onClick = { vm.connectZoho(zohoDraft, st.zohoRegion, openBrowser) },
                                        enabled = zohoDraft.isNotBlank(),
                                    ) { Text("Connect Zoho Mail") }
                                }
                            }
                        }
                    }
                }
            }

            if (st.gmailConnected || st.zohoConnected) {
                item {
                    ConnectedChoice(
                        EmailRange.entries.map { it to it.label },
                        st.range,
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    ) { vm.setRange(it) }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = st.providerFilter == null,
                            onClick = { vm.setProviderFilter(null) },
                            label = { Text("All") },
                        )
                        FilterChip(
                            selected = st.providerFilter == EmailProvider.GMAIL,
                            onClick = { vm.setProviderFilter(EmailProvider.GMAIL) },
                            label = { Text("Gmail") },
                        )
                        FilterChip(
                            selected = st.providerFilter == EmailProvider.ZOHO_MAIL,
                            onClick = { vm.setProviderFilter(EmailProvider.ZOHO_MAIL) },
                            label = { Text("Zoho Mail") },
                        )
                    }
                }
                if (st.scannedCount != null && !st.loading) {
                    item {
                        Text(
                            buildString {
                                append("Scanned ${st.scannedCount} email${if (st.scannedCount == 1) "" else "s"} · ${st.items.size} transaction${if (st.items.size == 1) "" else "s"} found")
                                st.lastError?.let { append("\n$it") }
                                if (st.items.isEmpty() && st.sampleSubjects.isNotEmpty()) {
                                    append("\nRecent subjects: ${st.sampleSubjects.joinToString(" | ")}")
                                }
                            },
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (st.lastError != null) cs.error else cs.onSurfaceVariant,
                        )
                    }
                }
                when {
                    st.loading -> item { BoneRows(4) }
                    st.items.isEmpty() -> item {
                        EmptyLine(
                            Sym.ReceiptLong,
                            if (st.lastError != null) "Couldn't Read Emails" else "No Transaction Emails Found",
                        )
                    }
                    else -> items(st.items, key = { it.id }) { item ->
                        val p = item.tx
                        MiListRow(
                            title = item.refundOf?.let { "Refund · ${it.merchant}" } ?: p.merchant ?: p.bank ?: item.subject,
                            lead = buildAnnotatedString {
                                withStyle(SpanStyle(color = cs.primary)) {
                                    append((if (p.out) "" else "+") + Money.format(p.amountCents))
                                }
                            },
                            details = buildAnnotatedString {
                                append(
                                    listOfNotNull(
                                        item.provider.label,
                                        if (item.added) "Added" else null,
                                        p.bank?.let { b -> p.last4?.let { "$b ••$it" } ?: b } ?: p.last4?.let { "••$it" },
                                        dayLabel(p.date),
                                    ).joinToString(" · ")
                                )
                            },
                            leading = { ItemIcon(null, item.refundOf?.merchant ?: p.merchant ?: p.bank ?: "?", null) },
                            onClick = {
                                if (item.refundOf != null) vm.applyRefund(item)
                                else { vm.prepare(item); onEdit() }
                            },
                            dim = item.added,
                            trailing = {
                                IconButton(onClick = { vm.dismiss(item) }) {
                                    Icon(Sym.Close, "Dismiss", tint = cs.onSurfaceVariant)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
