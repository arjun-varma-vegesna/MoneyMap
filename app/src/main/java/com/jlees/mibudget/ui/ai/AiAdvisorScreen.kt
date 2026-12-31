package com.jlees.mibudget.ui.ai

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.AppContainer
import com.jlees.mibudget.ai.AiAdviceTopic
import com.jlees.mibudget.ai.AiAdvisorClient
import com.jlees.mibudget.ai.AiChatMessage
import com.jlees.mibudget.ai.AiProvider
import com.jlees.mibudget.ai.FinancialSnapshotBuilder
import com.jlees.mibudget.data.cloud.KeystoreSecretStore
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.common.MiScaffold
import com.jlees.mibudget.ui.common.Notices
import com.jlees.mibudget.ui.common.Sym
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class AiAdvisorUiState(
    val provider: AiProvider = AiProvider.GEMINI,
    val model: String = "gemini-2.5-flash",
    val customBaseUrl: String = "",
    val hasApiKey: Boolean = false,
    val messages: List<AiChatMessage> = emptyList(),
    val thinking: Boolean = false,
    val showConfig: Boolean = false,
)

class AiAdvisorViewModel(private val c: AppContainer) : ViewModel() {
    val state = MutableStateFlow(AiAdvisorUiState())

    init {
        viewModelScope.launch {
            c.settings.settings.collect { s ->
                val hasKey = !c.secrets.get(KeystoreSecretStore.AI_API_KEY).isNullOrBlank()
                state.update {
                    it.copy(
                        provider = s.aiProvider,
                        model = s.aiModel,
                        customBaseUrl = s.aiCustomBaseUrl,
                        hasApiKey = hasKey,
                        showConfig = it.showConfig || (!hasKey && s.aiProvider != AiProvider.CUSTOM),
                    )
                }
            }
        }
    }

    fun toggleConfig() = state.update { it.copy(showConfig = !it.showConfig) }

    fun selectProvider(provider: AiProvider) = viewModelScope.launch(c.failures) {
        val defaultModel = provider.freeModels.firstOrNull()?.id ?: ""
        c.settings.update { it.copy(aiProvider = provider, aiModel = defaultModel) }
    }

    fun selectModel(modelId: String) = viewModelScope.launch(c.failures) {
        c.settings.update { it.copy(aiModel = modelId.trim()) }
    }

    fun saveConfig(apiKey: String, model: String, customBaseUrl: String) = viewModelScope.launch(c.failures) {
        if (apiKey.isNotBlank()) {
            c.secrets.put(KeystoreSecretStore.AI_API_KEY, apiKey.trim())
        }
        c.settings.update {
            it.copy(
                aiModel = model.trim().ifEmpty { it.aiProvider.freeModels.firstOrNull()?.id.orEmpty() },
                aiCustomBaseUrl = customBaseUrl.trim(),
            )
        }
        state.update {
            it.copy(
                hasApiKey = !c.secrets.get(KeystoreSecretStore.AI_API_KEY).isNullOrBlank(),
                showConfig = false,
            )
        }
        Notices.show("AI Advisor settings saved", done = true)
    }

    fun clearChat() = state.update { it.copy(messages = emptyList()) }

    fun ask(question: String) {
        val q = question.trim()
        if (q.isEmpty() || state.value.thinking) return
        val userMsg = AiChatMessage(id = UUID.randomUUID().toString(), isUser = true, text = q)
        val historyBefore = state.value.messages
        state.update { it.copy(messages = it.messages + userMsg, thinking = true) }

        viewModelScope.launch {
            runCatching {
                val db = c.repository.database
                val snapshot = FinancialSnapshotBuilder.build(
                    purchases = db.purchaseDao().getAll(),
                    incomes = db.incomeDao().getAll(),
                    loans = db.loanDao().getAll(),
                    debts = db.debtDao().getAll(),
                    subscriptions = db.subscriptionDao().getAll(),
                    categories = db.categoryDao().getAll(),
                    paymentMethods = db.paymentMethodDao().getAll(),
                )
                val s = c.settings.current()
                val key = c.secrets.get(KeystoreSecretStore.AI_API_KEY).orEmpty()
                AiAdvisorClient.ask(
                    provider = s.aiProvider,
                    model = s.aiModel,
                    apiKey = key,
                    customBaseUrl = s.aiCustomBaseUrl,
                    financialSnapshot = snapshot,
                    history = historyBefore,
                    userQuestion = q,
                )
            }.onSuccess { reply ->
                val aiMsg = AiChatMessage(id = UUID.randomUUID().toString(), isUser = false, text = reply)
                state.update { it.copy(messages = it.messages + aiMsg, thinking = false) }
            }.onFailure { err ->
                Notices.show(err.message ?: "AI request failed")
                state.update { it.copy(thinking = false) }
            }
        }
    }
}

