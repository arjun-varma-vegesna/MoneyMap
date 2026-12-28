package com.jlees.mibudget

import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.AmountKind
import com.jlees.mibudget.domain.BillingCycle
import com.jlees.mibudget.domain.BudgetPeriod
import com.jlees.mibudget.domain.BudgetStatus
import com.jlees.mibudget.domain.CategoryTree
import com.jlees.mibudget.domain.ChartGeometry
import com.jlees.mibudget.domain.Check
import com.jlees.mibudget.domain.CheckSplitter
import com.jlees.mibudget.domain.CustomKind
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.domain.DatePreset
import com.jlees.mibudget.domain.DateRange
import com.jlees.mibudget.domain.FxTable
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PriceField
import com.jlees.mibudget.domain.PriceInputs
import com.jlees.mibudget.domain.PriceMath
import com.jlees.mibudget.domain.PurchaseFilter
import com.jlees.mibudget.domain.PurchaseMatch
import com.jlees.mibudget.domain.Renewals
import com.jlees.mibudget.domain.SplitItem
import com.jlees.mibudget.domain.SplitMode
import com.jlees.mibudget.domain.SplitPerson
import com.jlees.mibudget.domain.TipMath
import com.jlees.mibudget.domain.TipSpec
import com.jlees.mibudget.domain.Trash
import com.jlees.mibudget.icons.Brand
import com.jlees.mibudget.icons.BrandMatcher
import com.jlees.mibudget.icons.IconRef
import com.jlees.mibudget.logic.Feedback
import com.jlees.mibudget.scan.AiReply
import com.jlees.mibudget.scan.ReceiptDates
import com.jlees.mibudget.scan.ReceiptParser
import com.jlees.mibudget.scan.ScanKind
import com.jlees.mibudget.scan.ScanResult
import com.jlees.mibudget.scan.SmartFields
import com.jlees.mibudget.scan.SmartScanParser
import com.jlees.mibudget.scan.cents
import com.jlees.mibudget.sms.PaymentTextRules
import com.jlees.mibudget.statements.Csv
import com.jlees.mibudget.statements.Ofx
import com.jlees.mibudget.statements.Qif
import com.jlees.mibudget.statements.StatementDates
import com.jlees.mibudget.statements.StatementKind
import com.jlees.mibudget.statements.StatementKinds
import com.jlees.mibudget.statements.StatementTables
import com.jlees.mibudget.statements.Xlsx
import com.jlees.mibudget.update.Updates
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Regression tests covering every domain, parser, security, and logic bug fixed in the codebase audit. */
class BugFixesAuditTest {
    @Before fun setUp() {
        Money.currencyCode = "USD"
        Money.hideAmounts = false
    }

    @After fun tearDown() {
        Money.currencyCode = "USD"
        Money.hideAmounts = false
    }

    // ---- Money ----

    @Test fun moneyParseHandlesNegativeCurrenciesAndWholeAmounts() {
        assertEquals(-50_000L, Money.parse("₹-500"))
        assertEquals(-1_250L, Money.parse("EUR -12.50"))
        assertEquals(-1_200L, Money.parse("12.00- RON"))
        // Whole-amount currency (JPY): leading ".500" must not treat '.' as thousands separator (50_000L)
        assertEquals(50L, Money.parse(".500", wholeAmounts = true))
        // Disconnected numbers in one string must not glue digits into "25.00"
        assertNull(Money.parse("2 items $5.00"))
        // parseDecimal preserves 3-decimal currencies (KWD) and ignores global budget currency
        Money.currencyCode = "JPY"
        assertEquals(0, BigDecimal("1.234").compareTo(Money.parseDecimal("1.234", wholeAmounts = false)))
        assertEquals(0, BigDecimal("1000").compareTo(Money.parseDecimal("1.000", wholeAmounts = true)))
    }

    @Test fun moneyFormatCompactBoundaryAndNegative() {
        Money.currencyCode = "USD"
        assertEquals("$1M", Money.formatCompact(99_995_000L)) // $999,950 rounds to $1M, not $1000k
        assertTrue(Money.formatCompact(-150_000L).startsWith("-"))
    }

    // ---- CheckSplit, FxTable, TipMath, PriceMath ----

