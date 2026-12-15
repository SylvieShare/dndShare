package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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

@Composable
internal fun AttackList(editor: SheetEditor, derived: DndDerivedValues) {
    val sheet = editor.sheet
    val entries = sheet.values["weapon"].arrayValue().filterIsInstance<JsonObject>()
    var adding by remember { mutableStateOf(false) }
    val sources=remember(derived) { resourceControls(sheet,derived.items).filter { it.owner?.valueId=="magic_items" }
        .groupBy { it.owner?.entryKey } }
    if (entries.isEmpty()) ShareHint("Нет оружия")
    for (entry in entries) key(entry.text("uid")) {
        val view = remember(entry,derived) { weaponReadout(sheet,entry,derived.items,derived.metadata) }
        if (view == null) ShareHint("Не удалось загрузить запись справочника.")
        else WeaponPanel(editor,derived,view)
        for (resource in sources[entry.text("uid")].orEmpty()) ChargeRow(editor,derived,resource)
    }
    if (editor.owner && sheet.sourceVersionId != null) ShareSecondaryButton({ adding = true },Modifier.fillMaxWidth(),
        enabled = editor.enabled) { Text("+   Добавить оружие") }
    if (adding) NewAttack(editor) { adding = false }
    SectionHeading("БАЗОВЫЕ АТАКИ",PresetAction.entries.size)
    for (kind in PresetAction.entries) key(kind) {
        val info = remember(derived,kind) { presetAction(derived,kind) }
        var options by remember { mutableStateOf(false) }
        val simple = kind == PresetAction.Unarmed
        RollTile(
            title = kind.title, image = derived.items[kind.art]?.iconImageUrl, proficient = simple,
            subtitle = if (simple) "Сила · 1 + модификатор" else "Сила",
            attack = signed(info.attack.bonus), damage = info.damage.formula.orEmpty(),
            type = "Дробящий", enabled = !editor.rolls.pending && !editor.rolls.busy,
            menu = { editor.rolls.prompt(info.attack) },
            hit = { editor.rolls.prompt(info.attack) }, damageRoll = { options = true },
        )
        if (options) {
            var critical by remember { mutableStateOf(false) }
            val detail = presetAction(derived,kind,critical)
            ShareDialog(onDismissRequest = { options = false },title = { ShareHeading("Урон · " + kind.title) },
                text = { Column {
                    Display(detail.damage.formula.orEmpty(),30f)
                    ShareValueRow("Основа",detail.die)
                    ShareValueRow("Сила",signed(detail.strength))
                    if (detail.effect != 0) ShareValueRow("Эффекты",signed(detail.effect))
                    if (!simple) ShareValueRow("Критическое попадание", if (critical) "Да" else "Нет",onClick = { critical = !critical })
                    ShareHint("Бросок на устройстве")
                } },confirmButton = { ShareButton({
                    options = false
                    editor.rolls.result = formulaCard(detail.damage,rollSheet(detail.damage,derived))
                }) { Text("Бросить") } },
                dismissButton = { ShareTextButton({ options = false }) { Text("Отмена") } })
        }
    }
}

