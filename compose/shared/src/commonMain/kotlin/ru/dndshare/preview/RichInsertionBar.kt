package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.model.text
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** Offsets address the document, not labels, which need not be unique. */
internal data class RichInsertion(val atom:RichAtom,val range:TextRange,val line:Int) {
    val kind=elementNames[atom.kind] ?: "Вставка"
    val title=if (atom.kind=="dice") atom.diceCaption().ifBlank { kind } else atom.label
    val detail=when(atom.kind) {
        "link" -> atom.payload.text("href")
        "item" -> "Предмет №"+atom.payload.text("id")
        "suggest" -> "Словарь №"+atom.payload.text("typeId")+" · №"+atom.payload.text("id")
        "dice" -> atom.payload.text("formula") +
            atom.payload.text("average").takeIf { it.isNotBlank() }?.let { " или $it" }.orEmpty()
        "calculation" -> atom.payload.text("formula")
        "stat" -> when(atom.payload.text("stat")) { "hp"->"Хиты"; "ac"->"Класс доспеха"; else->kind }
        else -> kind
    }
    val summary=if (atom.kind=="link") {
        val path=appPath(detail)?.substringBefore('?')?.substringBefore('#')
        val item=path?.removePrefix("/handbook/item/")?.toLongOrNull()
        if (item!=null && path.startsWith("/handbook/item/")) "Предмет №$item" else detail
    } else detail
}

internal fun RichDocument.insertions():List<RichInsertion> = buildList {
    var start=0
    var line=1
    for (part in parts) {
        val end=start+part.text.length
        part.atom?.let { add(RichInsertion(it,TextRange(start,end),line)) }
        line+=part.text.count { it=='\n' }
        start=end
    }
}

internal fun List<RichInsertion>.activeIndex(selection:TextRange):Int {
    val index=binarySearchBy(selection.min) { it.range.min }
    // A caret between adjacent labels belongs to the one on the right.
    return if (index>=0) index else (-index-2).coerceAtLeast(0)
}

/** Observe the field's own caret hit testing. Never consume a pointer or
 * reinterpret a keyboard move, long press, scroll or selection drag as a tap. */
internal class InsertionInteraction(document:RichDocument) {
    val entries=document.insertions()
    var menu by mutableStateOf<RichInsertion?>(null)
    var byPointer=false
    var caret:Int?=null
    fun open(entry:RichInsertion,pointer:Boolean) {
        byPointer=pointer
        menu=entry
    }
}

internal fun Modifier.insertionTaps(state:InsertionInteraction):Modifier {
    if (state.entries.isEmpty()) return this
    return pointerInput(state) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            var moved=false
            do {
                val changes=awaitPointerEvent(PointerEventPass.Final).changes
                val point=changes.singleOrNull() ?: break
                if (point.id!=down.id || (point.position-down.position).getDistance()>viewConfiguration.touchSlop ||
                    point.uptimeMillis-down.uptimeMillis>=viewConfiguration.longPressTimeoutMillis) moved=true
                if (!point.pressed && !moved) {
                    val offset=state.caret ?: break
                    val entry=state.entries[state.entries.activeIndex(TextRange(offset))]
                    if (offset>entry.range.min && offset<entry.range.max) state.open(entry,true)
                }
            } while (point.pressed && !moved)
        }
    }
}

@Composable
private fun InsertionIcon(kind:String) {
    val image=when(kind) {
        "link" -> Res.drawable.lucide_link
        "item" -> Res.drawable.lucide_box
        "suggest" -> Res.drawable.lucide_book_open_check
        "dice" -> Res.drawable.lucide_dices
        "calculation" -> Res.drawable.lucide_calculator
        "stat" -> Res.drawable.lucide_activity
        else -> Res.drawable.lucide_list
    }
    Icon(painterResource(image),null,Modifier.size(17.dp),tint=Share.colors.highlight)
}

