package com.jlees.mibudget

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.ReceiptStore
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.backup.BackupManager
import com.jlees.mibudget.data.db.AppDatabase
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.isSettled
import com.jlees.mibudget.data.db.remainingCents
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.DebtTab
import com.jlees.mibudget.domain.IncomeMath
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
import java.time.YearMonth

/** Income + Borrows/Lends: pure rules, v7 -> v8 migration, clearance/undo, strict section isolation, backups. */
@RunWith(RobolectricTestRunner::class)
class IncomeAndDebtsTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: BudgetRepository
    private lateinit var backup: BackupManager

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BudgetRepository(db, ReceiptStore(ctx, folder = "r_${System.nanoTime()}"), BrandCatalog(ctx), ReceiptStore(ctx, folder = "i_${System.nanoTime()}"))
        backup = BackupManager(ctx, repo, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    private fun lend(amount: Long, person: String = "Alex", dir: DebtDirection = DebtDirection.OWED_TO_ME) =
        DebtEntity(personName = person, direction = dir, amountCents = amount, reason = DebtReason.FOOD, date = LocalDate.of(2026, 12, 1))

    // ---------- Pure rules ----------

    @Test fun incomeSummaryKeepsRecurringEstimateDeduplicated() {
        val salaries = (9..11).map { m ->
            IncomeEntity(title = "Salary", amountCents = 500_000, date = LocalDate.of(2026, m, 1), category = IncomeCategory.SALARY, frequency = IncomeFrequency.MONTHLY)
        }
        val gig = IncomeEntity(title = "Logo job", amountCents = 20_000, date = LocalDate.of(2026, 11, 15), category = IncomeCategory.FREELANCE)
        val s = IncomeMath.summarize(salaries + gig, YearMonth.of(2026, 11))
        assertEquals(520_000L, s.monthTotalCents)
        assertEquals(500_000L, s.previousMonthTotalCents)
        assertEquals(1_520_000L, s.yearTotalCents)
        assertEquals(500_000L, s.recurringMonthlyEstimateCents) // not 15,000
        assertEquals(IncomeCategory.SALARY, s.byCategory.first().first)
        assertEquals(4, s.monthDeltaPercent)
        assertEquals(1, IncomeMath.filter(salaries + gig, category = IncomeCategory.FREELANCE).size)
        assertEquals(1, IncomeMath.filter(salaries + gig, month = YearMonth.of(2026, 9)).size)
    }

    @Test fun incomeCsvNeutralizesFormulas() {
        val csv = IncomeMath.toCsv(listOf(IncomeEntity(title = "=HYPERLINK(\"x\")", amountCents = 100, date = LocalDate.of(2026, 1, 1))), "USD", includeBom = false)
        assertFalse(csv.lines()[1].contains(",=HYPERLINK"))
        assertFalse(csv.lines()[1].contains(",\"=HYPERLINK"))
    }

    @Test fun clearanceSubtractsFromRemainingAndClamps() {
        var d = lend(10_000)
        val r1 = DebtLedger.applyClearance(d, 3_500)!!
        assertEquals(6_500L, r1.newRemainingCents)
        d = r1.updatedDebt
        d = DebtLedger.applyClearance(d, 2_500)!!.updatedDebt
        assertEquals(4_000L, d.remainingCents)
        val over = DebtLedger.applyClearance(d, 5_000)!!
        assertEquals(4_000L, over.actualClearedCents)
        assertEquals(0L, over.newRemainingCents)
        assertTrue(over.updatedDebt.isSettled)
        assertNull(DebtLedger.applyClearance(over.updatedDebt, 100))
        assertNull(DebtLedger.applyClearance(lend(100), 0))
        assertNull(DebtLedger.applyClearance(lend(100), -5))
    }

    @Test fun recalculateTotalsPersonsAndFilters() {
        val d = lend(10_000).copy(settledCents = 7_000)
        val left = listOf(DebtSettlementEntity(debtId = d.id, amountCents = 3_000, date = LocalDate.of(2026, 12, 2)))
        assertEquals(7_000L, DebtLedger.recalculateSettled(d, left).remainingCents)

        val a = lend(10_000, "Alex").copy(settledCents = 3_000)
        val b = lend(2_000, "alex ")
        val c = lend(5_000, "Sam", DebtDirection.I_OWE)
        val done = lend(1_000, "Sam", DebtDirection.I_OWE).copy(settledCents = 1_000)
        val all = listOf(a, b, c, done)
        val t = DebtLedger.totals(all)
        assertEquals(9_000L, t.owedToMeRemainingCents)
        assertEquals(5_000L, t.iOweRemainingCents)
        assertEquals(1, t.settledCount)
        assertEquals(4_000L, t.netCents)
        val people = DebtLedger.byPerson(all)
        assertEquals(2, people.size)
        assertEquals(9_000L, people.first { it.personKey == "alex" }.owedToMeRemainingCents)
        assertEquals(2, DebtLedger.filter(all, DebtTab.OWED_TO_ME).size)
        assertEquals(1, DebtLedger.filter(all, DebtTab.I_OWE).size)
        assertEquals(listOf(done.id), DebtLedger.filter(all, DebtTab.SETTLED).map { it.id })
        assertEquals(1, DebtLedger.filter(all, DebtTab.I_OWE, personKeyFilter = "sam").size)
    }

    // ---------- Real v7 database upgraded to v8 ----------

    @Test fun migratesARealVersion7DatabaseKeepingData() {
        val name = "migrate_${System.nanoTime()}.db"
        val file = ctx.getDatabasePath(name).apply { parentFile?.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            V7_SQL.forEach { old.execSQL(it) }
            old.execSQL("INSERT INTO categories VALUES('c1','Food',NULL,'sym:food',0,10000,'MONTHLY',0,NULL,1,1)")
            old.execSQL("INSERT INTO purchases VALUES('p1','Cafe',450,20000,'c1','','',NULL,NULL,NULL,'MANUAL',NULL,1,1,0,NULL,NULL)")
            old.version = 7
        }
        val migrated = Room.databaseBuilder(ctx, AppDatabase::class.java, name)
            .addMigrations(AppDatabase.MIGRATION_7_8, AppDatabase.MIGRATION_8_9, AppDatabase.MIGRATION_9_10, AppDatabase.MIGRATION_10_11).allowMainThreadQueries().build()
        try {
            runBlocking {
                // Opening validates the migrated schema against Room's v8 schema.
                assertEquals("Food", migrated.categoryDao().getAll().single().name)
                assertEquals(450L, migrated.purchaseDao().getAll().single().amountCents)
                val inc = IncomeEntity(title = "Salary", amountCents = 1_000, date = LocalDate.of(2026, 12, 1))
                migrated.incomeDao().upsert(inc)
                val d = lend(500)
                migrated.debtDao().upsert(d)
                migrated.debtDao().upsertSettlement(DebtSettlementEntity(debtId = d.id, amountCents = 100, date = LocalDate.of(2026, 12, 2)))
                assertEquals(1, migrated.incomeDao().getAll().size)
                assertEquals(1, migrated.debtDao().getSettlementsFor(d.id).size)
            }
        } finally {
            migrated.close()
            ctx.deleteDatabase(name)
        }
    }

    // ---------- Repository ----------

    @Test fun partialAndFullClearanceWithUndo() = runBlocking {
        val d = lend(10_000)
        repo.saveDebt(d)
        val s1 = repo.clearDebtAmount(d.id, 4_000)!!
        assertEquals(6_000L, repo.debt(d.id)!!.remainingCents)
        assertEquals(6_000L, DebtLedger.totals(repo.allDebts()).owedToMeRemainingCents)
        val s2 = repo.clearDebtAmount(d.id, 9_999)!!
        assertEquals(6_000L, s2.actualClearedCents)
        assertTrue(repo.debt(d.id)!!.isSettled)
        assertNull(repo.clearDebtAmount(d.id, 100))

        assertTrue(repo.undoDebtClearance(s2.settlement.id))
        assertEquals(6_000L, repo.debt(d.id)!!.remainingCents)
        assertFalse(repo.debt(d.id)!!.isSettled)
        assertTrue(repo.undoDebtClearance(s1.settlement.id))
        assertEquals(10_000L, repo.debt(d.id)!!.remainingCents)
    }

    @Test fun deleteUndoRestoresDebtWithHistoryAndIncome() = runBlocking {
        val d = lend(10_000)
        repo.saveDebt(d)
        repo.clearDebtAmount(d.id, 2_500)
        val undo = repo.deleteDebt(d.id)!!
        assertNull(repo.debt(d.id))
        assertTrue(repo.allDebtSettlements().isEmpty())
        undo()
        assertEquals(7_500L, repo.debt(d.id)!!.remainingCents)
        assertEquals(1, repo.settlementsForDebt(d.id).size)

        val inc = IncomeEntity(title = "Salary", amountCents = 300_000, date = LocalDate.of(2026, 12, 1))
        repo.saveIncome(inc)
        val undoIncome = repo.deleteIncome(inc.id)!!
        assertNull(repo.income(inc.id))
        undoIncome()
        assertNotNull(repo.income(inc.id))
    }

    @Test fun incomeSpendsAndBorrowsNeverCalculateOverEachOther() = runBlocking {
        repo.saveIncome(IncomeEntity(title = "Salary", amountCents = 500_000, date = LocalDate.now(), frequency = IncomeFrequency.MONTHLY))
        val lent = lend(10_000)
        repo.saveDebt(lent)
        repo.saveDebt(lend(5_000, "Sam", DebtDirection.I_OWE))
        repo.clearDebtAmount(lent.id, 3_000)
        repo.savePurchase(PurchaseEntity(merchant = "Coffee", amountCents = 2_000, date = LocalDate.now()))

        assertEquals(2_000L, repo.allPurchases().sumOf { it.amountCents })
        assertEquals(500_000L, IncomeMath.summarize(repo.allIncomes(), YearMonth.now()).monthTotalCents)
        val t = DebtLedger.totals(repo.allDebts())
        assertEquals(7_000L, t.owedToMeRemainingCents)
        assertEquals(5_000L, t.iOweRemainingCents)
    }

    // ---------- Backups ----------

    @Test fun backupRoundTripKeepsIncomesDebtsAndClearances() = runBlocking {
        val inc = IncomeEntity(title = "Salary", amountCents = 500_000, date = LocalDate.of(2026, 12, 1), frequency = IncomeFrequency.MONTHLY)
        repo.saveIncome(inc)
        val d = lend(10_000)
        repo.saveDebt(d)
        repo.clearDebtAmount(d.id, 3_500)
        val f = File(ctx.cacheDir, "inc_debts_${System.nanoTime()}.mibudgetdata")
        try {
            backup.export(Uri.fromFile(f))
            repo.eraseEverything()
            assertTrue(repo.allIncomes().isEmpty() && repo.allDebts().isEmpty())
            val loaded = backup.load(Uri.fromFile(f))
            try { backup.restoreExact(loaded) } finally { loaded.release() }
            assertEquals(500_000L, repo.income(inc.id)!!.amountCents)
            assertEquals(6_500L, repo.debt(d.id)!!.remainingCents)
            assertEquals(3_500L, repo.settlementsForDebt(d.id).single().amountCents)
        } finally {
            f.delete()
        }
    }

    @Test fun olderBackupWithoutNewSectionsStillLoads() = runBlocking {
        val f = File(ctx.cacheDir, "old_${System.nanoTime()}.json")
        f.writeText("""{"format":"mi-budget-backup","schemaVersion":1,"purchases":[{"id":"p1","merchant":"Cafe","amountCents":300,"date":"2026-05-01"}]}""")
        try {
            val loaded = backup.load(Uri.fromFile(f))
            assertTrue(loaded.file.incomes.isEmpty() && loaded.file.debts.isEmpty() && loaded.file.debtSettlements.isEmpty())
            loaded.release()
        } finally {
            f.delete()
        }
    }

    private companion object {
        val V7_SQL = listOf(
            "CREATE TABLE IF NOT EXISTS `categories` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `parentId` TEXT, `icon` TEXT NOT NULL, `color` INTEGER NOT NULL, `budgetCents` INTEGER, `budgetPeriod` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `templateKey` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_categories_parentId` ON `categories` (`parentId`)",
            "CREATE TABLE IF NOT EXISTS `purchases` (`id` TEXT NOT NULL, `merchant` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `date` INTEGER NOT NULL, `categoryId` TEXT, `note` TEXT NOT NULL, `paymentMethod` TEXT NOT NULL, `paymentMethodId` TEXT, `brandKey` TEXT, `receiptFile` TEXT, `source` TEXT NOT NULL, `subscriptionId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `refundedCents` INTEGER NOT NULL, `refundedOn` INTEGER, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_purchases_categoryId` ON `purchases` (`categoryId`)",
            "CREATE INDEX IF NOT EXISTS `index_purchases_date` ON `purchases` (`date`)",
            "CREATE INDEX IF NOT EXISTS `index_purchases_subscriptionId` ON `purchases` (`subscriptionId`)",
            "CREATE TABLE IF NOT EXISTS `subscriptions` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amountCents` INTEGER NOT NULL, `cycleUnit` TEXT NOT NULL, `cycleCount` INTEGER NOT NULL, `anchorDate` INTEGER NOT NULL, `nextDueDate` INTEGER NOT NULL, `categoryId` TEXT, `brandKey` TEXT, `status` TEXT NOT NULL, `autoLog` INTEGER NOT NULL, `trialEndDate` INTEGER, `paymentMethod` TEXT NOT NULL, `note` TEXT NOT NULL, `receiptFile` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `reminderDays` INTEGER, `listPriceCents` INTEGER, `taxRatePercent` REAL, `feesCents` INTEGER, `paymentMethodId` TEXT, `endDate` INTEGER, `deletedAt` INTEGER, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_subscriptions_categoryId` ON `subscriptions` (`categoryId`)",
            "CREATE TABLE IF NOT EXISTS `payment_methods` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `icon` TEXT NOT NULL, `last4` TEXT, `sortOrder` INTEGER NOT NULL, `archived` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `subscription_periods` (`id` TEXT NOT NULL, `subscriptionId` TEXT NOT NULL, `startDate` INTEGER NOT NULL, `endDate` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, `cycleUnit` TEXT NOT NULL, `cycleCount` INTEGER NOT NULL, `label` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_subscription_periods_subscriptionId` ON `subscription_periods` (`subscriptionId`)",
            "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '5c0610ef955e19a15b8f912865baa5fd')",
        )
    }
}