    @Test fun checkSplitZeroDecimalAndThousandsCustomAmount() {
        Money.currencyCode = "JPY"
        // ¥100 split 3 ways -> rounds up to whole yen (100 cents), never fractional yen
        val check = Check(
            subtotalOverride = 10_000L, // ¥100
            tip = TipSpec(percent = 10.0),
            people = listOf(SplitPerson("1", "A"), SplitPerson("2", "B"), SplitPerson("3", "C")),
            mode = SplitMode.EVEN,
        )
        val res = CheckSplitter.split(check)
        res.shares.forEach { s -> assertEquals(0L, s.totalCents % 100L) }

        // CustomKind.AMOUNT with thousands separator "1,000" must parse as 1000, not 1.00
        Money.currencyCode = "USD"
        val customCheck = Check(
            subtotalOverride = 100_000L, // $1,000.00
            tip = TipSpec(percent = 0.0),
            people = listOf(SplitPerson("1", "A", custom = "1,000")),
            mode = SplitMode.CUSTOM,
            customKind = CustomKind.AMOUNT,
        )
        assertEquals(100_000L, CheckSplitter.split(customCheck).shares.single().totalCents)
    }

    @Test fun checkSplitGuardsNanAndZeroBillPercentWarning() {
        val zeroPercent = Check(
            subtotalOverride = 0L,
            tip = TipSpec(percent = Double.NaN),
            people = listOf(SplitPerson("1", "A", custom = "50"), SplitPerson("2", "B", custom = "30")),
            mode = SplitMode.CUSTOM,
            customKind = CustomKind.PERCENT,
        )
        val r = CheckSplitter.split(zeroPercent)
        assertEquals(0L, zeroPercent.tipCents)
        assertTrue(r.notes.any { it.contains("20%") })

        // Coupon larger than one person's item must not yield negative weight distorting tax/tip
        val couponCheck = Check(
            items = listOf(
                SplitItem("i1", "Burger", 1000, people = setOf("1")),
                SplitItem("i2", "Coupon", -1500, people = setOf("1")),
                SplitItem("i3", "Steak", 2000, people = setOf("2")),
            ),
            taxCents = 300,
            tip = TipSpec(percent = 0.0),
            people = listOf(SplitPerson("1", "A"), SplitPerson("2", "B")),
            mode = SplitMode.ITEMS,
        )
        val cr = CheckSplitter.split(couponCheck)
        assertEquals(0, BigDecimal.ZERO.compareTo(cr.shares.first { it.person.id == "1" }.taxAndFees))
        assertEquals(0, BigDecimal(300).compareTo(cr.shares.first { it.person.id == "2" }.taxAndFees))
    }

    @Test fun fxTableAndTipMathGuardNonFiniteAndZeroDecimal() {
        val table = FxTable.parse("""{"base":"EUR","date":"2026-10-01","rates":{"USD":1.10,"BAD":0.0,"NEG":-2.0}}""")
        assertNotNull(table)
        assertNull(table!!.rate("EUR", "BAD"))
        assertNull(table.rate("EUR", "NEG"))
        assertEquals(1.10, table.rate("EUR", "USD")!!, 0.001)

        Money.currencyCode = "JPY"
        // ¥101 at 10% tip = ¥10.1 -> must ceil to ¥11 (1100 cents), not 1010 cents
        assertEquals(1100L, TipMath.tipFromPercent(10_100L, 10.0))
        assertEquals(0L, TipMath.tipFromPercent(10_000L, Double.NaN))
    }

    @Test fun priceMathClampsNegativeFeesAndHasDerivedFlag() {
        // Standalone Total has derived == TOTAL by default, but must NOT claim hasDerived == true
        val totalOnly = PriceInputs.from(null, null, 1599L)
        assertFalse(totalOnly.hasDerived)

        // Base $20, user enters Total $15 -> derived fees must clamp to $0 (not negative!)
        val withBase = PriceMath.edit(PriceInputs(), PriceField.BASE, "20")
        val editedTotal = PriceMath.edit(withBase, PriceField.TOTAL, "15")
        assertEquals("0.00", editedTotal.fees)
        assertTrue(editedTotal.hasDerived)
    }

    // ---- Renewals, PurchaseMatch, PurchaseFilter, ChartGeometry, Trash, CategoryTree ----

    @Test fun cancelledOrPausedTrialNeverGeneratesPhantomCharges() {
        val cancelledTrial = SubscriptionEntity(
            name = "Streaming",
            amountCents = 1599,
            anchorDate = LocalDate.of(2026, 1, 1),
            nextDueDate = LocalDate.of(2026, 2, 1),
            status = SubscriptionStatus.CANCELLED,
            trialEndDate = LocalDate.of(2026, 1, 15),
            endDate = LocalDate.of(2026, 1, 10), // cancelled BEFORE trial ended
        )
        assertNull(Renewals.paidFrom(cancelledTrial, LocalDate.of(2026, 3, 1)))
        assertTrue(Renewals.paidDates(cancelledTrial, emptyList(), LocalDate.of(2026, 3, 1)).isEmpty())
    }

