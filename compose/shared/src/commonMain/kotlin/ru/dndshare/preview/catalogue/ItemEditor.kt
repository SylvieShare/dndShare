package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class FormScope(val game: GameContext,val library: Library?,val catalogue: Catalogue,val names: Map<String,String>,
                              val itemId:Long,val root:JsonObject,val typeId:Long,val pickedNames:MutableMap<String,String>,val index:Index?,
                              val references:ReferenceSelection)

@Composable
internal fun ItemEditor(
    type: ItemType, item: CatalogueItem?, index: Index?, library: Library?,
    close: () -> Unit, done: (Long?) -> Unit,
) {
    val context = LocalEdition.current ?: return
    val space = LocalSpace.current
    val service = space.catalogueEdits
    if (!service.signedIn || item != null && !service.canEdit(item)) return
    val action = rememberAction()
    val initialForm = remember(item,type) {
        val base = ItemForm.from(item)
        if (item != null || type.id!=19L) base else base.copy(data=rowDefaults(
            type.fields.arrayValue().filterIsInstance<JsonObject>().filter { it.text("key") in setOf("attunement","activation") }))
    }
    var form by remember(item,type) { mutableStateOf(initialForm) }
    val slot=remember(space,context.sourceVersionId,type.id,item?.id,item?.userId) {
        space.formDrafts.item(context.sourceVersionId,type.id,item?.id,item!=null && item.userId!=space.user?.id)
    }
    val original=remember(initialForm) { WireJson.encodeToJsonElement(initialForm).jsonObject }
    val recovery=rememberRecovery(slot,original,{ WireJson.encodeToJsonElement(form).jsonObject },close,
        latestBase=item?.let { before -> suspend {
            val fresh=space.catalogue.item(before.id)
            if (!service.canEdit(fresh)) throw Problem(403,"Нет доступа к записи.")
            WireJson.encodeToJsonElement(ItemForm.from(fresh)).jsonObject
        } }) {
        form=WireJson.decodeFromJsonElement<ItemForm>(it)
    }
    if (!recovery.ready) return
    var confirm by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    val pickedNames = remember(item) { mutableStateMapOf<String,String>() }
    val branch = remember(item) { EntryBranch() }
    val images = remember(item) { mutableStateMapOf<ItemImage, PendingArt>() }
    val dirty = form != initialForm || images.isNotEmpty()
    var retry by remember(item) { mutableStateOf<CatalogueSubmission?>(null) }
    val fields = type.fields.arrayValue().filterIsInstance<JsonObject>()
    val schema = if (fields.isNotEmpty()) fields else listOf(buildJsonObject {
        put("key","desc"); put("type","description"); put("name","Описание")
    })
    val resolved = rememberRequest(item,library,type) {
        val fields = describeEntry(JsonArray(schema),item?.data ?: buildJsonObject {})
        val ids = fields.mapNotNull { it.item }.toSet()
        val dictionaries = fields.mapNotNull { it.suggest?.first }.toSet()
        val items = library?.entries ?: space.catalogue.itemsByIds(ids)
        val suggestions = library?.metadata?.suggests ?: space.catalogue.suggestions(dictionaries)
        buildMap {
            for (id in ids) items[id]?.let { put(id.toString(),it.name) }
            for (id in dictionaries) for (word in suggestions[id.toString()].orEmpty())
                put("word:$id:" + word.id,word.value)
        }
    }
    val validation = remember(type,form.data,item,form == ItemForm.from(item)) {
        if (item != null && form == ItemForm.from(item)) null
        else validateForm(schema,form.data,type=type.id) ?: catalogueProfileIssue(type.id,form.data)
    }
    val references=remember(item,type,space) { ReferenceSelection() }
    val scope=FormScope(context,library,space.catalogue,resolved.value.orEmpty(),item?.id ?: 0L,
        form.data,type.id,pickedNames,index,references)
    val shared = item != null && item.userId == null
    fun cancel() {
        if (!action.busy) {
            if (!dirty) close() else confirm = "cancel"
        }
    }
    suspend fun complete(id: Long?) {
        recovery.finish()
        space.catalogue.refreshAfterEdit(context.sourceId)
        done(id)
    }
    fun save() {
        val submission = retry ?: CatalogueSubmission(context,type,item,form,images.mapValues { it.value.bytes })
        action.run {
            try {
                complete(submission.submit(service))
            } catch (e: Exception) {
                if (submission.partiallySaved) { recovery.finish();retry = submission }
                throw e
            }
        }
    }
    FormDialog(onDismissRequest = ::cancel,title = { ShareHeading(if (item == null) "Новая запись" else "Изменить запись") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                retry?.let { submission ->
                    ShareTitle(form.name)
                    ShareHint("Запись сохранена. Осталось отправить рисунки.")
                    for (slot in submission.pending) Text(slot.label)
                    Feedback(action)
                    return@Column
                }
                recovery.Notice()
                val tabs = listOf("Поля","Просмотр") + if (LocalPhotos.current != null)
                    listOf("Рисунки") else emptyList()
                ScrollTabs(tabs,tab) { if (!action.busy) tab = it }
                ShareHint(type.name + " · " + if (shared) "Общая запись" else "Личная запись")
                if (tab == 2) {
                    ItemArt(item,action,images)
                } else if (tab == 1) {
                    val display=(item ?: CatalogueItem(0,type.id,form.name)).copy(
                        data=form.data,name=form.name.ifBlank { "Новая запись" },nameEn=form.english)
                    ReferenceReader(space.catalogue,index,library) {
                        EntryCard(space.catalogue,library,display,type,{},preview=true)
                    }
                } else {
                    ShareLabeledField(form.name,{ form=form.copy(name=it.take(255)) },"Название")
                    if (item != null) ShareLabeledField(form.english,{ form=form.copy(english=it.take(255)) },"На английском")
                    if (shared) {
                        val books = index?.books ?: library?.metadata?.books.orEmpty()
                        if (books.isNotEmpty()) ChooseRow("Книги",books.map { it.id.toString() to it.name },
                            form.books.map { it.toString() }) { value ->
                            val id = value.toLong()
                            form=form.copy(books=if (id in form.books) form.books-id else form.books+id)
                        }
                    }
                    if (type.id==19L) MagicItemFields(scope,schema,form.data,branch) { form=form.copy(data=it) }
                    else EntryFields(scope,schema,form.data,0,branch) { form=form.copy(data=it) }
                    if (item != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Скрыть из поиска",Modifier.weight(1f))
                            ShareSwitch(form.hidden,{ form = form.copy(hidden=it) })
                        }
                        if (service.canPublish(item.userId)) ShareTextButton({ confirm="publish" },
                            enabled = !action.busy && !dirty) { Text("Сделать общей") }
                        if (service.canDelete(item)) ShareTextButton({ confirm="delete" },enabled=!action.busy) {
                            Text("Удалить",color=Share.colors.danger)
                        }
                    }
                }
                validation?.let { ShareHint(it) }
                Feedback(action)
            }
        },
        confirmButton = { ShareButton({
            if (shared && retry == null) confirm="save" else save()
        },enabled = form.name.isNotBlank() && validation==null && dirty,busy = action.busy) {
            Text(if (retry == null) "Сохранить" else "Повторить")
        } },
        dismissButton = { ShareTextButton(::cancel,enabled=!action.busy) { Text(if (retry != null) "Закрыть" else "Отмена") } })
    references.Panel(scope)
    if (confirm.isNotBlank()) {
        val label = when (confirm) {
            "cancel" -> if (retry != null) "Закрыть без оставшихся рисунков?" else "Отменить правки?"
            "delete" -> "Удалить запись?"
            "publish" -> "Сделать запись общей?"
            else -> "Изменить общую запись?"
        }
        ShareDialog(onDismissRequest={ confirm="" },title={ ShareHeading(label) },
            text={ Text(if (confirm in setOf("save","publish")) "Изменения будут видны всем пользователям справочника." else form.name) },
            confirmButton = { ShareButton({
                val op = confirm
                confirm=""
                when(op) {
                    "cancel" -> if (retry == null) action.run { recovery.finish();close() } else action.run { complete(retry?.savedId) }
                    "save" -> save()
                    "delete" -> action.run { service.delete(requireNotNull(item));complete(null) }
                    "publish" -> action.run { val row=requireNotNull(item);service.publish(row);complete(row.id) }
                }
            },destructive=confirm in setOf("cancel","delete")) { Text("Подтвердить") } },
            dismissButton={ ShareTextButton({ confirm="" }) { Text("Назад") } })
    }
}

