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

private suspend fun magicLibrary(
    repo:Catalogue,sheet:CharacterSheet,item:CatalogueItem,entry:JsonObject,
):Library=coroutineScope {
    val context=GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
    val existing=repo.offline(context.sourceId)
    val meta=async {
        existing?.metadata ?: if (itemChoices(item).isEmpty()) HandbookMetadata() else repo.metadata(context)
    }
    val fixed=magicBaseKinds(item).mapNotNull { chosenBase(item,entry,it) }.toSet()
    val needed=magicBaseKinds(item).filter { chosenBase(item,entry,it)==null }.map { it.typeId }.toSet()
    val all=async { choiceCatalogue(repo,sheet,item,needed) }
    val selected=if (existing==null) repo.itemsByIds(fixed) else existing.entries.filterKeys { it in fixed }
    Library(meta.await(),all.await()+selected+(item.id to item))
}

/** The same form is used for new records, existing stock and the action
 * collection. Existing bases and charge maxima are displayed read-only. */
@Composable
internal fun MagicItemForm(
    editor:SheetEditor,item:CatalogueItem,previous:JsonObject?,close:()->Unit,
    accept:(JsonObject)->Unit,
) {
    val repo=LocalSpace.current.catalogue
    val original=remember { previous }
    val entry=original ?: JsonObject(emptyMap())
    val state=entry["params"].objectValue()["magic"].objectValue()
    val request=rememberRequest(repo,item,original) { magicLibrary(repo,editor.sheet,item,entry) }
    var selected by remember(item.id) { mutableStateOf(mapOf<MagicEquipmentKind,Long>()) }
    var choices by remember(item.id) { mutableStateOf(state["choices"].objectValue()) }
    var charges by remember(item.id) { mutableStateOf(mapOf<String,String>()) }
    val library=request.value
    val prepared=remember(editor.sheet,choices,selected,charges,library,previous) {
        library?.let { runCatching {
            require(previous==original) { "Экземпляр изменился. Откройте настройки заново." }
            configureMagicItem(editor.sheet,item,original,selected,choices,charges,it.entries,it.metadata)
        } }
    }
    FormDialog(onDismissRequest=close,title={ ShareHeading(item.name) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Loaded(request) { available ->
                for (kind in magicBaseKinds(item)) {
                    val fixed=chosenBase(item,entry,kind)
                    val candidates=available.entries.values.filter { !it.hidden && eligibleMagicEquipmentBase(item,it,kind) }
                        .sortedBy { it.name }
                    when {
                        fixed!=null -> ShareValueRow(kind.title,available.entries[fixed]?.name ?: "Недоступно")
                        candidates.isEmpty() -> ShareHint("Нет подходящей основы в выбранных книгах.")
                        else -> ChooseRow(kind.title,candidates.map { it.id.toString() to it.name },
                            listOfNotNull(selected[kind]?.toString())) { key -> selected=selected+(kind to key.toLong()) }
                    }
                }
                if (itemChoices(item).isNotEmpty())
                    FeatureChoices(item,choices,available.entries,available.metadata) { choices=it }
                ChargeSetup(item,charges,state) { key,amount -> charges=charges+(key to amount) }
                if (magicBaseKinds(item).isEmpty() && itemChoices(item).isEmpty() && initialChargeStocks(item.data).isEmpty())
                    ShareHint(if (item.data.text("attunement")=="none") "Настройка не требуется." else "Настройка на персонажа доступна в карточке предмета.")
                prepared?.exceptionOrNull()?.message?.let { ShareHint(it) }
            }
        }
    },confirmButton={
        ShareButton({ prepared?.getOrNull()?.let(accept) },
            enabled=editor.enabled && prepared?.isSuccess==true && prepared.getOrNull()!=original) {
            Text(if (previous==null) "Добавить" else "Сохранить")
        }
    },dismissButton={ ShareTextButton(close) { Text("Отмена") } })
}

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
