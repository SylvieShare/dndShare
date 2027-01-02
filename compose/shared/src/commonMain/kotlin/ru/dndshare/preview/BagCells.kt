package ru.dndshare.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.*

private const val INVENTORY_HOLD_MS = 350L

internal data class CellAddress(val section: String, val slot: Int)
internal data class Moving(val uid: String, val from: CellAddress)
internal class BagGridState {
    val positions = mutableMapOf<CellAddress, LayoutCoordinates>()
    var dragging by mutableStateOf<Moving?>(null)
        private set
    private var heldColumns by mutableStateOf<Int?>(null)

    // All sections share the same grid during a drag, even across a window resize.
    fun columns(width:Float, fixed:Int?) = fixed ?: heldColumns ?: inventoryColumns(width).coerceIn(1,16)

    fun begin(item:Moving,columns:Int) {
        heldColumns=columns
        dragging=item
        destination=item.from
    }
    var destination by mutableStateOf<CellAddress?>(null)
    var selected by mutableStateOf<Moving?>(null)
    fun clear() { heldColumns = null; dragging = null; destination = null; selected = null }
}

/** Both inventories use the same hit areas, drag handling, selection and artwork. */
@Composable
internal fun BagCells(
    id:String,entries:List<JsonObject>,positions:JsonObject,move:BagGridState,
    items:Map<Long,CatalogueItem>,art:Map<Long?,JsonObject>,emptyCell:String?,worn:Set<String>,
    enabled:Boolean,drop:(Moving,CellAddress?)->Unit,open:(Moving)->Unit,add:(CellAddress)->Unit,
    fixedColumns:Int?=null,slotLimit:Int=Int.MAX_VALUE,active:CellAddress?=null,hintsEnabled:Boolean=true,
    label:(JsonObject)->String={ inventoryName(it,items) },
    itemTypes:Map<Long,ItemType> = emptyMap(),
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val currentDrop by rememberUpdatedState(drop)
        val columns = move.columns(maxWidth.value,fixedColumns)
        val gap=INVENTORY_CELL_GAP.dp
        val cellWidth=(maxWidth-gap*(columns-1))/columns
        val labelSize=if (cellWidth<84.dp) 10.5.sp else 11.sp
        val cells = remember(entries, positions, columns) {
            inventoryCells(entries,positions,columns)
        }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (line in cells.indices step columns) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(columns) { col ->
                    val index = line + col
                    val address = CellAddress(id, index)
                    val row = cells[index]
                    val uid = row?.text("uid").orEmpty()
                    val movable = row != null && uid.isNotBlank()
                    val position = Moving(uid, address)
                    val title = if (row == null) "Добавить предмет" else label(row)
                    val target = active==address || move.destination == address || move.selected?.from == address || move.dragging?.from == address
                    val interaction=remember(address,uid) { MutableInteractionSource() }
                    val hovered = interaction.collectIsHoveredAsState()
                    val focused = interaction.collectIsFocusedAsState()
                    val hover by hovered
                    val focus by focused
                    val choosing=move.selected!=null || move.dragging!=null
                    val colors = Share.colors
                    val outline = when {
                        target -> colors.highlight
                        uid in worn -> colors.success
                        else -> colors.border
                    }
                    val shape = MaterialTheme.shapes.medium
                    DisposableEffect(move, address) { onDispose { move.positions.remove(address) } }
                    val drags = if (enabled && movable) Modifier.pointerInput(move, address, uid, columns) {
                        awaitEachGesture {
                            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                            val cancelled=withTimeoutOrNull(INVENTORY_HOLD_MS) {
                                while (true) {
                                    val change=awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                                    if (change.id!=down.id || !change.pressed || change.isConsumed ||
                                        (change.position-down.position).getDistance()>viewConfiguration.touchSlop) break
                                }
                                true
                            }
                            if (cancelled==true) return@awaitEachGesture
                            val origin=move.positions[address]?.takeIf { it.isAttached } ?: return@awaitEachGesture
                            move.begin(position,columns)
                            try {
                                while (true) {
                                    val event=awaitPointerEvent(PointerEventPass.Initial)
                                    val change=event.changes.singleOrNull() ?: break
                                    if (change.id!=down.id || change.isConsumed || !origin.isAttached || move.dragging!=position) break
                                    change.consume()
                                    val cursor=origin.localToRoot(change.position)
                                    move.destination=move.positions.entries.firstOrNull { (_,bounds) ->
                                        bounds.isAttached && cursor in bounds.boundsInRoot()
                                    }?.key?.takeIf { it.slot<slotLimit }
                                    if (!change.pressed) {
                                        if (event.type==PointerEventType.Release) currentDrop(position,move.destination)
                                        break
                                    }
                                }
                            } finally { move.clear() }
                        }
                    } else Modifier
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(shape)
                        .background(if (target) colors.selection else colors.surface)
                        .border(if (target) 2.dp else 1.dp, outline, shape)
                        .onGloballyPositioned { move.positions[address] = it }
                        .then(drags).clickable(interactionSource=interaction,indication=LocalIndication.current,
                            enabled = (enabled || movable) && (!choosing || index<slotLimit), role = Role.Button) {
                            when {
                                move.selected != null -> { val from=requireNotNull(move.selected);move.clear();drop(from,address) }
                                movable -> open(position)
                                enabled -> add(address)
                            }
                        }.semantics { contentDescription = title + if (uid in worn) " · экипировано" else "" },
                        contentAlignment = Alignment.Center) {
                        if (row == null) {
                            val reveal by animateFloatAsState(if (enabled && !choosing && (hover || focus)) 1f else 0f,
                                tween(if (LocalReducedMotion.current) 0 else 140))
                            Box(Modifier.graphicsLayer { alpha=1f-reveal;scaleX=1f-reveal*.14f;scaleY=scaleX }) {
                                if (emptyCell!=null) Artwork(emptyCell,"Пустая ячейка",Modifier.fillMaxSize().padding(4.dp))
                                else Icon(painterResource(Res.drawable.lucide_backpack), null,
                                    Modifier.size(32.dp), tint = colors.muted.copy(alpha = .22f))
                            }
                            if (reveal>0f) Icon(painterResource(Res.drawable.lucide_plus),null,
                                Modifier.size(28.dp).graphicsLayer { alpha=reveal;scaleX=.8f+.2f*reveal;scaleY=scaleX },tint=colors.highlight)
                        } else {
                            val record = resolveInventoryItem(row, items)
                            val showHint=key(address,uid) { allowBagHint(active==address,hovered,focused) }
                            if (hintsEnabled && active==null && !choosing && showHint)
                                InventoryHint(title,row,record,itemTypes[items[row.inventoryReference()]?.typeId])
                            val url=record?.iconImageUrl ?: if (row["item_id"].referenceId()==null)
                                art[row["icon_preset_id"].referenceId()]?.text("imageUrl") else null
                            Column(Modifier.fillMaxSize().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly) {
                                if (url!=null) Artwork(url, title, Modifier.weight(1f).fillMaxWidth(), fit = true)
                                else Icon(painterResource(Res.drawable.sheet_container_box), null,
                                    Modifier.size(26.dp), tint = colors.secondary)
                                Text(title,Modifier.padding(horizontal=2.dp),maxLines=2,
                                    overflow=TextOverflow.Ellipsis,fontSize=labelSize,lineHeight=14.sp,letterSpacing=0.sp,
                                    textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            if (row["count"].number() > 1) Text(row.text("count"), Modifier.align(Alignment.TopEnd)
                                .background(colors.header, shape).padding(horizontal = 5.dp), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
