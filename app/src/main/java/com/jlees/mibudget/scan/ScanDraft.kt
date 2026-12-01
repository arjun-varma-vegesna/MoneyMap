package com.jlees.mibudget.scan

/**
 * Hand-off from the scan screen to the purchase/subscription editors. Kept in memory
 * (not a nav argument) because it can hold a lot of OCR text.
 */
data class ScanDraft(
    val result: ScanResult,
    val receiptFile: String?,
)
