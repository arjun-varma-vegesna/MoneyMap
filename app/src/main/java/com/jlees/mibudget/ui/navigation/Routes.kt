package com.jlees.mibudget.ui.navigation

import kotlinx.serialization.Serializable

/** Recently Deleted (Settings › Recently Deleted). */
@Serializable
data object RecentlyDeletedRoute

/** Purchases list. With [categoryId] it opens pre-filtered (pushed from a category folder). */
@Serializable
data class PurchasesRoute(
    val categoryId: String? = null,
    val uncategorized: Boolean = false,
    /** Opened from Settings → Payment methods. */
    val paymentMethodId: String? = null,
)

/** Category folder browser. null = top level. */
@Serializable
data class CategoriesRoute(val folderId: String? = null)

/** The tools the Library's Tools page opens. */
@Serializable
data object CheckSplitRoute

@Serializable
data object TipCalculatorRoute

@Serializable
data object CurrencyRoute

@Serializable
data object CalculatorRoute

@Serializable
data class PurchaseEditRoute(
    val id: String? = null,
    val fromScan: Boolean = false,
    val categoryId: String? = null,
    /** ISO date to pre-fill (from the calendar). */
    val date: String? = null,
    /** Reopen the unfinished new purchase. */
    val resume: Boolean = false,
)

@Serializable
data class SubscriptionEditRoute(val id: String? = null, val fromScan: Boolean = false, val resume: Boolean = false)

/**
 * mode = "scan" (camera-or-gallery chooser) | "shared" (an image URI) | "resume" (the unfinished scan
 * review for [target]); target = "auto" | "purchase" | "subscription".
 */
@Serializable
data class ScanRoute(val mode: String = "scan", val target: String = "auto", val sharedUri: String? = null)

@Serializable
data object ImportRoute

@Serializable
data object PaymentMethodsRoute

/** Settings › Budgeting › Currency: every currency, searchable (not the converter tool, [CurrencyRoute]). */
@Serializable
data object CurrencySettingRoute

/** From Messages: payment texts on this phone. */
@Serializable
data object PaymentTextsRoute

/** From a Statement: the statement file picked ([uri]; [name] as the picker gave it). */
@Serializable
data class StatementRoute(val uri: String, val name: String? = null)

/** Full-screen detail page for a person in Borrows (Owed to Me / I Owe). */
@Serializable
data class DebtPersonRoute(val personKey: String, val direction: String)

/** Full-screen bank loan statement page for a Loan. */
@Serializable
data class LoanDetailRoute(val loanId: String)

/** Full-screen Add / Edit Income page. */
@Serializable
data class IncomeEditRoute(val incomeId: String? = null)

/** Cloud Backup & Restore (Google Drive & OneDrive). */
@Serializable
data object CloudBackupRoute

/** API-based AI Financial Advisor (Gemini, Groq, OpenRouter free tiers + Custom). */
@Serializable
data class AiAdvisorRoute(val initialPrompt: String? = null)

/** Email Transactions (Gmail & Zoho Mail). */
@Serializable
data object EmailTransactionsRoute
