// What saving a subscription edit decides: splitting off a past period when the terms change, and listing the changes.
package com.jlees.mibudget.ui.subscriptions

import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.cycle
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.data.HistorySync
import com.jlees.mibudget.data.db.isLive
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.PriceField
import com.jlees.mibudget.domain.PriceMath
import java.time.LocalDate

/** The subscription editor's decisions on save, kept apart from the screen so they can be tested. */
object SubscriptionEditRules {
    /** A new status chosen: a trial gets an end date; stopping records when billing ended, nothing before it changes. */
    fun withStatus(f: SubscriptionForm, s: SubscriptionStatus, today: LocalDate): SubscriptionForm {
        val stopping = s == SubscriptionStatus.PAUSED || s == SubscriptionStatus.CANCELLED
        return f.copy(
            status = s,
            trialEndDate = when {
                s == SubscriptionStatus.TRIAL -> f.trialEndDate ?: f.nextDueDate
                // Switching a trial to Active before its end date means it isn't a trial after all.
                s == SubscriptionStatus.ACTIVE && f.trialEndDate?.isAfter(today) == true -> null
                else -> f.trialEndDate
            },
            endDate = if (stopping) (f.endDate ?: today) else null,
        )
    }

    /**
     * Resuming on [date]: the run that ended becomes a past period (at [savedAmount], the price it had), and the
     * subscription restarts on [date], at [totalText] if a new price was typed.
     */
    fun resumed(f: SubscriptionForm, date: LocalDate, totalText: String?, savedAmount: Long?): SubscriptionForm {
        val end = minOf(f.endDate ?: date.minusDays(1), date.minusDays(1))
        val closed = if (!f.anchorDate.isAfter(end)) {
            SubscriptionPeriodEntity(
                subscriptionId = f.id ?: "", startDate = f.anchorDate, endDate = end,
                amountCents = savedAmount ?: (f.amountCents ?: 0), cycleUnit = f.cycleUnit, cycleCount = f.cycleCount, label = "",
            )
        } else null
        return f.copy(
            periods = (f.periods + listOfNotNull(closed)).sortedBy { it.startDate },
            anchorDate = date, nextDueOverridden = false, status = SubscriptionStatus.ACTIVE, endDate = null,
            price = if (!totalText.isNullOrBlank()) PriceMath.edit(f.price, PriceField.TOTAL, totalText) else f.price,
        )
    }

    /**
     * Saving new terms (price or cycle) on a live subscription: the old terms become a past period ending the day
     * before the first payment that hasn't happened yet (or a later start date set by hand), and the subscription
     * starts again there. [before]: as it was saved; null for a new one (nothing to split).
     */
    fun splitForFuture(
        before: SubscriptionEntity?,
        entity: SubscriptionEntity,
        periods: List<SubscriptionPeriodEntity>,
        nextDueOverridden: Boolean,
        today: LocalDate,
    ): Pair<SubscriptionEntity, List<SubscriptionPeriodEntity>> {
        if (before == null) return entity to periods
        val termsChanged = before.amountCents != entity.amountCents || before.cycleUnit != entity.cycleUnit ||
            before.cycleCount != entity.cycleCount
        if (!termsChanged || !before.isLive) return entity to periods
        // New terms start at the first payment that hasn't happened yet (or a later start date the user set).
        val newStart = maxOf(before.nextDueDate, entity.anchorDate)
        val oldEnd = newStart.minusDays(1)
        if (before.anchorDate.isAfter(oldEnd)) return entity to periods
        val history = SubscriptionPeriodEntity(
            subscriptionId = entity.id, startDate = before.anchorDate, endDate = oldEnd,
            amountCents = before.amountCents, cycleUnit = before.cycleUnit, cycleCount = before.cycleCount,
        )
        val moved = entity.copy(
            anchorDate = newStart,
            nextDueDate = if (nextDueOverridden) entity.nextDueDate else entity.cycle.nextOnOrAfter(newStart, today),
        )
        return moved to (periods + history).sortedBy { it.startDate }
    }

    /** What saving an edit changes, listed for the "update past payments?" question. */
    fun describeChanges(old: SubscriptionEntity, new: SubscriptionEntity, plan: HistorySync, periodsChanged: Boolean): List<String> {
        val out = mutableListOf<String>()
        if (old.amountCents != new.amountCents) out += "Price: ${Money.format(old.amountCents)} → ${Money.format(new.amountCents)}"
        if (periodsChanged) out += "Price history changed"
        if (old.name != new.name) out += "Name: ${old.name} → ${new.name}"
        if (old.categoryId != new.categoryId) out += "Category changed"
        if (old.paymentMethod != new.paymentMethod || old.paymentMethodId != new.paymentMethodId) out += "Payment method changed"
        if (old.brandKey != new.brandKey) out += "Icon changed"
        if (old.anchorDate != new.anchorDate || old.cycleUnit != new.cycleUnit || old.cycleCount != new.cycleCount) {
            out += "Billing schedule changed"
        }
        if (old.autoLog != new.autoLog || old.status != new.status || old.trialEndDate != new.trialEndDate) out += "Status / logging changed"
        if (plan.toUpdate.isNotEmpty()) out += "• ${com.jlees.mibudget.domain.plural(plan.toUpdate.size, "logged payment")} will be updated"
        if (plan.toAdd.isNotEmpty()) out += "• ${com.jlees.mibudget.domain.plural(plan.toAdd.size, "past payment")} will be added"
        if (plan.toRemove.isNotEmpty()) out += "• ${com.jlees.mibudget.domain.plural(plan.toRemove.size, "payment")} on dates that are no longer billing dates will be removed"
        return out
    }
}
