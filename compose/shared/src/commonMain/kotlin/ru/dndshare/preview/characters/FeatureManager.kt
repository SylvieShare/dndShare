package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

/** Only fetch the selected handbook section, and only fetch dependent choices
 * for the entry that the player is configuring. */
private suspend fun featureCatalogue(
    repo:Catalogue,sheet:CharacterSheet,section:FeatureSection,
):Library = coroutineScope {
    val context=GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
    val existing=repo.offline(sheet.sourceId)
    val settings=sheet.data["settings"].objectValue()["contentSources"].objectValue()
    val metadata=async { existing?.metadata ?: repo.metadata(context) }
    val entries=existing?.filter(context.sourceVersionId,section.type,"") ?: repo.families(context,setOf(section.type))
    Library(metadata.await(),entries.filter { it.typeId==section.type && !it.hidden && contentSourceEligible(it,settings) }
        .associateBy { it.id })
}

internal suspend fun choiceCatalogue(
    repo:Catalogue,sheet:CharacterSheet,item:CatalogueItem,extras:Set<Long> = emptySet(),
):Map<Long,CatalogueItem> {
    val needed=itemChoices(item).mapNotNull { it["from_item_type_id"].referenceId() }.filter { it>0 }.toSet()+extras
    if (needed.isEmpty()) return emptyMap()
    val context=GameContext(sheet.sourceId,sheet.sourceName,requireNotNull(sheet.sourceVersionId),sheet.sourceVersion)
    val settings=sheet.data["settings"].objectValue()["contentSources"].objectValue()
    val existing=repo.offline(sheet.sourceId)
    val rows=if (existing==null) repo.families(context,needed)
        else needed.flatMap { existing.filter(context.sourceVersionId,it,"") }
    return rows.filter { !it.hidden && contentSourceEligible(it,settings) }.associateBy { it.id }
}

@Composable
internal fun FeatureManager(editor:SheetEditor,derived:DndDerivedValues,chosenGroup:FeatureSection?,close:()->Unit) {
    val sheet=editor.sheet
    if (!editor.canEdit || sheet.sourceVersionId==null) return
    val space=LocalSpace.current
    val sync=remember(derived) {
        if (sheet.values["abilities_feats"].arrayValue().isEmpty()) emptyList()
        else reconcileFeatures(sheet,emptyList(),derived.items,derived.metadata,true)
    }
    if (sync.isNotEmpty()) {
        ShareHint("Изменились условия черт или дарованных заклинаний.")
        ShareSecondaryButton({ editor.apply(sync) {} },enabled=editor.enabled) { Text("Пересчитать черты") }
    }
    if (chosenGroup==null) return
    var section by remember(chosenGroup) { mutableStateOf<FeatureSection>(chosenGroup) }
    var query by remember(section) { mutableStateOf("") }
    var limit by remember(section,query) { mutableIntStateOf(20) }
    val entries=sheet.values[section.field].arrayValue().filterIsInstance<JsonObject>()
    val request=rememberRequest(space,section,sheet.sourceVersionId) { featureCatalogue(space.catalogue,sheet,section) }
    var chosen by remember(section) { mutableStateOf<CatalogueItem?>(null) }
    var removing by remember(section) { mutableStateOf<JsonObject?>(null) }
    val remove=removing
    val item=chosen
    if (remove!=null) {
        ConfirmFeatureRemoval(editor, derived, section, remove, { removing = null }, close)
        return
    }
    if (item!=null) {
        ConfigureFeature(editor,derived,section,item,request.value ?: return,{ chosen=null },{ close() })
        return
    }
    FormDialog(onDismissRequest={ close() },title={ ShareHeading("Способности и черты") },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            ScrollTabs(FeatureSection.entries.map { it.title },section.ordinal) { section=FeatureSection.entries[it] }
            if (entries.isNotEmpty()) SectionHeading("В листе",entries.size)
            for (entry in entries) {
                val existing=derived.items[entry.referenceId()]
                val nested=entry["selection_source"].referenceId()!=null || existing?.data?.get("selection_parent_id").referenceId()!=null
                val label=existing?.name ?: entry.label().ifBlank { "Запись №"+entry.text("id") }
                ShareValueRow(label,if (nested) "Из набора" else "Убрать",
                    onClick=if (nested || existing==null || !editor.enabled) null else ({ removing=entry }))
                if (existing!=null) for (value in featureChoiceLabels(existing,entry,derived)) ShareHint(value)
            }
            SearchField(query,"Найти в справочнике") { query=it }
            Loaded(request) { library ->
                val options=remember(library,query,entries) {
                    val used=entries.mapNotNull { it.referenceId() }.toSet()
                    library.entries.values.filter {
                        (it.id !in used || it.data["repeatable"]==JsonPrimitive(true)) &&
                            it.data["selection_parent_id"].referenceId()==null &&
                            (it.name.contains(query.trim(),true) || it.nameEn.orEmpty().contains(query.trim(),true))
                    }.sortedBy { it.name.lowercase() }
                }
                if (options.isEmpty()) ShareHint("Нет подходящих записей в выбранных книгах.")
                for (entry in options.take(limit)) ShareValueRow(entry.name,"Добавить",filled=true,
                    onClick=if (!editor.enabled) null else ({ chosen=entry }))
                if (options.size>limit) ShareTextButton({ limit+=20 }) { Text("Ещё") }
            }
        }
    },confirmButton={ ShareTextButton({ close() }) { Text("Закрыть") } })
}

