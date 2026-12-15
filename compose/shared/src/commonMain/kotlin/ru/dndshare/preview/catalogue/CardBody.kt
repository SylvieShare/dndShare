package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val relationFields=linkedMapOf(
    "race" to "Основная раса","class" to "Основной класс","subraces" to "Подрасы","subclasses" to "Подклассы",
    "race_ids" to "Расы","subrace_ids" to "Подрасы","class_ids" to "Классы","subclass_ids" to "Подклассы",
    "creature_item_id" to "Существо","origin_feat_id" to "Черта происхождения","origin_feat_class_id" to "Класс черты",
)
private val proseFields=linkedMapOf("desc" to "Описание","description" to "Описание","text" to "Описание",
    "feature_desc" to "Особенность","notes" to "Примечания","higher_levels" to "На высоких уровнях",
    "special" to "Особые условия","weapon_notes" to "Свойства")
private val monsterBlocks=linkedMapOf("feats" to "Особенности","actions" to "Действия","reactions" to "Реакции",
    "legendary_actions" to "Легендарные действия","lair_actions" to "Действия логова","bonus_actions" to "Бонусные действия")
private val technical=setOf("key","code","source_page","level_source","resource_color","suggest_id","level_class_id",
    "red_revision","red_key","red_kind","short_description","available_in_starting_shop","measurement","unit_weight","unit_cost_copper")

@Composable
internal fun CardReader.Body(summary:CardSummary,repo:Catalogue,local:Library?,preview:Boolean) {
    val data=card.data
    val isCreature=card.kind==6L
    val isOrigin=card.kind in ancestryTypes
    val used=mutableSetOf<String>()
    used.addAll(summary.covered)
    val spell=card.spell
    if (spell!=null) SpellText(spell)
    if (card.kind in talentTypes) {
        TalentIntro()
        used+=setOf("choices","repeatable","level")
    }
    if (isCreature) {
        CreatureBody()
        used+=monsterBlocks.keys
        used+=setOf("senses","languages","damage_immunities","damage_resistances","condition_immunities","skills","saving_throws")
    }
    if (card.kind==1L) {
        val attacks=listOf("attacks","universe_attacks")
        for (k in attacks) {
            val text=data[k].parts().mapNotNull { row->
                val attack=row.objectValue()
                val die=attack.text("dice_id").replace('d','к')
                if (die.isBlank()) return@mapNotNull null
                val damage=card.word(12,attack["type"].referenceId())
                listOf(attack["count"].number(1).toString()+die,damage).filter(String::isNotBlank).joinToString(" · ")
            }
            if (text.isNotEmpty()) {
                DetailHeading(if (k=="attacks") "Урон" else "Универсальное",Mark.Action)
                for (line in text) Text(line,fontWeight=FontWeight.Bold)
            }
        }
    }
    val shown=mutableSetOf<String>()
    if (spell!=null) shown+=spell.description
    for((key,name) in proseFields) {
        val raw=data.text(key)
        if(raw.isBlank()) continue
        used+=key
        if(!shown.add(raw)) continue
        val title=when {
            key=="feature_desc" -> data.text("feature").ifBlank {name}
            name=="Описание" && isOrigin -> "Обзор"
            else -> name
        }
        DetailHeading(title,if(card.kind in talentTypes) Mark.Star else Mark.Book)
        if (isOrigin && title=="Обзор") NamedBlock("") { Prose(raw) } else Prose(raw)
    }
    if (card.red) {
        val facts=rows.filter { it.root=="facts" && it.depth>0 && it.path !in setOf(
            "facts.price","facts.startingRank","facts.surgery","facts.bodySP","facts.hours","facts.move","facts.rent","facts.monthlyCost") &&
            !(it.path=="facts.quantity" && it.text=="1") }
        if (facts.isNotEmpty()) {
            DetailHeading("Параметры",Mark.Info)
            NamedBlock("") { FieldRows(facts) }
        }
        used+="facts"
    }
    val relations=relationFields.filterKeys { key->card.fields[key]?.text("type") in setOf("item","item_array","object_array") ||
        key in setOf("class","race","creature_item_id","origin_feat_id","subclasses","subraces") }
    for ((key,name) in relations) {
        val ids=data[key].parts().mapNotNull { it.referenceId() }.filter { it>0 }.distinct()
        if(ids.isNotEmpty()) {
            DetailHeading(name,Mark.Link)
            Related(ids)
            used+=key
        }
    }
    if(card.kind==19L) for ((k,label) in listOf("armor_base" to "Подходящие доспехи и щиты","weapon_base" to "Подходящие основы")) {
        val spec=data[k].objectValue()
        val ids=(spec["allowed_base_item_ids"].parts()+spec["base_item_id"].parts()).mapNotNull { it.referenceId() }.distinct()
        if(ids.isNotEmpty()) { DetailHeading(label,Mark.Link); Related(ids) }
    }
    if (card.kind in setOf(9L,17L) && !preview) ClassPath(repo,local)
    val standard=rows.filter { it.root !in used && it.root !in technical && it.path.substringAfterLast('.')!="key" }
    val primary=standard.filter { it.root in setOf("armor_prof","weapon_prof","tool_prof","skill_prof","languages","skills",
        "ability_options","tags","required_armor_proficiency","required_weapon_proficiencies","required_tool_proficiencies",
        "armor","asi","prereq","thesis","attunement_requirement","capacity","vehicle_stats","defenses","damage","heal") }
    if (primary.isNotEmpty()) {
        val title=when {
            isOrigin || card.kind==11L->"Характеристики и владения"
            card.kind==12L->"Правила ношения"
            else->"Свойства"
        }
        DetailHeading(title,if(card.kind==12L) Mark.Armor else Mark.Info)
        NamedBlock("") { FieldRows(primary.filterNot { it.section && it.depth==0 && it.root=="armor" }) }
    }
    val remaining=standard.filter { it !in primary }
    val fallback=card.fields.isEmpty() || card.kind !in 1L..37L
    if(remaining.isNotEmpty()) {
        if(fallback || shown.isEmpty() && primary.isEmpty() && !isCreature) {
            DetailHeading("Параметры",Mark.Info)
            NamedBlock("") { FieldRows(remaining) }
        } else {
            var expanded by rememberSaveable(card.item.id) { mutableStateOf(false) }
            ShareValueRow("Дополнительные параметры",if(expanded) "Свернуть" else "Показать",filled=true,onClick={expanded=!expanded})
            if(expanded) NamedBlock("") { FieldRows(remaining) }
        }
    } else if (fallback && shown.isEmpty() && primary.isEmpty() && !isCreature) {
        val extra=data.filterKeys { it !in used && it !in technical }.mapNotNull { (k,v)->
            v.scalar().takeIf(String::isNotBlank)?.let { EntryField(readableKey(k),it) }
        }
        if(extra.isNotEmpty()) NamedBlock("Параметры") { FieldRows(extra) }
        else if(data.isEmpty()) ShareHint("Описание отсутствует.")
    }
}

