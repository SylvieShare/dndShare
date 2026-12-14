package ru.dndshare.preview.characters

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun AbilityPicker(editor: SheetEditor, derived: DndDerivedValues, parent: CatalogueItem) {
    val sheet = editor.sheet
    val slots = abilitySelectionCount(parent,sheet)
    val existing = selectedAbilityEntries(sheet,parent.id,derived.items)
    var open by remember(sheet,parent.id) { mutableStateOf(false) }
    ShareHint("Выбрано ${existing.size} из $slots")
    if (!editor.owner || existing.size >= slots || sheet.sourceVersionId==null) return
    ShareTextButton({ open=true },enabled=editor.enabled) { Text("Выбрать способности") }
    if (!open) return
    val space = LocalSpace.current
    val choices = rememberRequest(space,sheet,parent.id) { availableLevels(space,sheet) }
    var selected by remember { mutableStateOf<Map<Long,JsonObject>>(emptyMap()) }
    var query by remember { mutableStateOf("") }
    val library = choices.value
    val items = remember(library,derived) { library?.entries.orEmpty() + derived.items }
    val ready = remember(library,selected,items) {
        if (library==null || selected.size+existing.size!=slots) null
        else try {
            Result.success(completeAbilitySet(sheet,parent,selected,items,library.metadata))
        } catch (e: IllegalArgumentException) { Result.failure(e) }
          catch (e: IllegalStateException) { Result.failure(e) }
    }
    val remaining = slots-existing.size-selected.size
    ShareDialog(onDismissRequest={ open=false },title={ ShareHeading(parent.name) },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Loaded(choices) { data ->
                val blocked = existing.mapNotNull { it.referenceId() }.toSet()
                for (id in blocked) ShareValueRow(items[id]?.name ?: "Способность №$id","Изучено")
                for ((id,answers) in selected) {
                    val entry = items[id] ?: continue
                    key(id) {
                        ShareTile(Modifier.fillMaxWidth(),color=Share.colors.raised) {
                            Row {
                                Text(entry.name,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                ShareTextButton({ selected=selected-id }) { Text("Убрать") }
                            }
                            val desc = entry.data.text("desc").ifBlank { entry.data.text("description") }
                            if (desc.isNotBlank()) RichDescription(desc)
                            FeatureChoices(entry,answers,items,data.metadata) { next -> selected=selected+(id to next) }
                        }
                    }
                }
                ready?.exceptionOrNull()?.let { Text(it.message ?: "Проверьте выбор.",color=Share.colors.danger) }
                if (remaining>0) {
                    ShareHeading("Осталось выбрать · $remaining")
                    SearchField(query,"Найти способность") { query=it }
                    val results = remember(data,query,selected) {
                        data.entries.values.filter { item ->
                            item.typeId==4L && !item.hidden && item.id !in blocked && item.id !in selected &&
                                item.data["selection_parent_id"].referenceId()==parent.id &&
                                (item.name.contains(query.trim(),true) || item.nameEn.orEmpty().contains(query.trim(),true))
                        }.sortedBy { it.name }
                    }
                    if (results.isEmpty()) ShareHint("Нет подходящих записей в выбранных книгах.")
                    for (entry in results) {
                        val errors = selectedAbilityEligibility(entry,parent,sheet)
                        val lowLevel = ownerLevel(parent.data,sheet) < entry.data["level"].number(1)
                        ShareValueRow(entry.name,if (lowLevel) "Ур. " + entry.data["level"].number() else "Добавить",
                            filled=true,onClick=if (lowLevel) null else ({
                                selected=selected+(entry.id to JsonObject(emptyMap()))
                                query=""
                            }))
                        if (errors.isNotEmpty()) ShareHint(errors.joinToString(" · "))
                    }
                }
            }
        }
    },confirmButton={
        ShareButton({ ready?.getOrNull()?.let { editor.apply(it) { open=false } } },
            enabled=ready?.isSuccess==true && editor.enabled) { Text("Сохранить выбор") }
    },dismissButton={ ShareTextButton({ open=false }) { Text("Отмена") } })
}
