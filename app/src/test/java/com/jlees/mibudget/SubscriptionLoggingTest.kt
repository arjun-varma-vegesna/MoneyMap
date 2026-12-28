package com.jlees.mibudget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.AUTO_NOTE
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.icons.BrandCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * The payments mi. Budget writes by itself: auto-logging a subscription's billing dates, and bringing its logged payments
 * in line when it's edited. Against a real (in-memory) database.
 */
@RunWith(RobolectricTestRunner::class)
class SubscriptionLoggingTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: BudgetRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BudgetRepository(db, ReceiptStore(ctx), BrandCatalog(ctx), ReceiptStore(ctx, folder = "icons"))
    }

    @After fun tearDown() = db.close()

    private val today = LocalDate.of(2026, 3, 20)
    private fun monthly(status: SubscriptionStatus = SubscriptionStatus.ACTIVE, autoLog: Boolean = true, trialEnd: LocalDate? = null) = SubscriptionEntity(
        name = "Music", amountCents = 999, anchorDate = LocalDate.of(2026, 1, 5), nextDueDate = LocalDate.of(2026, 1, 5),
        status = status, autoLog = autoLog, trialEndDate = trialEnd,
    )

    @Test fun eachPassedBillingDateIsLoggedOnce() = runBlocking {
        val sub = monthly()
        db.subscriptionDao().upsert(sub)
        assertEquals(3, repo.processDueSubscriptions(today))
        assertEquals(0, repo.processDueSubscriptions(today)) // running again adds nothing
        val logged = db.purchaseDao().getAll().filter { it.subscriptionId == sub.id }
        assertEquals(listOf(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 2, 5), LocalDate.of(2026, 3, 5)), logged.map { it.date }.sorted())
        assertTrue(logged.all { it.amountCents == 999L && it.source == PurchaseSource.SUBSCRIPTION })
        assertEquals(LocalDate.of(2026, 4, 5), db.subscriptionDao().get(sub.id)!!.nextDueDate)
    }

    @Test fun nothingIsChargedDuringAFreeTrial() = runBlocking {
        val sub = monthly(SubscriptionStatus.TRIAL, trialEnd = LocalDate.of(2026, 4, 1))
        db.subscriptionDao().upsert(sub)
        assertEquals(0, repo.processDueSubscriptions(today))
        // the first charge is when the trial ends
        assertEquals(LocalDate.of(2026, 4, 1), db.subscriptionDao().get(sub.id)!!.nextDueDate)
    }

    @Test fun autoLogOffLogsNothingButKeepsTheNextDateCurrent() = runBlocking {
        val sub = monthly(autoLog = false)
        db.subscriptionDao().upsert(sub)
        assertEquals(0, repo.processDueSubscriptions(today))
        assertEquals(LocalDate.of(2026, 4, 5), db.subscriptionDao().get(sub.id)!!.nextDueDate)
    }

    @Test fun savingWithHistoryBackfillsAndDropsOffScheduleAutoPayments() = runBlocking {
        // dates are worked out against today here, so the start is three months back on the 1st
        val start = LocalDate.now().minusMonths(3).withDayOfMonth(1)
        val sub = SubscriptionEntity(name = "Gym", amountCents = 2_500, anchorDate = start, nextDueDate = start)
        db.subscriptionDao().upsert(sub)
        val offSchedule = PurchaseEntity(merchant = "Gym", amountCents = 2_500, date = start.plusDays(10), source = PurchaseSource.SUBSCRIPTION, subscriptionId = sub.id, note = AUTO_NOTE)
        val manual = PurchaseEntity(merchant = "Gym extra", amountCents = 700, date = start.plusDays(12), source = PurchaseSource.MANUAL, subscriptionId = sub.id)
        db.purchaseDao().upsertAll(listOf(offSchedule, manual))

        repo.saveSubscriptionWithHistory(sub, emptyList(), syncHistory = true)

        val linked = db.purchaseDao().getAll().filter { it.subscriptionId == sub.id }
        val auto = linked.filter { it.source == PurchaseSource.SUBSCRIPTION }.map { it.date }.sorted()
        assertEquals((0L..3L).map { start.plusMonths(it) }, auto) // one on every billing date, the stray one gone
        assertTrue(linked.any { it.id == manual.id }) // what you logged yourself is never touched
    }

    @Test fun savingWithoutHistoryLeavesPastPaymentsAlone() = runBlocking {
        val start = LocalDate.now().minusMonths(2).withDayOfMonth(1)
        val sub = SubscriptionEntity(name = "News", amountCents = 400, anchorDate = start, nextDueDate = start)
        db.subscriptionDao().upsert(sub)
        repo.saveSubscriptionWithHistory(sub.copy(amountCents = 600), emptyList(), syncHistory = false)
        assertTrue(db.purchaseDao().getAll().none { it.subscriptionId == sub.id })
        assertEquals(600L, db.subscriptionDao().get(sub.id)!!.amountCents)
    }
}
