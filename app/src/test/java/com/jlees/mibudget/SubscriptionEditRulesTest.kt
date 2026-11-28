package com.jlees.mibudget

import com.jlees.mibudget.data.HistorySync
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.PriceInputs
import com.jlees.mibudget.ui.subscriptions.SubscriptionEditRules
import com.jlees.mibudget.ui.subscriptions.SubscriptionForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SubscriptionEditRulesTest {
    private val today = LocalDate.of(2026, 11, 27)
    private val saved = SubscriptionEntity(
        name = "Music", amountCents = 999, anchorDate = LocalDate.of(2026, 1, 10), nextDueDate = LocalDate.of(2026, 12, 10),
    )

    @Test fun newTermsSplitOffThePastAtTheNextPayment() {
        val edited = saved.copy(amountCents = 1_199)
        val (moved, periods) = SubscriptionEditRules.splitForFuture(saved, edited, emptyList(), nextDueOverridden = false, today = today)
        assertEquals(LocalDate.of(2026, 12, 10), moved.anchorDate)
        val past = periods.single()
        assertEquals(LocalDate.of(2026, 1, 10), past.startDate)
        assertEquals(LocalDate.of(2026, 12, 9), past.endDate)
        assertEquals(999, past.amountCents)
    }

    @Test fun nothingSplitsWithoutNewTermsOrForANewOne() {
        val renamed = saved.copy(name = "Music+")
        assertEquals(renamed to emptyList<Any>(), SubscriptionEditRules.splitForFuture(saved, renamed, emptyList(), false, today))
        assertEquals(saved to emptyList<Any>(), SubscriptionEditRules.splitForFuture(null, saved, emptyList(), false, today))
    }

    @Test fun stoppingRecordsWhenBillingEnded() {
        val f = SubscriptionForm(status = SubscriptionStatus.ACTIVE)
        assertEquals(today, SubscriptionEditRules.withStatus(f, SubscriptionStatus.PAUSED, today).endDate)
        val trial = SubscriptionEditRules.withStatus(f.copy(nextDueDate = today.plusDays(7)), SubscriptionStatus.TRIAL, today)
        assertEquals(today.plusDays(7), trial.trialEndDate)
        // a trial switched to Active before it ends wasn't a trial
        assertNull(SubscriptionEditRules.withStatus(trial, SubscriptionStatus.ACTIVE, today).trialEndDate)
    }

    @Test fun resumingClosesTheRunThatEnded() {
        val paused = SubscriptionForm(
            price = PriceInputs(total = "9.99"), cycleUnit = CycleUnit.MONTH, anchorDate = LocalDate.of(2026, 1, 10),
            status = SubscriptionStatus.PAUSED, endDate = LocalDate.of(2026, 6, 30),
        )
        val back = SubscriptionEditRules.resumed(paused, LocalDate.of(2026, 12, 15), totalText = "12.99", savedAmount = 999)
        assertEquals(SubscriptionStatus.ACTIVE, back.status)
        assertEquals(LocalDate.of(2026, 12, 15), back.anchorDate)
        assertNull(back.endDate)
        val run = back.periods.single()
        assertEquals(LocalDate.of(2026, 1, 10) to LocalDate.of(2026, 6, 30), run.startDate to run.endDate)
        assertEquals(999, run.amountCents)
        assertEquals(1_299L, back.amountCents)
    }

    @Test fun changesAreListed() {
        val out = SubscriptionEditRules.describeChanges(saved, saved.copy(amountCents = 1_199, name = "Tunes"), HistorySync(emptyList(), emptyList(), emptyList()), periodsChanged = true)
        assertTrue(out.any { it.startsWith("Price:") })
        assertTrue("Price history changed" in out)
        assertTrue("Name: Music → Tunes" in out)
    }
}
