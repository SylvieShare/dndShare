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

internal const val InlineRollWidth=184

@androidx.compose.runtime.Composable
internal fun RichRollOrigin.dieTint(roll:RichRoll)=when(kind(roll)) {
    "heal" -> Share.colors.success
    "temporary_hp" -> Share.colors.info
    else -> androidx.compose.ui.graphics.Color.Unspecified
}

internal fun richInlineContent(
    kind:String,data:JsonObject,roll:RichRoll?,click:()->Unit,
):InlineTextContent? {
    if (kind == "stat") {
        val armor = data.text("stat") == "ac"
        return InlineTextContent(Placeholder(19.sp, 18.sp, PlaceholderVerticalAlign.TextCenter)) {
            Icon(painterResource(if (armor) Res.drawable.lucide_shield else Res.drawable.lucide_heart),
                if (armor) "Класс доспеха" else "Хиты", Modifier.size(16.dp),
                tint = if (armor) Share.colors.info else Share.colors.success)
        }
    }
    if (roll==null || roll.width>InlineRollWidth) return null
    return InlineTextContent(Placeholder(roll.width.sp,28.sp,PlaceholderVerticalAlign.TextCenter)) {
        val tint=LocalRichRollOrigin.current.dieTint(roll)
        Box(Modifier.fillMaxSize().clickable(onClickLabel="Бросить "+roll.formula,onClick=click),
            contentAlignment=Alignment.Center) {
            DiceExpression(roll.expression,dieTint=tint,compact=true)
        }
    }
}
