package com.jlees.mibudget.scan

/**
 * Hand-off from the scan screen to the purchase/subscription editors. Kept in memory
 * (not a nav argument) because it can hold a lot of OCR text.
 */
data class ScanDraft(
    val result: ScanResult,
    val receiptFile: String?,
    /** From a payment text or a statement: how it was added, and the card or account it names (bank, last 4 digits). */
    val source: com.jlees.mibudget.data.db.PurchaseSource? = null,
    val bank: String? = null,
    val last4: String? = null,
)
