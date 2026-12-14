package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun WorldRelationDialog(
    before:WorldRow,all:WorldCatalogue,original:WorldRef?,remove:Boolean,action:Action,
    close:()->Unit,save:(List<JsonObject>)->Unit,
) {
    val existing=before.value["relations"].arrayValue().filterIsInstance<JsonObject>()
    val taken=existing.mapNotNull(WorldRef::read).toSet()+before.ref
    var choice by remember { mutableStateOf(original) }
    var note by remember { mutableStateOf(before.links.firstOrNull { it.first==original }?.second.orEmpty()) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<StoryKind?>(null) }
    ShareDialog(onDismissRequest={ if (!action.busy) close() },title={
        ShareHeading(when { remove -> "Убрать связь?";original==null -> "Добавить связь";else -> "Заметка к связи" })
    },text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (original==null) {
                SearchField(search,"Найти запись") { search=it }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    ShareChip(filter==null,{ filter=null }) { Text("Все") }
                    for (kind in worldKinds) ShareChip(filter==kind,{ filter=kind }) { Text(worldTabs.getValue(kind)) }
                }
                val options=all.rows.filter { it.ref !in taken && (filter==null || filter==it.ref.kind) &&
                    (it.contains(search.trim()) || it.subtitle().contains(search.trim(),true)) }
                if (options.isEmpty()) ShareHint("Нет подходящих записей.")
                var limit by remember(search,filter) { mutableIntStateOf(30) }
                for (option in options.take(limit)) ShareTile(Modifier.fillMaxWidth(),selected=choice==option.ref,
                    onClick={ choice=option.ref },enabled=!action.busy,padding=PaddingValues(8.dp)) {
                    Text(option.name)
                    ShareHint(worldTabs.getValue(option.ref.kind))
                }
                if (options.size>limit) ShareTextButton({ limit+=30 }) { Text("Показать ещё") }
            }
            choice?.let { target -> Text(before.name+"  ↔  "+(all.index[target]?.name ?: "Запись недоступна")) }
            if (!remove) ShareField(note,{ note=it.take(500) },Modifier.fillMaxWidth(),enabled=!action.busy,
                minLines=2,label={ Text("Заметка") })
            Feedback(action)
        }
    },confirmButton={
        ShareButton({
            val target=choice ?: return@ShareButton
            val links=when {
                remove -> existing.filterNot { WorldRef.read(it)==target }
                original==null -> existing+target.relation(note)
                else -> existing.map { if (WorldRef.read(it)==target) target.relation(note) else it }
            }
            save(links)
        },enabled=choice!=null,busy=action.busy,destructive=remove) { Text(if (remove) "Убрать" else "Сохранить") }
    },dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}

@Composable
internal fun sessionContext(session:Campaign):GameContext? {
    if (session.systemId!=null && session.sourceVersionId!=null)
        return GameContext(requireNotNull(session.systemId),session.systemName.orEmpty(),
            requireNotNull(session.sourceVersionId),session.rulesVersion.orEmpty())
    return LocalEdition.current?.takeIf { it.sourceId==session.systemId &&
        (session.rulesVersion.isNullOrBlank() || it.version==session.rulesVersion) }
}

internal suspend fun Catalogue.sessionOptions(context:GameContext,type:Long,term:String,limit:Int):List<CatalogueItem> {
    val local=offline(context.sourceId)?.takeUnless { needsRefresh(context.sourceId) }
    if (local!=null) return local.filter(context.sourceVersionId,type,term).take(limit)
    return buildList {
        while (size<limit) {
            val batch=page(context,type,term,null,size,30)
            addAll(batch)
            if (batch.size<30) break
        }
    }.filter { it.typeId==type && !it.hidden }.distinctBy { it.id }
}

@Composable
internal fun WorldItemPicker(
    session:Campaign,race:Boolean,action:Action,close:()->Unit,pick:(CatalogueItem?)->Unit,
) {
    val catalogue=LocalSpace.current.catalogue
    val context=sessionContext(session)
    var term by remember { mutableStateOf("") }
    var limit by remember(term) { mutableIntStateOf(30) }
    ShareDialog(onDismissRequest={ if (!action.busy) close() },title={ ShareHeading(if (race) "Раса" else "Бестиарий") },
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                SearchField(term,"Название") { term=it }
                Feedback(action)
                if (context==null) ShareHint("Выберите игровую систему и редакцию сессии.") else {
                    val request=rememberRequest(context,term,limit) {
                        if (term.isNotBlank()) delay(250)
                        val types=if (race) listOf(8L,16L) else listOf(6L)
                        val choices=types.flatMap { catalogue.sessionOptions(context,it,term,limit) }
                        val parents=choices.filter { it.typeId==16L }.mapNotNull { it.data["race"].referenceId() }.toSet()
                        choices to catalogue.itemsByIds(parents)
                    }
                    Loaded(request) { (choices,parents) ->
                        if (choices.isEmpty()) ShareHint("Подходящих записей нет.")
                        for (item in choices) ShareTile(Modifier.fillMaxWidth(),enabled=!action.busy,onClick={ pick(item) },
                            padding=PaddingValues(10.dp)) {
                            val parent=item.data["race"].referenceId()?.let { parents[it] }
                            Text(listOfNotNull(parent?.name,item.name).joinToString(" · "))
                        }
                        if (choices.size>=limit) ShareTextButton({ limit+=30 }) { Text("Показать ещё") }
                    }
                }
            }
        },confirmButton={ ShareTextButton({ pick(null) },enabled=!action.busy) { Text("Снять привязку") } },
        dismissButton={ ShareTextButton(close,enabled=!action.busy) { Text("Отмена") } })
}
