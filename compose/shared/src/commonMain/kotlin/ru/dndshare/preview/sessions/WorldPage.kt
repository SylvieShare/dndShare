package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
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

internal val materialTypes=mapOf("image" to "Изображение","video" to "Видео","map" to "Карта",
    "note" to "Записка","text" to "Текст")
internal val noteTypes=mapOf("parchment" to "Пергамент","letter" to "Письмо","arcane" to "Тайна","dossier" to "Досье")
internal fun WorldRow.subtitle() = when (ref.kind) {
    StoryKind.Location -> locationKinds[value.text("kind")].orEmpty()
    StoryKind.Npc -> listOf(value.text("raceName"),value.text("role")).filter { it.isNotBlank() }.joinToString(" · ")
    StoryKind.Quest -> questLabels[value.text("status")].orEmpty()
    else -> materialTypes[value.text("kind")].orEmpty()
}

internal fun WorldRow.accent():Color=when (ref.kind) {
    StoryKind.Location -> when (value.text("kind")) {
        "settlement" -> Color(0xffe89c3c)
        "district" -> Color(0xff5cb0e8)
        "building" -> Color(0xffe8763c)
        "room" -> Color(0xffa06ce8)
        "dungeon" -> Color(0xffe85c5c)
        "wilderness" -> Color(0xff5ce87c)
        else -> Color(0xff9275dd)
    }
    StoryKind.Quest -> when (value.text("status")) {
        "planned" -> Color(0xff8490a2)
        "completed" -> Color(0xff4ea58b)
        "failed" -> Color(0xffd26969)
        else -> Color(0xff4b8fd5)
    }
    StoryKind.Npc -> value.text("color").removePrefix("#").takeIf { it.length==6 }
        ?.toIntOrNull(16)?.let { Color(it or 0xff000000.toInt()) } ?: Color(0xff9b78e8)
    else -> Color(0xffd7a84e)
}

@Composable
internal fun RecordIcon(row:WorldRow,modifier:Modifier,large:Boolean=false) {
    val tint=row.accent()
    val asset=when (row.ref.kind) {
        StoryKind.Material -> row.value.text("assetUrl").takeIf { row.value.text("kind") in setOf("map","image") }
        else -> row.value.text("imageUrl")
    }
    val shape=if (large) MaterialTheme.shapes.large else MaterialTheme.shapes.small
    val frame = if (asset.isNullOrBlank()) modifier.background(tint.copy(alpha=.1f),shape)
        .border(1.dp,tint.copy(alpha=.4f),shape) else modifier
    Box(frame,
        contentAlignment=Alignment.Center) {
        if (!asset.isNullOrBlank()) {
            fun axis(key:String) = row.value.text(key).toFloatOrNull()?.takeIf { it.isFinite() }
                ?.coerceIn(0f,1f)?.let { it * 2f - 1f } ?: 0f
            val alignment=if (row.ref.kind==StoryKind.Npc)
                BiasAbsoluteAlignment(axis("imageFocalX"),axis("imageFocalY")) else Alignment.Center
            Artwork(asset,row.name,Modifier.fillMaxSize(),alignment=alignment)
        }
        else Icon(painterResource(when (row.ref.kind) {
            StoryKind.Location -> if (large) Res.drawable.lucide_map_pin else when (row.value.text("kind")) {
                "building" -> Res.drawable.lucide_house
                "region" -> Res.drawable.lucide_compass
                "settlement" -> Res.drawable.lucide_landmark
                "room" -> Res.drawable.lucide_door_closed
                "wilderness" -> Res.drawable.lucide_trees
                else -> Res.drawable.lucide_map_pin
            }
            StoryKind.Npc -> Res.drawable.lucide_user_round
            StoryKind.Quest -> Res.drawable.lucide_scroll_text
            StoryKind.Material -> if (row.value.text("kind") in setOf("note","text"))
                Res.drawable.lucide_scroll_text else Res.drawable.lucide_image
            else -> Res.drawable.lucide_image
        }),null,Modifier.size(if (large) 32.dp else 17.dp),tint=tint)
    }
}

