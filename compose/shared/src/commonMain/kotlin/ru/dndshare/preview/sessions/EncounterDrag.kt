package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*
import kotlin.math.roundToInt

/** Registered only inside the same combat workspace. Hidden drawers cannot receive drops. */
internal class CombatDocks {
    val areas = mutableMapOf<EncounterDrag, Rect>()
    var highlight by mutableStateOf<EncounterDrag?>(null)
}

internal val LocalCombatDocks = staticCompositionLocalOf<CombatDocks?> { null }

internal data class LaneDrop(val lane: EncounterLane, val home: String, val title: String)
private data class Handle(val uid: String, val name: String, val area: Rect)
private data class Slot(val uid: String, val after: Boolean, val valid: Boolean)

/** One pointer owner per viewport, so a lazy row can leave the window during edge scrolling. */
internal class EncounterDrag(val board: EncounterBoard, val lane: EncounterLane, val home: String) {
    private val lanes = EncounterLane.entries.associateWith { board.laneRows(it, home) }
    private val positions = lanes.mapValues { (_, rows) -> rows.mapIndexed { i, row -> row.text("uid") to i }.toMap() }
    private val handles = mutableMapOf<String,Handle>()
    private val bounds = mutableMapOf<String,Rect>()
    private val drops = mutableMapOf<LaneDrop,Rect>()
    private var held by mutableStateOf<Handle?>(null)
    private var slot by mutableStateOf<Slot?>(null)
    var destination by mutableStateOf<LaneDrop?>(null)
        private set
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var docks: CombatDocks? = null
    var origin = Offset.Zero
    var height = 0f
    val active get() = held != null
    val title get() = held?.name.orEmpty()
    val actor get() = board.rows.firstOrNull { it.text("uid") == held?.uid }
    val rejected get() = slot?.valid == false

    private fun sourceLane(uid: String) = if (lane == EncounterLane.Reserve &&
        uid in positions.getValue(EncounterLane.Players)) EncounterLane.Players else lane

    fun accessibleMoves(uid: String, save: (EncounterBoard) -> Unit): List<CustomAccessibilityAction> {
        val group = sourceLane(uid)
        val rows = lanes.getValue(group)
        val index = positions.getValue(group)[uid] ?: return emptyList()
        return listOf(-1,1).mapNotNull { dir ->
            val adjacent = rows.getOrNull(index + dir) ?: return@mapNotNull null
            if (board.active && group == EncounterLane.Scene && rows[index].text("initiative") != adjacent.text("initiative"))
                return@mapNotNull null
            CustomAccessibilityAction(if (dir < 0) "Выше" else "Ниже") {
                val next = board.reorder(uid, adjacent.text("uid"), dir > 0, group, home)
                if (next != board) save(next)
                next != board
            }
        }
    }
    fun register(uid: String, name: String, area: Rect) { handles[uid] = Handle(uid, name, area) }
    fun forget(uid: String) { handles.remove(uid); bounds.remove(uid) }
    fun place(uid: String, area: Rect) { bounds[uid] = area }
    fun target(drop: LaneDrop, area: Rect) { drops[drop] = area }
    fun start(point: Offset): Boolean {
        held = handles.values.firstOrNull { point in it.area } ?: return false
        pointer = point
        return true
    }
    fun cancel() {
        held = null
        slot = null
        destination = null
        drops.clear()
        docks?.highlight = null
    }
    fun move(point: Offset) {
        val source = held ?: return
        pointer = point
        val adjacent = docks?.areas?.entries?.firstOrNull { (other, rect) ->
            other !== this && point in rect && other.lane != lane && when (other.lane) {
                EncounterLane.Scene -> actor?.text("position") != "combat"
                EncounterLane.Players -> actor?.text("type") == "player"
                EncounterLane.Reserve -> actor?.text("type") == "npc"
            }
        }?.key
        docks?.highlight = adjacent
        destination = if (adjacent != null) LaneDrop(adjacent.lane, adjacent.home, "")
            else drops.entries.firstOrNull { point in it.value }?.key
        val over = bounds.entries.firstOrNull { point in it.value }
        if (destination != null || over == null || over.key == source.uid) {
            slot = null
            return
        }
        val after = point.y >= over.value.center.y
        if (slot?.uid == over.key && slot?.after == after) return
        val proposed = board.reorder(source.uid, over.key, after, sourceLane(source.uid), home)
        slot = Slot(over.key, after, proposed != board)
    }
    fun finish(roll: (JsonObject) -> Int): EncounterBoard? {
        val id = held?.uid ?: return null
        val target = destination
        val next = if (target != null) board.changeLane(id, lane, target.lane, target.home, roll)
            else slot?.takeIf { it.valid }?.let { board.reorder(id, it.uid, it.after, sourceLane(id), home) }
        return next?.takeUnless { it == board }
    }

