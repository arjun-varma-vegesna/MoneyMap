// Pure bank-style loan amortization & remaining-principal engine. Zero Android dependencies.
package com.jlees.mibudget.domain

import com.jlees.mibudget.data.db.LoanEntity
import com.jlees.mibudget.data.db.totalTermMonths
import java.time.LocalDate
import kotlin.math.pow
import kotlin.math.roundToLong

/** One month in a bank-style loan amortization schedule. */
data class LoanScheduleRow(
    val monthNumber: Int,
    val paymentDate: LocalDate,
    val openingPrincipalCents: Long,
    val emiCents: Long,
    val principalComponentCents: Long,
    val interestComponentCents: Long,
    val closingPrincipalCents: Long,
    val cleared: Boolean,
)

/** Bank loan statement snapshot computed from principal, annual interest rate, EMI, term, and months cleared. */
data class LoanStatement(
    val loan: LoanEntity,
    val totalTermMonths: Int,
    val monthsCleared: Int,
    val remainingMonths: Int,
    /** Remaining principal balance after [monthsCleared] EMIs, amortized month-by-month with interest. */
    val remainingPrincipalCents: Long,
    val principalPaidCents: Long,
    val interestPaidCents: Long,
    val totalPaidCents: Long,
    val estimatedRemainingInterestCents: Long,
    /** Standard bank formula EMI for reference. */
    val formulaEmiCents: Long,
    /** Next upcoming payment date (null when fully paid off). */
    val nextPaymentDate: LocalDate?,
    val isPaidOff: Boolean,
    val schedule: List<LoanScheduleRow>,
)

data class LoansSummary(
    val totalRemainingPrincipalCents: Long,
    val totalMonthlyEmiCents: Long,
    val activeLoanCount: Int,
    val paidOffCount: Int,
)

object LoanMath {
    /**
     * Standard bank reducing-balance EMI formula:
     * `EMI = P * r * (1 + r)^n / ((1 + r)^n - 1)`, where `r = annualRate / 12 / 100`.
     */
    fun calculateEmiCents(principalCents: Long, annualRatePercent: Double, totalMonths: Int): Long {
        if (principalCents <= 0L || totalMonths <= 0) return 0L
        val rate = annualRatePercent.coerceAtLeast(0.0)
        if (rate == 0.0) return (principalCents.toDouble() / totalMonths).roundToLong().coerceAtLeast(1L)
        val r = rate / 12.0 / 100.0
        val factor = (1.0 + r).pow(totalMonths.toDouble())
        val emi = principalCents.toDouble() * r * factor / (factor - 1.0)
        return if (emi.isFinite() && emi > 0.0) emi.roundToLong() else 0L
    }

    /**
     * Counts how many monthly EMI due dates starting at [startDate] have already passed on or before [today].
     * Automatically advances by 1 every month once the due day passes.
     */
    fun elapsedDueMonths(startDate: LocalDate, totalTermMonths: Int, today: LocalDate = LocalDate.now()): Int {
        if (today.isBefore(startDate) || totalTermMonths <= 0) return 0
        var count = 0
        val cap = totalTermMonths.coerceAtMost(600)
        while (count < cap && !startDate.plusMonths(count.toLong()).isAfter(today)) {
            count++
        }
        return count
    }

