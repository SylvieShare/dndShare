package ru.dndshare.preview.catalogue

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private data class PickerData(val index:Index, val library:Library?)

/** The calling form owns the mutation and eligibility rules. Browsing does not navigate away
 * from the form or change the user's saved handbook filters. */
@Composable
internal fun CataloguePickerPanel(request:CataloguePick) = with(request) {
    val space=LocalSpace.current
    val repo=space.catalogue
    val revision by repo.revision.collectAsState()
    val data=rememberRequest(repo,context,revision) {
        val library=repo.offline(context.sourceId)?.takeUnless { repo.needsRefresh(context.sourceId) }
        val index=library?.metadata?.let { Index(it.types,it.suggestTypes,it.books) } ?: repo.handbookIndex(context)
        PickerData(index,library)
    }
    var selected by remember(context) { mutableStateOf<CatalogueItem?>(null) }
    var active by rememberSaveable(context.sourceVersionId) { mutableStateOf(initialType) }
    val task=rememberAction()
    val scope = remember(sources) { sources.catalogueScope() }
    val chosen=selected
    val reasons=chosen?.let(restrictions).orEmpty()
    val index=data.value?.index
    val available=index?.let { types(it.types).distinct() }.orEmpty()
    val type=active?.takeIf { it in available } ?: available.firstOrNull()
    var query by rememberSaveable(context.sourceVersionId,type) { mutableStateOf("") }
    var link by rememberSaveable(context.sourceVersionId,type) {
        mutableStateOf(ListSelection(emptySet(),defaults,"").route(type,context.sourceVersionId,""))
    }
    val filters=remember(link) { ListSelection.read(link) }
    val category=index?.types?.find { it.id==type }
    val shownType=index?.types?.find { it.id==chosen?.typeId }
    val canWrite=allowEditing && space.catalogueEdits.signedIn && !LocalOffline.current
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    fun accepts(row:CatalogueItem)=!row.hidden && (type==null || row.typeId==type) &&
        scope.accepts(row,context.sourceVersionId) && accept(row)
    val listState=rememberSaveableStateHolder()
    CompositionLocalProvider(LocalEdition provides context) {
        FormDialog(close,width=1020.dp,title={
            Row(verticalAlignment=Alignment.CenterVertically) {
                if (chosen!=null) ShareIconButton({selected=null}) {
                    Icon(painterResource(Res.drawable.lucide_arrow_left),"К списку")
                }
                ShareHeading(title,Modifier.weight(1f))
                if (canWrite && shownType!=null && chosen!=null && space.catalogueEdits.canEdit(chosen))
                    ShareIconButton({editing=true}) { Icon(painterResource(Res.drawable.lucide_pencil),"Изменить запись") }
            }
        },text={
            Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Feedback(task)
                if (reasons.isNotEmpty()) Text(reasons.joinToString(" "),color=Share.colors.warning)
                Loaded(data) { loaded ->
                    val full=loaded.index
                    val filtered=remember(full,sources) {
                        scope.books?.let { ids -> full.copy(books=full.books.filter { it.id in ids }) } ?: full
                    }
                    if (available.size>1) {
                        val names=remember(full) { full.types.associate { it.id to it.name } }
                        if (available.size == 2) ShareTabs(available.map { names[it] ?: "Раздел №$it" },
                            available.indexOf(type), Modifier.heightIn(min = 48.dp)) { index ->
                            if (available[index] != type) { active = available[index]; selected = null }
                        } else ChooseRow("Раздел",available.map { it.toString() to (names[it] ?: "Раздел №$it") },
                            listOfNotNull(type?.toString())) { next ->
                            if (next!=type?.toString()) { active=next.toLong();selected=null }
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        val split=maxWidth>760.dp && chosen!=null
                        Row(Modifier.fillMaxSize()) {
                            if (chosen==null || split) listState.SaveableStateProvider(type ?: 0L) {
                                val slot=if(split) Modifier.width((this@BoxWithConstraints.maxWidth*.38f).coerceIn(300.dp,410.dp)) else Modifier.weight(1f)
                                Column(slot.fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                    val create:(()->Unit)?=if(canWrite && category!=null) ({creating=true}) else null
                                    quick?.let { control ->
                                        val values=filters.fields[control.path].arrayValue()
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                            fun choose(value:JsonPrimitive?) {
                                                val entries=filters.fields.toMutableMap()
                                                if (value==null) entries.remove(control.path) else entries[control.path]=JsonArray(listOf(value))
                                                link=filters.copy(fields=JsonObject(entries)).route(type,context.sourceVersionId,"")
                                                selected=null
                                            }
                                            ShareChip(values.isEmpty(),{choose(null)}) { Text("Все") }
                                            for ((value,name) in control.values) ShareChip(value in values,{choose(value)}) { Text(name) }
                                        }
                                    }
                                    CollectionList(context,repo,filtered,type,loaded.library,chosen?.id,query,
                                        {query=it;selected=null},filters,{ next ->
                                            link=next.route(type,context.sourceVersionId,"")
                                            selected=null
                                        },create,::accepts,quick?.path,scope) { selected=it }
                                }
                            }
                            if (chosen!=null) {
                                if (split) VerticalDivider(Modifier.padding(horizontal=10.dp),color=Share.colors.border)
                                key(chosen.id) {
                                    Column(Modifier.weight(1f).fillMaxHeight().sharePageTransition(chosen.id)
                                        .sharePageSwipe(!split) { if (it<0) selected=null }
                                        .verticalScroll(rememberScrollState())) {
                                        ReferenceReader(repo,full,loaded.library) {
                                            EntryCard(repo,loaded.library,chosen,shownType ?: ItemType(chosen.typeId,"Запись"),
                                                open={},preview=true)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },dismissButton={ ShareTextButton(close) { Text("Отмена") } },confirmButton={
            ShareButton({ if(enabled && chosen!=null && reasons.isEmpty() && accepts(chosen))pick(chosen) },
                enabled=enabled && reasons.isEmpty() && !task.busy && chosen!=null && accepts(chosen)) {
                Text(chosen?.let(confirm) ?: "Выбрать")
            }
        })
        val target=if (creating) category else if (editing) shownType else null
        if (target!=null && canWrite) {
            fun dismiss(){creating=false;editing=false}
            ItemEditor(target,chosen.takeIf { editing },index,data.value?.library,::dismiss) { id ->
                dismiss()
                selected=null
                if (id!=null) task.run {
                    val updated=repo.item(id)
                    if (!accepts(updated)) throw Problem(409,"Эта запись не подходит для текущего выбора.")
                    selected=updated
                }
            }
        }
    }
}
