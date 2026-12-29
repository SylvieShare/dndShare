package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import ru.dndshare.resources.*

/** The same form is used for new records, existing stock and the action
 * collection. Existing bases and charge maxima are displayed read-only. */
@Composable
internal fun MagicItemForm(
    editor:SheetEditor,item:CatalogueItem,previous:JsonObject?,close:()->Unit,
    accept:(JsonObject)->Unit,
)=MagicInstanceForm(editor.sheet.catalogueContext(),editor.sheet,item,previous,editor.enabled,close,accept)

@Composable
internal fun MagicItemActions(
    editor:SheetEditor,derived:DndDerivedValues,entry:JsonObject,activeSlot:Boolean,close:()->Unit,
    displayedBase: String = "",
) {
    val item=magicSource(entry,derived.items) ?: return
    val uid=entry.text("uid")
    val magic=entry["params"].objectValue()["magic"].objectValue()
    if (magic["lost"]==JsonPrimitive(true)) { ShareHint("Свойства утрачены");return }
    val missing=magicBaseKinds(item).any { chosenBase(item,entry,it)==null }
    var settings by remember(uid) { mutableStateOf(false) }
    for (kind in magicBaseKinds(item)) {
        val base=chosenBase(item,entry,kind)
        if (base != null && derived.items[base]?.name != displayedBase)
            SheetMenuHint(kind.title + " · " + (derived.items[base]?.name ?: "Недоступно"))
    }
    if (!editor.owner || uid.isBlank()) return
    if (missing || itemChoices(item).isNotEmpty() || initialChargeStocks(item.data).isNotEmpty()) {
        SheetCommand(if (missing) "Выбрать основу" else "Параметры экземпляра",
            Res.drawable.lucide_settings, editor.enabled, dismiss = false) { settings = true }
    }
    if (settings) MagicItemForm(editor,item,entry,{ settings=false }) { next ->
        editor.checked(close,item) { listOf(magicSettingsPatch(editor.sheet,entry,next)) }
    }
    if (item.data.text("attunement")!="none") {
        val active=magic["attuned"]==JsonPrimitive(true)
        val expired=entry["params"].objectValue()["creation"].objectValue()["expired"]==JsonPrimitive(true)
        SheetCommand(if (active) "Снять настройку" else "Настроить на персонажа",
            Res.drawable.lucide_sparkles, editor.enabled && (active || !expired)) {
            editor.checked(close,item) { listOf(attunePatch(editor.sheet,uid,derived.items,!active)) }
        }
        val conditions=item.data.text("attunement_requirement")
        SheetMenuHint(conditions)
    }
    val bonus=weaponBonusTransfer(editor.sheet,entry,item,activeSlot)
    if (bonus!=null && activeSlot) {
        ShareMenuDivider()
        SheetControl(Res.drawable.lucide_shield) {
            Text(bonus.title, Modifier.weight(1f))
            Text("КД " + signed(bonus.value), color = Share.colors.highlight)
        }
        SheetMenuHint(bonus.condition)
        FlowRow(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0..bonus.max) ShareChip(bonus.selected==i,{
                editor.checked(close,item) { weaponBonusTransferPatch(editor.sheet,derived.items,uid,i) }
            },enabled=editor.enabled && i!=bonus.selected && (i==0 || bonus.active)) { Text(i.toString()) }
        }
    }
}
