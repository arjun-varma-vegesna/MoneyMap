package com.jlees.mibudget.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.BudgetPeriod
import com.jlees.mibudget.domain.CycleUnit
import java.time.LocalDate
import java.util.UUID

/*
 * IDs are UUID strings rather than auto-increment ints. That's deliberate: exports from
 * one device can be merged into another without ID collisions, and the same record can
 * be recognised on re-import (skip / replace instead of duplicating).
 */

fun newId(): String = UUID.randomUUID().toString()

/**
 * A category is a folder. It can contain sub-categories (parentId) and can optionally
 * carry a budget. A parent's budget counts spending in all of its descendants.
 */
@Entity(tableName = "categories", indices = [Index("parentId")])
data class CategoryEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val parentId: String? = null,
    /** Key into CategoryIcons (Material symbol name). */
    val icon: String = "folder",
    /** ARGB color. */
    val color: Int = 0xFF6750A4.toInt(),
    /** Null = no budget for this category. */
    val budgetCents: Long? = null,
    val budgetPeriod: BudgetPeriod = BudgetPeriod.MONTHLY,
    val sortOrder: Int = 0,
    /** Stable key for built-in defaults ("groceries"), used to offer re-adding them. */
    val templateKey: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) : java.io.Serializable

/** How a purchase was added. Room keeps the name: new ones read as an older app's fallback only through backups (enumOr). */
enum class PurchaseSource { MANUAL, SCAN, SUBSCRIPTION, IMPORT, SMS, STATEMENT }

@Entity(
    tableName = "purchases",
    indices = [Index("categoryId"), Index("date"), Index("subscriptionId")],
)
data class PurchaseEntity(
    @PrimaryKey val id: String = newId(),
    val merchant: String,
    /** Positive = money spent. Negative = refund / return. */
    val amountCents: Long,
    val date: LocalDate,
    val categoryId: String? = null,
    val note: String = "",
    /** Display name snapshot of the payment method (kept for exports / older data). */
    val paymentMethod: String = "",
    /** The saved payment method (see PaymentMethodEntity). (DB v5) */
    val paymentMethodId: String? = null,
    /**
     * Icon override. null = auto-detect from merchant name, "" = never show a brand
     * (use the category icon), otherwise a brand id from the brand catalog.
     */
    val brandKey: String? = null,
    /** File name inside filesDir/receipts. */
    val receiptFile: String? = null,
    val source: PurchaseSource = PurchaseSource.MANUAL,
    val subscriptionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** How much of [amountCents] came back (DB v7). The purchase stays in history; only the rest counts as spent. */
    val refundedCents: Long = 0,
    /** When it was refunded (DB v7). */
    val refundedOn: LocalDate? = null,
    /** In Recently Deleted since then (epoch ms), or null (DB v7). Purged for good after Settings › Recently Deleted's keep period. */
    val deletedAt: Long? = null,
)

/** What actually counts as spent: the amount less anything refunded. Budgets, charts and totals use this. */
val PurchaseEntity.spentCents: Long get() = amountCents - refundedCents
val PurchaseEntity.isRefunded: Boolean get() = refundedCents != 0L
val PurchaseEntity.fullyRefunded: Boolean get() = amountCents > 0L && refundedCents >= amountCents

enum class SubscriptionStatus(val label: String) { ACTIVE("Active"), TRIAL("Free trial"), PAUSED("Paused"), CANCELLED("Cancelled") }

@Entity(tableName = "subscriptions", indices = [Index("categoryId")])
data class SubscriptionEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val amountCents: Long,
    val cycleUnit: CycleUnit = CycleUnit.MONTH,
    val cycleCount: Int = 1,
    /** Billing anchor (first charge). Future dates are computed from this to keep month-ends stable. */
    val anchorDate: LocalDate,
    val nextDueDate: LocalDate,
    val categoryId: String? = null,
    val brandKey: String? = null,
    val status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
    /** Automatically create a purchase every time a billing date passes. */
    val autoLog: Boolean = true,
    /** End of a free trial (status TRIAL) — shown as a warning before it converts. */
    val trialEndDate: LocalDate? = null,
    val paymentMethod: String = "",
    val note: String = "",
    val receiptFile: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Renewal reminder lead time in days. null = use the app default, negative = no reminders. (DB v2) */
    val reminderDays: Int? = null,
    /** Base / advertised price (e.g. 19.99). null = only the total is known. (DB v3) */
    val listPriceCents: Long? = null,
    /** Legacy (v3): a tax percentage. Superseded by [feesCents]; kept only so old databases still match. */
    val taxRatePercent: Double? = null,
    /** Fees & taxes added on top of the base price, in cents (amountCents = listPriceCents + feesCents). (DB v4) */
    val feesCents: Long? = null,
    /** The saved payment method (see PaymentMethodEntity). (DB v5) */
    val paymentMethodId: String? = null,
    /** When a paused/cancelled subscription stopped billing (inclusive last day). (DB v6) */
    val endDate: LocalDate? = null,
    /** In Recently Deleted since then (epoch ms), or null (DB v7). */
    val deletedAt: Long? = null,
)

