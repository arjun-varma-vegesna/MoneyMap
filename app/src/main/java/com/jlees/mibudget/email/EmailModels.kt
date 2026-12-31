package com.jlees.mibudget.email

import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.sms.PaymentText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class EmailProvider(val label: String) {
    @SerialName("gmail") GMAIL("Gmail"),
    @SerialName("zoho") ZOHO_MAIL("Zoho Mail"),
}

@Serializable
enum class ZohoRegion(
    val label: String,
    val accountsBase: String,
    val mailApiBase: String,
) {
    @SerialName("in") IN("India (.in)", "https://accounts.zoho.in", "https://mail.zoho.in/api"),
    @SerialName("com") COM("Global (.com)", "https://accounts.zoho.com", "https://mail.zoho.com/api"),
    @SerialName("eu") EU("Europe (.eu)", "https://accounts.zoho.eu", "https://mail.zoho.eu/api"),
    @SerialName("au") AU("Australia (.com.au)", "https://accounts.zoho.com.au", "https://mail.zoho.com.au/api"),
    @SerialName("jp") JP("Japan (.jp)", "https://accounts.zoho.jp", "https://mail.zoho.jp/api"),
}

data class EmailMessage(
    val id: String,
    val provider: EmailProvider,
    val sender: String,
    val subject: String,
    val body: String,
    val receivedEpochMs: Long,
)

data class FoundEmailTransaction(
    val id: String,
    val provider: EmailProvider,
    val subject: String,
    val sender: String,
    val bodyPreview: String,
    val tx: PaymentText,
    val added: Boolean = false,
    val refundOf: PurchaseEntity? = null,
)