    @Test fun handSetEarlyNextDueDoesNotDoubleBillSameCycle() {
        val sub = SubscriptionEntity(
            name = "Cloud",
            amountCents = 999,
            anchorDate = LocalDate.of(2026, 1, 15),
            nextDueDate = LocalDate.of(2026, 3, 12), // hand-set 3 days early
            status = SubscriptionStatus.ACTIVE,
        )
        val after = Renewals.nextAfterDue(LocalDate.of(2026, 1, 15), BillingCycle.MONTHLY, LocalDate.of(2026, 3, 12))
        // Next billing after early Mar 12 must jump to Apr 15, NOT Mar 15 (3 days later!)
        assertEquals(LocalDate.of(2026, 4, 15), after)
    }

    @Test fun purchaseMatchAndFilterRefundSemantics() {
        val today = LocalDate.of(2026, 12, 10)
        val expense = PurchaseEntity(merchant = "Target", amountCents = 5000, date = today.minusDays(2))
        val partiallyRefunded = expense.copy(id = "p2", refundedCents = 3000, refundedOn = today.minusDays(1))
        val fullyRefunded = expense.copy(id = "p3", refundedCents = 5000, refundedOn = today.minusDays(1))
        val negativeRow = PurchaseEntity(id = "p4", merchant = "Target", amountCents = -2000, date = today.minusDays(2))

        assertNull(PurchaseMatch.refundFor("Target", 0L, today, listOf(expense)))
        assertNull(PurchaseMatch.refundFor("Target", -500L, today, listOf(expense)))
        assertNull(PurchaseMatch.refundFor("Target", 3000L, today, listOf(partiallyRefunded))) // only 2000 spent left
        assertNull(PurchaseMatch.refundFor("Target", 2000L, today, listOf(negativeRow)))
        assertEquals(partiallyRefunded.id, PurchaseMatch.refundFor("Target", 2000L, today, listOf(partiallyRefunded))?.id)

        val all = listOf(expense, partiallyRefunded, fullyRefunded, negativeRow)
        val refundsOnly = PurchaseFilter(datePreset = DatePreset.ALL, amountKind = AmountKind.REFUNDS)
            .apply(all, CategoryTree.EMPTY, today, DayOfWeek.MONDAY)
        assertEquals(setOf("p2", "p3", "p4"), refundsOnly.map { it.id }.toSet())

        val expensesOnly = PurchaseFilter(datePreset = DatePreset.ALL, amountKind = AmountKind.EXPENSES)
            .apply(all, CategoryTree.EMPTY, today, DayOfWeek.MONDAY)
        assertEquals(setOf(expense.id, "p2"), expensesOnly.map { it.id }.toSet())

        val zeroBudgetOver = BudgetStatus(CategoryEntity(name = "Zero", budgetCents = 0L), 0L, 500L, DateRange(today, today), today)
        assertEquals(1f, zeroBudgetOver.fraction)
    }

    @Test fun chartGeometryTrashAndCategoryCycleGuards() {
        assertEquals(listOf(180f, 180f), ChartGeometry.sweeps(listOf(0L, -100L), minDeg = 6f))
        assertEquals(0, ChartGeometry.keptCount(size = 2, max = 0))
        val steps = ChartGeometry.gridSteps(Long.MAX_VALUE / 4)
        assertTrue(steps.isNotEmpty() && steps.all { it >= 0L })

        // Future deletedAt must clamp daysLeft to keepDays (not > keepDays)
        assertEquals(30L, Trash.daysLeft(deletedAt = 10_000_000L, now = 0L, keepDays = 30))

        // Corrupted pre-existing cycle A -> B -> A must terminate cleanly in wouldCycle
        val a = CategoryEntity(id = "a", name = "A", parentId = "b")
        val b = CategoryEntity(id = "b", name = "B", parentId = "a")
        val tree = CategoryTree(listOf(a, b))
        assertTrue(tree.wouldCycle("a", "b"))
    }

    // ---- Updates & Feedback ----