/**
 * An earlier stretch of a subscription's history with its own price / cycle — e.g. a student
 * discount from Feb to Jun before the full price kicked in, or the run before a cancellation.
 * The subscription row itself always describes the *current* period (from its anchorDate on).
 */
@Entity(tableName = "subscription_periods", indices = [Index("subscriptionId")])
data class SubscriptionPeriodEntity(
    @PrimaryKey val id: String = newId(),
    val subscriptionId: String,
    /** First billing date of this period (later billing dates step from here). */
    val startDate: LocalDate,
    /** Last day of this period, inclusive. */
    val endDate: LocalDate,
    /** Total charged per billing in this period. */
    val amountCents: Long,
    val cycleUnit: CycleUnit = CycleUnit.MONTH,
    val cycleCount: Int = 1,
    /** Optional note, e.g. "Student plan". */
    val label: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) : java.io.Serializable

val SubscriptionPeriodEntity.cycle: BillingCycle get() = BillingCycle(cycleUnit, cycleCount.coerceAtLeast(1))

/**
 * A card, bank account or wallet you pay with — managed in Settings so names are never mistyped.
 * [icon] is "brand:<brandId>", "generic:<key>" or "image:<file>" (a picture you chose, in filesDir/icons).
 */
@Entity(tableName = "payment_methods")
data class PaymentMethodEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val icon: String = "generic:card",
    /** Optional last 4 digits, shown as ••1234 to tell cards apart. */
    val last4: String? = null,
    val sortOrder: Int = 0,
    /** Hidden from pickers but kept so old purchases still show it. */
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Optional monthly spend limit in minor units (cents); highlighted red when exceeded. */
    val monthlyLimitCents: Long? = null,
) : java.io.Serializable

val PaymentMethodEntity.displayName: String
    get() = if (last4.isNullOrBlank()) name else "$name ••$last4"

// Kept as extensions (not members) so Room doesn't try to map them to columns.
val SubscriptionEntity.cycle: BillingCycle get() = BillingCycle(cycleUnit, cycleCount.coerceAtLeast(1))
val SubscriptionEntity.monthlyCents: Long get() = cycle.monthlyCost(amountCents)
val SubscriptionEntity.yearlyCents: Long get() = cycle.yearlyCost(amountCents)
val SubscriptionEntity.isLive: Boolean get() = status == SubscriptionStatus.ACTIVE || status == SubscriptionStatus.TRIAL

// ---------- Income (DB v8 — strictly separate from Spends and Borrows/Lends) ----------

enum class IncomeCategory(val label: String) {
    SALARY("Salary"),
    FREELANCE("Freelance"),
    BUSINESS("Business"),
    BONUS("Bonus"),
    INVESTMENT("Investment"),
    RENTAL("Rental"),
    GIFT("Gift"),
    OTHER("Other"),
}

enum class IncomeFrequency(val label: String, val perMonth: Double) {
    ONE_TIME("One-time", 0.0),
    WEEKLY("Weekly", 52.0 / 12.0),
    BIWEEKLY("Biweekly", 26.0 / 12.0),
    MONTHLY("Monthly", 1.0),
    YEARLY("Yearly", 1.0 / 12.0),
}

/** A salary or other income entry (DB v8). Never mixed into Purchases / Spends or Budgets. */
@Entity(tableName = "incomes", indices = [Index("date")])
data class IncomeEntity(
    @PrimaryKey val id: String = newId(),
    val title: String,
    /** Always positive, in minor units (cents). */
    val amountCents: Long,
    val date: LocalDate,
    val category: IncomeCategory = IncomeCategory.SALARY,
    val frequency: IncomeFrequency = IncomeFrequency.ONE_TIME,
    val paymentMethod: String = "",
    val paymentMethodId: String? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Optional user-defined income type name (e.g. "Dividends", "YouTube"). */
    @ColumnInfo(defaultValue = "")
    val customCategory: String = "",
)

val IncomeEntity.typeLabel: String get() = customCategory.trim().ifEmpty { category.label }