@Composable
internal fun DictionaryEditor(type: Long,word: Suggest?,close: () -> Unit,done: () -> Unit) {
    val space = LocalSpace.current
    val service = space.catalogueEdits
    val source = LocalEdition.current?.sourceId ?: return
    if (!service.signedIn || word != null && !service.canEdit(word)) return
    val action = rememberAction()
    val initial=remember(word) { WordForm(word?.value.orEmpty(),word?.desc.orEmpty(),
        word?.code.orEmpty(),word?.color.orEmpty()) }
    var form by remember(word) { mutableStateOf(initial) }
    val slot=remember(space,source,type,word) {
        space.formDrafts.word(source,type,word?.id,word!=null && word.userId!=space.user?.id)
    }
    val original=remember(initial) { WireJson.encodeToJsonElement(initial).jsonObject }
    val recovery=rememberRecovery(slot,original,{ WireJson.encodeToJsonElement(form).jsonObject },close,
        latestBase=word?.let { before -> suspend {
            val fresh=space.catalogue.dictionary(type).singleOrNull { it.id==before.id }
            if (fresh==null || !service.canEdit(fresh)) throw Problem(403,"Нет доступа к значению.")
            WireJson.encodeToJsonElement(WordForm(fresh.value,fresh.desc.orEmpty(),
                fresh.code.orEmpty(),fresh.color.orEmpty())).jsonObject
        } }) {
        form=WireJson.decodeFromJsonElement<WordForm>(it)
    }
    if (!recovery.ready) return
    var confirm by remember { mutableStateOf("") }
    suspend fun complete() { recovery.finish();space.catalogue.refreshAfterEdit(source);done() }
    fun save() { action.run { service.word(type,word,form);complete() } }
    FormDialog(onDismissRequest={ if (!action.busy) close() },
        title={ ShareHeading(if (word == null) "Новое значение" else "Изменить значение") },text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                recovery.Notice()
                ShareLabeledField(form.value,{ form=form.copy(value=it) },"Значение")
                ShareLabeledField(form.code,{ form=form.copy(code=it) },"Код")
                ShareLabeledField(form.color,{ form=form.copy(color=it) },"Цвет")
                DescriptionField(form.desc,"Описание") { form=form.copy(desc=it) }
                if (word != null) {
                    if (service.canPublish(word.userId))
                        ShareTextButton({ confirm="publish" },enabled=!action.busy) { Text("Сделать общим") }
                    ShareTextButton({ confirm="delete" },enabled=!action.busy) { Text("Удалить",color=Share.colors.danger) }
                }
                Feedback(action)
            }
        },
        confirmButton={ ShareButton({ if (word != null && word.userId==null) confirm="save" else save() },
            enabled = form.value.isNotBlank(),busy=action.busy) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({ action.run { recovery.finish();close() } },enabled=!action.busy) { Text("Отмена") } })
    if (word != null && confirm.isNotBlank()) ShareDialog(onDismissRequest={ confirm="" },
        title={ ShareHeading(when(confirm) {
            "publish" -> "Сделать общим?"
            "delete" -> "Удалить значение?"
            else -> "Изменить общий словарь?"
        }) },text={ Text(word.value) },
        confirmButton={ ShareButton({
            val operation=confirm
            confirm=""
            when (operation) {
                "save" -> save()
                "publish" -> action.run { service.publish(word);complete() }
                "delete" -> action.run { service.delete(word);complete() }
            }
        },destructive=confirm=="delete") { Text("Подтвердить") } },
        dismissButton={ ShareTextButton({ confirm="" }) { Text("Назад") } })
}
