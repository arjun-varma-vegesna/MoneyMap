// Categories' cards: a folder's header, folder and Uncategorized cards, and the budget summary with its rows.
package com.jlees.mibudget.ui.categories

import androidx.compose.ui.semantics.Role

import androidx.compose.runtime.CompositionLocalProvider

import com.jlees.mibudget.ui.common.LocalFieldColor

import com.jlees.mibudget.ui.common.FormHero

import com.jlees.mibudget.ui.common.MiChip

import com.jlees.mibudget.ui.common.MiCard

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jlees.mibudget.ui.common.listRow
import com.jlees.mibudget.ui.common.bleed

import com.jlees.mibudget.ui.common.Sym

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.BudgetStatus
import com.jlees.mibudget.domain.Money
import com.jlees.mibudget.ui.components.BudgetProgress
import com.jlees.mibudget.ui.components.CategoryBadge
import com.jlees.mibudget.ui.components.UncategorizedBadge

@Composable
internal fun FolderHeader(state: CategoriesUiState, onEditBudget: () -> Unit, onViewAll: () -> Unit) {
    val folder = state.folder ?: return
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    MiCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(folder, size = 56.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(Money.display(state.folderSpentThisMonth, hidden), style = MaterialTheme.typography.headlineMedium)
                    Text("spent this month", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            val status = state.folderStatus
            if (status != null) {
                Text("${folder.budgetPeriod.label} budget", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                BudgetProgress(status, projection = state.projections[folder.id])
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompositionLocalProvider(LocalFieldColor provides MaterialTheme.colorScheme.surfaceContainer) {
                    MiChip(if (status == null) "Set Budget" else "Edit Budget", false, leading = Sym.Savings, role = Role.Button, onClick = onEditBudget)
                    MiChip(com.jlees.mibudget.domain.plural(state.folderPurchaseCount, "purchase"), false, leading = Sym.ReceiptLong, role = Role.Button, onClick = onViewAll)
                }
            }
        }
    }
}

@Composable
internal fun FolderCard(item: FolderItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = item.category
    MiCard(Modifier.fillMaxWidth(), onClick = onClick, onLongClick = onLongClick, onClickLabel = "Open", onLongClickLabel = "Edit category") {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                CategoryBadge(c, size = 48.dp)
                Spacer(Modifier.weight(1f))
                if (item.childCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Sym.Folder, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(2.dp))
                        Text("${item.childCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                Money.display(item.spent, hidden) + if (item.status == null) " this month" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.status?.let { s ->
                Spacer(Modifier.height(8.dp))
                BudgetProgress(s, showLabels = false)
                Spacer(Modifier.height(4.dp))
                Text(
                    com.jlees.mibudget.ui.components.budgetStatusWords(s, hidden),
                    style = MaterialTheme.typography.labelSmall,
                    color = com.jlees.mibudget.ui.components.budgetTextColor(s),
                )
            }
        }
    }
}

@Composable
internal fun UncategorizedCard(count: Int, onClick: () -> Unit) {
    MiCard(Modifier.fillMaxWidth(), onClick = onClick, onClickLabel = "Open") {
        Column(Modifier.padding(16.dp)) {
            UncategorizedBadge(size = 48.dp)
            Spacer(Modifier.height(12.dp))
            Text("Uncategorized", style = MaterialTheme.typography.titleMedium)
            Text("$count to sort", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What this month's budgets come to, at the top of the page, as the one number a page is about. */
@Composable
internal fun BudgetSummary(state: CategoriesUiState) {
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    val over = state.budgets.count { it.over }
    val ahead = state.budgets.count { it.aheadOfPace }
    FormHero(
        Sym.Savings, "This Month", "${Money.display(state.monthlySpentTotal, hidden)} of ${Money.display(state.monthlyBudgetTotal, hidden)}",
        buildString {
            append(com.jlees.mibudget.domain.plural(state.budgets.size, "budget"))
            if (over > 0) append(" · $over over")
            if (ahead > 0) append(" · $ahead ahead of pace")
        },
    )
}

@Composable
internal fun BudgetRow(
    s: BudgetStatus,
    parentPath: String,
    onClick: () -> Unit,
    projection: com.jlees.mibudget.domain.BudgetProjection? = null,
) {
    // a mi. list row (Cards or Table, List Spacing's gap) with its progress under it
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.bleed().fillMaxWidth().padding(bottom = com.jlees.mibudget.ui.common.listGap())
            .listRow().clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CategoryBadge(s.category, size = 44.dp)
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) {
                com.jlees.mibudget.ui.common.OneLine(s.category.name, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                // as every list row's details: the lead in primary, 6, then the rest
                Row {
                    Text(s.category.budgetPeriod.label, Modifier.padding(end = 6.dp), color = cs.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (parentPath.isNotEmpty()) Text(parentPath, color = cs.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text("${(s.fraction * 100).toInt()}%", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = com.jlees.mibudget.ui.components.budgetTextColor(s))
        }
        Spacer(Modifier.height(10.dp))
        BudgetProgress(s, projection = projection)
    }
}
