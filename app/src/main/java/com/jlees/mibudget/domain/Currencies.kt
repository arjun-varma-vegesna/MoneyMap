// Every currency mi. Budget can show amounts in (Settings › Budgeting › Currency), and how many decimals each is
// written with. Pure.
package com.jlees.mibudget.domain

object Currencies {
    /**
     * The ones the currency converter's built-in rates cover that Android also knows (153), by ISO code. A code
     * Android can't format on some phone simply isn't offered there (see the Currency page).
     */
    val ALL: List<String> = listOf(
        "AED", "AFN", "ALL", "AMD", "ANG", "AOA", "ARS", "AUD", "AWG", "AZN", "BAM", "BBD", "BDT", "BHD",
        "BIF", "BMD", "BND", "BOB", "BRL", "BSD", "BTN", "BWP", "BYN", "BZD", "CAD", "CDF", "CHF", "CLP",
        "CNY", "COP", "CRC", "CUP", "CVE", "CZK", "DJF", "DKK", "DOP", "DZD", "EGP", "ERN", "ETB", "EUR",
        "FJD", "FKP", "GBP", "GEL", "GHS", "GIP", "GMD", "GNF", "GTQ", "GYD", "HKD", "HNL", "HTG", "HUF",
        "IDR", "ILS", "INR", "IQD", "IRR", "ISK", "JMD", "JOD", "JPY", "KES", "KGS", "KHR", "KMF", "KPW",
        "KRW", "KWD", "KYD", "KZT", "LAK", "LBP", "LKR", "LRD", "LSL", "LYD", "MAD", "MDL", "MGA", "MKD",
        "MMK", "MNT", "MOP", "MRU", "MUR", "MVR", "MWK", "MXN", "MYR", "MZN", "NAD", "NGN", "NIO", "NOK",
        "NPR", "NZD", "OMR", "PAB", "PEN", "PGK", "PHP", "PKR", "PLN", "PYG", "QAR", "RON", "RSD", "RUB",
        "RWF", "SAR", "SBD", "SCR", "SDG", "SEK", "SGD", "SHP", "SLE", "SOS", "SRD", "SSP", "STN", "SVC",
        "SYP", "SZL", "THB", "TJS", "TMT", "TND", "TOP", "TRY", "TTD", "TWD", "TZS", "UAH", "UGX", "USD",
        "UYU", "UZS", "VES", "VND", "VUV", "WST", "XAF", "XCD", "XOF", "XPF", "YER", "ZAR", "ZMW",
    )

    /**
     * Written as whole amounts, whatever Android's data says: their cents exist on paper but aren't used ("Rp 15.000",
     * not "Rp 15.000,00"). Yen, won, dong and the Chilean peso are already whole in Android's data.
     */
    val WHOLE = setOf("IDR", "HUF", "COP", "TWD", "PKR")

    /** Whether a currency matches what was typed in the Currency page's search: its name, code or symbol ("rupiah", "IDR", "Rp"). */
    fun matches(code: String, name: String, symbol: String, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || name.contains(q, ignoreCase = true) || code.contains(q, ignoreCase = true) || symbol.equals(q, ignoreCase = true)
    }

    /**
     * Digits after the decimal point for [code]: none for [WHOLE] ones, else Android's, at most 2 (amounts are kept in
     * hundredths, so a 3-decimal dinar shows 2).
     */
    fun fractionDigits(code: String): Int =
        if (code in WHOLE) 0
        else (runCatching { java.util.Currency.getInstance(code).defaultFractionDigits }.getOrDefault(2).takeIf { it >= 0 } ?: 2).coerceAtMost(2)
}
