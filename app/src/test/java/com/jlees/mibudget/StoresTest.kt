package com.jlees.mibudget

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.icons.BrandCatalog
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

/** The stores against a real (in-memory) database and the app's files folder. */
@RunWith(RobolectricTestRunner::class)
class StoresTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: BudgetRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BudgetRepository(db, ReceiptStore(ctx), BrandCatalog(ctx), ReceiptStore(ctx, folder = "icons"))
    }

    @After fun tearDown() = db.close()

    @Test fun undoingACategoryDeletePutsEverythingBack() = runBlocking {
        val parent = CategoryEntity(name = "Food")
        val cat = CategoryEntity(name = "Coffee", parentId = parent.id)
        val kid = CategoryEntity(name = "Beans", parentId = cat.id)
        db.categoryDao().upsertAll(listOf(parent, cat, kid))
        val p = PurchaseEntity(merchant = "Cafe", amountCents = 450, date = LocalDate.of(2026, 11, 1), categoryId = cat.id)
        repo.savePurchase(p)

        val restore = repo.deleteCategory(cat.id)!!
        assertNull(db.categoryDao().get(cat.id))
        assertEquals(parent.id, repo.purchase(p.id)!!.categoryId) // moved up while deleted
        assertEquals(parent.id, db.categoryDao().get(kid.id)!!.parentId)

        restore()
        assertEquals("Coffee", db.categoryDao().get(cat.id)!!.name)
        assertEquals(cat.id, repo.purchase(p.id)!!.categoryId)
        assertEquals(cat.id, db.categoryDao().get(kid.id)!!.parentId)
    }

    @Test fun undoingAPaymentMethodDeleteRelinksItsPurchases() = runBlocking {
        val m = PaymentMethodEntity(name = "Visa", last4 = "1234")
        db.paymentMethodDao().upsert(m)
        val p = PurchaseEntity(merchant = "Shop", amountCents = 999, date = LocalDate.of(2026, 11, 2), paymentMethodId = m.id)
        repo.savePurchase(p)

        val restore = repo.deletePaymentMethod(m.id)!!
        assertNull(repo.paymentMethod(m.id))
        assertNull(repo.purchase(p.id)!!.paymentMethodId)

        restore()
        assertEquals("Visa", repo.paymentMethod(m.id)!!.name)
        assertEquals(m.id, repo.purchase(p.id)!!.paymentMethodId)
    }

    @Test fun aDamagedSettingsFileIsKeptAside() = runBlocking {
        val file = File(ctx.filesDir, "settings.json")
        file.writeText("{ not json")
        val settings = SettingsRepository(ctx)
        settings.current() // falls back to the defaults
        val aside = ctx.filesDir.listFiles()!!.single { it.name.startsWith("settings.json.broken-") }
        assertEquals("{ not json", aside.readText())
        assertTrue(settings.keptAside)
        settings.update { it.copy(hapticFeedback = false) }
        assertEquals(false, SettingsRepository(ctx).current().hapticFeedback) // and saving works again
    }

    @Test fun aSettingsSaveThatFailsIsReportedNotThrown() = runBlocking {
        // Non-empty directory at the target path prevents atomic replacement on all platforms.
        val blocker = File(ctx.filesDir, "settings.json").apply { mkdirs(); File(this, "keep").writeText("x") }
        var failed = 0
        val settings = SettingsRepository(ctx) { failed++ }
        try {
            settings.update { it.copy(hapticFeedback = false) }
            assertEquals(false, settings.current().hapticFeedback) // still applies while the app runs
            assertEquals(1, failed)
        } finally {
            blocker.deleteRecursively()
        }
    }

    @Test fun aWriteThatFailsBecomesANoticeNotACrash() {
        // what a save on a full phone throws; with writeFailures it's a notice, without it the app closes
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + writeFailures).launch {
            throw android.database.sqlite.SQLiteFullException("database or disk is full")
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("Couldn't save that. Free up some space and try again", com.jlees.mibudget.ui.common.Notices.current?.message)
    }

    /** Waits (up to 3 s) for a background save, which the stores write off the caller's thread. */
    private fun waitFor(what: () -> Boolean) {
        val until = System.currentTimeMillis() + 3_000
        while (!what() && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue(what())
    }

    @Test fun anUnfinishedAddIsKeptAndForgotten() {
        val file = File(ctx.filesDir, "pending/adds.json")
        val adds = com.jlees.mibudget.data.PendingAdds(ctx, ReceiptStore(ctx))
        adds.put(com.jlees.mibudget.scan.ScanKind.PURCHASE, com.jlees.mibudget.data.PendingAdd(purchase = com.jlees.mibudget.data.PendingPurchase(merchant = "Cafe", amountText = "4.50", date = "2026-11-01")))
        waitFor { file.isFile }
        // a fresh start reads it back (the Resume half of the +)
        assertEquals("Cafe", com.jlees.mibudget.data.PendingAdds(ctx, ReceiptStore(ctx)).get(com.jlees.mibudget.scan.ScanKind.PURCHASE)?.purchase?.merchant)
        adds.clear(com.jlees.mibudget.scan.ScanKind.PURCHASE, deleteReceipt = false)
        waitFor { !file.exists() }
        assertNull(com.jlees.mibudget.data.PendingAdds(ctx, ReceiptStore(ctx)).get(com.jlees.mibudget.scan.ScanKind.PURCHASE))
    }

    @Test fun aDamagedUnfinishedAddIsIgnored() {
        File(ctx.filesDir, "pending").mkdirs()
        File(ctx.filesDir, "pending/adds.json").writeText("{ not json")
        assertTrue(com.jlees.mibudget.data.PendingAdds(ctx, ReceiptStore(ctx)).state.value.isEmpty())
    }

    @Test fun theCheckSplitIsSavedAndCleared() = runBlocking {
        val store = com.jlees.mibudget.ui.tools.SplitStore(ctx)
        store.saveNow(com.jlees.mibudget.ui.tools.SavedSplit(
            items = listOf(com.jlees.mibudget.ui.tools.SavedSplit.Item("i1", "Pizza", 2_000)),
            people = listOf(com.jlees.mibudget.ui.tools.SavedSplit.Person("a", "Alex"), com.jlees.mibudget.ui.tools.SavedSplit.Person("b", "Sam")),
        ))
        val back = store.load()!!
        assertEquals(listOf("Pizza"), back.items.map { it.name })
        assertEquals(listOf("Alex", "Sam"), back.people.map { it.name })
        // nothing worth resuming: the saved split goes
        store.saveNow(com.jlees.mibudget.ui.tools.SavedSplit())
        assertNull(store.load())
    }

    @Test fun theCheckSplitKeepsOnePhotoAndItsSavedOne() = runBlocking {
        val store = com.jlees.mibudget.ui.tools.SplitStore(ctx)
        fun picked(name: String) = android.net.Uri.fromFile(File(ctx.cacheDir, name).apply { writeText("picture $name") })
        val first = store.keepImage(picked("a.jpg"))
        val second = store.keepImage(picked("b.jpg"))
        assertTrue(second.isFile && !first.exists()) // one photo at a time
        // a photo kept beside the split by 1.0.0, and the saved split using the new one
        val legacy = File(ctx.filesDir, "tools/check_split_receipt_1.jpg").apply { parentFile!!.mkdirs(); writeText("old") }
        store.saveNow(com.jlees.mibudget.ui.tools.SavedSplit(items = listOf(com.jlees.mibudget.ui.tools.SavedSplit.Item("i1", "Pizza", 2_000)), image = second.path))
        store.cleanupPhotos()
        assertTrue(second.exists())
        assertFalse(legacy.exists())
        store.clear()
        assertFalse(second.exists())
        assertNull(store.load())
    }

    @Test fun theSafetyCopyLastsAWeek() {
        val f = com.jlees.mibudget.data.SafetyCopy.file(ctx)
        f.writeText("zip")
        f.setLastModified(System.currentTimeMillis() - 2 * 86_400_000L)
        assertEquals(com.jlees.mibudget.data.SafetyCopy.DAYS - 2, com.jlees.mibudget.data.SafetyCopy.info(ctx)!!.second)
        f.setLastModified(System.currentTimeMillis() - 8 * 86_400_000L)
        com.jlees.mibudget.data.SafetyCopy.prune(ctx)
        assertTrue(!f.exists())
    }

    @Test fun theRatePackIsUsedWhileInstalled() = runBlocking {
        val fx = com.jlees.mibudget.data.FxRepository(ctx)
        File(ctx.filesDir, "fx").mkdirs()
        File(ctx.filesDir, "fx/rates.json").writeText("""{"base":"EUR","date":"2026-11-20","rates":{"USD":1.1,"GBP":0.85}}""")
        val pack = fx.current()
        assertEquals(com.jlees.mibudget.data.FxRepository.Source.PACK, pack.source)
        assertEquals(1.1, pack.table.rate("EUR", "USD")!!, 1e-9)
        fx.deletePack()
        val builtIn = fx.current()
        assertEquals(com.jlees.mibudget.data.FxRepository.Source.BUILT_IN, builtIn.source)
        assertTrue(builtIn.table.rates.isNotEmpty())
    }
}
