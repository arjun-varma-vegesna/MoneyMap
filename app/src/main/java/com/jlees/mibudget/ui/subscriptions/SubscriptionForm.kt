// A subscription being added or edited: the form, and how it turns into what's saved and what's kept for Resume.
package com.jlees.mibudget.ui.subscriptions

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.PriceField
import com.jlees.mibudget.domain.PriceInputs
import kotlinx.coroutines.flow.map
import java.time.LocalDate

data class SubscriptionForm(
    val id: String? = null,
    val name: String = "",
    /** Base price + fees & taxes = total charged; editing any two fills in the third. */
    val price: PriceInputs = PriceInputs(),
    val cycleUnit: CycleUnit = CycleUnit.MONTH,
    val cycleCount: Int = 1,
    /** First (or any known) billing date; future dates are computed from it. */
    val anchorDate: LocalDate = LocalDate.now(),
    val nextDueDate: LocalDate = LocalDate.now(),
    /**
     * false (default) = next payment is calculated from the start date + billing cycle.
     * true = the user turned auto-calculation off and picks the date by hand.
     */
    val nextDueOverridden: Boolean = false,
    val categoryId: String? = null,
    val categoryTouched: Boolean = false,
    val suggestedCategoryId: String? = null,
    val brandKey: String? = null,
    val status: SubscriptionStatus = SubscriptionStatus.ACTIVE,
    val autoLog: Boolean = true,
    val trialEndDate: LocalDate? = null,
    val paymentMethod: String = "",
    val paymentMethodId: String? = null,
    val note: String = "",
    val receiptFile: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val fromScan: Boolean = false,
    val scanText: String? = null,
    /** null = app default, negative = off, else days before. */
    val reminderDays: Int? = null,
    /** Last billing day when paused/cancelled (null while live). */
    val endDate: LocalDate? = null,
    /** Earlier price / cycle periods (e.g. a student discount), oldest first. */
    val periods: List<SubscriptionPeriodEntity> = emptyList(),
) {
    /** What gets logged each billing date: the total charged. */
    val amountCents: Long? get() = price.totalCents
    val cycle: BillingCycle get() = BillingCycle(cycleUnit, cycleCount.coerceAtLeast(1))
    val canSave: Boolean get() = name.isNotBlank() && (amountCents ?: 0) > 0
}

data class PaymentHistory(val count: Int, val total: Long, val recent: List<PurchaseEntity>)

/** The fields you fill in (the next payment date only when set by hand; it's calculated otherwise). */
internal fun SubscriptionForm.userData() = listOf(
    name.trim(), price.base.trim(), price.fees.trim(), price.total.trim(), cycleUnit, cycleCount, anchorDate,
    nextDueOverridden, if (nextDueOverridden) nextDueDate else null, categoryId, brandKey, status, autoLog,
    trialEndDate, paymentMethodId, paymentMethod.trim(), note.trim(), receiptFile, reminderDays, periods,
)

internal fun SubscriptionForm.toPending() = com.jlees.mibudget.data.PendingSubscription(
    name = name, base = price.base, fees = price.fees, total = price.total, lastEdited = price.lastEdited?.name,
    cycleUnit = cycleUnit.name, cycleCount = cycleCount, anchorDate = anchorDate.toString(), nextDueDate = nextDueDate.toString(),
    nextDueOverridden = nextDueOverridden, categoryId = categoryId, categoryTouched = categoryTouched, brandKey = brandKey,
    status = status.name, autoLog = autoLog, trialEndDate = trialEndDate?.toString(), paymentMethod = paymentMethod,
    paymentMethodId = paymentMethodId, note = note, receiptFile = receiptFile, fromScan = fromScan, scanText = scanText,
    reminderDays = reminderDays,
    periods = periods.map {
        com.jlees.mibudget.data.PendingPeriod(it.startDate.toString(), it.endDate.toString(), it.amountCents, it.cycleUnit.name, it.cycleCount, it.label)
    },
)

internal fun com.jlees.mibudget.data.PendingSubscription.toForm(): SubscriptionForm {
    val today = LocalDate.now()
    return SubscriptionForm(
        name = name,
        price = PriceInputs(base, fees, total, com.jlees.mibudget.domain.PriceField.entries.firstOrNull { it.name == lastEdited }),
        cycleUnit = com.jlees.mibudget.data.enumOr(cycleUnit, CycleUnit.MONTH), cycleCount = cycleCount,
        anchorDate = com.jlees.mibudget.data.isoDate(anchorDate) ?: today, nextDueDate = com.jlees.mibudget.data.isoDate(nextDueDate) ?: today, nextDueOverridden = nextDueOverridden,
        categoryId = categoryId, categoryTouched = categoryTouched, brandKey = brandKey,
        status = com.jlees.mibudget.data.enumOr(status, SubscriptionStatus.ACTIVE),
        autoLog = autoLog, trialEndDate = com.jlees.mibudget.data.isoDate(trialEndDate), paymentMethod = paymentMethod, paymentMethodId = paymentMethodId,
        note = note, receiptFile = receiptFile, fromScan = fromScan, scanText = scanText, reminderDays = reminderDays,
        periods = periods.map {
            SubscriptionPeriodEntity(
                subscriptionId = "", startDate = com.jlees.mibudget.data.isoDate(it.startDate) ?: today, endDate = com.jlees.mibudget.data.isoDate(it.endDate) ?: today,
                amountCents = it.amountCents, cycleUnit = com.jlees.mibudget.data.enumOr(it.cycleUnit, CycleUnit.MONTH), cycleCount = it.cycleCount, label = it.label,
            )
        },
    )
}

/** The subscription this form saves ([methods]: the saved payment methods, for the chosen one's name). */
internal fun SubscriptionForm.toEntity(methods: List<PaymentMethodEntity>): SubscriptionEntity {
    val f = this
    val base = SubscriptionEntity(
        name = f.name.trim(), amountCents = f.amountCents ?: 0, cycleUnit = f.cycleUnit, cycleCount = f.cycleCount,
        anchorDate = f.anchorDate, nextDueDate = f.nextDueDate, categoryId = f.categoryId, brandKey = f.brandKey,
        status = f.status, autoLog = f.autoLog, trialEndDate = f.trialEndDate,
        paymentMethod = f.paymentMethodId?.let { id -> methods.firstOrNull { it.id == id }?.displayName } ?: f.paymentMethod.trim(),
        paymentMethodId = f.paymentMethodId,
        note = f.note.trim(), receiptFile = f.receiptFile, createdAt = f.createdAt, reminderDays = f.reminderDays,
        endDate = if (f.status == SubscriptionStatus.PAUSED || f.status == SubscriptionStatus.CANCELLED) f.endDate else null,
        listPriceCents = f.price.baseCents,
        feesCents = f.price.feesCents,
        taxRatePercent = null,
    )
    return if (f.id != null) base.copy(id = f.id) else base
}