@Composable
private fun RollTile(
    title: String, image: String?, proficient: Boolean, subtitle: String,
    attack: String, damage: String, type: String, enabled: Boolean,
    menu: () -> Unit, hit: () -> Unit, damageRoll: () -> Unit,
) {
    ShareTile(Modifier.fillMaxWidth(),padding = PaddingValues(14.dp),gap = 10.dp) {
        Row(Modifier.fillMaxWidth().clickable(onClick = menu),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(62.dp).clip(CircleShape).background(Share.colors.raised),contentAlignment = Alignment.Center) {
                if (!image.isNullOrBlank()) Artwork(image,title,Modifier.fillMaxSize())
                else Icon(painterResource(Res.drawable.lucide_swords),null,Modifier.size(28.dp),tint = Share.colors.muted)
            }
            Column(Modifier.weight(1f)) {
                Text(title,fontSize = 14.sp,lineHeight = 18.sp,fontWeight = FontWeight.Bold)
                ShareHint(subtitle)
                Text(if (proficient) "Владение" else "Без владения",style = MaterialTheme.typography.labelSmall,
                    color = if (proficient) Share.colors.success else Share.colors.muted)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (check in listOf(true,false)) {
                val name = if (check) "Атака" else "Урон"
                val value = if (check) attack else damage
                Box(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).background(Share.colors.raised)
                    .clickable(enabled = enabled,onClick = if (check) hit else damageRoll)
                    .heightIn(min = 88.dp).padding(horizontal = 8.dp,vertical = 10.dp),contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(name,color = Share.colors.muted,style = MaterialTheme.typography.labelMedium)
                        Text(value,color = if (check) Share.colors.highlight else Color(0xffffc45c),
                            fontSize = if (value.length < 10) 23.sp else 16.sp,fontWeight = FontWeight.Bold)
                        if (!check && type.isNotBlank()) Text(type,style = MaterialTheme.typography.labelSmall,color = Share.colors.secondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun WeaponPanel(editor: SheetEditor,derived: DndDerivedValues,view: WeaponReadout) {
    val uid = view.entry.text("uid")
    var panel by remember { mutableStateOf("") }
    RollTile(
        view.item.name,view.item.iconImageUrl,view.proficient,
        view.properties.joinToString(" · ").ifEmpty { "Атака персонажа" },
        signed(view.attack),view.expression(),view.parts.map { it.type }.filter(String::isNotBlank).distinct().joinToString(", "),
        !editor.rolls.pending && !editor.rolls.busy && uid.isNotBlank(),
        { panel = "details" },{ panel = "attack" },{ panel = "damage" },
    )
    when (panel) {
        "details" -> AttackSettings(editor,derived,view) { panel = "" }
        "attack","damage" -> AttackOptions(editor,derived,view,panel == "damage") { panel = "" }
    }
}

@Composable
private fun NewAttack(editor: SheetEditor,close: () -> Unit) {
    val sheet = editor.sheet
    val space = LocalSpace.current
    val options = rememberRequest(sheet.sourceVersionId) {
        val ctx = GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
        val offline = space.catalogue.offline(ctx.sourceId)
        val stock = offline?.filter(ctx.sourceVersionId,null,"") ?: space.catalogue.families(ctx,setOf(1L,19L))
        stock.filter { (it.typeId==1L || MagicEquipmentKind.Weapon in magicBaseKinds(it)) &&
            !it.hidden && contentSourceEligible(it,
            sheet.data["settings"].objectValue()["contentSources"].objectValue()) }.sortedBy { it.name }
    }
    var selected by remember { mutableStateOf<CatalogueItem?>(null) }
    var details by remember(selected) { mutableStateOf(false) }
    val gear=selected?.takeIf { it.typeId==19L }
    if (details && gear!=null) {
        MagicItemForm(editor,gear,null,{ details=false }) { configured ->
            editor.checked(close,gear) { listOf(sheet.addMagicAttack(configured,gear)) }
        }
        return
    }
    ShareDialog(onDismissRequest = close,title = { ShareHeading("Добавить оружие") },text = {
        Loaded(options) { rows ->
            if (rows.isEmpty()) ShareHint("Нет записей для этой редакции и набора книг.")
            else ChooseRow("Из справочника",rows.map { it.id.toString() to it.name },
                listOfNotNull(selected?.id?.toString())) { key -> selected = rows.firstOrNull { it.id.toString() == key } }
        }
    },confirmButton = { ShareButton({
        if (gear!=null) details=true else editor.checked(close) { listOf(sheet.addAttack(requireNotNull(selected))) }
    },enabled = selected != null && editor.enabled) { Text(if (gear==null) "Добавить" else "Далее") } },
        dismissButton = { ShareTextButton(close) { Text("Отмена") } })
}
