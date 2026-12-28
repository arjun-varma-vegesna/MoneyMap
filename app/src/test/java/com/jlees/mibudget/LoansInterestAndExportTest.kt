package com.jlees.mibudget

import android.content.Context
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
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.DebtLedger
import com.jlees.mibudget.domain.LoanMath
import com.jlees.mibudget.domain.UniversalSpreadsheetIO
import com.jlees.mibudget.icons.BrandCatalog
import com.jlees.mibudget.ui.tools.evalExpression
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class LoansInterestAndExportTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: BudgetRepository
    private lateinit var backup: BackupManager

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = BudgetRepository(db, ReceiptStore(ctx, folder = "r2_${System.nanoTime()}"), BrandCatalog(ctx), ReceiptStore(ctx, folder = "i2_${System.nanoTime()}"))
        backup = BackupManager(ctx, repo, SettingsRepository(ctx))
    }

    @After fun tearDown() = db.close()

    @Test fun loanAmortizationCalculatesBankRemainingPrincipal() {
        // 10,00,000.00 INR at 8.5% p.a. for 20 years -> standard EMI ~ 8,678.23
        val principal = 100_000_000L // 10,00,000.00 in paise
        val emi = LoanMath.calculateEmiCents(principal, 8.5, 240)
        assertTrue("Expected EMI around 867823, got $emi", emi in 867_800L..867_850L)

        val loan = LoanEntity(
            name = "Home Loan",
            lender = "HDFC",
            principalCents = principal,
            annualInterestRatePercent = 8.5,
            termYears = 20,
            termMonths = 0,
            emiCents = emi,
            paymentDate = LocalDate.of(2025, 1, 5),
            monthsCleared = 12,
        )
        val st = LoanMath.statement(loan, today = LocalDate.of(2025, 12, 10))
        assertEquals(12, st.monthsCleared)
        assertEquals(228, st.remainingMonths)
        assertEquals(principal, st.principalPaidCents + st.remainingPrincipalCents)
        assertTrue(st.interestPaidCents > st.principalPaidCents) // early years are interest-heavy
        assertEquals(LocalDate.of(2026, 1, 5), st.nextPaymentDate)

        // Once the Jan 5, 2026 due day passes, monthsCleared automatically advances to 13!
        val afterDue = LoanMath.statement(loan.copy(monthsCleared = 0), today = LocalDate.of(2026, 1, 6))
        assertEquals(13, afterDue.monthsCleared)
        assertTrue(afterDue.remainingPrincipalCents < st.remainingPrincipalCents)
    }

    @Test fun personGroupingAndMonthlyInterestWithPaymentDeduction() = runBlocking {
        val d1 = DebtEntity(personName = "Rahul", direction = DebtDirection.OWED_TO_ME, amountCents = 100_000, reason = DebtReason.LOAN, date = LocalDate.of(2026, 1, 1))
        val d2 = DebtEntity(personName = "rahul ", direction = DebtDirection.OWED_TO_ME, amountCents = 50_000, reason = DebtReason.FOOD, date = LocalDate.of(2026, 1, 10))
        repo.saveDebt(d1)
        repo.saveDebt(d2)

        // 2% monthly interest on 150,000 = 3,000/mo; over 3 months = 9,000 accrued
        repo.saveDebtPersonInterest("Rahul", DebtDirection.OWED_TO_ME, DebtInterestType.PERCENT, 200L, LocalDate.of(2026, 1, 1))
        val groups1 = DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests(), LocalDate.of(2026, 4, 1))
        assertEquals(1, groups1.size) // single consolidated entry per person!
        assertEquals(150_000L, groups1.single().principalRemainingCents)
        assertEquals(3_000L, groups1.single().monthlyInterestCents)
        assertEquals(9_000L, groups1.single().accruedInterestCents)
        assertEquals(159_000L, groups1.single().totalBalanceCents)

        // Record a 4,000 interest payment -> deducts directly from balance (159,000 - 4,000 = 155,000)
        val interestPay = repo.recordDebtInterestPayment(d1.id, 4_000L, LocalDate.of(2026, 4, 2))!!
        val groups2 = DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests(), LocalDate.of(2026, 4, 1))
        assertEquals(155_000L, groups2.single().totalBalanceCents)
        assertEquals(150_000L, groups2.single().principalRemainingCents) // principal untouched

        // Undo interest payment restores exact 159,000 balance
        repo.undoDebtClearance(interestPay.id)
        val groups3 = DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests(), LocalDate.of(2026, 4, 1))
        assertEquals(159_000L, groups3.single().totalBalanceCents)
    }

    @Test fun excelAndCsvExportAndImportRoundTripAllDataTypes() {
        val cat = com.jlees.mibudget.data.db.CategoryEntity(name = "Groceries")
        val purchases = listOf(PurchaseEntity(merchant = "BigBasket", amountCents = 125_000, date = LocalDate.of(2026, 12, 1), categoryId = cat.id))
        val incomes = listOf(IncomeEntity(title = "Monthly Salary", amountCents = 8_500_000, date = LocalDate.of(2026, 12, 1), category = IncomeCategory.SALARY, frequency = IncomeFrequency.MONTHLY))
        val debts = listOf(DebtEntity(personName = "Vikram", direction = DebtDirection.OWED_TO_ME, amountCents = 50_000, settledCents = 10_000, reason = DebtReason.TRAVEL, date = LocalDate.of(2026, 12, 2)))
        val loans = listOf(LoanEntity(name = "Car Loan", lender = "SBI", principalCents = 50_000_000, annualInterestRatePercent = 9.0, termYears = 5, termMonths = 0, emiCents = 1_037_918, paymentDate = LocalDate.of(2025, 6, 1), monthsCleared = 6))

        // Multi-sheet Excel (.xlsx) round-trip including purchase Category!
        val xlsx = UniversalSpreadsheetIO.exportAllToXlsx(purchases, CategoryTree(listOf(cat)), incomes, debts, loans, emptyList(), "INR")
        val fromXlsx = UniversalSpreadsheetIO.parseExcelOrCsv(xlsx, "export.xlsx", "INR")
        assertEquals(1, fromXlsx.purchases.size)
        assertEquals("BigBasket", fromXlsx.purchases.single().merchant)
        assertEquals("Groceries", fromXlsx.purchaseCategories[fromXlsx.purchases.single().id])
        assertEquals(1, fromXlsx.incomes.size)
        assertEquals(8_500_000L, fromXlsx.incomes.single().amountCents)
        assertEquals(1, fromXlsx.debts.size)
        assertEquals("Vikram", fromXlsx.debts.single().personName)
        assertEquals(10_000L, fromXlsx.debts.single().settledCents)
        assertEquals(1, fromXlsx.loans.size)
        assertEquals("Car Loan", fromXlsx.loans.single().name)
        assertEquals(6, fromXlsx.loans.single().monthsCleared)

        // All-data CSV round-trip
        val csv = UniversalSpreadsheetIO.exportAllToCsv(purchases, CategoryTree(emptyList()), incomes, debts, loans, emptyList(), "INR")
        val fromCsv = UniversalSpreadsheetIO.parseExcelOrCsv(csv.toByteArray(), "export.csv", "INR")
        assertEquals(1, fromCsv.purchases.size)
        assertEquals(1, fromCsv.incomes.size)
        assertEquals(1, fromCsv.debts.size)
        assertEquals(1, fromCsv.loans.size)
    }

    @Test fun backupRoundTripPreservesLoansAndPersonInterests() = runBlocking {
        repo.saveLoan(LoanEntity(name = "Bike Loan", lender = "ICICI", principalCents = 10_000_000, annualInterestRatePercent = 10.0, termYears = 2, termMonths = 0, emiCents = 461_449, paymentDate = LocalDate.of(2026, 1, 1), monthsCleared = 3))
        repo.saveDebtPersonInterest("Ananya", DebtDirection.I_OWE, DebtInterestType.FIXED, 50_000L, LocalDate.of(2026, 2, 1))
        val f = File(ctx.cacheDir, "v9_backup_${System.nanoTime()}.moneymapdata")
        try {
            backup.export(Uri.fromFile(f))
            repo.eraseEverything()
            assertTrue(repo.allLoans().isEmpty() && repo.allDebtInterests().isEmpty())
            val loaded = backup.load(Uri.fromFile(f))
            try { backup.restoreExact(loaded) } finally { loaded.release() }
            assertEquals(1, repo.allLoans().size)
            assertEquals(3, repo.allLoans().single().monthsCleared)
            assertEquals(1, repo.allDebtInterests().size)
            assertEquals(50_000L, repo.allDebtInterests().single().interestValue)
        } finally {
            f.delete()
        }
    }

    @Test fun indianSubscriptionBrandsAndIconsExist() {
        val catalog = BrandCatalog(ctx)
        val expected = listOf("JioHotstar", "Airtel Xstream", "SonyLIV", "ZEE5", "JioFiber", "Swiggy One", "Zomato Gold", "Google One", "Netflix")
        for (name in expected) {
            val brand = catalog.match(name)
            assertNotNull("Expected brand match for $name", brand)
            assertTrue("Expected icon for $name", catalog.hasIcon(brand!!))
        }
        val expectedPayments = listOf("PhonePe", "Paytm", "Google Pay", "HDFC Bank", "SBI", "ICICI Bank", "Axis Bank", "Yes Bank", "Kotak Mahindra Bank")
        for (name in expectedPayments) {
            val brand = catalog.matchPayment(name)
            assertNotNull("Expected payment brand match for $name", brand)
            assertTrue("Expected payment icon for $name", catalog.hasIcon(brand!!))
        }
    }

    @Test fun addPersonBeforeEntriesAndDeletePersonWithUndo() = runBlocking {
        repo.addDebtPerson("Kiran", DebtDirection.OWED_TO_ME)
        val g1 = DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests())
        assertEquals(1, g1.size)
        assertEquals("Kiran", g1.single().displayName)
        assertTrue(g1.single().entries.isEmpty())

        val undo = repo.deleteDebtPerson("kiran", DebtDirection.OWED_TO_ME)!!
        assertTrue(DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests()).isEmpty())
        undo()
        assertEquals(1, DebtLedger.personGroups(repo.allDebts(), repo.allDebtSettlements(), repo.allDebtInterests()).size)
    }

    @Test fun fifoLumpSumClearsOldestEntriesFirstWithUndo() = runBlocking {
        // Exact user scenario: entries 500, 600, 900, 3000; person pays 1500 at once
        val e1 = DebtEntity(personName = "Arjun", direction = DebtDirection.OWED_TO_ME, amountCents = 50_000, reason = DebtReason.FOOD, date = LocalDate.of(2026, 1, 1))
        val e2 = DebtEntity(personName = "Arjun", direction = DebtDirection.OWED_TO_ME, amountCents = 60_000, reason = DebtReason.TRAVEL, date = LocalDate.of(2026, 1, 5))
        val e3 = DebtEntity(personName = "Arjun", direction = DebtDirection.OWED_TO_ME, amountCents = 90_000, reason = DebtReason.SHOPPING, date = LocalDate.of(2026, 1, 10))
        val e4 = DebtEntity(personName = "Arjun", direction = DebtDirection.OWED_TO_ME, amountCents = 300_000, reason = DebtReason.LOAN, date = LocalDate.of(2026, 1, 15))
        listOf(e4, e2, e1, e3).forEach { repo.saveDebt(it) } // inserted out of order to verify date sorting

        val (plan, undo) = repo.clearPersonFifo("arjun", DebtDirection.OWED_TO_ME, 150_000)!!
        assertEquals(3, plan.applied.size)
        assertEquals(150_000L, plan.totalAppliedCents)
        assertEquals(50_000L, repo.debt(e1.id)!!.settledCents) // 100% cleared
        assertEquals(60_000L, repo.debt(e2.id)!!.settledCents) // 100% cleared
        assertEquals(40_000L, repo.debt(e3.id)!!.settledCents) // 400 of 900 cleared (500 left)
        assertEquals(0L, repo.debt(e4.id)!!.settledCents)      // untouched

        undo()
        assertEquals(0L, repo.debt(e1.id)!!.settledCents)
        assertEquals(0L, repo.debt(e2.id)!!.settledCents)
        assertEquals(0L, repo.debt(e3.id)!!.settledCents)
        assertEquals(0L, repo.debt(e4.id)!!.settledCents)
    }

    @Test fun calculatorExpressionEvaluatorRespectsPrecedence() {
        assertEquals("14", evalExpression("2+3×4"))
        assertEquals("20", evalExpression("100÷4−5"))
        assertEquals("2.5", evalExpression("5÷2"))
        assertNull(evalExpression("10÷0"))
    }
}
