// Converting between what's saved on the phone and what goes in a backup (and a Budgey backup's settings onto these).
package com.jlees.mibudget.data.backup

import com.jlees.mibudget.data.CORNER_CHOICES
import com.jlees.mibudget.data.DYNAMIC_ACCENT
import com.jlees.mibudget.data.WeekStart
import com.jlees.mibudget.data.enumOr
import com.jlees.mibudget.data.isoDate

import com.jlees.mibudget.data.AppSettings
import com.jlees.mibudget.data.AppFont
import com.jlees.mibudget.data.ChartType
import com.jlees.mibudget.data.ThemeMode
import com.jlees.mibudget.data.db.CategoryEntity
import com.jlees.mibudget.data.db.DebtDirection
import com.jlees.mibudget.data.db.DebtEntity
import com.jlees.mibudget.data.db.DebtInterestType
import com.jlees.mibudget.data.db.DebtPersonInterestEntity
import com.jlees.mibudget.data.db.DebtReason
import com.jlees.mibudget.data.db.DebtSettlementEntity
import com.jlees.mibudget.data.db.IncomeCategory
import com.jlees.mibudget.data.db.IncomeEntity
import com.jlees.mibudget.data.db.IncomeFrequency
import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.PurchaseEntity
import com.jlees.mibudget.data.db.PaymentMethodEntity
import com.jlees.mibudget.data.db.SubscriptionPeriodEntity
import com.jlees.mibudget.data.db.PurchaseSource
import com.jlees.mibudget.data.db.SubscriptionEntity
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.BudgetPeriod
import com.jlees.mibudget.domain.CycleUnit
import com.jlees.mibudget.scan.ScanEngine

/**
 * A file name from a backup, or null when it isn't a plain name: a backup is a file from anywhere, and a name like
 * "../../databases/mi-budget.db" would later make deleting the item delete (or backing up copy) one of the app's own files.
 */
internal fun plainName(name: String?): String? =
    name?.takeIf { it.isNotBlank() && it != "." && it != ".." && java.io.File(it).name == it }

/** An icon setting from a backup: a picture's ("image:<file>") only with a plain file name, else none. */
internal fun safeIcon(key: String?): String? =
    if (key?.startsWith("image:") == true) plainName(key.removePrefix("image:"))?.let { "image:$it" } else key

private fun colorToHex(c: Int) = "#%08X".format(c)

private fun hexToColor(s: String, fallback: Int): Int =
    runCatching { s.removePrefix("#").toLong(16).let { if (s.length <= 7) it or 0xFF000000 else it }.toInt() }
        .getOrDefault(fallback)

fun CategoryEntity.toDto(path: List<String>) = CategoryDto(
    id, name, parentId, path, icon, colorToHex(color), budgetCents, budgetPeriod.name, sortOrder, templateKey, createdAt, updatedAt,
)

fun CategoryDto.toEntity() = CategoryEntity(
    id = id, name = name, parentId = parentId, icon = icon, color = hexToColor(color, 0xFF6750A4.toInt()),
    budgetCents = budgetCents, budgetPeriod = enumOr(budgetPeriod, BudgetPeriod.MONTHLY), sortOrder = sortOrder,
    templateKey = templateKey, createdAt = createdAt, updatedAt = updatedAt,
)

fun PurchaseEntity.toDto() = PurchaseDto(
    id, merchant, amountCents, date.toString(), categoryId, note, paymentMethod, brandKey, receiptFile,
    source.name, subscriptionId, createdAt, updatedAt, paymentMethodId, refundedCents, refundedOn?.toString(),
)

fun PaymentMethodEntity.toDto() = PaymentMethodDto(id, name, icon, last4, sortOrder, archived, createdAt, monthlyLimitCents)

fun PaymentMethodDto.toEntity() = PaymentMethodEntity(
    id = id, name = name, icon = safeIcon(icon) ?: "generic:card", last4 = last4, sortOrder = sortOrder,
    archived = archived, createdAt = createdAt, monthlyLimitCents = monthlyLimitCents?.takeIf { it > 0L },
)

