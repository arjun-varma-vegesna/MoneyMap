package com.jlees.mibudget.data.backup

import kotlinx.serialization.Serializable

/*
 * Export file format (a .zip):
 *   data.json        — this BackupFile as JSON
 *   receipts/<name>  — receipt / screenshot images referenced by receiptFile
 *   icons/<name>     — your own pictures used as icons ("image:<name>" on payment methods, purchases, subscriptions)
 *
 * Design notes
 * - Plain, documented JSON so a future iOS/desktop/web version can read it.
 * - Dates are ISO-8601 strings (2026-10-01), money is integer cents, colors are #AARRGGBB.
 * - Every record keeps its UUID so re-importing can recognise duplicates.
 * - Categories also carry their full name path, so they can be matched by name on another
 *   device even when the IDs differ.
 * - schemaVersion lets newer app versions migrate older exports. Unknown fields are ignored.
 */

const val BACKUP_FORMAT = "money-map-backup"
/** The backup file's extension: a zip holding data.json (and the receipt pictures). */
const val BACKUP_EXTENSION = "moneymapdata"

/** Backups made by earlier versions (mi. Budget, Budgey, Budget Tracker) still import seamlessly. */
val LEGACY_BACKUP_FORMATS = setOf("mi-budget-backup", "budget-tracker-backup", "budgey-backup")
const val BACKUP_SCHEMA_VERSION = 1

/** The most one file inside a backup may hold (the data, or one photo), and the space a restore always leaves free. */
const val MAX_ENTRY = 50L * 1024 * 1024
const val TOO_BIG_ENTRY = "This backup has a file too big to be from Money Map"
const val MIN_FREE = 200L * 1024 * 1024

@Serializable
data class BackupFile(
    val format: String = BACKUP_FORMAT,
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val appVersion: String = "",
    val exportedAt: String = "",
    val device: String = "",
    val currency: String = "USD",
    val categories: List<CategoryDto> = emptyList(),
    val purchases: List<PurchaseDto> = emptyList(),
    val subscriptions: List<SubscriptionDto> = emptyList(),
    /** Only in backups made by Budgey (before mi. Budget): its few settings. */
    val settings: SettingsDto? = null,
    /** mi. Budget's settings, whole (without what belongs to one phone). */
    val appSettings: com.jlees.mibudget.data.AppSettings? = null,
    val paymentMethods: List<PaymentMethodDto> = emptyList(),
    val subscriptionPeriods: List<SubscriptionPeriodDto> = emptyList(),
    /** Salary and other incomes (additive — defaults empty on older backups). */
    val incomes: List<IncomeDto> = emptyList(),
    /** Borrows & Lends (additive — defaults empty on older backups). */
    val debts: List<DebtDto> = emptyList(),
    val debtSettlements: List<DebtSettlementDto> = emptyList(),
    val debtPersonInterests: List<DebtPersonInterestDto> = emptyList(),
    /** Bank/personal Loans (additive — defaults empty on older backups). */
    val loans: List<LoanDto> = emptyList(),
)

/** An earlier price/cycle stretch of a subscription. Dates are ISO strings; endDate is inclusive. */
@Serializable
data class SubscriptionPeriodDto(
    val id: String,
    val subscriptionId: String,
    val startDate: String,
    val endDate: String,
    val amountCents: Long,
    val cycleUnit: String = "MONTH",
    val cycleCount: Int = 1,
    val label: String = "",
    val createdAt: Long = 0,
)

/** icon: "brand:<id>", "generic:<key>" or "image:<file>" (the file travels in icons/ inside the zip). */
@Serializable
data class PaymentMethodDto(
    val id: String,
    val name: String,
    val icon: String = "generic:card",
    val last4: String? = null,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = 0,
    val monthlyLimitCents: Long? = null,
)

@Serializable
data class CategoryDto(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val path: List<String> = emptyList(),
    val icon: String = "folder",
    val color: String = "#FF6750A4",
    val budgetCents: Long? = null,
    val budgetPeriod: String = "MONTHLY",
    val sortOrder: Int = 0,
    val templateKey: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
data class PurchaseDto(
    val id: String,
    val merchant: String,
    val amountCents: Long,
    val date: String,
    val categoryId: String? = null,
    val note: String = "",
    val paymentMethod: String = "",
    val brandKey: String? = null,
    val receiptFile: String? = null,
    val source: String = "MANUAL",
    val subscriptionId: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val paymentMethodId: String? = null,
    /** How much came back; 0 = not refunded. */
    val refundedCents: Long = 0,
    val refundedOn: String? = null,
)

@Serializable
data class SubscriptionDto(
    val id: String,
    val name: String,
    val amountCents: Long,
    val cycleUnit: String = "MONTH",
    val cycleCount: Int = 1,
    val anchorDate: String,
    val nextDueDate: String,
    val categoryId: String? = null,
    val brandKey: String? = null,
    val status: String = "ACTIVE",
    val autoLog: Boolean = true,
    val trialEndDate: String? = null,
    val paymentMethod: String = "",
    val note: String = "",
    val receiptFile: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val reminderDays: Int? = null,
    val listPriceCents: Long? = null,
    val taxRatePercent: Double? = null,
    val feesCents: Long? = null,
    val paymentMethodId: String? = null,
    val endDate: String? = null,
)

@Serializable
data class SettingsDto(
    val themeMode: String = "SYSTEM",
    /** Defaults match the app's, so an older backup without a field doesn't change that setting. */
    val dynamicColor: Boolean = false,
    val seedColor: String = "#FF2E5E4E",
    val amoled: Boolean = false,
    val chartType: String = "DONUT",
    val firstDayOfWeek: String = "SUNDAY",
    val nudgeUncategorized: Boolean = true,
    val renewalReminders: Boolean = true,
    val reminderDaysBefore: Int = 1,
    val font: String = "GOOGLE_SANS_FLEX",
    val roundedFont: Boolean = false,
    val textSize: String = "DEFAULT",
    val scanEngine: String = "STANDARD",
    val cornerRadius: Int = 28,
    val haptics: Boolean = true,
    val hideFromScreenshots: Boolean = false,
)

@Serializable
data class IncomeDto(
    val id: String,
    val title: String,
    val amountCents: Long,
    val date: String,
    val category: String = "SALARY",
    val frequency: String = "ONE_TIME",
    val paymentMethod: String = "",
    val paymentMethodId: String? = null,
    val note: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val customCategory: String = "",
)

@Serializable
data class DebtDto(
    val id: String,
    val personName: String,
    val direction: String = "OWED_TO_ME",
    val amountCents: Long,
    val settledCents: Long = 0,
    val reason: String = "OTHER",
    val customReason: String = "",
    val date: String,
    val dueDate: String? = null,
    val note: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

@Serializable
data class DebtSettlementDto(
    val id: String,
    val debtId: String,
    val amountCents: Long,
    val date: String,
    val note: String = "",
    val createdAt: Long = 0,
    val isInterest: Boolean = false,
)

@Serializable
data class DebtPersonInterestDto(
    val id: String,
    val personKey: String,
    val personName: String,
    val direction: String = "OWED_TO_ME",
    val interestType: String = "NONE",
    val interestValue: Long = 0,
    val startDate: String,
    val updatedAt: Long = 0,
)

@Serializable
data class LoanDto(
    val id: String,
    val name: String,
    val lender: String = "",
    val principalCents: Long,
    val annualInterestRatePercent: Double = 0.0,
    val termYears: Int = 0,
    val termMonths: Int = 1,
    val emiCents: Long = 0,
    val paymentDate: String,
    val monthsCleared: Int = 0,
    val note: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)
