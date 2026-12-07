package com.jlees.mibudget.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jlees.mibudget.domain.BudgetHealth
import com.jlees.mibudget.domain.BudgetProjection
import com.jlees.mibudget.domain.BudgetStatus
import com.jlees.mibudget.domain.Money

/**
 * Bar colour for budget health: on track → category colour, ahead of pace → tertiary (caution), over → error.
 * For bars and dots only — use [budgetTextColor] for words and numbers.
 */
@Composable
fun budgetColor(status: BudgetStatus): Color = when {
    status.over -> MaterialTheme.colorScheme.error
    status.aheadOfPace -> MaterialTheme.colorScheme.tertiary
    else -> Color(status.category.color)
}

/** Readable text colour for budget health (category colours can be too light to read). */
@Composable
fun budgetTextColor(status: BudgetStatus): Color = when {
    status.over -> MaterialTheme.colorScheme.error
    status.aheadOfPace -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Budget health in words, so it doesn't rely on colour alone. */
fun budgetStatusWords(status: BudgetStatus, hidden: Boolean = Money.hideAmounts): String = when {
    status.over -> "${Money.display(-status.remaining, hidden)} over"
    status.aheadOfPace -> "${Money.display(status.remaining, hidden)} left · ahead of pace"
    else -> "${Money.display(status.remaining, hidden)} left"
}

/**
 * mi.'s progress bar: flat, 4dp tall with 2dp corners, [color] filling [fraction] of a surfaceVariant track.
 * When [paceFraction] is provided (0..1), a crisp vertical pace tick marks where spending should be today.
 */
@Composable
fun ProgressBar(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    paceFraction: Float? = null,
) {
    val f = fraction.coerceIn(0f, 1f)
    val pace = paceFraction?.takeIf { it in 0.03f..0.97f }
    val tickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    Box(modifier.fillMaxWidth().height(if (pace != null) 8.dp else 4.dp), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            if (f > 0f) Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
        }
        if (pace != null) {
            Canvas(Modifier.fillMaxSize()) {
                val x = (size.width * pace).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
                drawLine(
                    color = tickColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}

/** A budget's progress bar (with today's pace tick), "spent of budget", and optional period-end projection warning. */
@Composable
fun BudgetProgress(
    status: BudgetStatus,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    projection: BudgetProjection? = null,
) {
    val hidden = com.jlees.mibudget.ui.common.LocalSettings.current.hideAmounts
    val color = budgetColor(status)
    Column(modifier) {
        ProgressBar(status.fraction, color, paceFraction = status.elapsed)
        if (showLabels) {
            Spacer(Modifier.height(6.dp))
            Row {
                Text(
                    "${Money.display(status.spentCents, hidden)} of ${Money.display(status.budgetCents, hidden)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    budgetStatusWords(status, hidden),
                    style = MaterialTheme.typography.bodySmall,
                    color = budgetTextColor(status),
                    maxLines = 1,
                )
            }
            if (projection != null && projection.health == BudgetHealth.PROJECTED_OVER) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "Projected ${Money.display(projection.projectedCents, hidden)} by period end · ${Money.display(projection.safeDailyCents, hidden)}/day safe",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
