package com.jlees.mibudget

import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.BudgetForecast
import com.jlees.mibudget.domain.BudgetHealth
import com.jlees.mibudget.domain.BudgetPeriod
import com.jlees.mibudget.domain.BudgetStatus
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.DataExport
import com.jlees.mibudget.domain.DateRange
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.RecurringDetector
import com.jlees.mibudget.domain.SpendingInsights
import com.jlees.mibudget.statements.Qif
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** Unit tests for the new reusable budgeting engines: DataExport, RecurringDetector, BudgetForecast, SpendingInsights, and Privacy Mode. */
class NewFeaturesTest {
    @Before fun setUp() {
        Money.currencyCode = "USD"
        Money.hideAmounts = false
    }

    @After fun tearDown() {
        Money.currencyCode = "USD"
        Money.hideAmounts = false
    }

    // ---- 1. DataExport (CSV formula injection, QIF round-trip, Portable JSON) ----

    @Test fun csvExportNeutralizesFormulaInjectionAndFormatsCorrectly() {
        assertEquals("'=CMD|' /C calc'!A0", DataExport.sanitizeCsvCell("=CMD|' /C calc'!A0"))
        assertEquals("'+1+1", DataExport.sanitizeCsvCell("+1+1"))
        assertEquals("'-2+3", DataExport.sanitizeCsvCell("-2+3"))
        assertEquals("'@SUM(A1:A2)", DataExport.sanitizeCsvCell("@SUM(A1:A2)"))
        assertEquals("'  =HYPERLINK(\"http://evil\")", DataExport.sanitizeCsvCell("  =HYPERLINK(\"http://evil\")"))
        assertEquals("Starbucks", DataExport.sanitizeCsvCell("Starbucks"))

        val food = CategoryEntity(id = "c1", name = "Food")
        val coffee = CategoryEntity(id = "c2", name = "Coffee", parentId = "c1")
        val tree = CategoryTree(listOf(food, coffee))
        val p1 = PurchaseEntity(
            merchant = "=HYPERLINK(\"evil\")",
            amountCents = 1_250,
            refundedCents = 250,
            date = LocalDate.of(2026, 12, 1),
            categoryId = "c2",
            paymentMethod = "Visa",
            note = "+100, \"special\"\nline2",
        )
        val p2 = PurchaseEntity(
            merchant = "Store Refund",
            amountCents = -500,
            date = LocalDate.of(2026, 12, 2),
        )

        val csv = DataExport.toCsv(listOf(p1, p2), tree, currencyCode = "USD", includeBom = true)
        assertTrue(csv.startsWith("\uFEFFDate,Merchant,Type,Amount,Refunded,NetSpent,Currency,Category,PaymentMethod,Source,Note\r\n"))
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"evil\"\")\",Partial Refund,-12.50,2.50,10.00,USD"))
        assertTrue(csv.contains("Store Refund,Refund,5.00,0.00,-5.00,USD"))
        assertTrue(csv.contains("\"'+100, \"\"special\"\"\nline2\""))

        // Zero-decimal currency (JPY) emits whole units
        val jpyCsv = DataExport.toCsv(listOf(PurchaseEntity(merchant = "Ramen", amountCents = 120_000, date = LocalDate.of(2026, 12, 1))), CategoryTree.EMPTY, currencyCode = "JPY", includeBom = false)
        assertTrue(jpyCsv.contains("Ramen,Expense,-1200,0,1200,JPY"))
    }

    @Test fun qifExportPreventsRecordInjectionAndRoundTripsWithRefunds() {
        val cat = CategoryEntity(id = "c1", name = "Shopping")
        val tree = CategoryTree(listOf(cat))
        val p = PurchaseEntity(
            merchant = "Online\n^T99999",
            amountCents = 5_000,
            refundedCents = 1_500,
            refundedOn = LocalDate.of(2026, 12, 5),
            date = LocalDate.of(2026, 12, 1),
            categoryId = "c1",
            note = "Jacket\nReturn sleeve",
        )
        val qif = DataExport.toQif(listOf(p), tree, currencyCode = "USD")
        assertTrue(qif.startsWith("!Type:Bank\n"))
        // Round-trip through mi. Budget's own QIF parser: 1 outflow ($50) + 1 refund inflow ($15)
        val parsed = Qif.rows(qif)
        assertEquals(2, parsed.size)
        assertEquals(5_000L, parsed[0].amountCents)
        assertTrue(parsed[0].out)
        assertEquals(LocalDate.of(2026, 12, 1), parsed[0].date)
        assertEquals(1_500L, parsed[1].amountCents)
        assertFalse(parsed[1].out)
        assertEquals(LocalDate.of(2026, 12, 5), parsed[1].date)
    }

    @Test fun portableJsonExportRoundTripsSchema() {
        val cat = CategoryEntity(id = "c1", name = "Groceries", budgetCents = 40_000)
        val pm = PaymentMethodEntity(id = "m1", name = "Debit", last4 = "1234")
        val p = PurchaseEntity(id = "p1", merchant = "Market", amountCents = 3_500, date = LocalDate.of(2026, 12, 3), categoryId = "c1", paymentMethod = "Debit")
        val s = SubscriptionEntity(id = "s1", name = "Music", amountCents = 1_099, anchorDate = LocalDate.of(2026, 1, 1), nextDueDate = LocalDate.of(2027, 1, 1))

        val raw = DataExport.toPortableJson(listOf(p), listOf(s), listOf(cat), listOf(pm), currencyCode = "USD")
        val decoded = Json.decodeFromString(DataExport.PortableLedger.serializer(), raw)
        assertEquals(1, decoded.schemaVersion)
        assertEquals("USD", decoded.currency)
        assertEquals("400.00", decoded.categories.single().budgetAmount)
        assertEquals("-35.00", decoded.transactions.single().amount)
        assertEquals("10.99", decoded.subscriptions.single().amount)
    }

    // ---- 2. RecurringDetector ----

    @Test fun recurringDetectorFindsMonthlyAndWeeklyAndFiltersNoise() {
        val today = LocalDate.of(2026, 12, 10)
        val purchases = listOf(
            // Monthly Netflix (3 charges, slight date jitter)
            PurchaseEntity(merchant = "NETFLIX.COM #102", amountCents = 1_549, date = LocalDate.of(2026, 10, 2)),
            PurchaseEntity(merchant = "Netflix", amountCents = 1_549, date = LocalDate.of(2026, 11, 1)),
            PurchaseEntity(merchant = "Netflix", amountCents = 1_549, date = LocalDate.of(2026, 12, 2)),
            // Weekly Meal Kit (3 charges)
            PurchaseEntity(merchant = "MealBox", amountCents = 4_500, date = LocalDate.of(2026, 11, 20)),
            PurchaseEntity(merchant = "MealBox", amountCents = 4_500, date = LocalDate.of(2026, 11, 27)),
            PurchaseEntity(merchant = "MealBox", amountCents = 4_500, date = LocalDate.of(2026, 12, 4)),
            // Irregular supermarket (huge amount variance -> MUST be ignored)
            PurchaseEntity(merchant = "Walmart", amountCents = 1_200, date = LocalDate.of(2026, 10, 1)),
            PurchaseEntity(merchant = "Walmart", amountCents = 9_800, date = LocalDate.of(2026, 11, 1)),
            PurchaseEntity(merchant = "Walmart", amountCents = 3_100, date = LocalDate.of(2026, 12, 1)),
            // Already tracked subscription -> MUST be ignored
            PurchaseEntity(merchant = "Spotify", amountCents = 1_199, date = LocalDate.of(2026, 11, 5)),
            PurchaseEntity(merchant = "Spotify", amountCents = 1_199, date = LocalDate.of(2026, 12, 5)),
            // Dismissed merchant -> MUST be ignored
            PurchaseEntity(merchant = "Gym Club", amountCents = 3_000, date = LocalDate.of(2026, 11, 1)),
            PurchaseEntity(merchant = "Gym Club", amountCents = 3_000, date = LocalDate.of(2026, 12, 1)),
            // Stale 2025 subscription -> MUST be ignored
            PurchaseEntity(merchant = "Old App", amountCents = 999, date = LocalDate.of(2025, 1, 1)),
            PurchaseEntity(merchant = "Old App", amountCents = 999, date = LocalDate.of(2025, 2, 1)),
        )
        val liveSubs = listOf(
            SubscriptionEntity(name = "Spotify", amountCents = 1_199, anchorDate = LocalDate.of(2026, 1, 5), nextDueDate = LocalDate.of(2027, 1, 5)),
        )

        val detected = RecurringDetector.detect(purchases, liveSubs, today, dismissedMerchants = setOf("gym club"))
        val byKey = detected.associateBy { it.merchantKey }
        assertEquals(setOf("netflix", "mealbox"), byKey.keys)
        assertEquals(BillingCycle.MONTHLY, byKey["netflix"]!!.cycle)
        assertEquals(1_549L, byKey["netflix"]!!.typicalAmountCents)
        assertEquals(3, byKey["netflix"]!!.occurrences)
        assertEquals(BillingCycle.WEEKLY, byKey["mealbox"]!!.cycle)
    }

    // ---- 3. BudgetForecast & Threshold Alerts ----

    @Test fun budgetForecastIncludesScheduledRenewalsAndSuppressesDayOneSpike() {
        val cat = CategoryEntity(id = "bills", name = "Bills", budgetCents = 100_000, budgetPeriod = BudgetPeriod.MONTHLY)
        val tree = CategoryTree(listOf(cat))
        val range = DateRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        val sub = SubscriptionEntity(
            name = "Internet",
            amountCents = 30_000,
            anchorDate = LocalDate.of(2026, 1, 20),
            nextDueDate = LocalDate.of(2026, 12, 20),
            categoryId = "bills",
        )

        // Day 1: spent $600 (e.g. rent) + $300 scheduled on Dec 20 -> must NOT extrapolate to $18,600!
        val day1Status = BudgetStatus(cat, 100_000, 60_000, range, today = LocalDate.of(2026, 12, 1))
        val day1Proj = BudgetForecast.project(day1Status, listOf(sub), tree)
        assertEquals(30_000L, day1Proj.scheduledRemainingCents)
        assertEquals(90_000L, day1Proj.projectedCents)
        assertEquals(BudgetHealth.AHEAD_OF_PACE, day1Proj.health)

        // Day 15: spent $600 discretionary + $300 scheduled -> extrapolated ~$1,240 + $300 = PROJECTED_OVER
        val day15Status = BudgetStatus(cat, 100_000, 60_000, range, today = LocalDate.of(2026, 12, 15))
        val day15Proj = BudgetForecast.project(day15Status, listOf(sub), tree, discretionarySpentCents = 60_000)
        assertEquals(BudgetHealth.PROJECTED_OVER, day15Proj.health)
        assertTrue(day15Proj.projectedCents > 100_000L)
        // Safe daily = ($1000 - $600 - $300) / 17 days remaining = $100 / 17 = 588 cents/day
        assertEquals(10_000L / 17L, day15Proj.safeDailyCents)
    }

    @Test fun budgetForecastAlertsThresholdAndDeduplication() {
        val today = LocalDate.of(2026, 12, 15)
        val range = DateRange(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        val c1 = CategoryEntity(id = "c1", name = "Food", budgetCents = 10_000)
        val c2 = CategoryEntity(id = "c2", name = "Fun", budgetCents = 10_000)
        val c3 = CategoryEntity(id = "c3", name = "Gas", budgetCents = 10_000)
        val statuses = listOf(
            BudgetStatus(c1, 10_000, 8_200, range, today),  // 82% -> triggers 80%
            BudgetStatus(c2, 10_000, 11_000, range, today), // 110% -> triggers 100% only (not 80% + 100%)
            BudgetStatus(c3, 10_000, 5_000, range, today),  // 50% -> no alert
        )

        val first = BudgetForecast.dueAlerts(statuses, thresholdPct = 80, alreadySent = emptySet())
        assertEquals(2, first.size)
        assertEquals(100, first[0].levelPct)
        assertEquals("Fun", first[0].categoryName)
        assertEquals(80, first[1].levelPct)
        assertEquals("Food", first[1].categoryName)

        // Second check with sent keys emits nothing
        val second = BudgetForecast.dueAlerts(statuses, thresholdPct = 80, alreadySent = first.map { it.key }.toSet())
        assertTrue(second.isEmpty())
    }

    // ---- 4. SpendingInsights ----

    @Test fun spendingInsightsDetectsPriceChangeOutliersAndMovers() {
        val today = LocalDate.of(2026, 12, 15)
        val sub = SubscriptionEntity(
            name = "Netflix",
            amountCents = 1_549,
            cycleUnit = CycleUnit.MONTH,
            cycleCount = 1,
            anchorDate = LocalDate.of(2026, 1, 1),
            nextDueDate = LocalDate.of(2027, 1, 1),
            status = SubscriptionStatus.ACTIVE,
        )
        val realCharge = PurchaseEntity(
            merchant = "NETFLIX.COM",
            amountCents = 1_799,
            date = LocalDate.of(2026, 12, 1),
            source = PurchaseSource.STATEMENT,
        )
        val autoCharge = PurchaseEntity(
            merchant = "Netflix",
            amountCents = 1_549,
            date = LocalDate.of(2026, 12, 1),
            source = PurchaseSource.SUBSCRIPTION,
        )
        val changes = SpendingInsights.detectPriceChanges(listOf(sub), listOf(realCharge, autoCharge), today)
        assertEquals(1, changes.size)
        assertEquals(250L, changes[0].deltaCents)
        assertEquals(3_000L, changes[0].yearlyDeltaCents)
        assertTrue(changes[0].isIncrease)

        // Outlier detection
        val dining = CategoryEntity(id = "dining", name = "Dining")
        val diningPurchases = listOf(
            PurchaseEntity(id = "d1", merchant = "Lunch", amountCents = 1_500, date = LocalDate.of(2026, 11, 2), categoryId = "dining"),
            PurchaseEntity(id = "d2", merchant = "Tacos", amountCents = 1_400, date = LocalDate.of(2026, 11, 10), categoryId = "dining"),
            PurchaseEntity(id = "d3", merchant = "Ramen", amountCents = 1_600, date = LocalDate.of(2026, 11, 20), categoryId = "dining"),
            PurchaseEntity(id = "d4", merchant = "Steakhouse", amountCents = 12_000, date = LocalDate.of(2026, 12, 5), categoryId = "dining"),
        )
        val outliers = SpendingInsights.detectOutliers(diningPurchases, windowStart = LocalDate.of(2026, 12, 1))
        assertEquals(listOf("d4"), outliers.map { it.purchase.id })

        // Month-over-Month movers (comparing Dec 1..15 vs Nov 1..15: Nov 20 is excluded!)
        val movers = SpendingInsights.monthOverMonthMovers(CategoryTree(listOf(dining)), diningPurchases, today)
        assertEquals(1, movers.size)
        assertEquals(12_000L, movers[0].currentCents)
        assertEquals(2_900L, movers[0].previousCents) // d1 (1500) + d2 (1400), NOT d3 (Nov 20)
        assertEquals(9_100L, movers[0].deltaCents)
    }

    // ---- 5. Privacy Mode ----

    @Test fun privacyModeMasksAmountsAndCompactAmounts() {
        assertEquals("$12.50", Money.display(1_250L, masked = false))
        assertEquals(Money.MASK, Money.display(1_250L, masked = true))
        assertEquals(Money.MASK, Money.displayCompact(150_000L, masked = true))
        Money.hideAmounts = true
        assertEquals(Money.MASK, Money.display(999L))
        assertNotNull(Money.format(999L)) // Money.format remains unmasked for input fields & exports
    }
}
