package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
internal fun CatalogueWorkspace(context:GameContext,repo:Catalogue,index:Index?,type:Long?,local:Library?,revision:Int,loadingIndex:Boolean) {
    val nav=LocalNav.current
    val current=nav.current
    val selected=linkArgument(current,"item")?.toLongOrNull()
    val listState = rememberSaveableStateHolder()
    val collection=index?.types?.find { it.id==type }
    if(collection!=null) HandbookTitle(collection)
    BoxWithConstraints(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
        val split=maxWidth>760.dp && selected!=null
        Row(Modifier.widthIn(max=1400.dp).fillMaxSize()) {
            if(selected==null || split) listState.SaveableStateProvider("collection") {
                val slot=if(split) Modifier.width((this@BoxWithConstraints.maxWidth*.35f).coerceIn(300.dp,410.dp)) else Modifier.weight(1f)
                Column(slot.fillMaxHeight().padding(horizontal=if(split) 10.dp else Share.sizes.page)
                    .padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Collection(context,repo,index,type,local,selected,loadingIndex) { id,query,selection->
                        if (type==null) nav.go(itemAddress(id,context.sourceVersionId))
                        else {
                            val link=selection.route(type,context.sourceVersionId,query,id)
                            val next=appPath(link) ?: itemAddress(id,context.sourceVersionId)
                            if(selected==null) nav.go(next) else nav.replace(next)
                        }
                    }
                }
            }
            if(selected!=null) {
                if(split) VerticalDivider(color=Share.colors.border)
                Box(Modifier.weight(1f).fillMaxHeight().sharePageTransition(selected)
                    .sharePageSwipe(!split) { if (it<0 && nav.current==current) nav.back() }) {
                    key(selected) {
                        ItemPage(repo,selected,local,index,revision) {
                            nav.replace(current.withoutSelection())
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HandbookTitle(type:ItemType) {
    val nav=LocalNav.current
    DisposableEffect(nav,type.id,type.name,type.iconImageUrl) {
        nav.collectionTitle=type
        onDispose { if (nav.collectionTitle===type) nav.collectionTitle=null }
    }
}

@Composable
internal fun ItemPage(repo: Catalogue,id:Long,local:Library?,index:Index?,revision:Int,onDeleted:(()->Unit)?=null) {
    val service=LocalSpace.current.catalogueEdits
    val nav=LocalNav.current
    val context=LocalEdition.current
    val source=context?.sourceId
    val localOnly=LocalOffline.current
    var editing by remember(id) { mutableStateOf(false) }
    val request=rememberRequest(repo,source,id,local,revision,cache={local?.entries?.get(id)}) {
        repo.handbookItem(id,source,local,localOnly)
    }
    Loaded(request) { item ->
        val category=index?.types?.find { it.id==item.typeId } ?: local?.metadata?.types?.find { it.id==item.typeId }
        val displayType=category ?: ItemType(item.typeId,"Запись справочника")
        if(onDeleted==null && (category!=null || nav.legacyPage!=null)) HandbookTitle(displayType)
        val allowed=category!=null && service.canEdit(item)
        if(editing && allowed) ItemEditor(displayType,item,index,local,{editing=false}) { saved->
            editing=false
            if (saved==null) { if(onDeleted!=null) onDeleted() else nav.back() } else request.retry()
        }
        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max=1020.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                EntryCard(repo,local,item,displayType,open={linked->nav.go(itemAddress(linked.id,context?.sourceVersionId))})
            }
            CardFooter(item,if (allowed) ({editing=true}) else null)
        }
    }
}

@Composable
private fun CardFooter(item:CatalogueItem,edit:(()->Unit)?) {
    var details by remember(item.id) { mutableStateOf(false) }
    val automation=when(item.automationStatus) {
        "full" -> "Полная"
        "partial" -> "Частичная"
        "none" -> "Нет"
        "unreviewed" -> "Не оценено"
        else -> ""
    }
    val color=when(item.automationStatus) {
        "full" -> Share.colors.success
        "partial" -> Share.colors.warning
        else -> Share.colors.secondary
    }
    Row(Modifier.widthIn(max=1020.dp).fillMaxWidth().background(Share.colors.background)
        .padding(horizontal=12.dp).heightIn(min=42.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (automation.isNotBlank()) {
                Row(Modifier.clip(MaterialTheme.shapes.small).background(color.copy(alpha=.09f))
                    .clickable { details=true }.padding(horizontal=9.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(painterResource(Res.drawable.lucide_zap),null,Modifier.size(14.dp),tint=color)
                    Text(" Автоматизация · "+automation,color=color,fontSize=11.sp,lineHeight=14.sp)
                }
                ShareMenu(details,{details=false},Modifier.widthIn(max=300.dp)) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("Автоматизация · $automation",color=color)
                        item.automationNote?.takeIf(String::isNotBlank)?.let { Text(it) }
                        if(item.requiresPlayerInteraction) ShareHint("Требуется выбор игрока")
                    }
                }
            }
        }
        if(edit!=null) ShareIconButton(edit) {
            Icon(painterResource(Res.drawable.lucide_pencil),"Изменить запись",Modifier.size(19.dp))
        }
        Text("ID "+item.id,color=Share.colors.muted,fontSize=11.sp)
    }
}
