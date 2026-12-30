package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

@Composable
internal fun RedSecondaryRolls(result:JsonObject) {
    if (result["opponentTotal"]!=null && result["opponentTotal"]!=JsonNull) {
        ShareValueRow("Защита цели",result.text("opponentTotal"))
        RolledDice(redDiceParts(result,"opponentDice"))
    }
    if (result["damageOptions"]==null && (result["damage"].number()>0 || result["damageDice"].arrayValue().isNotEmpty())) {
        ShareValueRow("Урон",result.text("damage"))
        RolledDice(redDiceParts(result,"damageDice"))
    }
}

@Composable
internal fun RedRollNotice(result:JsonObject,close:()->Unit) {
    val notices=LocalNotices.current
    var expanded by remember { mutableStateOf(false) }
    val parts=remember(result) { redDiceParts(result) }
    val summary=redRollSummary(result)
    val total=result.text("total").takeUnless { result.effectWithoutDice() }
    DisposableEffect(notices,result) {
        val card=AppNotice(result.text("title"),summary,total,parts=parts,open={expanded=true})
        notices.post(card)
        onDispose { notices.dismiss(card) }
    }
    if (expanded) RedRollDetails(result,close)
}

@Composable
internal fun RedRollDetails(result: JsonObject, close: () -> Unit) {
    val parts=remember(result) { redDiceParts(result) }
    val summary=redRollSummary(result)
    val total=result.text("total").takeUnless { result.effectWithoutDice() }
    ShareDialog(onDismissRequest=close,title={ ShareHeading(result.text("title").ifBlank { "Результат броска" }) },
        text={ Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(9.dp)) {
            if (total!=null) Display(total,42f)
            if (parts.isNotEmpty()) RolledDice(parts,limit=24)
            if (result["damageOptions"]==null) result.text("expression").takeIf(String::isNotBlank)?.let { ShareHint(it) }
            when (result.text("critical")) {
                "failure" -> ShareHint("Дополнительный d10 вычитается один раз.")
                "success" -> ShareHint("Дополнительный d10 прибавляется один раз.")
            }
            if (summary.isNotBlank()) Text(summary)
            RedSecondaryRolls(result)
        } },
        confirmButton={ ShareButton(close) { Text("Готово") } })
}
