// Finding payment texts in the phone's messages, for the Payment Texts list and the start screen's "Found in Messages".
// Reads the inbox only for the period asked, only with READ_SMS granted and Settings › Payment Texts on, and keeps
// nothing: what's found lives in the list while it's open. Only payment texts come out; every other message is skipped
// without being stored or sent anywhere.
package com.jlees.mibudget.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.jlees.mibudget.data.BudgetRepository
import com.jlees.mibudget.data.SettingsRepository
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.domain.PurchaseMatch
import com.jlees.mibudget.scan.NanoScanner
import com.jlees.mibudget.scan.NanoStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * A payment text found in the inbox. [id] stays the same for the same message (dismissing it remembers this).
 * [added]: it's already a purchase. [refundOf]: money that came in, matched to the purchase it refunds.
 */
data class FoundText(
    val id: String, val body: String, val text: PaymentText,
    val added: Boolean, val refundOf: PurchaseEntity?,
)

class PaymentTextsFinder(
    private val context: Context,
    private val repository: BudgetRepository,
    private val nano: NanoScanner,
    private val settings: SettingsRepository,
    private val fx: com.jlees.mibudget.data.FxRepository,
) {
    /** Converts a text written in another currency into the budget's (the converter's rates: built in, or the daily pack). */
    private suspend fun converter(): (PaymentText) -> PaymentText {
        val home = com.jlees.mibudget.domain.Money.currencyCode
        val table = fx.current().table
        return { t -> PaymentTextRules.inBudgetCurrency(t, home) { table.rate(it, home) } }
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Payment texts received since [since] (millis), newest first: money out, and money in only where it refunds an
     * earlier purchase. Ones dismissed before are left out. [useAi]: texts the rules can't read go to Gemini Nano (at
     * most [AI_LIMIT] per call, so the list opens quickly), when it's the scanner and ready.
     */
    suspend fun find(since: Long, useAi: Boolean): List<FoundText> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val s = settings.current()
        val purchases = repository.purchases.first()
        val ai = useAi && nano.readyAsScanner(settings)
        var asked = 0
        val convert = converter()
        inbox(since).mapNotNull { m ->
            val id = idOf(m)
            if (id in s.paymentTextsDismissed || legacyIdOf(m) in s.paymentTextsDismissed) return@mapNotNull null
            val received = Instant.ofEpochMilli(m.date).atZone(ZoneId.systemDefault()).toLocalDate()
            val read = readOne(m.address, m.body, received) { ai && asked++ < AI_LIMIT }
            val text = (read ?: return@mapNotNull null).let(convert).takeIf { it.amountCents > 0L } ?: return@mapNotNull null
            if (text.out) FoundText(id, m.body, text, PurchaseMatch.alreadyAdded(text.amountCents, text.date, purchases), null)
            else PurchaseMatch.refundFor(text.merchant, text.amountCents, text.date, purchases)?.let { FoundText(id, m.body, text, false, it) }
        }
    }

    /** How many payment texts since the list was last opened aren't purchases yet (the start screen's card). Rules only: quick. */
    suspend fun newCount(): Int {
        val s = settings.current()
        if (!s.readPaymentTexts || !hasPermission()) return 0
        val since = maxOf(s.paymentTextsSeenAt, System.currentTimeMillis() - 30L * 86_400_000L)
        return find(since, useAi = false).count { !it.added }
    }

    /** A text shared in from Messages (no permission needed): its payment, or null when it isn't one. */
    suspend fun readShared(body: String): PaymentText? = withContext(Dispatchers.IO) {
        // Ask Gemini Nano lazily ONLY when the rules couldn't read it and it still looks like a payment.
        readOne("", body, LocalDate.now()) { nano.readyAsScanner(settings) }?.let(converter())?.takeIf { it.amountCents > 0L }
    }

    /** One text: the rules' reading, else Gemini Nano's when it looks like a payment and [ai] says to ask; null when it isn't one. */
    private suspend fun readOne(sender: String, body: String, received: LocalDate, ai: suspend () -> Boolean): PaymentText? =
        PaymentTextRules.read(sender, body, received)
            ?: if (PaymentTextRules.looksLikePayment(body) && ai())
                nano.askText(PaymentTextAi.prompt(body))?.let { PaymentTextAi.parse(it, received) }?.copy(bank = PaymentTextRules.bankOf(sender, body))
            else null

    private companion object { const val AI_LIMIT = 8 }

    private data class Message(val rowId: Long, val address: String, val body: String, val date: Long)

    private fun inbox(since: Long): List<Message> = runCatching {
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            val idIdx = c.getColumnIndex(Telephony.Sms._ID)
            val a = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val b = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val d = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            buildList {
                // ponytail: at most 3,000 messages a look (a busy phone's 3 months); a paged reader if that falls short
                while (c.moveToNext() && size < 3_000) {
                    val rowId = if (idIdx >= 0) c.getLong(idIdx) else -1L
                    add(Message(rowId, c.getString(a).orEmpty(), c.getString(b).orEmpty(), c.getLong(d)))
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())

    /** Unique stable ID per SMS (uses provider _id when available so simultaneous alerts never collide in LazyColumn). */
    private fun idOf(m: Message): String =
        if (m.rowId > 0L) "sms:${m.rowId}" else "${m.date}:${m.address}:${m.body.hashCode()}".hashCode().toString(36)

    /** Backward-compatible check for messages dismissed before 1.1.1. */
    private fun legacyIdOf(m: Message): String = "${m.date}:${m.address}".hashCode().toString(36)
}

/** [this] payment, read from [body], handed to the purchase editor the way a scan is (filled in, nothing saved until Add). */
fun PaymentText.toScanDraft(body: String, brands: com.jlees.mibudget.icons.BrandCatalog) = com.jlees.mibudget.scan.ScanDraft(
    com.jlees.mibudget.scan.ScanResult(
        kind = com.jlees.mibudget.scan.ScanKind.PURCHASE, merchant = merchant, brand = merchant?.let { brands.match(it) }, amountCents = amountCents,
        date = date, cycle = null, nextBillingDate = null, trialEndDate = null, amountCandidates = emptyList(), subscriptionScore = 0, rawText = body,
    ),
    receiptFile = null, source = com.jlees.mibudget.data.db.PurchaseSource.SMS, bank = bank, last4 = last4,
)
