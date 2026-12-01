package com.jlees.mibudget.ui.scan

import com.jlees.mibudget.ui.common.ChipChoice
import com.jlees.mibudget.ui.common.FormAction
import com.jlees.mibudget.ui.common.FormGroup
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.FormRow
import com.jlees.mibudget.ui.components.DetailRow


import com.jlees.mibudget.ui.common.Sym

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.jlees.mibudget.ui.components.ScanTextDialog
import com.jlees.mibudget.ui.components.ScanTextSection
import androidx.compose.material3.TextButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.jlees.mibudget.scan.ScanEngine
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.ui.AppViewModels
import com.jlees.mibudget.ui.components.ItemIcon
import com.jlees.mibudget.ui.components.rememberImageSource
import com.jlees.mibudget.ui.components.MediumDate

/**
 * Camera / screenshot → on-device OCR → review → hand off to the purchase or subscription editor.
 */
@Composable
fun ScanScreen(
    onBack: () -> Unit,
    onContinue: (ScanKind) -> Unit,
    vm: ScanViewModel = viewModel(factory = AppViewModels.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.messages.collect { com.jlees.mibudget.ui.common.Notices.show(it) } }
    // Re-check what the rescan buttons can do while this screen is in view, until Gemini Nano is ready or known missing.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (!vm.refreshRescan()) delay(5_000) }
    }
    var launched by rememberSaveable { mutableStateOf(false) }

    // Android's chooser: take a photo, or pick a screenshot / image from any gallery app.
    val pickImage = rememberImageSource { uri ->
        if (uri != null) vm.process(uri) else if (vm.state.value is ScanState.Waiting) onBack()
    }

    // "Try Again" found the photo gone: this screen (whichever one is showing now) opens the picker
    val currentPick by androidx.compose.runtime.rememberUpdatedState(pickImage)
    LaunchedEffect(vm) { vm.pickAnother.collect { currentPick() } }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            when (vm.route.mode) {
                "shared" -> vm.route.sharedUri?.let { vm.process(Uri.parse(it)) }
                "resume" -> if (vm.state.value !is ScanState.Done) onBack() // nothing to resume any more
                else -> pickImage()
            }
        }
    }

    com.jlees.mibudget.ui.common.MiScaffold(
        title = "Scan",
        actions = {
                    if (state is ScanState.Done) TextButton(onClick = { vm.reset(); onBack() }) { Text("Discard") }
                },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            when (val s = state) {
                ScanState.Waiting -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = pickImage) { Icon(Sym.DocumentScanner, null); Spacer(Modifier.size(8.dp)); Text("Scan") }
                    Text(
                        "Take a photo or pick a screenshot — mi. Budget reads receipts, screens, emails and more.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
                ScanState.Working -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ContainedLoadingIndicator(Modifier.size(96.dp))
                    Spacer(Modifier.height(16.dp))
                    val status by vm.status.collectAsStateWithLifecycle()
                    Text(
                        status,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        // Screen readers announce progress ("Reading with Gemini Nano…") as it changes.
                        modifier = Modifier.padding(horizontal = 32.dp)
                            .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(onClick = vm::cancelScan) { Text("Cancel") }
                }
                is ScanState.Failed -> Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Sym.ErrorOutline, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Text(s.message, textAlign = TextAlign.Center)
                    s.detail?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(4.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(16.dp))
                    // Same photo again (if it's still there), or a different one.
                    Button(onClick = { vm.retrySamePhoto() }) { Text("Try Again") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.reset(); pickImage() }) { Text("Choose Another Photo") }
                }
                is ScanState.Done -> Review(
                    s, vm,
                    onContinue = { vm.commit()?.let(onContinue) },
                    onRetake = {
                        vm.reset()
                        pickImage()
                    },
                )
            }
        }
    }
}

@Composable
private fun Review(
    s: ScanState.Done,
    vm: ScanViewModel,
    onContinue: () -> Unit,
    onRetake: () -> Unit,
) {
    val r = s.result
    val rescan by vm.rescan.collectAsStateWithLifecycle()
    // laid out as mi.'s other pages: the photo, then headed blocks of Settings-style rows
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        com.jlees.mibudget.ui.components.LocalPicture(
            vm.receiptFile(s.receiptFile), "Scanned image", maxPx = 1080,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(com.jlees.mibudget.ui.theme.LocalUi.current.radius.dp)),
        )
        var showText by rememberSaveable { mutableStateOf(false) }
        if (showText) ScanTextDialog(
            listOfNotNull(
                s.aiReply?.let { ScanTextSection("${s.readWith.title}'s answer", it) },
                ScanTextSection("Google's text reader", r.rawText),
            ),
            onDismiss = { showText = false },
        )
        // Scanning from Purchases always makes a purchase, from Subscriptions a subscription. Only a
        // picture shared into mi. Budget from another app (no tab to go by) asks what it is.
        if (vm.route.target == "auto") {
            FormHeading("What Is This?")
            com.jlees.mibudget.ui.common.ConnectedChoice(listOf(ScanKind.PURCHASE to "Purchase", ScanKind.SUBSCRIPTION to "Subscription"), s.kind) { vm.setKind(it) }
        }
        FormHeading("What It Found")
        FormGroup {
            DetailRow(Sym.Storefront, "Merchant", r.merchant ?: "Not found", leading = r.brand?.let { b -> { ItemIcon(b.id, r.merchant ?: "", null, size = 40.dp) } })
            DetailRow(Sym.Payments, if (r.isRefund) "Refund" else "Amount", r.amountCents?.let { (if (r.isRefund) "+" else "") + Money.format(it) } ?: "Not found")
            // more than one likely total: pick the right one
            if (r.amountCandidates.size > 1) FormRow(Sym.Tune, "Other Amounts", "Tap the one you paid") {
                ChipChoice(r.amountCandidates.map { it to Money.format(it) }, r.amountCents, onPick = { vm.pickAmount(it) })
            }
            DetailRow(Sym.CalendarToday, "Date", r.date?.format(MediumDate) ?: "Not found (today)")
            if (s.kind == ScanKind.SUBSCRIPTION) {
                DetailRow(Sym.Autorenew, "Billing", r.cycle?.label ?: "Monthly (assumed)")
                r.nextBillingDate?.let { DetailRow(Sym.Event, "Next Payment", it.format(MediumDate)) }
                r.trialEndDate?.let { DetailRow(Sym.HourglassBottom, "Trial Ends", it.format(MediumDate)) }
            }
        }
        FormNote(
            (if (r.isRefund) "Money back: it'll be saved as a refund. " else "") + "You can fix anything on the next screen." +
                if (s.readWith != ScanEngine.STANDARD) " Showing ${s.readWith.title}'s reading." else "",
        )
        // Rescan reads it again with Google's text reader; Advanced Rescan with Gemini Nano, where the phone has it
        FormHeading("Read It Again")
        FormGroup {
            FormAction(Sym.Refresh, "Rescan", "Read the photo again") { vm.rescanWith(ScanEngine.STANDARD) }
            if (rescan.nanoReady) FormAction(Sym.AutoAwesome, "Advanced Rescan", "Read it with Gemini Nano") { vm.rescanWith(ScanEngine.GEMINI_NANO) }
            FormAction(Sym.Notes, "View Text", "What the scan read") { showText = true }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRetake, modifier = Modifier.weight(1f)) { Text("Retake") }
            Button(onClick = onContinue, modifier = Modifier.weight(1f)) { Text("Continue") }
        }
    }
}