@Composable
internal fun WorldPage(
    view:SessionView,kind:StoryKind,mark:WorldBookmark,revision:Int,guard:WorldGuard,show:(WorldBookmark)->Unit,
    reader:@Composable (SessionView,@Composable ()->Unit)->Unit,scene:(JsonObject,JsonObject)->Unit,
) {
    val space=LocalSpace.current
    val repo=remember(space,view.session.uuid) { space.sessions.story(view) }
    val request=rememberRequest(repo) { repo.catalogue() }
    val latest by rememberUpdatedState(mark)
    val action=rememberAction()
    LaunchedEffect(revision) { if (revision>0 && request.value!=null) request.retry() }
    var edit by remember { mutableStateOf<Editing?>(null) }
    var search by remember(kind) { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Feedback(action)
        Loaded(request) { catalogue ->
            val busy=action.busy || request.loading
            val rows=remember(kind,catalogue,mark.expanded,search) {
                catalogue.lines(kind,mark.expanded,search,WorldRow::subtitle)
            }
            val chosen=mark.focus?.takeIf { it.kind==kind }
            val row=if (chosen==null) rows.firstOrNull()?.row else catalogue.index[chosen]
            fun change(next:WorldBookmark) {
                val id=next.focus?.takeIf { it.kind==StoryKind.Location }?.id
                val parents=if (id==null) emptyList() else catalogue.ancestors(id).map { it.ref.id }
                show(if (parents.isEmpty()) next else next.openBranch(parents))
            }
            LaunchedEffect(row?.ref,catalogue) {
                if (row!=null && chosen==null && search.isBlank()) change(mark.copy(section=kind,focus=row.ref,primary=null))
                else if (row!=null && kind==StoryKind.Location && chosen!=null &&
                    catalogue.ancestors(chosen.id).any { it.ref.id !in mark.expanded }) change(mark)
            }
            fun inspect(ref:WorldRef) = guard.leave { change(latest.select(ref.kind,ref)) }
            fun move(id:Long,destination:LocationMove) {
                val origin=latest
                if (busy || origin.section!=StoryKind.Location) return
                action.run {
                    repo.moveLocation(id,destination)
                    if (latest==origin) {
                        val target=WorldRef(StoryKind.Location,id)
                        val next=origin.select(target.kind,target)
                        show(destination.parent?.let { next.openBranch(listOf(it)) } ?: next)
                    }
                    request.retry()
                }
            }
            fun openScene(id:Long) {
                action.run {
                    val chapterId=catalogue.scenes[id]?.get("chapterId").referenceId() ?: throw Problem(404,"Сцена недоступна.")
                    val chapter=repo.chapters()["chapters"].arrayValue().filterIsInstance<JsonObject>()
                        .firstOrNull { it["id"].referenceId()==chapterId } ?: throw Problem(404,"Глава недоступна.")
                    val record=repo.scenes(chapterId)["scenes"].arrayValue().filterIsInstance<JsonObject>()
                        .firstOrNull { it["id"].referenceId()==id } ?: throw Problem(404,"Сцена недоступна.")
                    scene(chapter,record)
                }
            }
            @Composable fun layout() {
                val phoneScroll=rememberScrollState()
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val columns=maxWidth>=670.dp
                    val listWidth=if (maxWidth>900.dp) 310.dp else 260.dp
                    val list:@Composable (Modifier)->Unit={ modifier ->
                        key(kind) {
                            WorldList(kind,rows,row?.ref,catalogue,mark,search,{ search=it },busy || guard.editing,modifier,
                                add={ edit=Editing(kind) },select={ inspect(it) },toggle={ show(latest.toggle(it)) },
                                move={ id,where -> move(id,where) })
                        }
                    }
                    val detail:@Composable (Modifier)->Unit={ modifier ->
                        if (row!=null) key(row.ref) {
                            WorldDetail(view,row,catalogue,repo,modifier,mark,::change,::openScene,
                                { edit=it },request::retry,busy,guard)
                        } else if (chosen!=null && !request.loading) {
                            Column(modifier.padding(12.dp)) {
                                ShareHint("Запись удалена или недоступна.")
                                ShareTextButton({ show(mark.select(kind)) }) { Text("К списку") }
                            }
                        }
                    }
                    val currentList by rememberUpdatedState(list)
                    val currentDetail by rememberUpdatedState(detail)
                    val listPane=remember { movableContentOf { modifier:Modifier -> currentList(modifier) } }
                    val detailPane=remember { movableContentOf { modifier:Modifier -> currentDetail(modifier) } }
                    if (columns) Row(Modifier.fillMaxSize().padding(horizontal=20.dp,vertical=22.dp),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listPane(Modifier.width(listWidth).fillMaxHeight())
                        detailPane(Modifier.weight(1f).fillMaxHeight())
                    } else Column(Modifier.fillMaxSize().verticalScroll(phoneScroll).imePadding().padding(12.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        listPane(Modifier.fillMaxWidth().height(270.dp))
                        detailPane(Modifier.fillMaxWidth())
                    }
                }
            }
            // Keep the reference stack above the single/two-column layout switch.
            if (kind==StoryKind.Npc) reader(view) { layout() } else layout()
        }
    }
    edit?.let { editing ->
        RecordDialog(repo,editing,{ edit=null }) { saved ->
            search=""
            val next=saved?.takeIf { it>0 }?.let { WorldRef(editing.kind,it) }
            val target=if (editing.previous==null && next!=null && mark.focus!=null) mark.follow(next)
                else mark.select(editing.kind,next)
            show(target)
            request.retry()
        }
    }
}

