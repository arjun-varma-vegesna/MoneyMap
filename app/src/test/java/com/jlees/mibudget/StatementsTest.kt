package com.jlees.mibudget

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.sms.PaymentTextAi
import com.jlees.mibudget.scan.unshouted
import com.jlees.mibudget.statements.Csv
import com.jlees.mibudget.statements.Ofx
import com.jlees.mibudget.statements.Qif
import com.jlees.mibudget.statements.StatementAi
import com.jlees.mibudget.statements.StatementDates
import com.jlees.mibudget.statements.StatementKind
import com.jlees.mibudget.statements.StatementKinds
import com.jlees.mibudget.statements.StatementLines
import com.jlees.mibudget.statements.StatementMerchant
import com.jlees.mibudget.statements.StatementReview
import com.jlees.mibudget.statements.StatementRow
import com.jlees.mibudget.statements.StatementTables
import com.jlees.mibudget.statements.Xlsx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Statement import (1.1.0, issue #1): every kind of statement file read the same way. */
class StatementsTest {
    private lateinit var locale: Locale
    @Before fun setUp() { locale = Locale.getDefault(); Locale.setDefault(Locale.UK) }
    @After fun tearDown() { Locale.setDefault(locale); Money.currencyCode = "USD" }

    @Test fun indianCsvWithAccountDetailsFirst() {
        val csv = """
            Account Statement,,,,,
            Account No: XXXX1234,,,,,
            Date,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.,Closing Balance
            01/12/26,UPI-SWIGGY-swiggy@icici-433212345678,433212345678,450.00,,12340.50
            02/12/26,POS 4567XXXXXXXX1234 AMAZON PAY,000123,"1,250.00",,11090.50
            03/12/26,NEFT CR-SALARY ACME LTD,N123,,"50,000.00",61090.50
        """.trimIndent()
        val table = Csv.parse(csv)
        val layout = StatementTables.guess(table)!!
        val rows = StatementTables.rows(table, layout)
        assertEquals(3, rows.size)
        assertEquals(45_000L, rows[0].amountCents); assertTrue(rows[0].out); assertEquals(LocalDate.of(2026, 12, 1), rows[0].date)
        assertEquals(125_000L, rows[1].amountCents) // a quoted "1,250.00"
        assertFalse(rows[2].out) // the salary is money in
        assertEquals(2, layout.header) // the two lines of account details are skipped
    }

    @Test fun dayFirstCsvOnAUsPhone() {
        // a US phone reads 28/11/26 too, and a balance of 61090.50 isn't a spreadsheet day number
        Locale.setDefault(Locale.US)
        val csv = "Account No: XXXX1234,,,,,\nDate,Narration,Chq./Ref.No.,Withdrawal Amt.,Deposit Amt.,Closing Balance\n" +
            "28/11/26,UPI-ZOMATO,433212345678,320.00,,12340.50\n29/11/26,BIG BAZAAR,000123,\"1,250.00\",,11090.50\n30/11/26,SALARY ACME,N123,,\"50,000.00\",61090.50"
        val table = Csv.parse(csv)
        val layout = StatementTables.guess(table)!!
        assertEquals(1, layout.header); assertEquals(0, layout.date); assertEquals(1, layout.description); assertEquals(3, layout.debit)
        val rows = StatementTables.rows(table, layout)
        assertEquals(LocalDate.of(2026, 11, 28), rows[0].date); assertEquals(32_000L, rows[0].amountCents)
        assertEquals(50_000_00L, StatementTables.amountOf("50000")) // plain digits are an amount
    }

    @Test fun usCardCsvWithSignedAmounts() {
        Locale.setDefault(Locale.US) // 12/01 vs 12/03 can't be told apart by the numbers: a US phone reads month first
        val csv = "Transaction Date,Post Date,Description,Category,Type,Amount\n12/01/2026,12/02/2026,STARBUCKS STORE 1234,Food & Drink,Sale,-12.40\n12/03/2026,12/03/2026,PAYMENT THANK YOU,,Payment,500.00"
        val table = Csv.parse(csv)
        val layout = StatementTables.guess(table)!!
        val rows = StatementTables.rows(table, layout)
        assertEquals(LocalDate.of(2026, 12, 1), rows[0].date)
        assertTrue(rows[0].out); assertFalse(rows[1].out)
        assertEquals("STARBUCKS STORE 1234", rows[0].description)
    }

    @Test fun europeanCsvWithSemicolons() {
        val csv = "Datum;Beschreibung;Betrag\n01.12.2026;REWE Markt;-45,20\n02.12.2026;Gehalt;2500,00"
        val rows = Csv.parse(csv).let { StatementTables.rows(it, StatementTables.guess(it)!!) }
        assertEquals(4_520L, rows[0].amountCents); assertTrue(rows[0].out); assertFalse(rows[1].out)
    }

    @Test fun datesWithATimeAndRevolut() {
        // re-audit B15: a time after the date, in any format
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("2026-12-01 14:03:22"))
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("1 Dec 2026 14:03"))
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("Dec 1, 2026 2:03 PM"))
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("2026/12/01 14:03"))
        assertEquals(LocalDate.of(2026, 12, 1), StatementDates.parse("2026-12-01T14:03:22.000Z"))
        // Revolut's export; re-audit B16: its declined payment isn't offered
        val csv = "Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance\n" +
            "CARD_PAYMENT,Current,2026-12-01 14:03:22,2026-12-02 09:11:05,Tesco,-15.20,0.00,GBP,COMPLETED,840.10\n" +
            "CARD_PAYMENT,Current,2026-12-02 18:20:00,,Pret A Manger,-6.40,0.00,GBP,DECLINED,840.10\n" +
            "TOPUP,Current,2026-12-02 10:00:00,2026-12-02 10:00:01,Top-up by *1234,100.00,0.00,GBP,COMPLETED,940.10"
        val table = Csv.parse(csv)
        val rows = StatementTables.rows(table, StatementTables.guess(table)!!)
        assertEquals(listOf("Tesco", "Top-up by *1234"), rows.map { it.description })
        assertEquals(1_520L, rows[0].amountCents); assertTrue(rows[0].out); assertFalse(rows[1].out)
    }

    @Test fun aMerchantColumnBeatsADescription() {
        // re-audit B18: Wise's "Merchant" over its long "Description"; an empty "Payee Name" and your own account's name don't count
        val csv = "Date,Amount,Description,Account Name,Payee Name,Merchant\n" +
            "01-12-2026,-12.30,Card transaction of 12.30 EUR issued by Lidl,My Current Account,,Lidl\n" +
            "02-12-2026,-4.10,Card transaction of 4.10 EUR issued by Cafe Nero,My Current Account,,Cafe Nero"
        val table = Csv.parse(csv)
        assertEquals(listOf("Lidl", "Cafe Nero"), StatementTables.rows(table, StatementTables.guess(table)!!).map { it.description })
    }

    @Test fun nameColumnsThatArentWhoWasPaid() {
        // re-audit B20: "Bank Name" and "Category Name" aren't merchants; a plain "Name" is
        fun names(csv: String) = Csv.parse(csv).let { t -> StatementTables.rows(t, StatementTables.guess(t)!!).map { it.description } }
        assertEquals(listOf("STARBUCKS STORE 1234", "AMAZON PAY INDIA"),
            names("Date,Description,Amount,Bank Name\n01/12/2026,STARBUCKS STORE 1234,-5.75,HDFC Bank\n02/12/2026,AMAZON PAY INDIA,-25.00,HDFC Bank"))
        assertEquals(listOf("STARBUCKS STORE 1234", "AMAZON PAY INDIA"),
            names("Date,Description,Amount,Category Name\n01/12/2026,STARBUCKS STORE 1234,-5.75,Coffee\n02/12/2026,AMAZON PAY INDIA,-25.00,Shopping"))
        assertEquals(listOf("Whole Foods", "Netflix"),
            names("date,name,amount,status,category\n2026-12-01,Whole Foods,-42.10,posted,Groceries\n2026-12-02,Netflix,-15.49,posted,Streaming"))
    }

    @Test fun aDrCrColumnSaysWhichWay() {
        // re-audit B21: unsigned amounts beside a direction column (Indian banks' "Dr/Cr", Mint's "debit"/"credit")
        val icici = Csv.parse("Transaction Date,Description,Amount,Dr/Cr\n01/12/2026,UPI/SWIGGY/433212345678,450.00,DR\n02/12/2026,NEFT-SALARY ACME,50000.00,CR")
        val layout = StatementTables.guess(icici)!!
        assertEquals(3, layout.direction)
        val rows = StatementTables.rows(icici, layout)
        assertTrue(rows[0].out); assertFalse(rows[1].out); assertEquals(5_000_000L, rows[1].amountCents)
        // re-audit B22: and Mint's "Account Name" isn't the merchant either
        val mint = Csv.parse("\"Date\",\"Description\",\"Original Description\",\"Amount\",\"Transaction Type\",\"Category\",\"Account Name\"\n" +
            "\"12/01/2026\",\"Starbucks\",\"STARBUCKS STORE 1234\",\"5.75\",\"debit\",\"Coffee Shops\",\"Chase Checking\"\n" +
            "\"12/02/2026\",\"Acme Payroll\",\"ACME PAYROLL\",\"2000.00\",\"credit\",\"Paycheck\",\"Chase Checking\"")
        val m = StatementTables.rows(mint, StatementTables.guess(mint)!!)
        assertTrue(m[0].out); assertFalse(m[1].out) // the paycheck is money in
        assertFalse(m.any { it.description == "Chase Checking" })
        // re-audit B23: Quicken's "Clr" column of "c" (cleared) isn't a direction; nor is one that only ever says DR
        val quicken = Csv.parse("Date,Payee,Category,Amount,Clr\n12/01/2026,Starbucks,Coffee,-5.75,c\n12/02/2026,Safeway,Groceries,-82.10,c\n12/03/2026,Acme Payroll,Salary,2000.00,c")
        val q = StatementTables.guess(quicken)!!
        assertNull(q.direction)
        assertEquals(listOf(true, true, false), StatementTables.rows(quicken, q).map { it.out })
        val allDr = Csv.parse("Date,Description,Amount,Dr/Cr\n01/12/2026,SWIGGY,450.00,DR\n02/12/2026,ZOMATO,300.00,DR")
        assertTrue(StatementTables.rows(allDr, StatementTables.guess(allDr)!!).all { it.out }) // still money out
        // re-audit B24: HDFC's card CSV leaves "Debit / Credit" blank for charges and says "Cr" for payments
        val hdfcCard = Csv.parse("Date,Transaction Description,Amount,Debit / Credit\n01/12/2026,AMAZON PAY INDIA PRIVA BANGALORE,1299.00,\n" +
            "02/12/2026,SWIGGY BANGALORE,450.00,\n03/12/2026,PAYMENT RECEIVED - THANK YOU,5000.00,Cr")
        assertEquals(listOf(true, true, false), StatementTables.rows(hdfcCard, StatementTables.guess(hdfcCard)!!).map { it.out })
        // a layout remembered before the direction column existed still loads
        val old = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString(com.jlees.mibudget.statements.CsvLayout.serializer(), """{"date":0,"description":1,"amount":2,"negativeIsOut":true,"header":0}""")
        assertNull(old.direction)
    }

    @Test fun ofx() {
        val ofx = """
            OFXHEADER:100
            <OFX><BANKMSGSRSV1><STMTTRNRS><STMTRS><BANKTRANLIST>
            <STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261201120000<TRNAMT>-12.40<FITID>1<NAME>STARBUCKS</STMTTRN>
            <STMTTRN><TRNTYPE>CREDIT<DTPOSTED>20261203<TRNAMT>500.00<FITID>2<NAME>PAYROLL</STMTTRN>
            </BANKTRANLIST></STMTRS></STMTTRNRS></BANKMSGSRSV1></OFX>
        """.trimIndent()
        val rows = Ofx.rows(ofx)
        assertEquals(2, rows.size)
        assertEquals(1_240L, rows[0].amountCents); assertTrue(rows[0].out); assertEquals("STARBUCKS", rows[0].description)
        assertFalse(rows[1].out)
    }

    @Test fun qif() {
        val qif = "!Type:Bank\nD12/01/2026\nT-12.40\nPStarbucks\n^\nD12/03/2026\nT500.00\nPPayroll\n^\n"
        val rows = Qif.rows(qif)
        assertEquals(2, rows.size); assertEquals(LocalDate.of(2026, 12, 1), rows[0].date); assertTrue(rows[0].out)
    }

    @Test fun excelXlsx() {
        val shared = """<sst><si><t>Date</t></si><si><t>Description</t></si><si><t>Amount</t></si><si><t>SWIGGY</t></si></sst>"""
        val sheet = """<worksheet><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c></row>
            <row r="2"><c r="A2"><v>46357</v></c><c r="B2" t="s"><v>3</v></c><c r="C2"><v>-450</v></c></row>
            </sheetData></worksheet>"""
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("xl/sharedStrings.xml")); z.write(shared.toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml")); z.write(sheet.toByteArray()); z.closeEntry()
            }
        }.toByteArray()
        assertEquals(StatementKind.XLSX, StatementKinds.detect("statement.xlsx", bytes))
        val table = Xlsx.table(bytes)
        assertEquals(listOf("Date", "Description", "Amount"), table[0])
        val rows = StatementTables.rows(table, StatementTables.guess(table)!!)
        assertEquals(LocalDate.of(2026, 12, 1), rows.single().date) // Excel's day number 46357
        assertEquals(45_000L, rows.single().amountCents)
    }

    @Test fun anXlsxThatUnpacksTooBigIsRefused() {
        // audit X1: a sheet of zeros that unpacks past the limit stops there instead of filling memory
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                val block = ByteArray(1_000_000)
                repeat((Xlsx.MAX_UNPACKED / block.size).toInt() + 2) { z.write(block) }
                z.closeEntry()
            }
        }.toByteArray()
        assertTrue(bytes.size < 1_000_000) // small on disk
        assertTrue(runCatching { Xlsx.table(bytes) }.isFailure)
    }

    @Test fun pdfLinesWithABalanceColumn() {
        val lines = listOf(
            "HDFC BANK Statement of account",
            "01 Dec 2026 UPI/SWIGGY/433212345678 450.00 12,340.50",
            "02/12/2026 AMAZON PAY INDIA 1,250.00 Dr 11,090.50",
            "03 Dec SALARY ACME LTD 50,000.00 Cr 61,090.50",
            "Total Debits 1,700.00",
        )
        val rows = StatementLines.rows(lines, year = 2026)
        assertEquals(3, rows.size)
        assertEquals(45_000L, rows[0].amountCents); assertTrue(rows[0].out) // the first amount, not the balance
        assertTrue(rows[1].out); assertFalse(rows[2].out)
        assertEquals(LocalDate.of(2026, 12, 3), rows[2].date) // a date with no year takes the statement's
        assertEquals(170_000L, StatementLines.printedDebits(lines))
    }

    @Test fun merchantsFromBankDescriptions() {
        assertEquals("Swiggy", StatementMerchant.clean("UPI/433212345678/SWIGGY/swiggy@icici/Payment"))
        assertEquals("Amazon Pay", StatementMerchant.clean("POS 4567XXXXXXXX1234 AMAZON PAY"))
        assertEquals("Starbucks Store", StatementMerchant.clean("STARBUCKS STORE 1234"))
        assertEquals("REWE Markt", StatementMerchant.clean("REWE Markt")) // mixed case is kept as written
        assertEquals("Zomato", StatementMerchant.clean("UPI-ZOMATO-zomato@hdfc-433212345678")) // HDFC's hyphens
        assertEquals("Salary Acme Ltd", StatementMerchant.clean("NEFT CR-SALARY ACME LTD"))
        assertEquals("7-Eleven", StatementMerchant.clean("7-Eleven"))
        // one rule for names everywhere (String.unshouted): short capitals stay, all lower case is titled
        assertEquals("KFC", StatementMerchant.clean("KFC"))
        assertEquals("Starbucks Store", "STARBUCKS STORE".unshouted())
        assertEquals("Swiggy", "swiggy".unshouted())
        assertEquals("REWE Markt", "REWE Markt".unshouted())
        // re-audit B17: SBI's UPI rows name the shop, not the transfer
        assertEquals("Zomato", StatementMerchant.clean("TO TRANSFER-UPI/DR/433212345678/ZOMATO/YESB/zomato@ybl/Payment--"))
        assertEquals("Salary", StatementMerchant.clean("BY TRANSFER-NEFT*SALARY"))
    }

    @Test fun whatKindOfFile() {
        assertEquals(StatementKind.PDF, StatementKinds.detect("x", "%PDF-1.7".toByteArray()))
        assertEquals(StatementKind.OFX, StatementKinds.detect("x.qfx", "OFXHEADER:100".toByteArray()))
        assertEquals(StatementKind.QIF, StatementKinds.detect("x", "!Type:Bank".toByteArray()))
        assertEquals(StatementKind.CSV, StatementKinds.detect("x.csv", "Date,Amount\n".toByteArray()))
        assertEquals(StatementKind.XLS, StatementKinds.detect("x.xls", byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())))
        assertEquals(StatementKind.IMAGE, StatementKinds.detect("x", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test fun theChecklist() {
        val swiggy = PurchaseEntity(merchant = "Swiggy", amountCents = 50_000, date = LocalDate.of(2026, 11, 28))
        val rows = listOf(
            StatementRow(LocalDate.of(2026, 11, 28), "UPI/SWIGGY/433212345678", 50_000, out = true),  // already saved
            StatementRow(LocalDate.of(2026, 11, 30), "BIG BAZAAR", 125_000, out = true),               // new
            StatementRow(LocalDate.of(2026, 12, 1), "SALARY ACME LTD", 5_000_000, out = false),        // money in, refunds nothing
            StatementRow(LocalDate.of(2026, 12, 2), "REFUND SWIGGY", 10_000, out = false),             // refunds Swiggy
            StatementRow(LocalDate.of(2026, 12, 3), "REFUND SWIGGY", 15_000, out = false),             // and again
        )
        val items = StatementReview.candidates(rows, listOf(swiggy))
        assertEquals(4, items.size) // the salary isn't offered
        val dup = items.single { it.row.amountCents == 50_000L }
        assertTrue(dup.duplicate); assertFalse(dup.checked)
        assertTrue(items.single { it.merchant == "Big Bazaar" }.checked)
        // audit B7: two refunds of one purchase add up, rather than the second replacing the first
        assertEquals(mapOf(swiggy to 25_000L), StatementReview.refunds(items.filter { it.checked }))
    }

    @Test fun aPdfPageGeminiNanoMissedIsStillRead() {
        // audit B5: Nano read page 1, came back empty on page 2: page 2's own text is used
        val nano = listOf(StatementRow(LocalDate.of(2026, 12, 1), "SWIGGY", 45_000, out = true, byAi = true))
        val page2 = listOf("02/12/2026 AMAZON PAY INDIA 1,250.00 Dr 11,090.50")
        val rows = StatementLines.pages(listOf(nano to listOf("ignored"), emptyList<StatementRow>() to page2), 2026)
        assertEquals(2, rows.size); assertEquals(125_000L, rows[1].amountCents)
    }

    @Test fun geminiNanoReplies() {
        val rows = StatementAi.parse("""Here: [{"date":"2026-12-01","description":"SWIGGY","amount":450,"direction":"out"},{"date":"2026-12-03","description":"SALARY","amount":"50,000.00","direction":"in"},{"date":"bad","amount":1}]""", LocalDate.of(2026, 12, 5))
        assertEquals(2, rows.size); assertTrue(rows[0].byAi); assertFalse(rows[1].out); assertEquals(5_000_000L, rows[1].amountCents)
        val t = PaymentTextAi.parse("""{"payment": true, "direction": "out", "amount": 89, "currency": "INR", "merchant": "Chai Point", "last4": "XX1234", "date": "2026-12-01"}""", LocalDate.of(2026, 12, 2))
        assertNotNull(t); assertEquals(8_900L, t!!.amountCents); assertEquals("1234", t.last4); assertTrue(t.byAi)
        assertNull(PaymentTextAi.parse("""{"payment": false}""", LocalDate.of(2026, 12, 2)))
        assertNull(PaymentTextAi.parse("no idea", LocalDate.of(2026, 12, 2)))
    }
}