@Composable
fun AiAdvisorScreen(
    onBack: () -> Unit,
    initialPrompt: String? = null,
    vm: AiAdvisorViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val st by vm.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var apiKeyDraft by remember { mutableStateOf("") }
    var modelDraft by remember(st.model) { mutableStateOf(st.model) }
    var customUrlDraft by remember(st.customBaseUrl) { mutableStateOf(st.customBaseUrl) }
    var autoAsked by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(initialPrompt, st.hasApiKey) {
        if (!autoAsked && !initialPrompt.isNullOrBlank() && (st.hasApiKey || st.provider == AiProvider.CUSTOM)) {
            autoAsked = true
            vm.ask(initialPrompt)
        }
    }

    LaunchedEffect(st.messages.size) {
        if (st.messages.isNotEmpty()) listState.animateScrollToItem(st.messages.lastIndex)
    }

    MiScaffold(
        title = "AI Advisor",
        onBack = onBack,
        actions = {
            if (st.messages.isNotEmpty()) {
                IconButton(onClick = vm::clearChat) { Icon(Sym.Refresh, "New chat") }
            }
            IconButton(onClick = vm::toggleConfig) { Icon(Sym.Tune, "AI settings") }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
        ) {
            if (st.showConfig) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Free AI Provider Setup", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AiProvider.entries.forEach { p ->
                                FilterChip(
                                    selected = st.provider == p,
                                    onClick = { vm.selectProvider(p) },
                                    label = { Text(p.label) },
                                )
                            }
                        }
                        if (st.provider.freeModels.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                st.provider.freeModels.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            modelDraft = preset.id
                                            vm.selectModel(preset.id)
                                        },
                                        label = { Text(preset.label) },
                                    )
                                }
                            }
                        }
                        Text(
                            st.provider.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = modelDraft,
                            onValueChange = { modelDraft = it },
                            label = { Text("Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (st.provider == AiProvider.CUSTOM) {
                            OutlinedTextField(
                                value = customUrlDraft,
                                onValueChange = { customUrlDraft = it },
                                label = { Text("Endpoint URL (chat/completions)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = { Text(if (st.hasApiKey) "API Key (saved — enter to replace)" else st.provider.keyHint) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = vm::toggleConfig) { Text("Close") }
                            Button(
                                onClick = {
                                    vm.saveConfig(apiKeyDraft, modelDraft, customUrlDraft)
                                    apiKeyDraft = ""
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Save") }
                        }
                    }
                }
            }

            // Quick topic chips
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AiAdviceTopic.entries.forEach { topic ->
                    AssistChip(
                        onClick = { vm.ask(topic.prompt) },
                        enabled = !st.thinking,
                        leadingIcon = { Icon(Sym.AutoAwesome, null, Modifier.size(16.dp)) },
                        label = { Text(topic.label) },
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (st.messages.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "Ask MoneyMap AI about your money",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "Tap a quick chip above or ask anything below. Only a compact financial summary (totals, loans, categories, subscriptions, cards) is sent to ${st.provider.label} when you tap Send.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    "Model: ${st.model.ifBlank { "default" }} · Free-tier ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                items(st.messages, key = { it.id }) { msg ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (msg.isUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(0.94f),
                        ) {
                            if (msg.isUser) {
                                Text(
                                    msg.text,
                                    modifier = Modifier.padding(14.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    FormattedAiText(msg.text)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        AssistChip(
                                            onClick = {
                                                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                                                val clip = android.content.ClipData.newPlainText("MoneyMap AI Reply", msg.text)
                                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                                    clip.description.extras = android.os.PersistableBundle().apply {
                                                        putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                                                    }
                                                }
                                                cm?.setPrimaryClip(clip)
                                                Notices.show("Copied AI reply", done = true)
                                            },
                                            leadingIcon = { Icon(Sym.ContentCopy, null, Modifier.size(15.dp)) },
                                            label = { Text("Copy") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (st.thinking) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Analyzing your finances…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // Input bar
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask about EMIs, loans, cards, spending…") },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                )
                Button(
                    onClick = {
                        val q = input
                        input = ""
                        vm.ask(q)
                    },
                    enabled = input.isNotBlank() && !st.thinking,
                ) { Text("Send") }
            }
        }
    }
}

/** Lightweight Compose formatter for AI replies: clean headings, bullets, numbered items, pipe tables, and **bold**. */
@Composable
private fun FormattedAiText(raw: String) {
    val cs = MaterialTheme.colorScheme
    val lines = remember(raw) {
        raw.replace("\r\n", "\n")
            .split('\n')
            .map { it.trimEnd() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { rawLine ->
            val line = rawLine.trim()
            val isTableSeparator = line.contains('|') &&
                line.replace("|", "").replace("-", "").replace(":", "").trim().isEmpty()
            when {
                line.isEmpty() -> Spacer(Modifier.height(4.dp))
                line.matches(Regex("^[-*_\\s]{3,}$")) -> Spacer(Modifier.height(6.dp))
                isTableSeparator -> Unit // hide |---|---| separator rows
                line.startsWith("|") && line.endsWith("|") && line.count { it == '|' } >= 2 -> {
                    val cells = line.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }
                    if (cells.isNotEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = cs.surfaceContainerHighest.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                inlineBold(cells.joinToString("  •  ")),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                line.startsWith("#") -> {
                    val heading = line.trimStart('#').trim()
                    Text(
                        inlineBold(heading),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = cs.primary,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                    )
                }
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                    val body = line.drop(2).trim().trimStart('-').trim()
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = cs.primary)
                        Text(inlineBold(body), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                    }
                }
                Regex("^\\d+\\.\\s+.*").matches(line) -> {
                    val dot = line.indexOf('.')
                    val num = line.substring(0, dot + 1)
                    val body = line.substring(dot + 1).trim()
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(num, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = cs.primary)
                        Text(inlineBold(body), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                    }
                }
                else -> {
                    Text(inlineBold(line.replace(" | ", "  •  ")), style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
                }
            }
        }
    }
}

private fun inlineBold(text: String): AnnotatedString = buildAnnotatedString {
    val boldRegex = Regex("\\*\\*(.+?)\\*\\*")
    var cursor = 0
    for (m in boldRegex.findAll(text)) {
        if (m.range.first > cursor) append(text.substring(cursor, m.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
            append(m.groupValues[1])
        }
        cursor = m.range.last + 1
    }
    if (cursor < text.length) append(text.substring(cursor))
}