// Mirrors sessionListNavigation.js, including the case where a search hid the current row.
internal fun worldCursor(current:Int, count:Int, direction:Int):Int {
    if (count<=0) return -1
    if (current !in 0 until count) return if (direction<0) count-1 else 0
    return (current+direction.coerceIn(-1,1)).coerceIn(0,count-1)
}

internal fun worldRevealOffset(start:Int,end:Int,top:Int,bottom:Int):Int = when {
    top < start || bottom-top > end-start -> top-start
    bottom > end -> bottom-end
    else -> 0
}

private data class Drop(val id:Long,val target:Long?,val place:LocationDrop,val move:LocationMove)

@Composable
private fun WorldList(
    kind:StoryKind,rows:List<WorldLine>,current:WorldRef?,all:WorldCatalogue,mark:WorldBookmark,
    search:String,query:(String)->Unit,busy:Boolean,modifier:Modifier,add:()->Unit,
    select:(WorldRef)->Unit,toggle:(Long)->Unit,move:(Long,LocationMove)->Unit,
) {
    val scroll=rememberLazyListState()
    var drop by remember(rows) { mutableStateOf<Drop?>(null) }
    val selected=rows.indexOfFirst { it.row.ref==current }
    // A held arrow can send another key before Compose presents the previous selection.
    var cursor by remember(rows,current) { mutableIntStateOf(selected) }
    LaunchedEffect(selected,rows,scroll) {
        if (selected<0) return@LaunchedEffect
        // Track the viewport, not every scroll tick. A reader can still scroll
        // away from the selection until the cursor or the layout changes.
        snapshotFlow { scroll.layoutInfo.viewportSize.height }.collect { height ->
            if (height<=0) return@collect
            val info=scroll.layoutInfo
            if (info.visibleItemsInfo.none { it.key==current?.id }) {
                // Place a row reached from above at the bottom instead of jumping a full page.
                val last=info.visibleItemsInfo.lastOrNull()
                val offset=if (last!=null && selected>last.index) (last.size-height).coerceAtMost(0) else 0
                scroll.scrollToItem(selected,offset)
            }
            val visible=scroll.layoutInfo
            val item=visible.visibleItemsInfo.firstOrNull { it.key==current?.id } ?: return@collect
            val delta=worldRevealOffset(visible.viewportStartOffset,visible.viewportEndOffset,
                item.offset,item.offset+item.size)
            if (delta!=0) scroll.scrollBy(delta.toFloat())
        }
    }
    val place=kind==StoryKind.Location
    val latestMove by rememberUpdatedState(move)
    Column(modifier.background(Share.colors.surface,MaterialTheme.shapes.medium)
        .onPreviewKeyEvent { e ->
            val delta=when (e.key) { Key.DirectionUp -> -1; Key.DirectionDown -> 1; else -> return@onPreviewKeyEvent false }
            if (busy || e.type!=KeyEventType.KeyDown || rows.isEmpty()) return@onPreviewKeyEvent false
            val next=worldCursor(cursor,rows.size,delta)
            if (next!=cursor) {
                cursor=next
                select(rows[next].row.ref)
            }
            true
        }.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Kicker(when(kind) {
                    StoryKind.Location -> "Мир сессии"
                    StoryKind.Npc -> "Персонажи мастера"
                    StoryKind.Quest -> "Журнал мастера"
                    else -> "Для игроков"
                })
                Text(worldTabs.getValue(kind),style=MaterialTheme.typography.displayLarge.copy(
                    fontSize=21.sp,lineHeight=24.sp))
            }
            ShareIconButton(add,enabled=!busy) { Icon(painterResource(Res.drawable.lucide_plus),"Добавить",tint=Share.colors.highlight) }
        }
        SearchField(search,when (kind) {
            StoryKind.Location -> "Найти место…"
            StoryKind.Npc -> "Имя, раса или роль…"
            StoryKind.Quest -> "Найти задание…"
            else -> "Найти материал…"
        },query)
        if (rows.isEmpty()) ShareHint(if (search.isBlank()) "Записей пока нет." else "Нет совпадений.")
        LazyColumn(Modifier.fillMaxWidth().weight(1f).pointerInput(rows,all,busy,search) {
            if (!place || busy || search.isNotBlank()) return@pointerInput
            fun itemAt(y:Float)=scroll.layoutInfo.visibleItemsInfo.firstOrNull { y>=it.offset && y<it.offset+it.size }
            var origin:Long?=null
            detectDragGesturesAfterLongPress(
                onDragStart={ point -> origin=itemAt(point.y)?.let { rows[it.index].row.ref.id } },
                onDragEnd={ drop?.let { latestMove(it.id,it.move) };drop=null;origin=null },
                onDragCancel={ drop=null;origin=null },
                onDrag={ gesture,_ ->
                    val id=origin ?: return@detectDragGesturesAfterLongPress
                    val y=gesture.position.y
                    val item=itemAt(y)
                    val target=item?.let { rows[it.index].row.ref.id }
                    val part=if (item==null) .5f else (y-item.offset)/item.size
                    val pos=when { part<.25f -> LocationDrop.Before; part>.75f -> LocationDrop.After; else -> LocationDrop.Inside }
                    val root=y<0 && y>=-52.dp.toPx()
                    drop=if (item==null && !root) null else all.placement(id,target,pos)?.let { Drop(id,target,pos,it) }
                    gesture.consume()
                })
        },state=scroll) {
            items(rows,key={ it.row.ref.id }) { line ->
                val row=line.row
                val id=row.ref.id
                val linked by animateColorAsState(
                    if (row.ref == current) row.accent().copy(alpha = .16f) else Color.Transparent, tween(150))
                val target=drop?.takeIf { it.target==id }
                val marker=if (target==null) linked else row.accent().copy(alpha=.35f)
                Row(Modifier.fillMaxWidth().background(marker,MaterialTheme.shapes.small)
                    .clickable(enabled=!busy) { select(row.ref) }.padding(start=(4+line.depth.coerceAtMost(5)*12).dp,end=5.dp)
                    .heightIn(min=46.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if (place) {
                        if (all.children(id).isEmpty()) Spacer(Modifier.width(20.dp))
                        else {
                            val angle by animateFloatAsState(if (id in mark.expanded || search.isNotBlank()) 90f else 0f, tween(180))
                            Icon(painterResource(Res.drawable.lucide_chevron_right),"Вложенные локации",
                            Modifier.size(24.dp,42.dp).clickable(enabled=search.isBlank() && !busy) { toggle(id) }
                                .rotate(angle),Share.colors.muted)
                        }
                    }
                    RecordIcon(row,Modifier.size(if (place) 28.dp else 36.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.name,fontWeight=FontWeight.Bold,fontSize=13.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(row.subtitle(),color=Share.colors.secondary,fontSize=11.sp,lineHeight=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if (row.links.isNotEmpty()) ShareHint(row.links.size.toString())
                }
            }
        }
        if (place) Text(when {
            search.isNotBlank() -> "Для переноса очистите поиск"
            drop==null -> "Удерживайте строку для переноса"
            drop?.target==null -> "На верхний уровень"
            drop?.place==LocationDrop.Before -> "Перед выбранной локацией"
            drop?.place==LocationDrop.After -> "После выбранной локации"
            else -> "Внутрь выбранной локации"
        },fontSize=10.sp,color=Share.colors.muted)
    }
}
