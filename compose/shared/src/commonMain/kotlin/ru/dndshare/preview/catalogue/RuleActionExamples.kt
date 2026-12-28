package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal fun officialActions(codes:List<String>,rows:List<Suggest>):List<Suggest> =
    codes.distinct().mapNotNull { code -> rows.firstOrNull { it.code==code && it.userId==null } }

private fun actionIcon(code:String?)=when(code) {
    "attack" -> Res.drawable.lucide_swords
    "cast-spell" -> Res.drawable.lucide_sparkles
    "dash","disengage" -> Res.drawable.lucide_footprints
    "dodge" -> Res.drawable.lucide_shield
    "help" -> Res.drawable.lucide_hand_helping
    "hide" -> Res.drawable.lucide_eye_off
    "ready" -> Res.drawable.lucide_book_open
    "search" -> Res.drawable.lucide_search
    "use-object" -> Res.drawable.lucide_package_open
    else -> Res.drawable.lucide_lightbulb
}

@Composable
internal fun ActionExamples(data: JsonObject) {
    val type = data.text("type").toLongOrNull() ?: return
    val codes = data["codes"].arrayValue().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    val repo = LocalSpace.current.catalogue
    val nav = LocalNav.current
    val source = LocalEdition.current?.sourceId ?: return
    val updated by repo.revision.collectAsState()
    val request = rememberRequest(repo, source, type, updated, cache = { repo.cachedDictionary(source, type) }) {
        repo.handbookDictionary(source, type)
    }
    Loaded(request) { rows ->
        val actions = remember(codes,rows) { officialActions(codes,rows) }
        if (actions.isEmpty()) ShareHint("Список стандартных действий пока пуст.")
        ShareAdaptiveGrid(actions,minimum=270.dp,maximum=2,itemKey={ it.id },gap=8.dp) { action ->
            val tint=when(action.code) {
                "attack" -> Share.colors.danger
                "cast-spell" -> Share.colors.highlight
                "dash","disengage","dodge" -> Share.colors.info
                else -> Share.colors.secondary
            }
            ShareTile(Modifier.fillMaxWidth(),color=lerp(Share.colors.surface,tint,.06f),padding=PaddingValues(12.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (!action.iconImageUrl.isNullOrBlank() || !action.svg.isNullOrBlank())
                        DictionaryIcon(action,null,Modifier.size(24.dp))
                    else Icon(painterResource(actionIcon(action.code)),null,Modifier.size(24.dp),tint=tint)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(action.value,fontWeight=FontWeight.Bold)
                        if (!action.desc.isNullOrBlank()) RichDescription(action.desc.orEmpty())
                    }
                }
            }
        }
    }
    ShareTextButton({ nav.go("/handbook/dictionary/$type") }) { Text("Открыть словарь действий") }
}

@Composable
internal fun TurnExample() {
    Kicker("Твой ход · скорость 30 фт.")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        for ((i,step) in listOf("10 фт." to "Подойти","Действие" to "Атака","20 фт." to "Отойти").withIndex()) {
            if (i!=0) ReadingArrow()
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                Icon(painterResource(actionIcon(if (i==1) "attack" else "dash")),null,
                    Modifier.size(26.dp),tint=if (i==1) Share.colors.highlight else Share.colors.info)
                ShareTitle(step.first,fontWeight=FontWeight.Bold)
                ShareHint(step.second)
            }
        }
    }
    HorizontalDivider(color=Share.colors.border)
    RuleFact(actionIcon("use-object"),"1 взаимодействие","Например, достать оружие")
    RuleFact(Res.drawable.lucide_message_circle,"Короткая речь","Без отдельного действия")
    RuleFact(actionIcon("cast-spell"),"Бонусное действие","Только если его даёт правило")
    HorizontalDivider(color=Share.colors.border)
    RuleFact(Res.drawable.lucide_zap,"Реакция","Один ответ на подходящее событие. Восстанавливается в начале следующего хода.",Share.colors.warning)
}

@Composable
internal fun SpellExample(checks: List<JsonObject>) {
    Kicker("1 уровень · воплощение · ячейка 1+")
    ShareHeading("Лечащее слово")
    val facts=listOf(
        Triple(Res.drawable.lucide_clock_3,"Бонусное действие","Время"),
        Triple(Res.drawable.lucide_crosshair,"60 футов","Дистанция"),
        Triple(Res.drawable.lucide_message_circle,"В","Компоненты"),
        Triple(Res.drawable.lucide_hourglass,"Мгновенно","Длительность"))
    ShareAdaptiveGrid(facts,minimum=148.dp,maximum=4,itemKey={ it.third },gap=10.dp) {
        RuleFact(it.first,it.second,it.third)
    }
    Text("Выбранное существо восстанавливает хиты без броска атаки или спасброска.")
    HorizontalDivider(color=Share.colors.border)
    checks.forEachIndexed { index,row ->
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Text((index+1).toString().padStart(2,'0'),color=Share.colors.highlight,fontWeight=FontWeight.Bold)
            Column { ShareTitle(row.text("title"),fontWeight=FontWeight.Bold); ShareHint(row.text("text")) }
        }
    }
}
