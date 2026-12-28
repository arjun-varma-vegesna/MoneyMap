package com.jlees.mibudget.ui.tools

import com.jlees.mibudget.ui.common.FormAction
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

import com.jlees.mibudget.ui.common.ConfirmDialog

import com.jlees.mibudget.ui.common.MiDialog

import com.jlees.mibudget.ui.common.Sym

import android.content.Intent
import com.jlees.mibudget.ui.components.ScanTextDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jlees.mibudget.ui.components.ReceiptPreview
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jlees.mibudget.domain.Check
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.SplitMode
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.rememberImageSource

internal val TipPresets = listOf(0.0, 15.0, 18.0, 20.0, 22.0, 25.0)

/**
 * Check splitter: scan a receipt (or type it in), add the people, then split evenly, by custom
 * amounts / percentages, or item by item. Each person's total is rounded up to the cent.
 */
@Composable
fun CheckSplitScreen(
    onBack: () -> Unit,
    vm: CheckSplitViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val check by vm.check.collectAsStateWithLifecycle()
    val inputs by vm.inputs.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val scanSummary by vm.scanSummary.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.messages.collect { com.jlees.mibudget.ui.common.Notices.show(it) } }
    val context = LocalContext.current
    val pickImage = rememberImageSource("Scan") { uri -> if (uri != null) vm.scan(uri) }
    // null = closed, "" = new item, else the id being edited.
    var editingItem by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val image by vm.image.collectAsStateWithLifecycle()
    val scanText by vm.scanText.collectAsStateWithLifecycle()
    var showScanText by rememberSaveable { mutableStateOf(false) }
    val rescan by vm.rescanState.collectAsStateWithLifecycle()
    val resumeOffer by vm.resumeOffer.collectAsStateWithLifecycle()
    // A rescan waiting for "replace the items?" confirmation.
    var confirmRescan by rememberSaveable { mutableStateOf<com.jlees.mibudget.scan.ScanEngine?>(null) }
    // Re-check the rescan options while this screen is in view, until Gemini Nano is ready or known missing.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (!vm.refreshRescan()) delay(5_000L) }
    }
    val assigned = check.items.any { it.people.isNotEmpty() }
    fun requestRescan(engine: com.jlees.mibudget.scan.ScanEngine) {
        if (assigned) confirmRescan = engine else vm.rescanWith(engine)
    }

    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Check Splitter",
        onBack = onBack,
        actions = {
                    IconButton(onClick = { confirmReset = true }) { Icon(Sym.RestartAlt, "Start Over") }
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.summary())
                        context.startActivity(Intent.createChooser(send, "Share the split"))
                    }) { Icon(Sym.Share, "Share the split") }
                },
    ) { padding ->
        // laid out as mi.'s other pages: headed blocks of Settings-style rows
        LazyColumn(
            // below the header; at the bottom it scrolls on behind the see-through navigation bar
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).consumeWindowInsets(padding).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "scan") {
                ScanSection(
                    scanning, scanSummary, image, rescan,
                    onScan = pickImage,
                    onRescan = { requestRescan(com.jlees.mibudget.scan.ScanEngine.STANDARD) },
                    onAdvancedRescan = { requestRescan(com.jlees.mibudget.scan.ScanEngine.GEMINI_NANO) },
                    onViewText = if (scanText.isNotEmpty()) ({ showScanText = true }) else null,
                )
            }

            item(key = "mode") { SplitSection(check, vm) }

            item(key = "people") { PeopleSection(check, vm) }

            item(key = "items") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormHeading("Items")
                    if (check.items.isEmpty()) FormNote(
                        if (check.mode == SplitMode.ITEMS) "Scan, or add items yourself, to split them by who had what."
                        else "Optional for an even or custom split: just fill in the bill below.",
                    ) else if (check.mode == SplitMode.ITEMS) FormNote("Tap a name to say who had each item.")
                    FormGroup {
                        check.items.forEach { item ->
                            ItemRow(item, check, onEdit = { editingItem = item.id }, onToggle = { vm.toggleAssignee(item.id, it) }, onEveryone = { vm.toggleEveryone(item.id) })
                        }
                        FormAction(Sym.Add, "Add Item") { editingItem = "" }
                    }
                    val typed = check.subtotalOverride
                    if (check.items.isNotEmpty() && typed != null && typed != check.itemsCents) {
                        Warning("Items add up to ${Money.format(check.itemsCents)}, but the subtotal says ${Money.format(typed)}. " +
                            if (check.mode == SplitMode.ITEMS) "Splitting by item uses the items." else "The subtotal below is used.")
                    }
                }
            }

            item(key = "bill") { BillSection(check, inputs, vm) }
            item(key = "results") { ResultsSection(check, result) }
        }
    }

    editingItem?.let { id ->
        ItemDialog(
            item = check.items.firstOrNull { it.id == id },
            onSave = { name, cents, qty -> vm.saveItem(id.ifEmpty { null }, name, cents, qty); editingItem = null },
            onDelete = { vm.removeItem(id); editingItem = null },
            onDismiss = { editingItem = null },
        )
    }
    resumeOffer?.let { saved ->
        val people = saved.people.size
        val items = saved.items.size
        MiDialog(
            onDismissRequest = {},
            title = { Text("Pick Up Where You Left Off?") },
            text = {
                Text(
                    "You were splitting a check " +
                        android.text.format.DateUtils.getRelativeTimeSpanString(saved.savedAt).toString().lowercase() +
                        " — $people ${if (people == 1) "person" else "people"}" +
                        (if (items > 0) ", ${com.jlees.mibudget.domain.plural(items, "item")}" else "") + "."
                )
            },
            confirmButton = { TextButton(onClick = { vm.resume() }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { vm.startFresh() }) { Text("Start Fresh") } },
        )
    }
    confirmRescan?.let { kind ->
        com.jlees.mibudget.ui.common.ConfirmDialog(
            title = "Replace the Items?",
            text = "Rescanning replaces the item list, so who-had-what will need to be picked again. People and the bill settings stay.",
            confirmLabel = "Rescan",
            onConfirm = { vm.rescanWith(kind) },
            onDismiss = { confirmRescan = null },
        )
    }
    if (showScanText) ScanTextDialog(scanText, onDismiss = { showScanText = false })
    if (confirmReset) com.jlees.mibudget.ui.common.ConfirmDialog(
        title = "Start Over?",
        text = "Clears the items, people, bill and photo.",
        confirmLabel = "Start Over",
        destructive = true,
        onConfirm = { vm.reset() },
        onDismiss = { confirmReset = false },
    )
}