@Composable
private fun RowScope.InsertionLabel(item:RichInsertion) {
    InsertionIcon(item.atom.kind)
    Column(Modifier.weight(1f)) {
        Text(item.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp,
            lineHeight=18.sp,fontWeight=FontWeight.SemiBold)
        Text(item.summary,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp,
            lineHeight=16.sp,color=Share.colors.secondary)
    }
}

@Composable
internal fun RichInsertionBar(
    interaction:InsertionInteraction,selection:TextRange,select:(TextRange)->Unit,
    edit:(RichInsertion)->Unit,remove:(RichInsertion)->Unit,
) {
    val entries=interaction.entries
    if (entries.isEmpty()) return
    val index=entries.activeIndex(selection)
    val selected=entries[index]
    var picker by remember(entries) { mutableStateOf(false) }
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(picker,interaction.menu) {
        if (picker || interaction.menu!=null) keyboard?.hide()
    }
    val shape=MaterialTheme.shapes.small
    Row(Modifier.fillMaxWidth().clip(shape).background(Share.colors.raised),
        verticalAlignment=Alignment.CenterVertically) {
        if (entries.size>1) Box {
            Row(Modifier.heightIn(min=48.dp).clickable(onClickLabel="Все вставки") { picker=true }
                .padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                Icon(painterResource(Res.drawable.lucide_list),null,Modifier.size(16.dp),tint=Share.colors.highlight)
                Text("${index+1}/${entries.size}",color=Share.colors.highlight,fontSize=12.sp)
            }
            if (picker) ShareActionMenu({ picker=false },width=320.dp,scrollable=false,
                header={ ShareMenuLabel("Вставки по порядку") }) {
                LazyColumn(state=rememberLazyListState(initialFirstVisibleItemIndex=index)) {
                    items(entries.size) { i ->
                        val entry=entries[i]
                        val choose=shareMenuExitAction { picker=false; select(entry.range) }
                        Row(Modifier.fillMaxWidth().clip(shape)
                            .then(if (i==index) Modifier.background(Share.colors.selection) else Modifier)
                            .clickable(onClickLabel="Выбрать вставку ${i+1}",onClick=choose)
                            .padding(horizontal=9.dp,vertical=8.dp),
                            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text((i+1).toString(),fontSize=12.sp,color=Share.colors.muted)
                            InsertionLabel(entry)
                        }
                    }
                }
            }
        }
        if (entries.size>1) Box(Modifier.width(1.dp).height(28.dp).background(Share.colors.border))
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                .clickable(onClickLabel="Действия со вставкой ${index+1}") { interaction.open(selected,false) }
                .padding(horizontal=10.dp,vertical=6.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                InsertionLabel(selected)
                Icon(painterResource(Res.drawable.lucide_ellipsis),null,Modifier.size(17.dp),tint=Share.colors.muted)
            }
            interaction.menu?.let { entry ->
                val anchor=if(interaction.byPointer) ShareMenuAnchor.Pointer else ShareMenuAnchor.End
                ShareActionMenu({ interaction.menu=null },anchor=anchor,width=284.dp,
                    header={
                        ShareMenuLabel("${entry.kind} · строка ${entry.line}")
                        Column(Modifier.padding(horizontal=10.dp,vertical=5.dp)) {
                            Text(entry.title,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(entry.detail,color=Share.colors.secondary,fontSize=13.sp,lineHeight=18.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                        ShareMenuDivider()
                    }) {
                    ShareActionItem("Изменить",enabled=entry.atom.kind in elementNames,
                        icon={ Icon(painterResource(Res.drawable.lucide_pencil),null) },
                        onClick=shareMenuExitAction { interaction.menu=null; edit(entry) })
                    ShareActionItem("Убрать",danger=true,
                        icon={ Icon(painterResource(Res.drawable.lucide_trash),null) },
                        onClick=shareMenuExitAction { interaction.menu=null; remove(entry) })
                }
            }
        }
    }
}