// ---------- Borrows / Lends (DB v8 — strictly separate from Spends and Income) ----------

enum class DebtDirection(val label: String) {
    /** Someone owes me (I lent money / paid for them). */
    OWED_TO_ME("Owed to Me"),
    /** I need to give someone (I borrowed money / owe them). */
    I_OWE("I Owe"),
}

enum class DebtReason(val label: String) {
    FOOD("Food & Dining"),
    RENT_BILLS("Rent & Bills"),
    TRAVEL("Travel"),
    SHOPPING("Shopping"),
    SPLIT_BILL("Split Bill"),
    LOAN("Personal Loan"),
    EMERGENCY("Emergency"),
    FAMILY("Family"),
    GIFT("Gift"),
    OTHER("Other"),
}

/**
 * Money lent to someone ([DebtDirection.OWED_TO_ME]) or borrowed from someone ([DebtDirection.I_OWE]).
 * Clearing part or all of the amount increments [settledCents] (backed by [DebtSettlementEntity] history),
 * so [remainingCents] always reflects `amountCents - settledCents`. Never mixed into Spends or Income.
 */
@Entity(
    tableName = "debts",
    indices = [Index("direction"), Index("personName"), Index("date")],
)
data class DebtEntity(
    @PrimaryKey val id: String = newId(),
    val personName: String,
    val direction: DebtDirection,
    /** Original total amount in minor units (cents), always > 0. */
    val amountCents: Long,
    /** Total amount cleared/paid back so far in cents (clamped in 0..amountCents). */
    val settledCents: Long = 0L,
    val reason: DebtReason = DebtReason.OTHER,
    /** Optional specific reason text (e.g. "Goa trip hotel"). */
    val customReason: String = "",
    val date: LocalDate,
    val dueDate: LocalDate? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

val DebtEntity.remainingCents: Long get() = (amountCents - settledCents).coerceAtLeast(0L)
val DebtEntity.isSettled: Boolean get() = amountCents > 0L && settledCents >= amountCents
val DebtEntity.reasonLabel: String get() = customReason.trim().ifEmpty { reason.label }

/** One partial or full clearance payment (principal or interest) recorded against a [DebtEntity] (DB v8/v9). */
@Entity(
    tableName = "debt_settlements",
    indices = [Index("debtId"), Index("date")],
)
data class DebtSettlementEntity(
    @PrimaryKey val id: String = newId(),
    val debtId: String,
    /** Amount cleared in this payment, in cents (> 0). */
    val amountCents: Long,
    val date: LocalDate,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** True when this payment is an interest payment (deducted from person's balance without altering principal cleared). */
    @ColumnInfo(defaultValue = "0")
    val isInterest: Boolean = false,
)

/** Monthly interest rule configured per person in Borrows/Lends (DB v9). */
enum class DebtInterestType(val label: String) {
    NONE("No Interest"),
    FIXED("Fixed / Month"),
    PERCENT("% / Month"),
}

@Entity(
    tableName = "debt_person_interest",
    indices = [Index("direction")],
)
data class DebtPersonInterestEntity(
    /** Composite key: "${personKey}|${direction.name}". */
    @PrimaryKey val id: String,
    val personKey: String,
    val personName: String,
    val direction: DebtDirection,
    val interestType: DebtInterestType = DebtInterestType.NONE,
    /** For FIXED: minor units (cents) added per month. For PERCENT: basis points (e.g. 250 = 2.50% per month). */
    val interestValue: Long = 0L,
    /** Date from which monthly interest starts accruing. */
    val startDate: LocalDate = LocalDate.now(),
    val updatedAt: Long = System.currentTimeMillis(),
)

// ---------- Loans (DB v9 — bank-style EMI & remaining principal amortization) ----------

@Entity(
    tableName = "loans",
    indices = [Index("paymentDate")],
)
data class LoanEntity(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val lender: String = "",
    /** Original loan principal in minor units (cents). */
    val principalCents: Long,
    /** Annual interest rate percentage (e.g. 8.5 for 8.5% p.a.). */
    val annualInterestRatePercent: Double,
    val termYears: Int,
    val termMonths: Int,
    /** Monthly EMI amount in minor units (cents). */
    val emiCents: Long,
    /** First EMI / monthly payment date (its day of month sets the recurring due day). */
    val paymentDate: LocalDate,
    /** Number of EMI months already cleared/paid. */
    val monthsCleared: Int = 0,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

val LoanEntity.totalTermMonths: Int get() = (termYears.coerceAtLeast(0) * 12 + termMonths.coerceAtLeast(0)).coerceAtLeast(1)
