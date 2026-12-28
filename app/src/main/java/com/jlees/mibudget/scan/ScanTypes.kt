// What a scan reads and gives back: the text lines it saw, and the purchase or subscription it found.
package com.jlees.mibudget.scan

import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.icons.Brand
import java.time.LocalDate

enum class ScanKind { PURCHASE, SUBSCRIPTION }

data class ScanResult(
    val kind: ScanKind,
    val merchant: String?,
    val brand: Brand?,
    val amountCents: Long?,
    val date: LocalDate?,
    val cycle: BillingCycle?,
    val nextBillingDate: LocalDate?,
    val trialEndDate: LocalDate?,
    /** Other amounts seen, best first, so the user can tap a different one. */
    val amountCandidates: List<Long>,
    val subscriptionScore: Int,
    val rawText: String,
    /** Money coming back (a refund or return receipt), so it's saved as a refund, not a purchase. */
    val isRefund: Boolean = false,
)

/**
 * Heuristic, fully offline extraction of purchase / subscription details from OCR text.
 * Input should be visual rows (left-to-right text that sits on the same line), which
 * keeps "TOTAL ........ 23.45" together even when OCR splits it into columns.
 *
 * Everything here is a best guess — the UI always shows an editable review screen.
 */
/**
 * One visual row of OCR text. [size] is the row's text height relative to the median row
 * (1.0 = normal, 2.5 = a big headline amount in a banking app). Plain strings get size 1.
 */
data class OcrLine(val text: String, val size: Float = 1f)

/** One OCR pass over one version of the picture (rows of text, top to bottom). */
data class OcrPage(val lines: List<OcrLine>)

/** All passes over one picture. */
data class OcrScan(val pages: List<OcrPage>)
