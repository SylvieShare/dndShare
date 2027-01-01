package ru.dndshare.preview.creation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.client.red.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedBudgetTotals(start: RedBudget, left: RedBudget, compact: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable
        fun RowScope.pool(label: String, limit: Double, remaining: Double) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, color = Share.colors.secondary, fontSize = 13.sp)
                Text(euros(remaining), fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    color = if (remaining < 0) Share.colors.danger else Share.colors.highlight)
                if (!compact) {
                    ShareHint("Из " + euros(limit))
                    ShareHint("Потрачено · " + euros(limit - remaining))
                }
            }
        }
        pool("Остаток", start.general, left.general)
        if (start.fashion > 0 || left.fashion != 0.0) pool("Одежда и fashionware", start.fashion, left.fashion)
    }
}

@Composable
internal fun RedLoadoutFeedback(review: RedLoadoutReview, issues: List<String>, attempted: String) {
    val errors = (issues + listOfNotNull(review.issue, attempted.takeIf { it.isNotBlank() })).distinct()
    for (message in errors) Text(message, color = Share.colors.danger, fontSize = 13.sp)
    review.humanity?.let { current ->
        val maximum = review.humanityLimit
        ShareValueRow("Человечность", "$current / $maximum", filled = true)
        ShareSegmentMeter(Share.colors.highlight, current, maximum)
    }
    for (slot in review.slots) ShareValueRow(slot.name, "${slot.used} / ${slot.capacity} сл.")
}
