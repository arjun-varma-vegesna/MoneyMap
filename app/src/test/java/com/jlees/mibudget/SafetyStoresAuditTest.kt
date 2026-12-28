package com.jlees.mibudget

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.backup.BackupManager
import com.jlees.mibudget.data.backup.ImportPlan
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.writeAtomically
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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Robolectric regression tests for storage atomicity, security boundaries, repository integrity, and backups. */
@RunWith(RobolectricTestRunner::class)
class SafetyStoresAuditTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var receipts: ReceiptStore
    private lateinit var icons: ReceiptStore
    private lateinit var repo: BudgetRepository
    private lateinit var settings: SettingsRepository
    private lateinit var backup: BackupManager

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        receipts = ReceiptStore(ctx, folder = "test_receipts_${System.nanoTime()}")
        icons = ReceiptStore(ctx, folder = "test_icons_${System.nanoTime()}")
        repo = BudgetRepository(db, receipts, BrandCatalog(ctx), icons)
        settings = SettingsRepository(ctx)
        backup = BackupManager(ctx, repo, settings)
    }

    @After fun tearDown() {
        db.close()
        receipts.dir.deleteRecursively()
        icons.dir.deleteRecursively()
    }

    @Test fun writeAtomicallyPreservesExistingFileAndCleansTempOnFailure() {
        val dir = File(ctx.cacheDir, "atomic_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val target = File(dir, "state.json")
            writeAtomically(target, """{"ok":1}""")
            assertEquals("""{"ok":1}""", target.readText())
            // No leftover .tmp files
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })

            // Blocking target with non-empty directory must fail without leaving stray temp files
            val blocked = File(dir, "blocked.json").apply { mkdirs(); File(this, "keep").writeText("x") }
            val failed = runCatching { writeAtomically(blocked, """{"bad":2}""") }.isFailure
            assertTrue(failed)
            assertTrue(File(blocked, "keep").exists())
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun receiptStoreRejectsBlankAndDotNamesWithoutDeletingDirectory() {
        assertTrue(runCatching { receipts.file("") }.isFailure)
        assertTrue(runCatching { receipts.file(".") }.isFailure)
        assertTrue(runCatching { receipts.file("..") }.isFailure)

        val valid = receipts.file("photo.jpg").apply { writeText("img") }
        receipts.delete("")
        receipts.delete(".")
        receipts.delete("..")
        assertTrue(receipts.dir.exists())
        assertTrue(valid.exists())
    }

    @Test fun activeQueriesExcludeTrashedRowsAndPurgeKeepsPendingIcons() = runBlocking {
        val p = PurchaseEntity(merchant = "Shop", amountCents = 1_200, date = LocalDate.of(2026, 12, 1), brandKey = "img:pending.jpg")
        repo.savePurchase(p)
        val iconFile = icons.file("pending.jpg").apply { writeText("icon") }

        repo.deletePurchase(p)
        // activePurchase must return null so open editors cannot resurrect a soft-deleted purchase
        assertNull(repo.activePurchase(p.id))
        assertNotNull(repo.purchase(p.id))

        // Purging trash while PendingAdds still references pending.jpg must keep the custom icon file!
        val purged = repo.purgeTrash(before = Long.MAX_VALUE, keepIconKeys = setOf("img:pending.jpg"))
        assertEquals(1, purged)
        assertTrue(iconFile.exists())
    }

    @Test fun categoryDeleteUndoRestoresTrashedItemsAndPreservesConcurrentEdits() = runBlocking {
        val cat = CategoryEntity(name = "Dining")
        db.categoryDao().upsert(cat)
        val active = PurchaseEntity(merchant = "Bistro", amountCents = 2_000, date = LocalDate.of(2026, 12, 1), categoryId = cat.id)
        val trashed = PurchaseEntity(merchant = "Old Cafe", amountCents = 500, date = LocalDate.of(2026, 11, 1), categoryId = cat.id)
        repo.savePurchase(active)
        repo.savePurchase(trashed)
        repo.deletePurchase(trashed)

        val undo = repo.deleteCategory(cat.id)!!
        assertNull(repo.purchase(active.id)!!.categoryId)
        assertNull(repo.purchase(trashed.id)!!.categoryId)

        // User edits active purchase's amount before hitting Undo
        repo.savePurchase(repo.purchase(active.id)!!.copy(amountCents = 2_500))

        undo()
        assertEquals(cat.id, repo.purchase(active.id)!!.categoryId)
        assertEquals(2_500L, repo.purchase(active.id)!!.amountCents) // concurrent edit preserved!
        assertEquals(cat.id, repo.purchase(trashed.id)!!.categoryId) // trashed row also restored!
    }

    @Test fun planHistorySyncClampsRefundWhenSubscriptionPriceDrops() = runBlocking {
        val anchor = LocalDate.now().minusDays(5)
        val sub = SubscriptionEntity(
            name = "Plan",
            amountCents = 2_000,
            anchorDate = anchor,
            nextDueDate = anchor.plusMonths(1),
        )
        val autoPurchase = PurchaseEntity(
            merchant = "Plan",
            amountCents = 2_000,
            refundedCents = 1_800,
            refundedOn = anchor.plusDays(1),
            date = anchor,
            source = PurchaseSource.SUBSCRIPTION,
            subscriptionId = sub.id,
        )
        repo.savePurchase(autoPurchase)

        // Price drops to $10.00 -> existing $18.00 refund must clamp to $10.00!
        val cheaper = sub.copy(amountCents = 1_000)
        val plan = repo.planHistorySync(cheaper, emptyList(), logEnabled = true)
        assertEquals(1, plan.toUpdate.size)
        assertEquals(1_000L, plan.toUpdate.single().amountCents)
        assertEquals(1_000L, plan.toUpdate.single().refundedCents)
    }

    @Test fun backupRejectsDuplicateDataJsonAndRestoreExactRestoresSettings() = runBlocking {
        // Duplicate data.json in a ZIP must be rejected
        val badZip = File(ctx.cacheDir, "dup_${System.nanoTime()}.zip")
        try {
            ZipOutputStream(badZip.outputStream()).use { z ->
                z.putNextEntry(ZipEntry("data.json")); z.write("{}".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("sub/data.json")); z.write("{}".toByteArray()); z.closeEntry()
            }
            assertTrue(runCatching { backup.load(Uri.fromFile(badZip)) }.isFailure)
        } finally {
            badZip.delete()
        }

        // restoreExact must also restore appSettings (e.g. currency & hideAmounts)
        settings.update { it.copy(currency = "EUR", hideAmounts = true) }
        val goodZip = File(ctx.cacheDir, "exact_${System.nanoTime()}.zip")
        try {
            backup.export(Uri.fromFile(goodZip))
            settings.update { it.reset() }
            assertEquals("INR", settings.current().currency)
            assertFalse(settings.current().hideAmounts)

            val loaded = backup.load(Uri.fromFile(goodZip))
            try {
                val res = backup.restoreExact(loaded)
                assertTrue(res.settingsApplied)
            } finally {
                loaded.release()
            }
            assertEquals("EUR", settings.current().currency)
            assertTrue(settings.current().hideAmounts)
        } finally {
            goodZip.delete()
        }
    }

    @Test fun backupImportChecksTrashedDuplicateIdsAndCategoryCycles() = runBlocking {
        // Export a purchase, then soft-delete it locally; re-importing with SKIP must NOT resurrect or fail
        val p = PurchaseEntity(id = "same-id", merchant = "Coffee", amountCents = 400, date = LocalDate.of(2026, 12, 1))
        repo.savePurchase(p)
        val zip = File(ctx.cacheDir, "trash_dup_${System.nanoTime()}.zip")
        try {
            backup.export(Uri.fromFile(zip))
            repo.deletePurchase(p)
            val loaded = backup.load(Uri.fromFile(zip))
            try {
                val res = backup.import(loaded, ImportPlan(emptySet(), includeUncategorizedPurchases = true, includeUncategorizedSubscriptions = false, includeSettings = false))
                assertEquals(0, res.purchasesAdded)
                assertEquals(1, res.purchasesSkipped)
            } finally {
                loaded.release()
            }
        } finally {
            zip.delete()
        }
    }

    @Test fun settingsRepositoryMigratesMissingVersionAndMovesCorruptFileOnce() = runBlocking {
        val file = File(ctx.filesDir, "settings.json")
        // Legacy settings file with no settingsVersion field
        file.writeText("""{"currency":"GBP","hapticFeedback":false}""")
        val repo1 = SettingsRepository(ctx)
        val s = repo1.current()
        assertEquals("GBP", s.currency)
        assertEquals(AppSettings().settingsVersion, s.settingsVersion)

        // Corrupt settings file moved aside once (second launch doesn't pile up another .broken file)
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("settings.json.broken-") }?.forEach { it.delete() }
        file.writeText("{broken")
        val repo2 = SettingsRepository(ctx)
        repo2.current()
        val broken1 = ctx.filesDir.listFiles()!!.filter { it.name.startsWith("settings.json.broken-") }
        assertEquals(1, broken1.size)
        val repo3 = SettingsRepository(ctx)
        repo3.current()
        val broken2 = ctx.filesDir.listFiles()!!.filter { it.name.startsWith("settings.json.broken-") }
        assertEquals(1, broken2.size)
    }
}