/** Something that doesn't add up, in the error colour, lined up with the form's notes. */
@Composable
internal fun Warning(text: String) {
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
        Icon(Sym.WarningAmber, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(8.dp))
        Text(text, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

/** The receipt: its photo (tap to see it whole), then Scan, Rescan, Advanced Rescan and View Text as rows. */
@Composable
private fun ScanSection(
    scanning: Boolean,
    summary: String?,
    image: java.io.File?,
    rescan: CheckSplitViewModel.RescanState,
    onScan: () -> Unit,
    onRescan: () -> Unit,
    onAdvancedRescan: () -> Unit,
    /** Shows what the scan read; null until something has been scanned. */
    onViewText: (() -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FormHeading("Receipt")
        if (scanning) {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ContainedLoadingIndicator(Modifier.size(64.dp))
                Spacer(Modifier.height(8.dp))
                Text("Reading…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            return@Column
        }
        if (image != null) ReceiptPreview(image)
        FormGroup {
            FormAction(Sym.DocumentScanner, if (image != null) "Scan Another" else "Scan", summary ?: "Pull in every item, or type the bill in below", onClick = onScan)
            if (image != null) {
                FormAction(Sym.Refresh, "Rescan", "Read the photo again", onClick = onRescan)
                // Advanced Rescan: Gemini Nano, on phones that have it
                if (rescan.nanoReady) FormAction(Sym.AutoAwesome, "Advanced Rescan", "Read it with Gemini Nano", onClick = onAdvancedRescan)
                if (onViewText != null) FormAction(Sym.Notes, "View Text", "What the scan read", onClick = onViewText)
            }
        }
    }
}
