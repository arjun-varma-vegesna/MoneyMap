package com.jlees.mibudget

import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.domain.Currencies
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.scan.ReceiptParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** Every currency (1.1.0, issues #2 RON and #3 IDR): the list, decimals, reading and search. */
class CurrenciesTest {
    private lateinit var locale: Locale
    @Before fun setUp() { locale = Locale.getDefault(); Locale.setDefault(Locale.US) }
    @After fun tearDown() { Money.currencyCode = "USD"; Locale.setDefault(locale) }

    @Test fun everyConverterCurrencyIsOffered() {
        assertTrue(Currencies.ALL.size > 150)
        assertTrue("RON" in Currencies.ALL && "IDR" in Currencies.ALL && "USD" in Currencies.ALL)
        assertEquals("RON", AppSettings(currency = "ron").sanitized().currency)
        assertEquals("IDR", AppSettings(currency = "IDR").sanitized().currency)
        assertEquals("USD", AppSettings(currency = "CNH").sanitized().currency) // not one Android can format
    }

    @Test fun currenciesWithoutCentsInUseAreWhole() {
        assertEquals(0, Currencies.fractionDigits("IDR")) // officially 2, never used
        assertEquals(0, Currencies.fractionDigits("JPY"))
        assertEquals(2, Currencies.fractionDigits("RON"))
        assertEquals(2, Currencies.fractionDigits("BHD")) // 3 officially; amounts are kept in hundredths
        Money.currencyCode = "IDR"
        assertFalse(Money.format(1_500_000).contains(".00"))
        assertTrue(Money.format(1_500_000).contains("15,000"))
        assertEquals("15000", Money.toInput(1_500_000))
        assertEquals("0", Money.zeroInput())
    }

    @Test fun readingFollowsTheCurrency() {
        Money.currencyCode = "IDR"
        assertEquals(1_500_000L, Money.parse("Rp 15.000")) // fifteen thousand, not fifteen
        assertEquals(1_500_000L, Money.parse("15,000"))
        assertEquals(250_000_000L, Money.parse("Rp2.500.000"))
        Money.currencyCode = "USD"
        assertEquals(1_500L, Money.parse("15.000")) // with cents, as before
        assertEquals(1_250L, Money.parse("12,50"))
    }

    @Test fun aPrefixsDotIsNoDecimalPoint() {
        assertEquals(50_000L, Money.parse("Rs.500")) // was 0.50
        assertEquals(50_000L, Money.parse("Rs.500.00"))
        // a separator before the digits is still a decimal point (audit B1: ".50" was read as 50.00)
        assertEquals(50L, Money.parse(".50")); assertEquals(99L, Money.parse("$.99")); assertEquals(99L, Money.parse(",99"))
        assertEquals(123_450L, Money.parse("INR 1,234.50"))
    }

    @Test fun rupiahReceiptsAreRead() {
        Money.currencyCode = "IDR"
        val r = ReceiptParser(null).parse(listOf("TOKO MAJU", "Nasi Goreng 25.000", "Es Teh 5.000", "TOTAL 30.000"), java.time.LocalDate.of(2026, 12, 2))
        assertEquals(3_000_000L, r.amountCents)
    }

    @Test fun searchFindsByNameCodeOrSymbol() {
        assertTrue(Currencies.matches("IDR", "Indonesian Rupiah", "Rp", "rupiah"))
        assertTrue(Currencies.matches("IDR", "Indonesian Rupiah", "Rp", "idr"))
        assertTrue(Currencies.matches("IDR", "Indonesian Rupiah", "Rp", "Rp"))
        assertFalse(Currencies.matches("IDR", "Indonesian Rupiah", "Rp", "leu"))
        assertTrue(Currencies.matches("RON", "Romanian Leu", "RON", " "))
    }
}
