package com.jlees.mibudget.email

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailTransactionParserTest {

    @Test
    fun `parses HTML bank debit alert email`() {
        val msg = EmailMessage(
            id = "m1",
            provider = EmailProvider.GMAIL,
            sender = "alerts@hdfcbank.net",
            subject = "Transaction Alert: Card ending 1234",
            body = "<html><body><p>Dear Customer, Rs. 1,250.50 was debited from your HDFC Card ending 1234 at AMAZON on 01-01-2027.</p></body></html>",
            receivedEpochMs = 1798761600000L,
        )
        val parsed = EmailTransactionParser.parse(msg)
        assertNotNull(parsed)
        assertTrue(parsed!!.out)
        assertEquals(125050L, parsed.amountCents)
        assertEquals("1234", parsed.last4)
    }

    @Test
    fun `parses Zoho refund email as money in`() {
        val msg = EmailMessage(
            id = "z1",
            provider = EmailProvider.ZOHO_MAIL,
            sender = "noreply@icicibank.com",
            subject = "Refund processed",
            body = "INR 500.00 credited as refund from SWIGGY to your A/c XX4321 on 01-01-2027.",
            receivedEpochMs = 1798761600000L,
        )
        val parsed = EmailTransactionParser.parse(msg)
        assertNotNull(parsed)
        assertFalse(parsed!!.out)
        assertEquals(50000L, parsed.amountCents)
    }

    @Test
    fun `ignores OTP and promotional newsletters`() {
        val otp = EmailMessage(
            id = "m2",
            provider = EmailProvider.GMAIL,
            sender = "alerts@bank.com",
            subject = "OTP for transaction",
            body = "Your one time password is 482910 for Rs. 500. Do not share this code.",
            receivedEpochMs = 1798761600000L,
        )
        val promo = EmailMessage(
            id = "m3",
            provider = EmailProvider.GMAIL,
            sender = "news@store.com",
            subject = "Weekend Sale Digest - Unsubscribe anytime",
            body = "Save up to 50% on shoes! Click to view offer.",
            receivedEpochMs = 1798761600000L,
        )
        assertNull(EmailTransactionParser.parse(otp))
        assertNull(EmailTransactionParser.parse(promo))
    }

    @Test
    fun `parses Axis Bank debit alert even with OTP and disclaimer footer`() {
        val msg = EmailMessage(
            id = "axis1",
            provider = EmailProvider.ZOHO_MAIL,
            sender = "alerts@axisbank.com",
            subject = "INR 12377.26 was debited from your A/c no. XX5060.",
            body = """
                <html><body>
                <p>Dear Customer,</p>
                <p>INR 12377.26 has been debited from A/c no. XX5060 on 01-01-2027.</p>
                <p>Disclaimer: Do not share your OTP, CVV or PIN with anyone. Pre-approved loan offer available.</p>
                </body></html>
            """.trimIndent(),
            receivedEpochMs = 1798761600000L,
        )
        val parsed = EmailTransactionParser.parse(msg)
        assertNotNull(parsed)
        assertTrue(parsed!!.out)
        assertEquals(1237726L, parsed.amountCents)
        assertEquals("5060", parsed.last4)
    }

    @Test
    fun `parses Axis Bank credit alert`() {
        val msg = EmailMessage(
            id = "axis2",
            provider = EmailProvider.ZOHO_MAIL,
            sender = "alerts@axisbank.com",
            subject = "Credit transaction alert for Axis Bank A/c",
            body = "<p>INR 11000.00 has been credited to your A/c XX5060 on 01-01-2027. Do not share OTP.</p>",
            receivedEpochMs = 1798761600000L,
        )
        val parsed = EmailTransactionParser.parse(msg)
        assertNotNull(parsed)
        assertFalse(parsed!!.out)
        assertEquals(1100000L, parsed.amountCents)
        assertEquals("5060", parsed.last4)
    }
}
