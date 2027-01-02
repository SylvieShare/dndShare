package ru.dndshare.preview.maps

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun ModelLibrary(close:()->Unit) {
    val repo=LocalSpace.current.modelEditor
    val request=rememberRequest(repo) { repo.list() }
    var selected by remember { mutableStateOf<JsonObject?>(null) }
    var query by remember { mutableStateOf("") }
    val scroll=rememberLazyListState()
    val current=selected
    if (current!=null) {
        EditModel(current,request.value.orEmpty(),{selected=null}) { saved->
            request.value=request.value.orEmpty().map { if(it.text("uuid")==saved.text("uuid")) saved else it }
            selected=null
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal=Share.sizes.page),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            ShareTextButton(close) { Text("‹ Карты") }
            Box(Modifier.weight(1f)) { ShareHeading("Справочник моделей") }
            ShareTextButton(request::retry,enabled=!request.loading) { Text("Обновить") }
        }
        SearchField(query,"Название, коллекция или код") { query=it }
        Loaded(request) { all ->
            val rows=remember(query,all) {
                val keys=listOf("name","nameEn","groupName","groupNameEn","collectionName","id","code","variantCode")
                all.filter { row -> keys.any { row.text(it).contains(query.trim(),ignoreCase=true) } }
            }
            LaunchedEffect(query) { if (rows.isNotEmpty()) scroll.scrollToItem(0) }
            LazyColumn(Modifier.fillMaxSize(),state=scroll,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(rows.isEmpty()) item { ShareHint("Нет подходящих моделей.") }
                items(rows,key={it.text("uuid")}) { row ->
                    ShareTile(Modifier.fillMaxWidth(),onClick={ selected=row }) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            val url=row.text("previewUrl")
                            if(url.startsWith("/api/maps/models/"+row.text("uuid")+"/")) Artwork(url,row.text("name"),Modifier.size(64.dp))
                            Column(Modifier.weight(1f)) {
                                Text(row.text("name"),maxLines=2,overflow=TextOverflow.Ellipsis)
                                ShareHint(row.text("collectionName")+" · "+row.text("code")+" · "+row.text("width")+" × "+row.text("height"))
                            }
                            Text("›")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditModel(original:JsonObject,all:List<JsonObject>,close:()->Unit,saved:(JsonObject)->Unit) {
    val repo=LocalSpace.current.modelEditor
    val nav=LocalNav.current
    val task=rememberAction()
    var draft by remember(original) { mutableStateOf(original) }
    var exit by remember { mutableStateOf<(() -> Unit)?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var section by remember { mutableIntStateOf(0) }
    val changed=draft!=original
    val leave:(()->Unit)->Boolean={ next->
        if (changed && !task.busy) exit=next
        changed || task.busy
    }
    val listener by rememberUpdatedState(leave)
    DisposableEffect(nav) {
        val remove=nav.protectExit { listener(it) }
        onDispose(remove)
    }
    val choices=remember(all,original) { all.filter { it.text("id")!=original.text("id") }
        .map { it.text("id") to it.text("name")+" · "+it.text("code") } }
    val issue=remember(draft){validateModelDraft(draft)}
    Column(Modifier.fillMaxSize().padding(horizontal=Share.sizes.page),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            ShareTextButton({ if (!leave(close)) close() }) { Text("‹ Модели") }
            Text(original.text("name"),Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            ShareButton({ confirm=true },enabled=changed && !task.busy && issue==null) { Text("Сохранить") }
        }
        ShareHint(original.text("collectionName")+" · "+original.text("sourceName"))
        ScrollTabs(listOf("Модель","Размеры","Опоры","Контуры","Свет","Переходы","Вода"),section) { section=it }
        Feedback(task)
        if(issue!=null) Text(issue,color=Share.colors.danger)
        key(section) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom=24.dp),
                   verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ModelFields(section,draft,choices) { if(!task.busy) draft=it }
            }
        }
    }
    if (confirm) ShareDialog(onDismissRequest={confirm=false},title={ShareHeading("Изменить общую модель?")},
        text={ Text("Изменения затронут карты, использующие модель «"+original.text("name")+"».") },
        confirmButton={ ShareButton({
            confirm=false
            val snapshot=draft
            task.run { saved(repo.save(original,snapshot)) }
        }) { Text("Сохранить") } },
        dismissButton={ ShareTextButton({confirm=false}) { Text("Отмена") } })
    exit?.let { next ->
        ShareDialog(onDismissRequest={exit=null},title={ShareHeading("Отменить правки?")},
            text={Text("Модель останется без изменений.")},
            confirmButton={ ShareButton({exit=null;next()},destructive=true) { Text("Отменить правки") } },
            dismissButton={ ShareTextButton({exit=null}) { Text("Продолжить") } })
    }
}
