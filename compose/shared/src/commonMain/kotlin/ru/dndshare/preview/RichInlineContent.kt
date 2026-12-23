package ru.dndshare.preview

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.text
import ru.dndshare.resources.*
import ru.sylvieshare.ui.Share

private val simpleRoll = Regex("""(\d{0,2})d(4|6|8|10|12|20|100)([+-]\d{1,3})?""")

internal fun richInlineContent(kind: String, data: JsonObject, follow: (String) -> Unit): InlineTextContent? {
    if (kind == "stat") {
        val armor = data.text("stat") == "ac"
        return InlineTextContent(Placeholder(19.sp, 18.sp, PlaceholderVerticalAlign.TextCenter)) {
            Icon(painterResource(if (armor) Res.drawable.lucide_shield else Res.drawable.lucide_heart),
                if (armor) "Класс доспеха" else "Хиты", Modifier.size(16.dp),
                tint = if (armor) Share.colors.info else Share.colors.success)
        }
    }
    if (kind != "dice") return null
    val target = inlineTarget(kind, data) ?: return null
    val formula = data.text("formula").lowercase().replace('к', 'd').replace(" ", "")
    val match = simpleRoll.matchEntire(formula) ?: return null
    val count = match.groupValues[1]
    val bonus = match.groupValues[3]
    val width = 28 + (if (count.isBlank() || count == "1") 0 else 21 + count.length * 10) +
        (if (bonus.isEmpty()) 0 else 16 + bonus.length * 10)
    return InlineTextContent(Placeholder(width.sp, 28.sp, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Бросить " + formula) { follow(target) },
            contentAlignment = Alignment.Center) {
            DiceExpression(formula, compact = true)
        }
    }
}