/** Null when the backup's date can't be read (damaged or hand-edited file). */
fun PurchaseDto.toEntity(): PurchaseEntity? {
    val day = isoDate(date) ?: return null
    // A refund only applies to a positive purchase and must lie in [0, amountCents] (guards negative values and Long.MIN_VALUE).
    val refunded = if (amountCents > 0L && refundedCents in 0L..amountCents) refundedCents else 0L
    return PurchaseEntity(
        id = id, merchant = merchant, amountCents = amountCents, date = day,
        categoryId = categoryId, note = note, paymentMethod = paymentMethod, brandKey = safeIcon(brandKey), receiptFile = plainName(receiptFile),
        source = enumOr(source, PurchaseSource.IMPORT), subscriptionId = subscriptionId, createdAt = createdAt, updatedAt = updatedAt,
        refundedCents = refunded,
        refundedOn = if (refunded == 0L) null else isoDate(refundedOn),
    )
}

fun SubscriptionEntity.toDto() = SubscriptionDto(
    id, name, amountCents, cycleUnit.name, cycleCount, anchorDate.toString(), nextDueDate.toString(), categoryId, brandKey,
    status.name, autoLog, trialEndDate?.toString(), paymentMethod, note, receiptFile, createdAt, updatedAt,
    reminderDays, listPriceCents, taxRatePercent, feesCents, paymentMethodId, endDate?.toString(),
)

fun SubscriptionPeriodEntity.toDto() = SubscriptionPeriodDto(
    id, subscriptionId, startDate.toString(), endDate.toString(), amountCents, cycleUnit.name, cycleCount, label, createdAt,
)

fun SubscriptionPeriodDto.toEntity(): SubscriptionPeriodEntity? {
    val s = isoDate(startDate) ?: return null
    val e = isoDate(endDate) ?: return null
    return SubscriptionPeriodEntity(
        id = id, subscriptionId = subscriptionId, startDate = s, endDate = e, amountCents = amountCents,
        cycleUnit = enumOr(cycleUnit, CycleUnit.MONTH), cycleCount = cycleCount.coerceAtLeast(1), label = label, createdAt = createdAt,
    )
}

/** Null when the backup's start date can't be read (damaged or hand-edited file). */
fun SubscriptionDto.toEntity(): SubscriptionEntity? {
    val anchor = isoDate(anchorDate) ?: return null
    return SubscriptionEntity(
        id = id, name = name, amountCents = amountCents, cycleUnit = enumOr(cycleUnit, CycleUnit.MONTH),
        cycleCount = cycleCount.coerceAtLeast(1), anchorDate = anchor, nextDueDate = isoDate(nextDueDate) ?: anchor,
        categoryId = categoryId, brandKey = safeIcon(brandKey), status = enumOr(status, SubscriptionStatus.ACTIVE), autoLog = autoLog,
        trialEndDate = isoDate(trialEndDate), paymentMethod = paymentMethod, note = note, receiptFile = plainName(receiptFile),
        createdAt = createdAt, updatedAt = updatedAt, reminderDays = reminderDays,
        listPriceCents = listPriceCents, taxRatePercent = taxRatePercent, endDate = isoDate(endDate),
        feesCents = feesCents ?: listPriceCents?.let { amountCents - it },
    )
}

/** The settings a Budgey backup had, onto these (the rest keep their values). */
fun AppSettings.applyDto(d: SettingsDto) = copy(
    themeMode = enumOr(d.themeMode, ThemeMode.SYSTEM),
    // Budgey's swatches (budgie colours) aren't mi. accents: those backups keep the current accent
    accentColor = if (d.dynamicColor) DYNAMIC_ACCENT else d.seedColor.takeLast(6).let { "#$it".uppercase() }.takeIf { it in AppSettings.ACCENTS } ?: accentColor,
    pureBlack = d.amoled,
    chartType = when (d.chartType) { "PIE" -> ChartType.PIE; "BARS" -> ChartType.BARS; "TREND" -> ChartType.TREND; "RADIAL" -> ChartType.RADIAL; else -> ChartType.DONUT },
    weekStart = if (d.firstDayOfWeek == "MONDAY") WeekStart.MONDAY else WeekStart.SUNDAY,
    nudgeUncategorized = d.nudgeUncategorized,
    renewalReminders = d.renewalReminders,
    reminderDaysBefore = d.reminderDaysBefore.coerceIn(0, 14),
    font = when { d.font == "SYSTEM" -> AppFont.SYSTEM; d.roundedFont -> AppFont.ROUNDED; else -> AppFont.STANDARD },
    fontScale = when (d.textSize) { "SMALL" -> 0.9f; "LARGE" -> 1.1f; "EXTRA_LARGE" -> 1.2f; else -> 1f },
    // an old Budgey choice of a downloadable model has no match here: Standard (enumOr's fallback)
    scanEngine = enumOr(d.scanEngine, ScanEngine.STANDARD),
    cornerRadius = d.cornerRadius.takeIf { it in CORNER_CHOICES } ?: cornerRadius,
    hapticFeedback = d.haptics,
    hideFromScreenshots = d.hideFromScreenshots,
)