    @Test fun updatesSecurityAndVersionChecks() {
        assertTrue(Updates.isTrustedApkUrl("https://github.com/arjun-varma-vegesna/MoneyMap/releases/download/v1.0/app.apk"))
        assertFalse(Updates.isTrustedApkUrl("https://github.com/evil/other-repo/releases/download/v1.0/app.apk"))
        assertFalse(Updates.isTrustedApkUrl("http://github.com/arjun-varma-vegesna/MoneyMap/releases/download/v1.0/app.apk"))
        assertFalse(Updates.isTrustedApkUrl("https://evil.example.com/mi-budget.apk"))

        assertTrue(Updates.isNewer("V1.2.0", "1.1.9"))
        assertTrue(Updates.isNewer("1.2.0", "1.2.0-rc1")) // stable > pre-release
        assertFalse(Updates.isNewer("1.2.0-rc1", "1.2.0"))
        // Clock rollback: lastNothingNew in the future must still allow check
        assertTrue(Updates.dueForCheck(now = 500_000L, lastNothingNew = 1_000_000L))

        val url = Feedback.issueForm("bug report.yml", "custom key" to "a&b=c")
        assertTrue(url.contains("template=bug%20report.yml"))
        assertTrue(url.contains("custom%20key=a%26b%3Dc"))
    }

    // ---- Statements & XLSX ----

    @Test fun statementDetectionUtf8CsvQuotedNewlinesAndDates() {
        // Short <4-byte file must not crash
        assertEquals(StatementKind.UNKNOWN, StatementKinds.detect("tiny.bin", byteArrayOf(1, 2)))
        // UTF-8 CSV with accented / currency chars (high bit >= 0x80) must NOT be rejected as binary!
        val utf8Csv = "Date,Description,Amount\n2026-12-01,Café €5,-5.00\n".toByteArray(Charsets.UTF_8)
        assertEquals(StatementKind.CSV, StatementKinds.detect("statement.csv", utf8Csv))

        // RFC 4180 CSV with embedded newline inside quoted field
        val multiline = "Date,Description,Amount\n2026-12-01,\"Line 1\nLine 2\",-12.50\n"
        val parsed = Csv.parse(multiline)
        assertEquals(2, parsed.size)
        assertEquals("Line 1\nLine 2", parsed[1][1])

        // Uppercase month names & ISO timestamp tail
        assertEquals(LocalDate.of(2026, 10, 1), StatementDates.parse("01 OCT 2026"))
        assertEquals(LocalDate.of(2026, 8, 15), StatementDates.parse("15 AUGUST 2026"))
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("2026-12-01T14:30:00Z"))

        // Trailing Dr/Cr sign & >4-letter currency code
        assertEquals(-50_000L, StatementTables.amountOf("INR 500.00 Dr"))
        assertEquals(50_000L, StatementTables.amountOf("INR 500.00 Cr"))

        // OFX XML unescaping & trailing STMTTRN without </STMTTRN>
        val ofx = "<STMTTRN><DTPOSTED>20261201<TRNAMT>-42.00<NAME>AT&amp;T Wireless"
        val ofxRows = Ofx.rows(ofx)
        assertEquals(1, ofxRows.size)
        assertEquals("AT&T Wireless", ofxRows[0].description)

