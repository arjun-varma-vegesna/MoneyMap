package com.jlees.mibudget

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.backup.BackupManager
import com.jlees.mibudget.data.backup.ImportPlan
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.icons.BrandCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Backups end to end: export, wipe, restore, against a real (in-memory) database. */
@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var backup: BackupManager
    private lateinit var settings: SettingsRepository

    private val food = CategoryEntity(name = "Food")
    private val coffee = CategoryEntity(name = "Coffee", parentId = food.id)
    private val travel = CategoryEntity(name = "Travel")
    private val card = PaymentMethodEntity(name = "Visa", last4 = "4242")
    private val latte = PurchaseEntity(merchant = "Cafe", amountCents = 450, date = LocalDate.of(2026, 11, 1), categoryId = coffee.id, paymentMethodId = card.id)
    private val train = PurchaseEntity(merchant = "Rail", amountCents = 2_000, date = LocalDate.of(2026, 11, 2), categoryId = travel.id)
    private val loose = PurchaseEntity(merchant = "Corner shop", amountCents = 300, date = LocalDate.of(2026, 11, 3))
    private val music = SubscriptionEntity(name = "Music", amountCents = 1_099, anchorDate = LocalDate.of(2026, 1, 5), nextDueDate = LocalDate.of(2026, 12, 5), categoryId = food.id)

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = BudgetRepository(db, ReceiptStore(ctx), BrandCatalog(ctx), ReceiptStore(ctx, folder = "icons"))
        settings = SettingsRepository(ctx)
        backup = BackupManager(ctx, repo, settings)
        db.categoryDao().upsertAll(listOf(food, coffee, travel))
        db.paymentMethodDao().upsert(card)
        db.purchaseDao().upsertAll(listOf(latte, train, loose))
        db.subscriptionDao().upsertAll(listOf(music))
    }

    @After fun tearDown() = db.close()

    private fun exportToFile(): Uri = runBlocking {
        val f = File(ctx.cacheDir, "test.mibudgetdata").apply { delete() }
        backup.export(Uri.fromFile(f))
        Uri.fromFile(f)
    }

    private fun wipe() = db.clearAllTables()

    private fun everything(ids: Set<String>) = ImportPlan(
        categoryIds = ids, includeUncategorizedPurchases = true, includeUncategorizedSubscriptions = true, includeSettings = false,
    )

    @Test fun aWholeBackupComesBackAsItWas() = runBlocking {
        val uri = exportToFile()
        wipe()
        val loaded = backup.load(uri)
        val r = backup.import(loaded, everything(loaded.categoryTree.byId.keys))
        loaded.release()

        assertEquals(3, r.categoriesAdded)
        assertEquals(3, r.purchasesAdded)
        assertEquals(1, r.subscriptionsAdded)
        val cats = db.categoryDao().getAll().associateBy { it.name }
        assertEquals(cats.getValue("Food").id, cats.getValue("Coffee").parentId) // the tree survives, however ids map
        val back = db.purchaseDao().getAll().associateBy { it.merchant }
        assertEquals(cats.getValue("Coffee").id, back.getValue("Cafe").categoryId)
        assertEquals("Visa", db.paymentMethodDao().get(back.getValue("Cafe").paymentMethodId!!)!!.name)
        assertEquals(null, back.getValue("Corner shop").categoryId)
        assertEquals(cats.getValue("Food").id, db.subscriptionDao().getAll().single().categoryId)
    }

    @Test fun onlyTheChosenCategoriesComeIn() = runBlocking {
        val uri = exportToFile()
        wipe()
        val loaded = backup.load(uri)
        backup.import(loaded, everything(setOf(travel.id)).copy(includeUncategorizedPurchases = false, includeUncategorizedSubscriptions = false))
        loaded.release()

        assertEquals(listOf("Travel"), db.categoryDao().getAll().map { it.name })
        assertEquals(listOf("Rail"), db.purchaseDao().getAll().map { it.merchant })
        assertTrue(db.subscriptionDao().getAll().isEmpty())
    }

    @Test fun restoringOverTheSameDataAddsNoTwins() = runBlocking {
        val loaded = backup.load(exportToFile())
        val r = backup.import(loaded, everything(loaded.categoryTree.byId.keys)) // the default: Keep Mine
        loaded.release()

        assertEquals(0, r.purchasesAdded)
        assertEquals(3, db.purchaseDao().getAll().size)
        assertEquals(3, db.categoryDao().getAll().size)
    }

    @Test fun aBudgeyBackupStillLoads() = runBlocking {
        val f = File(ctx.cacheDir, "old.json")
        f.writeText(
            """{"format":"budgey-backup","schemaVersion":1,"categories":[],"purchases":[""" +
                """{"id":"p1","merchant":"Old Cafe","amountCents":350,"date":"2025-03-04"}],""" +
                """"settings":{"themeMode":"DARK","modelsWifiOnly":false}}""",
        )
        val loaded = backup.load(Uri.fromFile(f))
        assertEquals("budgey-backup", loaded.file.format)
        backup.import(loaded, everything(emptySet()))
        loaded.release()
        assertTrue(db.purchaseDao().getAll().any { it.merchant == "Old Cafe" && it.date == LocalDate.of(2025, 3, 4) })
    }

    /** The saved format read both ways: a backup from a newer app, with fields and values this one doesn't know, loads. */
    @Test fun aNewerBackupStillLoads() = runBlocking {
        val f = File(ctx.cacheDir, "newer.json")
        f.writeText(
            """{"format":"mi-budget-backup","schemaVersion":1,"fromTheFuture":{"x":1},""" +
                """"categories":[{"id":"c1","name":"Pets","path":["Pets"],"budgetPeriod":"FORTNIGHTLY","hologram":true}],""" +
                """"purchases":[{"id":"p2","merchant":"Vet","amountCents":5000,"date":"2026-05-01","categoryId":"c1","source":"TELEPATHY"}],""" +
                """"appSettings":{"themeMode":"ULTRAVIOLET","cornerRadius":12}}""",
        )
        val loaded = backup.load(Uri.fromFile(f))
        assertEquals(com.jlees.mibudget.data.ThemeMode.entries.first { it == com.jlees.mibudget.data.AppSettings().themeMode }, loaded.file.appSettings!!.themeMode)
        assertEquals(12, loaded.file.appSettings!!.cornerRadius)
        backup.import(loaded, everything(setOf("c1")))
        loaded.release()
        val pets = db.categoryDao().getAll().single { it.name == "Pets" }
        assertEquals(com.jlees.mibudget.domain.BudgetPeriod.MONTHLY, pets.budgetPeriod)
        assertEquals(pets.id, db.purchaseDao().getAll().single { it.merchant == "Vet" }.categoryId)
    }

    /** A file name in a backup is never a path: "../" can't reach the app's own files (to delete or copy them later). */
    @Test fun aBackupsFileNamesStayInTheirFolders() = runBlocking {
        val f = File(ctx.cacheDir, "sly.json")
        f.writeText(
            """{"format":"mi-budget-backup","schemaVersion":1,"purchases":[""" +
                """{"id":"p9","merchant":"Sly","amountCents":100,"date":"2026-05-01","receiptFile":"../../databases/mi-budget.db","brandKey":"image:../settings.json"}],""" +
                """"paymentMethods":[{"id":"m9","name":"Sly Card","icon":"image:../../x"}]}""",
        )
        val loaded = backup.load(Uri.fromFile(f))
        backup.import(loaded, everything(emptySet()))
        loaded.release()
        val p = db.purchaseDao().getAll().single { it.merchant == "Sly" }
        assertEquals(null, p.receiptFile)
        assertEquals(null, p.brandKey)
        assertEquals("generic:card", db.paymentMethodDao().getAll().single { it.name == "Sly Card" }.icon)
        // and the store itself never resolves a name outside its folder
        val store = ReceiptStore(ctx)
        assertEquals(store.dir, store.file("../../databases/mi-budget.db").parentFile)
    }

    /** A mi. Budget backup's own settings can be brought back (the Restore screen offers them). */
    @Test fun aBackupsSettingsCanComeBack() = runBlocking {
        settings.update { it.copy(cornerRadius = 12) }
        val uri = exportToFile()
        settings.update { it.copy(cornerRadius = 0) }
        val loaded = backup.load(uri)
        assertTrue(com.jlees.mibudget.ui.settings.ImportUiState(backup = loaded).backupHasSettings)
        backup.import(loaded, everything(loaded.categoryTree.byId.keys).copy(includeSettings = true))
        loaded.release()
        assertEquals(12, settings.current().cornerRadius)
    }

    @Test fun aBackupWithAnOversizedFileIsRefused() = runBlocking {
        val f = File(ctx.cacheDir, "big.mibudgetdata")
        ZipOutputStream(f.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("receipts/huge.jpg"))
            val zeros = ByteArray(1024 * 1024)
            repeat(51) { zip.write(zeros) } // over MAX_ENTRY (50 MB); compresses to almost nothing
            zip.closeEntry()
        }
        try {
            backup.load(Uri.fromFile(f))
            fail("an oversized backup loaded")
        } catch (e: IllegalStateException) {
            assertEquals("This backup has a file too big to be from mi. Budget", e.message)
        }
        f.delete()
        Unit
    }
}
