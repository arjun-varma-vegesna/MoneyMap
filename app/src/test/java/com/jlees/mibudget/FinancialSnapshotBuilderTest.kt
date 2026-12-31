package com.jlees.mibudget.ai

import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinancialSnapshotBuilderTest {

    @Test
    fun `builds structured snapshot with loans sorted by highest interest rate first`() {
        val today = LocalDate.of(2027, 1, 1)
        val foodCat = CategoryEntity(id = "cat-food", name = "Food")
        val card = PaymentMethodEntity(id = "pm-1", name = "HDFC Regalia", last4 = "1234", monthlyLimitCents = 10_000_00L)

        val snapshot = FinancialSnapshotBuilder.build(
            purchases = listOf(
                PurchaseEntity(merchant = "Swiggy", amountCents = 450_00L, date = today, categoryId = "cat-food", paymentMethodId = "pm-1"),
            ),
            incomes = listOf(
                IncomeEntity(title = "Monthly Salary", amountCents = 100_000_00L, date = today, frequency = IncomeFrequency.MONTHLY),
            ),
            loans = listOf(
                LoanEntity(name = "Home Loan", lender = "SBI", principalCents = 3_000_000_00L, annualInterestRatePercent = 8.5, termYears = 15, termMonths = 0, emiCents = 29_542_00L, paymentDate = today.minusMonths(6)),
                LoanEntity(name = "Personal Loan", lender = "ICICI", principalCents = 200_000_00L, annualInterestRatePercent = 14.0, termYears = 3, termMonths = 0, emiCents = 6_836_00L, paymentDate = today.minusMonths(2)),
            ),
            debts = listOf(
                DebtEntity(personName = "Rahul", direction = DebtDirection.OWED_TO_ME, amountCents = 5_000_00L, date = today.minusDays(5)),
            ),
            subscriptions = listOf(
                SubscriptionEntity(name = "Netflix", amountCents = 649_00L, anchorDate = today.minusMonths(3), nextDueDate = today.plusDays(10)),
            ),
            categories = listOf(foodCat),
            paymentMethods = listOf(card),
            today = today,
        )

        assertTrue(snapshot.contains("Monthly Salary"))
        assertTrue(snapshot.contains("Personal Loan"))
        assertTrue(snapshot.contains("Home Loan"))
        assertTrue(snapshot.indexOf("Personal Loan") < snapshot.indexOf("Home Loan"))
        assertTrue(snapshot.contains("Food"))
        assertTrue(snapshot.contains("Netflix"))
        assertTrue(snapshot.contains("HDFC Regalia ••1234"))
    }
}