    /**
     * Generates a bank-style reducing-balance statement for [loan], automatically deducting months whose
     * due day has passed since [loan.paymentDate] (Start Date) as well as any manually recorded [loan.monthsCleared].
     */
    fun statement(loan: LoanEntity, today: LocalDate = LocalDate.now()): LoanStatement {
        val totalMonths = loan.totalTermMonths
        val autoCleared = elapsedDueMonths(loan.paymentDate, totalMonths, today)
        val clearedCount = maxOf(loan.monthsCleared, autoCleared).coerceIn(0, totalMonths)
        val principal0 = loan.principalCents.coerceAtLeast(0L)
        val rate = loan.annualInterestRatePercent.coerceAtLeast(0.0)
        val monthlyRate = rate / 12.0 / 100.0
        val formulaEmi = calculateEmiCents(principal0, rate, totalMonths)
        val effectiveEmi = if (loan.emiCents > 0L) loan.emiCents else formulaEmi

        var balance = principal0
        var principalPaid = 0L
        var interestPaid = 0L
        var remainingInterest = 0L
        var remainingPrincipalAtCleared = principal0
        val rows = ArrayList<LoanScheduleRow>(totalMonths)

        val maxSimMonths = totalMonths.coerceAtMost(600) // cap at 50 years
        for (m in 1..maxSimMonths) {
            if (balance <= 0L) break
            val opening = balance
            val interest = if (monthlyRate == 0.0) 0L else (opening.toDouble() * monthlyRate).roundToLong().coerceAtLeast(0L)
            // On the final scheduled month, settle any rounding remainder if EMI is close to payoff.
            val rawPrincipal = if (effectiveEmi > interest) effectiveEmi - interest else 0L
            val principalPart = when {
                rawPrincipal >= opening -> opening
                m == maxSimMonths && effectiveEmi >= opening + interest -> opening
                else -> rawPrincipal
            }
            val actualEmi = if (principalPart == opening && rawPrincipal > opening) opening + interest else effectiveEmi
            val closing = (opening - principalPart).coerceAtLeast(0L)
            val isCleared = m <= clearedCount
            val payDate = loan.paymentDate.plusMonths((m - 1).toLong())

            rows += LoanScheduleRow(
                monthNumber = m,
                paymentDate = payDate,
                openingPrincipalCents = opening,
                emiCents = actualEmi,
                principalComponentCents = principalPart,
                interestComponentCents = interest,
                closingPrincipalCents = closing,
                cleared = isCleared,
            )

            if (isCleared) {
                principalPaid += principalPart
                interestPaid += interest
                remainingPrincipalAtCleared = closing
            } else {
                remainingInterest += interest
            }
            balance = closing
        }

        val isPaidOff = remainingPrincipalAtCleared <= 0L || clearedCount >= rows.size
        val remainingMonths = if (isPaidOff) 0 else (rows.size - clearedCount).coerceAtLeast(0)
        val nextDate = if (isPaidOff) null else rows.getOrNull(clearedCount)?.paymentDate ?: loan.paymentDate.plusMonths(clearedCount.toLong())

        return LoanStatement(
            loan = loan,
            totalTermMonths = totalMonths,
            monthsCleared = clearedCount,
            remainingMonths = remainingMonths,
            remainingPrincipalCents = if (isPaidOff) 0L else remainingPrincipalAtCleared,
            principalPaidCents = principalPaid,
            interestPaidCents = interestPaid,
            totalPaidCents = principalPaid + interestPaid,
            estimatedRemainingInterestCents = remainingInterest,
            formulaEmiCents = formulaEmi,
            nextPaymentDate = nextDate,
            isPaidOff = isPaidOff,
            schedule = rows,
        )
    }

    fun summarize(loans: List<LoanEntity>, today: LocalDate = LocalDate.now()): LoansSummary {
        var remPrincipal = 0L
        var monthlyEmi = 0L
        var active = 0
        var paidOff = 0
        for (l in loans) {
            val st = statement(l, today)
            if (st.isPaidOff) {
                paidOff++
            } else {
                active++
                remPrincipal += st.remainingPrincipalCents
                monthlyEmi += if (l.emiCents > 0L) l.emiCents else st.formulaEmiCents
            }
        }
        return LoansSummary(
            totalRemainingPrincipalCents = remPrincipal,
            totalMonthlyEmiCents = monthlyEmi,
            activeLoanCount = active,
            paidOffCount = paidOff,
        )
    }

    fun sanitized(loan: LoanEntity): LoanEntity {
        val principal = loan.principalCents.coerceAtLeast(0L)
        val rate = loan.annualInterestRatePercent.coerceIn(0.0, 100.0)
        val years = loan.termYears.coerceIn(0, 50)
        val months = loan.termMonths.coerceIn(0, 11)
        val totalMonths = (years * 12 + months).coerceAtLeast(1)
        val emi = if (loan.emiCents > 0L) loan.emiCents else calculateEmiCents(principal, rate, totalMonths)
        return loan.copy(
            name = loan.name.trim().ifEmpty { "Loan" },
            lender = loan.lender.trim(),
            principalCents = principal,
            annualInterestRatePercent = rate,
            termYears = years,
            termMonths = if (years == 0 && months == 0) 1 else months,
            emiCents = emi,
            monthsCleared = loan.monthsCleared.coerceIn(0, totalMonths),
            note = loan.note.trim(),
        )
    }
}