        // QIF with EU dates (day > 12 sets file-wide dayFirst) and Quicken space-padded dates
        val qifEu = "!Type:Bank\nD25/01/2026\nT-10.00\nPShop A\n^\nD 5/ 1'26\nT-20.00\nPShop B\n^\n"
        val qifRows = Qif.rows(qifEu)
        assertEquals(2, qifRows.size)
        assertEquals(LocalDate.of(2026, 1, 25), qifRows[0].date)
        assertEquals(LocalDate.of(2026, 1, 5), qifRows[1].date)
    }

    @Test fun xlsxHardeningEntitiesNumericSheetOrderAndDate1904() {
        // Malicious cell ref ZZZZ1 must NOT OOM; numeric entity &#163; and <rPh> phonetic run handled; 1904 date mode
        val wb = """<workbook><workbookPr date1904="1"/></workbook>"""
        val shared = """<sst><si><t>Cafe &#163;5</t><rPh sb="0" eb="1"><t>PHONETIC</t></rPh></si></sst>"""
        val sheet = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="ZZZZ1"><v>999</v></c><c r="B1"><v>44895</v></c></row>
        </sheetData></worksheet>"""
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("xl/workbook.xml")); z.write(wb.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(shared.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet10.xml")); z.write("<worksheet><sheetData><row r=\"1\"><c r=\"A1\"><v>LATE</v></c></row></sheetData></worksheet>".toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet2.xml")); z.write(sheet.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        val rows = Xlsx.table(bytes)
        assertEquals(1, rows.size)
        assertEquals("Cafe £5", rows[0][0]) // sheet2 chosen before sheet10, entity decoded, <rPh> stripped
        assertTrue(rows[0].size <= 4) // ZZZZ1 skipped safely without OOM
        assertEquals("46357", rows[0][1]) // 1904 serial 44895 shifted +1462 to 46357 (2026-12-01)
    }

    // ---- SMS, Scan, Brands, Icons, Settings ----

    @Test fun paymentTextsDebitCardRefundAndRupeeCurrency() {
        val today = LocalDate.of(2026, 12, 1)
        // "debit card" in a refund alert must be money IN (out = false)
        val refund = PaymentTextRules.read("AD-HDFCBK", "Refund of Rs.500.00 credited to your debit card XX1234 from AMAZON on 01-12-26", today)!!
        assertFalse(refund.out)
        assertEquals(50_000L, refund.amountCents)

        // Short sender key "ING" must NOT false-match "VM-SHOPPING"
        assertNull(PaymentTextRules.bankOf("VM-SHOPPING", "Paid $10.00 at Store"))

        // Rupee disambiguation respects PKR budget currency
        Money.currencyCode = "PKR"
        val pkr = PaymentTextRules.read("BANK", "Paid Rs. 1,500 at Daraz", today)!!
        assertEquals("PKR", pkr.currency)
    }

    @Test fun aiReplyAndScanParsingHardening() {
        // Balanced bracket scanner ignores trailing chatter "[note]"
        val obj = AiReply.objectIn("""Here you go: {"merchant":"Cafe","total":12.50} [note: inferred]""")
        assertNotNull(obj)
        assertEquals(1250L, obj!!["total"].cents())

        // Overflow / NaN string safely rejected instead of crashing
        assertNull(JsonPrimitive("99999999999999999999999999").cents())
        assertNull(JsonPrimitive("NaN").cents())

        // ReceiptDates upcoming=true accepts future billing date
        val today = LocalDate.of(2026, 12, 1)
        val hits = ReceiptDates(dayFirst = false).findDates(listOf("Next billing date: Jan 15, 2027"), today)
        assertEquals(LocalDate.of(2027, 1, 15), hits.single().date)

        // ReceiptParser.combine preserves SUBSCRIPTION kind
        val parser = ReceiptParser(null)
        val subPass = ScanResult(ScanKind.SUBSCRIPTION, "Netflix", null, 1599, today, BillingCycle.MONTHLY, today.plusMonths(1), null, listOf(1599), 8, "Netflix monthly")
        val emptyPass = ScanResult(ScanKind.PURCHASE, null, null, null, null, null, null, null, emptyList(), 0, "")
        assertEquals(ScanKind.SUBSCRIPTION, parser.combine(listOf(subPass, emptyPass)).kind)

        // SmartScanParser.merge does not overwrite OCR merchant with payment-card brand
        val ocr = ScanResult(ScanKind.PURCHASE, "Local Bakery", null, 850, today, null, null, null, listOf(850), 0, "Local Bakery\nVisa 8.50")
        val ai = SmartFields(kind = ScanKind.PURCHASE, merchant = "Visa", totalCents = 850)
        val merged = SmartScanParser.merge(ocr, ai, null)
        assertEquals("Local Bakery", merged.merchant)
    }

    @Test fun brandMatcherDiacriticsIconRefAndSettingsSanitization() {
        val brand = Brand(id = "cafe-de-flore", name = "Café de Flore", color = 0xFF795548, category = "dining", subscription = false, aliases = listOf("Cafe Flore"))
        val matcher = BrandMatcher(listOf(brand))
        assertEquals(brand, matcher.match("CAFE DE FLORE"))
        assertNull(matcher.match("☕"))

        assertNull(IconRef.parseColor("ZZZZZZ"))
        // Emoji surrogate pair must not be split in half!
        val icon = IconRef.parse("text:#1E88E5:🍕🍔") as IconRef.Text
        assertEquals("🍕🍔", icon.text)

        val sanitized = AppSettings(accentColor = "#ff9500", budgetAlertThresholdPct = 10).sanitized()
        assertEquals("#FF9500", sanitized.accentColor)
        assertEquals(50, sanitized.budgetAlertThresholdPct)
        assertEquals(100, AppSettings(budgetAlertThresholdPct = 100).sanitized().budgetAlertThresholdPct)
        assertEquals("#AF52DE", AppSettings(accentColor = "ff9500").sanitized().accentColor)
    }
}
