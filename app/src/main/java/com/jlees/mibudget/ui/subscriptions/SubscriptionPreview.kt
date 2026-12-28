// A subscription's summary page: what it costs, when it renews, how it's paid (the page before Edit).
package com.jlees.mibudget.ui.subscriptions

import androidx.compose.foundation.layout.Box

import com.jlees.mibudget.ui.common.Sym
import com.jlees.mibudget.ui.common.FormHeading
import com.jlees.mibudget.ui.common.FormNote
import com.jlees.mibudget.ui.common.bleed

import com.jlees.mibudget.data.db.displayName
import com.jlees.mibudget.ui.components.DetailRow
import com.jlees.mibudget.ui.components.PreviewHeader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.jlees.mibudget.data.db.cycle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.data.db.SubscriptionStatus
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.components.MediumDate
import com.jlees.mibudget.ui.components.ItemIcon

private val FullDate: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)

/** Read-only view of a saved subscription. */
@Composable
internal fun SubscriptionPreview(
    form: SubscriptionForm,
    tree: com.jlees.mibudget.domain.CategoryTree,
    history: PaymentHistory,
    methods: List<com.jlees.mibudget.data.db.PaymentMethodEntity>,
    receipt: java.io.File?,
    onOpenPurchase: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Room at the end for the navigation bar (the page scrolls on behind it). */
    bottom: androidx.compose.ui.unit.Dp = 0.dp,
) {
    if (form.id == null) { androidx.compose.foundation.layout.Box(modifier) { com.jlees.mibudget.ui.common.DetailSkeleton() }; return } // still loading
    val live = form.status == SubscriptionStatus.ACTIVE || form.status == SubscriptionStatus.TRIAL
    val method = form.paymentMethodId?.let { id -> methods.firstOrNull { it.id == id } }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PreviewHeader(
            avatar = { ItemIcon(form.brandKey, form.name.ifBlank { "?" }, form.categoryId?.let { tree.byId[it] }, size = 72.dp) },
            title = form.name,
            amount = Money.format(form.amountCents ?: 0) + form.cycle.shortSuffix,
            caption = if (live) "Next payment ${form.nextDueDate.format(FullDate)}" else form.endDate?.let { "Ended ${it.format(FullDate)}" },
            chip = form.status.label,
            chipColor = when (form.status) {
                SubscriptionStatus.ACTIVE -> MaterialTheme.colorScheme.primary
                SubscriptionStatus.TRIAL -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        // its sections as the editor's, each one block under its heading, as Settings
        com.jlees.mibudget.ui.common.FormGroup {
            DetailRow(
                Sym.Category, "Category",
                form.categoryId?.let { tree.pathLabel(it) }?.ifBlank { null } ?: "Uncategorized",
            )
        }
        FormHeading("Billing")
        com.jlees.mibudget.ui.common.FormGroup {
            DetailRow(Sym.Autorenew, "Billing cycle", form.cycle.label)
            if (form.price.base.isNotBlank() && form.price.fees.isNotBlank()) {
                DetailRow(Sym.Payments, "Price", "${form.price.base} + ${form.price.fees} fees & taxes")
            }
            DetailRow(Sym.Event, "Started", form.anchorDate.format(FullDate))
            // Only while it's actually on a free trial (a trial date is kept after switching to Active,
            // so past trial payments stay free, but it's no longer the current status).
            if (form.status == SubscriptionStatus.TRIAL) {
                form.trialEndDate?.let { DetailRow(Sym.HourglassBottom, "Free trial ends", it.format(FullDate)) }
            }
        }
        FormHeading("Payments")
        com.jlees.mibudget.ui.common.FormGroup {
            DetailRow(Sym.Payments, "Log payments automatically", if (form.autoLog) "On" else "Off")
            DetailRow(
                Sym.Notifications, "Renewal reminder",
                form.reminderDays.let { d ->
                    when {
                        d == null -> "App default"
                        d < 0 -> "Off"
                        d == 0 -> "On the day"
                        d == 1 -> "1 day before"
                        else -> "$d days before"
                    }
                },
            )
            val methodName = method?.displayName ?: form.paymentMethod.ifBlank { null }
            if (methodName != null) DetailRow(
                Sym.CreditCard, "Paid with", methodName,
                leading = if (method != null) { { com.jlees.mibudget.ui.components.PaymentMethodIcon(method, size = 24.dp) } } else null,
            )
            if (form.note.isNotBlank()) DetailRow(Sym.Notes, "Notes", form.note)
        }
        receipt?.let { com.jlees.mibudget.ui.components.ReceiptPreview(it) }
        if (form.periods.isNotEmpty()) {
            FormHeading("Earlier Prices")
            com.jlees.mibudget.ui.common.FormGroup {
                form.periods.sortedByDescending { it.startDate }.forEach { p ->
                    DetailRow(
                        Sym.History,
                        "${p.startDate.format(MediumDate)} – ${p.endDate.format(MediumDate)}",
                        "${Money.format(p.amountCents)}${p.cycle.shortSuffix}" + if (p.label.isNotBlank()) " · ${p.label}" else "",
                    )
                }
            }
        }
        FormHeading("Payment History")
        FormNote("${com.jlees.mibudget.domain.plural(history.count, "payment")} · ${Money.format(history.total)} total")
        // the same rows as every purchase list
        history.recent.forEach { p ->
            com.jlees.mibudget.ui.purchases.PurchaseListItem(
                p, p.categoryId?.let { tree.byId[it] }, method = null, onClick = { onOpenPurchase(p.id) }, modifier = Modifier.bleed(),
            )
        }
        // room for the split Pill (Delete | Edit) and the navigation bar at the bottom
        Spacer(Modifier.height(com.jlees.mibudget.ui.common.PillSpace + bottom))
    }
}
