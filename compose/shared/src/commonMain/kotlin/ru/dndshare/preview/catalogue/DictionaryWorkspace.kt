package ru.dndshare.preview.catalogue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal const val DictionaryRoot="/handbook/dictionary"

@Composable
internal fun DictionaryWorkspace(source:Long,index:Request<Index>,revision:Int,path:String) {
    val nav=LocalNav.current
    val space=LocalSpace.current
    val repo=space.catalogue
    val edits=space.catalogueEdits
    val parts=path.removePrefix(DictionaryRoot).trim('/').split('/')
    val typeId=parts.first().toLongOrNull()
    val selected=parts.getOrNull(1)?.toLongOrNull()
    val type=index.value?.dictionaries?.find { it.id==typeId }
    val title=remember(type) { ItemType(type?.id ?: 0,type?.name ?: "Словари",iconImageUrl=type?.iconImageUrl) }
    HandbookTitle(title)
    var typeQuery by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable(typeId) { mutableStateOf("") }
    val listState=rememberLazyGridState()
    val localOnly=LocalOffline.current
    val words=rememberRequest(repo,source,typeId,revision,cache={
        typeId?.let { repo.cachedDictionary(source,it) }
    }) { if (typeId==null) emptyList() else repo.handbookDictionary(source,typeId,localOnly) }
    val current=words.value?.find { it.id==selected }
    var operation by remember(typeId,selected) { mutableStateOf<WordAction?>(null) }
    var creating by remember(typeId) { mutableStateOf(false) }
    val list="$DictionaryRoot/$typeId"
    fun select(id:Long) {
        if (selected==null) nav.go("$list/$id") else nav.replace("$list/$id")
    }
    if (typeId!=null && (creating || operation!=null && current!=null)) {
        fun dismiss() { creating=false;operation=null }
        DictionaryEditor(typeId,current.takeUnless { creating },operation ?: WordAction.Edit,::dismiss) { saved ->
            dismiss()
            if (saved==null) nav.replace(list) else {
                if (selected!=saved) query=""
                select(saved)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        val split=maxWidth>760.dp
        val wide=maxWidth>=1080.dp
        val typesVisible=typeId==null || wide || split && selected==null
        val listVisible=typeId!=null && (selected==null || split)
        Row(Modifier.fillMaxHeight().widthIn(max=1400.dp).fillMaxWidth()) {
            if (typesVisible) Column(if(typeId==null) Modifier.weight(1f) else Modifier.width(244.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                SearchField(typeQuery,"Найти словарь") { typeQuery=it }
                Loaded(index) { data ->
                    val rows=data.dictionaries.filter { it.name.searchKey().contains(typeQuery.searchKey()) }
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(6.dp),contentPadding=PaddingValues(bottom=20.dp)) {
                        if (rows.isEmpty()) item { ShareHint(if(typeQuery.isBlank()) "Для этой системы нет словарей." else "Ничего не найдено") }
                        items(rows,key={it.id}) { row ->
                            DictionaryTypeRow(row,row.id==typeId) { nav.go("$DictionaryRoot/"+row.id) }
                        }
                    }
                }
            }
            if (typesVisible && listVisible) VerticalDivider(Modifier.padding(horizontal=12.dp),color=Share.colors.border)
            if (listVisible) Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SearchField(query,"Название или код") { query=it;listState.requestScrollToItem(0) }
                    }
                    if(edits.signedIn) ShareIconButton({ creating=true }) {
                        Icon(painterResource(Res.drawable.lucide_plus),"Добавить значение",tint=Share.colors.highlight)
                    }
                }
                Loaded(words) { values ->
                    val matches=remember(query,values) { values.filter { it.matchesSearch(query) } }
                    LazyVerticalGrid(GridCells.Adaptive(134.dp),state=listState,
                        contentPadding=PaddingValues(bottom=20.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(type?.coverImageUrl!=null) item(span={GridItemSpan(maxLineSpan)}) {
                            DictionaryCover(type.coverImageUrl,type.name)
                        }
                        if(matches.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                            ShareHint(if(query.isBlank()) "Нет значений" else "Ничего не найдено")
                        }
                        items(matches,key={it.id}) { row -> DictionaryTile(row,type,row.id==selected) {select(row.id)} }
                    }
                }
            }
            if (selected!=null) {
                if (listVisible) VerticalDivider(Modifier.padding(horizontal=12.dp),color=Share.colors.border)
                val size=if(split) Modifier.width(if(wide) 360.dp else 328.dp) else Modifier.weight(1f)
                Box(size.fillMaxHeight().sharePageTransition(selected).sharePageSwipe(!split) {
                    if(it<0 && nav.current==path) nav.back()
                }) {
                    key(selected) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=18.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            if(!split) ShareTextButton(nav::back) {
                                Icon(painterResource(Res.drawable.lucide_arrow_left),null,Modifier.size(16.dp))
                                Text(" К значениям")
                            }
                            if (current!=null) DictionaryDetail(current,type,split) { operation=it }
                            else if (words.loading) ShareSkeleton(Modifier.fillMaxWidth().height(160.dp))
                            else PageNotice("Значение недоступно",words.failure ?: "Запись удалена или недоступна в этой системе.",
                                "Повторить",words::retry)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DictionaryTypeRow(type:SuggestType,selected:Boolean=false,open:()->Unit) {
    ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick=open,padding=PaddingValues(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            DictionaryIcon(null,type,Modifier.size(28.dp))
            ShareTitle(type.name,Modifier.weight(1f),fontSize=15.sp)
            type.countItems?.let { SmallLabel(it.toString()) }
            Icon(painterResource(Res.drawable.lucide_chevron_right),null,Modifier.size(15.dp),tint=Share.colors.secondary)
        }
    }
}

@Composable
private fun DictionaryTile(row:Suggest,type:SuggestType?,selected:Boolean,open:()->Unit) {
    ShareTile(Modifier.fillMaxWidth(),selected=selected,onClick=open,padding=PaddingValues(12.dp)) {
        Column(Modifier.fillMaxWidth().heightIn(min=94.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)) {
            DictionaryIcon(row,type,Modifier.size(40.dp))
            ShareTitle(row.value,fontSize=15.sp,fontWeight=FontWeight.Bold)
            row.code?.takeIf { it.isNotBlank() && it!=row.value }?.let { SmallLabel(it) }
        }
    }
}

@Composable
private fun DictionaryCover(url:String?,name:String) {
    Box(Modifier.fillMaxWidth().height(124.dp).background(Share.colors.header)) {
        HandbookArtwork(url,name,Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xd0101016)))))
        ShareTitle(name,Modifier.align(Alignment.BottomStart).padding(14.dp),fontSize=21.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable
private fun DictionaryDetail(word:Suggest,type:SuggestType?,split:Boolean,choose:(WordAction)->Unit) {
    val edits=LocalSpace.current.catalogueEdits
    val cover=word.coverImageUrl?.takeIf(String::isNotBlank) ?: type?.coverImageUrl?.takeUnless {split}
    if (!cover.isNullOrBlank()) HandbookArtwork(cover,word.value,Modifier.fillMaxWidth().height(144.dp))
    DictionaryRow(word,type=type,description=false) {
        if (edits.canEdit(word)) {
            var menu by remember(word.id) { mutableStateOf(false) }
            Box {
                ShareIconButton({menu=true}) { Icon(painterResource(Res.drawable.lucide_ellipsis),"Действия со значением") }
                ShareMenu(menu,{menu=false}) {
                    fun command(action:WordAction) { menu=false;choose(action) }
                    ShareActionItem("Изменить",icon={Icon(painterResource(Res.drawable.lucide_pencil),null)},
                        onClick=shareMenuExitAction { command(WordAction.Edit) })
                    if (edits.canPublish(word.userId))
                        ShareActionItem("Сделать общим",icon={Icon(painterResource(Res.drawable.lucide_globe),null)},
                            onClick=shareMenuExitAction { command(WordAction.Publish) })
                    ShareActionItem("Удалить",danger=true,icon={Icon(painterResource(Res.drawable.lucide_trash),null,tint=Share.colors.danger)},
                        onClick=shareMenuExitAction { command(WordAction.Delete) })
                }
            }
        }
    }
    if (!word.color.isNullOrBlank() || word.userId!=null) Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        word.color?.takeIf(String::isNotBlank)?.let { DetailBadge(it,colorFromHex(it,Share.colors.highlight)) }
        if (word.userId!=null) DetailBadge("Личная запись")
    }
    if (!word.desc.isNullOrBlank()) Prose(word.desc.orEmpty()) else ShareHint("Описание отсутствует.")
}