    @Composable
    fun row(uid: String): Modifier {
        val ink = Share.colors.highlight
        val danger = Share.colors.danger
        DisposableEffect(this,uid) { onDispose { forget(uid) } }
        return Modifier.onGloballyPositioned { place(uid, it.boundsInWindow()) }.drawWithContent {
            drawContent()
            if (held?.uid == uid) drawRoundRect(ink.copy(alpha = .14f), cornerRadius = CornerRadius(10.dp.toPx()))
            slot?.takeIf { it.uid == uid }?.let {
                val y = if (it.after) size.height - 1.dp.toPx() else 1.dp.toPx()
                drawLine(if (it.valid) ink else danger, Offset(0f,y),Offset(size.width,y),3.dp.toPx())
            }
        }
    }

    fun handle(uid: String, name: String, enabled: Boolean): Modifier = Modifier.onGloballyPositioned {
        if (enabled) register(uid, name, it.boundsInWindow()) else handles.remove(uid)
    }
}

@Composable
internal fun DragViewport(
    drag: EncounterDrag, desk: EncounterSession, scroll: ScrollableState, roll: (JsonObject) -> Int,
    modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit,
) {
    val docks = LocalCombatDocks.current
    DisposableEffect(drag, docks) {
        drag.docks = docks
        onDispose {
            docks?.areas?.remove(drag)
            if (docks?.highlight === drag) docks.highlight = null
            drag.docks = null
        }
    }
    val latest by rememberUpdatedState(desk)
    val rolling by rememberUpdatedState(roll)
    val focus = remember { FocusRequester() }
    val distance = with(LocalDensity.current) { 40.dp.toPx() }
    val speed = with(LocalDensity.current) { 550.dp.toPx() }
    LaunchedEffect(drag,drag.active) {
        if (!drag.active) return@LaunchedEffect
        focus.requestFocus()
        var last = withFrameNanos { it }
        while (drag.active) {
            val now = withFrameNanos { it }
            val y = drag.pointer.y - drag.origin.y
            val direction = when {
                y !in 0f..drag.height || drag.destination != null -> 0f
                y < distance -> -1f
                y > drag.height - distance -> 1f
                else -> 0f
            }
            if (direction != 0f) {
                scroll.scrollBy(direction * speed * ((now - last) / 1e9f).coerceAtMost(.05f))
                drag.move(drag.pointer)
            }
            last = now
        }
    }
    val highlight = Share.colors.highlight
    Box(modifier.drawWithContent {
        drawContent()
        if (docks?.highlight === drag) {
            drawRoundRect(highlight.copy(alpha = .12f), cornerRadius = CornerRadius(10.dp.toPx()))
        }
    }.onGloballyPositioned {
        docks?.areas?.set(drag, it.boundsInWindow())
        drag.origin = it.positionInWindow()
        drag.height = it.size.height.toFloat()
    }.focusRequester(focus).onPreviewKeyEvent {
        if (drag.active && it.key == Key.Escape) { drag.cancel(); true } else false
    }.focusable().pointerInput(scroll, drag) {
        // After switching from mouse to touch, the Web canvas can receive Move events
        // without the initial touch Press. Only handle that orphaned, unconsumed stream.
        awaitPointerEventScope {
            var pressed: PointerId? = null
            var delta = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val point = event.changes.singleOrNull()
                when {
                    point == null || !point.pressed -> { pressed = null; delta = Offset.Zero }
                    point.type != PointerType.Touch -> Unit
                    event.type == PointerEventType.Press || point.isConsumed || scroll.isScrollInProgress -> pressed = point.id
                    event.type == PointerEventType.Move && point.id != pressed && !drag.active -> {
                        val shift = point.position - point.previousPosition
                        delta += shift
                        if (kotlin.math.abs(delta.y) > maxOf(viewConfiguration.touchSlop, kotlin.math.abs(delta.x)))
                            scroll.dispatchRawDelta(-shift.y)
                    }
                }
            }
        }
    }.pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!latest.ready) return@awaitEachGesture
            val start = down.position
            val cancelled = withTimeoutOrNull(EncounterDragHold) {
                var done = false
                while (!done) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val move = event.changes.singleOrNull()
                    done = move == null || move.id != down.id || !move.pressed || move.isConsumed ||
                        (move.position - start).getDistance() > viewConfiguration.touchSlop
                }
                true
            }
            if (cancelled == true || !latest.ready || !drag.start(drag.origin + start)) return@awaitEachGesture
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val move = event.changes.singleOrNull() ?: break
                    if (move.id != down.id || move.isConsumed) break
                    move.consume()
                    drag.move(drag.origin + move.position)
                    if (!move.pressed) {
                        if (event.type == PointerEventType.Release && latest.ready && latest.board == drag.board)
                            drag.finish(rolling)?.let { latest.apply(it) }
                        break
                    }
                }
            } finally { drag.cancel() }
        }
    }) {
        content()
        if (drag.active) {
            val npc = drag.actor?.text("type") == "npc"
            val destinations = buildList {
                if (drag.lane != EncounterLane.Scene && drag.actor?.text("position") != "combat")
                    add(LaneDrop(EncounterLane.Scene,DefaultReserve,"На сцену"))
                if (!npc && drag.lane == EncounterLane.Scene) add(LaneDrop(EncounterLane.Players, DefaultReserve,"Со сцены"))
                if (npc) for (tab in EncounterReserves(drag.board).tabs) {
                    if (drag.lane == EncounterLane.Scene || tab.id != drag.home)
                        add(LaneDrop(EncounterLane.Reserve, tab.id, if (tab.id == DefaultReserve) "В запас" else tab.name))
                }
            }
            if (destinations.isNotEmpty()) FlowRow(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Share.colors.popup).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (target in destinations) {
                    val active = drag.destination == target
                    Text(target.title, Modifier.widthIn(max = 155.dp).onGloballyPositioned { drag.target(target,it.boundsInWindow()) }
                        .background(if (active) Share.colors.accent else Share.colors.raised, MaterialTheme.shapes.small)
                        .padding(12.dp,10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            var badge by remember { mutableStateOf(IntSize.Zero) }
            Text(if (drag.rejected) "Другая инициатива" else drag.title,
                Modifier.onSizeChanged { badge = it }.offset {
                    val point = drag.pointer - drag.origin
                    val offset = if (point.y < 90.dp.toPx()) 24.dp.toPx() else -54.dp.toPx()
                    IntOffset((point.x - badge.width / 2f).roundToInt(),
                        (point.y + offset).roundToInt().coerceIn(0, (drag.height.toInt() - badge.height).coerceAtLeast(0)))
                }.widthIn(max = 260.dp).background(if (drag.rejected) Share.colors.danger else Share.colors.accent,
                    MaterialTheme.shapes.small).padding(12.dp,6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
