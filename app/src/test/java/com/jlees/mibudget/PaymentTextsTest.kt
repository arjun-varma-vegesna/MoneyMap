package com.jlees.mibudget

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.domain.PurchaseMatch
import com.jlees.mibudget.sms.PaymentText
import com.jlees.mibudget.sms.PaymentTextRules
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Payment texts (1.1.0, issue #1): the formats banks in India, the US, the UK and Europe send. */
class PaymentTextsTest {
    private val day = LocalDate.of(2026, 12, 2)
    private fun read(sender: String, body: String) = PaymentTextRules.read(sender, body, day)
    @After fun tearDown() { Money.currencyCode = "USD" }

    @Test fun hdfcUpiSent() {
        val t = read("VM-HDFCBK", "Sent Rs.500.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 01/12/26\nRef 433212345678\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808")!!
        assertEquals(50_000L, t.amountCents); assertTrue(t.out)
        assertEquals("Swiggy", t.merchant); assertEquals("1234", t.last4); assertEquals("HDFC", t.bank)
        assertEquals(LocalDate.of(2026, 12, 1), t.date); assertEquals("INR", t.currency)
    }

    @Test fun hdfcCardSpent() {
        val t = read("AD-HDFCBK", "Spent Rs.1,250.00 On HDFC Bank Card 1234 At AMAZON On 2026-12-01:10:23:11.Not You? To Block+Reissue Call 18002323232")!!
        assertEquals(125_000L, t.amountCents); assertEquals("Amazon", t.merchant); assertEquals("1234", t.last4)
        assertEquals(LocalDate.of(2026, 12, 1), t.date)
    }

    @Test fun iciciUpiDebit() {
        val t = read("JM-ICICIB", "ICICI Bank Acct XX123 debited for Rs 250.00 on 01-Dec-26; SWIGGY credited. UPI:433212345678. Call 18002662 for dispute. SMS BLOCK 123 to 9215676766.")!!
        assertTrue(t.out) // the account was debited; the merchant was credited
        assertEquals(25_000L, t.amountCents); assertEquals("Swiggy", t.merchant); assertEquals("123", t.last4); assertEquals("ICICI", t.bank)
    }

    @Test fun iciciCreditCard() {
        val t = read("AX-ICICIT", "INR 1,299.00 spent using ICICI Bank Card XX1234 on 01-Dec-26 on AMAZON. Avl Limit: INR 98,700.00. If not you, call 1800 2662/SMS BLOCK 1234 to 9215676766")!!
        assertEquals(129_900L, t.amountCents) // not the available limit
        assertEquals("Amazon", t.merchant); assertEquals("1234", t.last4)
    }

    @Test fun sbiWithNoCurrency() {
        val t = read("JD-SBIUPI", "Dear UPI user A/C X1234 debited by 120.0 on date 01Dec26 trf to ZOMATO Refno 433212345678. If not u? call 1800111109. -SBI")!!
        assertEquals(12_000L, t.amountCents); assertEquals("Zomato", t.merchant); assertEquals("1234", t.last4); assertEquals("SBI", t.bank)
        assertEquals(LocalDate.of(2026, 12, 1), t.date)
    }

    @Test fun axisUpiReference() {
        val t = read("VK-AXISBK", "INR 499.00 debited A/c no. XX1234 01-12-26, 10:12:45 UPI/P2M/433212345678/NETFLIX Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank")!!
        assertEquals(49_900L, t.amountCents); assertEquals("Netflix", t.merchant); assertEquals("Axis", t.bank)
    }

    @Test fun kotakAndPaytmVpas() {
        assertEquals("Uber", read("BZ-KOTAKB", "Sent Rs.300.00 from Kotak Bank AC X1234 to uber@axisbank on 01-12-26.UPI Ref 433212345678. Not you, https://kotak.com/KBANKT/Fraud")!!.merchant)
        val p = read("VM-PAYTMB", "Paid Rs.89 to Starbucks from Paytm Payments Bank a/c 1234. UPI Ref:433212345678")!!
        assertEquals(8_900L, p.amountCents) // "Rs.89": the dot is the abbreviation's, not a decimal point
        assertEquals("Starbucks", p.merchant); assertEquals("Paytm", p.bank)
    }

    @Test fun usCardAlerts() {
        val chase = read("Chase", "Chase: You made a \$12.40 transaction with STARBUCKS on Dec 1, 2026 at 8:15 AM ET.")!!
        assertEquals(1_240L, chase.amountCents); assertEquals("Starbucks", chase.merchant); assertEquals(LocalDate.of(2026, 12, 1), chase.date)
        val bofa = read("73981", "Bank of America: A \$25.00 purchase at TARGET was made with your debit card ending in 1234.")!!
        assertEquals("Target", bofa.merchant); assertEquals("1234", bofa.last4); assertEquals("Bank of America", bofa.bank)
        assertEquals("Netflix.com", read("227898", "Capital One: A charge of \$9.99 at NETFLIX.COM was made on your Quicksilver card ending in 1234.")!!.merchant)
    }

    @Test fun ukAndEurope() {
        val uk = read("Barclays", "Barclays: You spent £15.20 at TESCO on your card ending 1234.")!!
        assertEquals(1_520L, uk.amountCents); assertEquals("Tesco", uk.merchant); assertEquals("GBP", uk.currency)
        val eu = read("Revolut", "Payment of €8,50 at Lidl with card ·1234")!!
        assertEquals(850L, eu.amountCents); assertEquals("Lidl", eu.merchant)
        val ro = read("BT24", "Tranzactie aprobata: 45,00 RON la KAUFLAND, card ****1234")!!
        assertEquals(4_500L, ro.amountCents); assertEquals("Kaufland", ro.merchant); assertEquals("RON", ro.currency); assertEquals("1234", ro.last4)
    }

    @Test fun moneyComingIn() {
        val t = read("VM-HDFCBK", "Rs.500.00 credited to HDFC Bank A/c XX1234 on 03-12-26 by VPA swiggy@icici (UPI Ref No 433298765432).")!!
        assertFalse(t.out); assertEquals("Swiggy", t.merchant)
    }

    @Test fun whatIsntAPaymentIsIgnored() {
        assertNull(read("AD-HDFCBK", "123456 is your OTP for txn of Rs 500.00 at AMAZON. Do not share it with anyone."))
        assertNull(read("AD-HDFCBK", "Your txn of Rs 500.00 at AMAZON was declined due to insufficient funds."))
        assertNull(read("VM-ICICIB", "Rs 199.00 will be debited from your account on 05-12-26 for NETFLIX AutoPay."))
        assertNull(read("VM-PAYTMB", "Rahul has requested Rs 500 from you via UPI. Pay now on Paytm."))
        assertNull(read("VM-SBIINB", "Your A/c X1234 Avl Bal is Rs 10,000.00 as on 01-12-26."))
        assertNull(read("Mom", "can you bring milk"))
    }

    @Test fun rupiahTexts() {
        val t = read("BCA", "Transaksi debit Rp 150.000 di INDOMARET pada 01/12/26. Bukan Anda? Hub 1500888")
        // "Transaksi debit" carries the payment word; "di" isn't a merchant pattern, so only the amount is sure
        assertEquals(15_000_000L, t!!.amountCents); assertEquals("IDR", t.currency)
    }

    @Test fun moneyInIsNeverAPurchase() {
        // audit B3: "transaction"/"txn" don't say which way; a credit word does
        assertFalse(read("AD-HDFCBK", "Txn of INR 500.00 credited to A/c XX1234 on 01-12-26. -HDFC")!!.out)
        assertFalse(read("AD-HDFCBK", "UPI transaction: Rs 500 received from RAHUL in A/c XX1234")!!.out)
        assertTrue(read("AD-HDFCBK", "Transaction of Rs 250.00 at AMAZON on card XX1234")!!.out) // nothing says in: out
        // paying off the card isn't a purchase
        assertNull(read("AD-ICICIB", "Payment of Rs 2000 received on your credit card XX9876. Thank you"))
        assertNull(read("AD-ICICIB", "Thank you for your payment of INR 2,000.00 towards your card XX9876"))
    }

    @Test fun refundsNameTheShop() {
        // audit B8: the refund's merchant, so it can be matched to the purchase
        assertEquals("Amazon", read("AD-HDFCBK", "Rs 1500 has been credited to your card XX1234 as refund from AMAZON on 01-12-26")!!.merchant)
    }

    @Test fun aCurrencyAfterDebitedForIsKept() {
        // audit B9: "debited for Rs.250" says rupees
        assertEquals("INR", read("AD-HDFCBK", "Your a/c XX1234 is debited for Rs.250 on 01-12-26 and credited to SWIGGY")!!.currency)
    }

    @Test fun foundInMessagesCountsAgainWhenReadingIsTurnedOn() {
        // re-audit B12: the once-a-minute limit gives way when the setting or the permission changes
        val off = com.jlees.mibudget.ui.purchases.FoundTextsKey(seenAt = 5, on = false, permitted = false)
        val on = off.copy(on = true, permitted = true)
        assertFalse(com.jlees.mibudget.ui.purchases.foundTextsDue(off, lastAt = 1_000, key = off, now = 30_000)) // nothing changed
        assertTrue(com.jlees.mibudget.ui.purchases.foundTextsDue(off, lastAt = 1_000, key = on, now = 30_000)) // turned on
        assertTrue(com.jlees.mibudget.ui.purchases.foundTextsDue(on, lastAt = 1_000, key = on.copy(seenAt = 9), now = 30_000)) // list opened
        assertTrue(com.jlees.mibudget.ui.purchases.foundTextsDue(on, lastAt = 1_000, key = on, now = 61_000)) // a minute on
    }

    @Test fun aTextsOwnCardBeatsTheMerchantsUsualOne() {
        // re-audit B13: with "Add It" offered for the text's card, the merchant's last method isn't filled in over it
        val form = com.jlees.mibudget.ui.purchases.PurchaseForm(merchant = "Swiggy")
        assertTrue(form.suggestsPaymentMethod)
        assertFalse(form.copy(methodHint = com.jlees.mibudget.ui.purchases.MethodHint("HDFC", "1234")).suggestsPaymentMethod)
        assertFalse(form.copy(paymentTouched = true).suggestsPaymentMethod)
    }

    @Test fun aDateWithoutAYear() {
        // re-audit B19: Bank of America's "on 12/01"
        assertEquals(LocalDate.of(2026, 12, 1), read("BofA", "BofA: Debit card purchase of $8.99 at NETFLIX.COM on 12/01 with card ending 4321.")!!.date)
        assertEquals(day, read("BofA", "Purchase of $8.99 at NETFLIX.COM. Questions? Call us 24/7")!!.date) // not a date: the day it came
    }

    @Test fun matchingSavedPurchases() {
        val swiggy = PurchaseEntity(merchant = "Swiggy", amountCents = 50_000, date = LocalDate.of(2026, 11, 28))
        val sent = PaymentText(50_000, true, "Swiggy", "1234", "HDFC", LocalDate.of(2026, 11, 29))
        assertTrue(PurchaseMatch.alreadyAdded(sent.amountCents, sent.date, listOf(swiggy))) // same amount, a day apart
        assertFalse(PurchaseMatch.alreadyAdded(sent.amountCents, LocalDate.of(2026, 11, 25), listOf(swiggy)))
        val back = PaymentText(20_000, false, "SWIGGY", null, "HDFC", LocalDate.of(2026, 12, 3))
        assertEquals(swiggy, PurchaseMatch.refundFor(back.merchant, back.amountCents, back.date, listOf(swiggy)))
        assertNull(PurchaseMatch.refundFor("Salary", back.amountCents, back.date, listOf(swiggy))) // not a refund: not offered
        assertNull(PurchaseMatch.refundFor(back.merchant, 60_000, back.date, listOf(swiggy))) // more than was paid
        assertNull(PurchaseMatch.refundFor(back.merchant, back.amountCents, LocalDate.of(2027, 3, 1), listOf(swiggy))) // too long after
    }

    @Test fun textsInAnotherCurrencyAreConverted() {
        val inr = read("AD-ICICIB", "INR 1,299.00 spent on ICICI Bank Card XX9876 on 02-Dec-26 at AMAZON. Avl Lmt: INR 50,000")!!
        val usd = PaymentTextRules.inBudgetCurrency(inr, "USD") { if (it == "INR") 0.012 else null }
        assertEquals(1_559L, usd.amountCents); assertEquals(129_900L, usd.originalCents) // ₹1,299 ≈ $15.59
        assertEquals(inr, PaymentTextRules.inBudgetCurrency(inr, "INR") { 2.0 }) // already in the budget's currency
        assertEquals(inr, PaymentTextRules.inBudgetCurrency(inr, "USD") { null }) // no rate: left as written
        // into a currency with no cents: whole rupiah
        assertEquals(0L, PaymentTextRules.inBudgetCurrency(inr, "IDR") { 187.3 }.amountCents % 100)
        // a bare "$" is the budget's own dollar, never converted
        Money.currencyCode = "CAD"
        assertNull(read("RBC", "You spent $12.40 at TIM HORTONS with your card ending 1234")!!.currency)
    }
}
