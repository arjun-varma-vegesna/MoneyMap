package com.jlees.mibudget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.icons.BrandCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

/** The only places mi. Budget deletes things for good: purging Recently Deleted, all or one at a time. */
@RunWith(RobolectricTestRunner::class)
class RecentlyDeletedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: BudgetRepository

    private val day = 86_400_000L
    private val now = System.currentTimeMillis()
    private fun purchase(name: String, deletedDaysAgo: Int? = null, photo: String? = null) = PurchaseEntity(
        merchant = name, amountCents = 500, date = LocalDate.of(2026, 11, 1), receiptFile = photo,
        deletedAt = deletedDaysAgo?.let { now - it * day },
    )
    private fun photo(name: String) = File(repo.receipts.dir, name).apply { writeText("picture") }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BudgetRepository(db, ReceiptStore(ctx), BrandCatalog(ctx), ReceiptStore(ctx, folder = "icons"))
    }

    @After fun tearDown() = db.close()

    @Test fun onlyWhatsBeenThereLongerThanTheCutoffGoes() = runBlocking {
        val live = purchase("Live")
        val old = purchase("Old", deletedDaysAgo = 10)
        val recent = purchase("Recent", deletedDaysAgo = 1)
        db.purchaseDao().upsertAll(listOf(live, old, recent))
        val cutoff = now - 7 * day

        assertEquals(1, repo.trashCountBefore(cutoff))
        assertEquals(1, repo.purgeTrash(cutoff))
        assertNull(db.purchaseDao().get(old.id))
        assertNotNull(db.purchaseDao().get(recent.id)!!.deletedAt) // still waiting in Recently Deleted
        assertNull(db.purchaseDao().get(live.id)!!.deletedAt) // never touched
        assertEquals(0, repo.purgeTrash(cutoff)) // nothing left to go
    }

    @Test fun aPhotoSomethingElseStillUsesIsKept() = runBlocking {
        val shared = photo("shared.webp")
        val own = photo("own.webp")
        db.purchaseDao().upsertAll(listOf(
            purchase("Live", photo = "shared.webp"),
            purchase("Gone A", deletedDaysAgo = 40, photo = "shared.webp"),
            purchase("Gone B", deletedDaysAgo = 40, photo = "own.webp"),
        ))
        assertEquals(2, repo.purgeTrash(now))
        assertTrue(shared.exists())
        assertFalse(own.exists())
    }

    @Test fun deleteForeverOnlyDeletesWhatsInRecentlyDeleted() = runBlocking {
        val live = purchase("Live", photo = "live.webp").also { photo("live.webp") }
        val trashed = purchase("Trashed", deletedDaysAgo = 2)
        val sub = SubscriptionEntity(name = "Music", amountCents = 999, anchorDate = LocalDate.of(2026, 1, 1), nextDueDate = LocalDate.of(2026, 12, 1), deletedAt = now - day)
        db.purchaseDao().upsertAll(listOf(live, trashed))
        db.subscriptionDao().upsert(sub)
        db.subscriptionPeriodDao().upsertAll(listOf(SubscriptionPeriodEntity(subscriptionId = sub.id, startDate = LocalDate.of(2025, 1, 1), endDate = LocalDate.of(2025, 12, 31), amountCents = 799)))

        repo.purgeOne(purchaseId = live.id) // not deleted: Delete Forever does nothing to it
        assertNotNull(db.purchaseDao().get(live.id))
        assertTrue(File(repo.receipts.dir, "live.webp").exists())

        repo.purgeOne(purchaseId = trashed.id)
        repo.purgeOne(subscriptionId = sub.id)
        assertNull(db.purchaseDao().get(trashed.id))
        assertNull(db.subscriptionDao().get(sub.id))
        assertTrue(db.subscriptionPeriodDao().getFor(sub.id).isEmpty()) // its price history goes with it
    }
}