@Composable
internal fun CardReader.Related(ids:List<Long>) {
    if (loading) ShareSkeleton(Modifier.fillMaxWidth().height(64.dp))
    else for (id in ids) key(id) {
        val linked=names[id]?.takeUnless { it.hidden }
        if (linked!=null) CatalogueRow(linked,null,false) { open(linked) }
        else ShareHint("Связанная запись №$id недоступна")
    }
}

@Composable
private fun CardReader.CreatureBody() {
    val data=card.data
    val extra=rows.filter { it.root in setOf("senses","languages","damage_immunities","damage_resistances",
        "condition_immunities","skills","saving_throws") || it.path=="identity.environment" }
    val overview=extra.filterNot { it.section }
    if(overview.isNotEmpty()) NamedBlock("") {
        val saves=abilityKeys.mapIndexedNotNull { i,k->
            data["saving_throws"].objectValue()[k].scalar().toIntOrNull()?.let { abilityNames[i]+" "+signed(it) }
        }
        if(saves.isNotEmpty()) { SmallLabel("Спасброски"); Text(saves.joinToString(" · ")) }
        for(line in overview.filter { it.root!="saving_throws" }.groupBy { it.title }) {
            SmallLabel(line.key)
            val text=line.value.joinToString(", ") { value->
                value.suggest?.let { card.word(it.first,it.second) }?.takeIf(String::isNotBlank) ?: value.text
            }
            RichDescription(text)
        }
    }
    for ((key,title) in monsterBlocks) {
        val entries=data[key].parts().filterIsInstance<JsonObject>()
        if (entries.isEmpty()) continue
        val mark=if(key=="feats") Mark.Star else Mark.Action
        DetailHeading(title,mark)
        for(entry in entries) NamedBlock(entry.label(),mark) {
            val description=entry.text("value").ifBlank { entry.text("description") }
            if(description.isNotEmpty()) Prose(description)
        }
    }
}

@Composable
private fun CardReader.TalentIntro() {
    val data=card.data
    val choices=data["choices"].parts().filterIsInstance<JsonObject>()
    val level=data["level"].number()
    if (level>0 || data.on("repeatable") || choices.isNotEmpty()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if (level>0) DetailBadge("$level уровень")
        if (data.on("repeatable")) DetailBadge("Можно брать повторно",Share.colors.warning)
        if (choices.isNotEmpty()) DetailBadge("Варианты · "+choices.size)
    }
    if(choices.isNotEmpty()) {
        DetailHeading("Выбор при получении",Mark.Choice)
        for(choice in choices) NamedBlock(choice.text("text").ifBlank { choice.label() },Mark.Choice) {
            val n=choice["count"].number(1)
            ShareHint("Выбрать · $n")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                for (value in choice["options"].parts()) {
                    val label=value.objectValue().label().ifBlank { value.scalar() }
                    if(label.isNotBlank()) DetailBadge(label,Share.colors.secondary)
                }
            }
        }
    }
}