@Composable
internal fun ConfirmFeatureRemoval(
    editor: SheetEditor, derived: DndDerivedValues, section: FeatureSection, remove: JsonObject,
    cancel: () -> Unit, close: () -> Unit,
) {
    val sheet = editor.sheet
    val entries = sheet.values[section.field].arrayValue().filterIsInstance<JsonObject>()
    val existing=derived.items[remove.referenceId()]
    val children=entries.count { it["selection_source"].referenceId()==remove.referenceId() }
    val result=remember(sheet,remove,derived) {
        runCatching { removeOwnedFeature(sheet,section,remove,derived.items,derived.metadata) }
    }
    ShareDialog(onDismissRequest={ cancel() },title={ ShareHeading("Убрать запись?") },text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(existing?.name ?: "Запись справочника")
            if (children>0) ShareHint("Выбранных дочерних способностей · "+children)
            Text("Связанные прибавки, состояния и дарованные заклинания будут сняты. Действие можно отменить в листе.")
            result.exceptionOrNull()?.let { ShareHint(it.message ?: "Проверьте справочник.") }
        }
    },confirmButton={
        ShareButton({ result.getOrNull()?.let { editor.apply(it, close) } },
            enabled=editor.enabled && result.isSuccess,destructive=true) { Text("Убрать") }
    },dismissButton={ ShareTextButton({ cancel() }) { Text("Отмена") } })
}

internal fun featureChoiceLabels(item: CatalogueItem,entry: JsonObject,derived:DndDerivedValues):List<String> {
    val chosen=entry["choices"].objectValue()
    if (chosen.isEmpty()) return emptyList()
    return buildList {
        for (field in itemChoices(item)) {
            val selected=chosen[field.text("key")].arrayValue()
            if (selected.isEmpty()) continue
            val options=characterChoiceOptions(field,chosen,derived.items,derived.metadata).toMap()
            val values=selected.mapNotNull {
                val key=(it as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                options[key] ?: derived.items[it.referenceId()]?.name ?: key
            }
            if (values.isNotEmpty()) add(listOf(field.text("label"),values.joinToString()).filter { it.isNotBlank() }.joinToString(" · "))
        }
    }
}

@Composable
private fun ConfigureFeature(
    editor:SheetEditor,derived:DndDerivedValues,section:FeatureSection,item:CatalogueItem,
    library:Library,back:()->Unit,dismiss:()->Unit,
) {
    val sheet=editor.sheet
    val repo=LocalSpace.current.catalogue
    val loaded=rememberRequest(item,repo) { choiceCatalogue(repo,sheet,item) }
    var choices by remember(item) { mutableStateOf(JsonObject(emptyMap())) }
    val items=remember(derived,library,loaded.value) { derived.items+library.entries+loaded.value.orEmpty() }
    val metadata=library.metadata.copy(suggests=derived.metadata.suggests+library.metadata.suggests)
    val attempt=remember(sheet,choices,items,metadata,loaded.value) {
        if (loaded.value==null) null else runCatching { addOwnedFeature(sheet,section,item,choices,items,metadata) }
    }
    FormDialog(onDismissRequest=back,title={ ShareHeading(item.name) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)) {
            val description=item.data.text("desc").ifBlank { item.data.text("description") }
            if (description.isNotBlank()) RichDescription(description)
            val nav=LocalNav.current
            ShareValueRow("Открыть в справочнике","↗",onClick={
                dismiss()
                nav.go(itemAddress(item.id,sheet.sourceVersionId))
            })
            Loaded(loaded) { options ->
                if (section==FeatureSection.Feat) {
                    val reasons=sheetFeatRequirements(sheet,item,items,metadata)
                    if (reasons.isNotEmpty()) {
                        Text("Требования не выполнены",fontWeight=FontWeight.Bold,color=Share.colors.danger)
                        Text(reasons.joinToString(" · "))
                        ShareHint("Черта сохранится. Её бонусы и заклинания станут доступны после выполнения требований.")
                    }
                }
                FeatureChoices(item,choices,library.entries+options,metadata,sheet) { choices=it }
                attempt?.exceptionOrNull()?.let { Text(it.message ?: "Проверьте выбор.",color=Share.colors.danger) }
            }
        }
    },confirmButton={
        ShareButton({ attempt?.getOrNull()?.let { editor.apply(it,dismiss) } },enabled=editor.enabled && attempt?.isSuccess==true) {
            Text("Добавить в лист")
        }
    },dismissButton={ ShareTextButton(back) { Text("Назад") } })
}