fun IncomeEntity.toDto() = IncomeDto(
    id, title, amountCents, date.toString(), category.name, frequency.name,
    paymentMethod, paymentMethodId, note, createdAt, updatedAt, customCategory,
)

fun IncomeDto.toEntity(): IncomeEntity? {
    val day = isoDate(date) ?: return null
    if (amountCents < 0L) return null
    return IncomeEntity(
        id = id,
        title = title.trim().ifEmpty { "Income" },
        amountCents = amountCents,
        date = day,
        category = enumOr(category, IncomeCategory.OTHER),
        frequency = enumOr(frequency, IncomeFrequency.ONE_TIME),
        paymentMethod = paymentMethod,
        paymentMethodId = paymentMethodId,
        note = note,
        createdAt = createdAt,
        updatedAt = updatedAt,
        customCategory = customCategory.trim(),
    )
}

fun DebtEntity.toDto() = DebtDto(
    id, personName, direction.name, amountCents, settledCents, reason.name, customReason,
    date.toString(), dueDate?.toString(), note, createdAt, updatedAt,
)

fun DebtDto.toEntity(): DebtEntity? {
    val day = isoDate(date) ?: return null
    if (amountCents <= 0L) return null
    return DebtEntity(
        id = id,
        personName = personName.trim().ifEmpty { "Person" },
        direction = enumOr(direction, DebtDirection.OWED_TO_ME),
        amountCents = amountCents,
        settledCents = settledCents.coerceIn(0L, amountCents),
        reason = enumOr(reason, DebtReason.OTHER),
        customReason = customReason,
        date = day,
        dueDate = isoDate(dueDate),
        note = note,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}

fun DebtSettlementEntity.toDto() = DebtSettlementDto(
    id, debtId, amountCents, date.toString(), note, createdAt, isInterest,
)

fun DebtSettlementDto.toEntity(): DebtSettlementEntity? {
    val day = isoDate(date) ?: return null
    if (amountCents <= 0L) return null
    return DebtSettlementEntity(
        id = id, debtId = debtId, amountCents = amountCents, date = day, note = note, createdAt = createdAt, isInterest = isInterest,
    )
}

fun DebtPersonInterestEntity.toDto() = DebtPersonInterestDto(
    id, personKey, personName, direction.name, interestType.name, interestValue, startDate.toString(), updatedAt,
)

fun DebtPersonInterestDto.toEntity(): DebtPersonInterestEntity? {
    val day = isoDate(startDate) ?: return null
    val key = personKey.trim().ifEmpty { com.jlees.mibudget.domain.DebtLedger.personKey(personName) }
    if (key.isEmpty()) return null
    return DebtPersonInterestEntity(
        id = id,
        personKey = key,
        personName = personName.trim().ifEmpty { key },
        direction = enumOr(direction, DebtDirection.OWED_TO_ME),
        interestType = enumOr(interestType, DebtInterestType.NONE),
        interestValue = interestValue.coerceAtLeast(0L),
        startDate = day,
        updatedAt = updatedAt,
    )
}

fun LoanEntity.toDto() = LoanDto(
    id, name, lender, principalCents, annualInterestRatePercent, termYears, termMonths,
    emiCents, paymentDate.toString(), monthsCleared, note, createdAt, updatedAt,
)

fun LoanDto.toEntity(): LoanEntity? {
    val day = isoDate(paymentDate) ?: return null
    if (principalCents <= 0L) return null
    return com.jlees.mibudget.domain.LoanMath.sanitized(
        LoanEntity(
            id = id,
            name = name,
            lender = lender,
            principalCents = principalCents,
            annualInterestRatePercent = annualInterestRatePercent,
            termYears = termYears,
            termMonths = termMonths,
            emiCents = emiCents,
            paymentDate = day,
            monthsCleared = monthsCleared,
            note = note,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    )
}
