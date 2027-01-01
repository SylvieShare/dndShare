package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.animation.core.*
import androidx.compose.animation.*
import androidx.compose.ui.zIndex
import androidx.compose.material3.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class PublicTurns(val current: JsonObject?,val next: List<JsonObject>,val retired: List<JsonObject>)

internal fun publicTurns(snapshot: JsonObject,settings: JsonObject): PublicTurns {
    if (snapshot["active"]!=JsonPrimitive(true)) return PublicTurns(null,emptyList(),emptyList())
    val rows = snapshot["combatants"].arrayValue().filterIsInstance<JsonObject>()
    val current = snapshot.text("currentUid")
    val index = rows.indexOfFirst { current.isNotBlank() && it.text("uid")==current }
    val queue = if (index<0) rows else rows.drop(index+1) + rows.take(index)
    val graveyard = if (settings["showGraveyard"]==JsonPrimitive(true))
        snapshot["graveyard"].arrayValue().filterIsInstance<JsonObject>() else emptyList()
    return PublicTurns(rows.getOrNull(index),queue,graveyard)
}

internal enum class PublicHealthKind { Healthy, Wounded, Critical, Down, Unknown }

internal data class PublicHealth(val label: String, val kind: PublicHealthKind, val queueLabel: String = label) {
    val portraitAlpha: Float get() = if (kind == PublicHealthKind.Down) .55f else 1f
}

internal fun publicHealth(row: JsonObject,settings: JsonObject): PublicHealth? {
    if (settings["showHealth"]!=JsonPrimitive(true)) return null
    val health = row["health"].objectValue()
    if (health.isEmpty()) return null
    val kind = when (health.text("kind")) {
        "healthy" -> PublicHealthKind.Healthy
        "wounded" -> PublicHealthKind.Wounded
        "critical" -> PublicHealthKind.Critical
        "down" -> PublicHealthKind.Down
        else -> PublicHealthKind.Unknown
    }
    val current = health.text("current")
    val maximum = health.text("maximum")
    val numeric = settings.text("healthDisplay") == "numbers" &&
        current.toDoubleOrNull()?.isFinite() == true && maximum.toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true
    val label = when {
        numeric -> "$current / $maximum HP"
        kind == PublicHealthKind.Critical -> "Тяжело ранен"
        else -> health.text("label").ifBlank { "Неизвестно" }
    }
    val queueLabel = when {
        numeric -> label
        kind == PublicHealthKind.Critical -> "Тяж. ранен"
        kind == PublicHealthKind.Down -> "Нет хитов"
        else -> label
    }
    return PublicHealth(label, kind, queueLabel)
}

private fun JsonObject.accent(fallback: Color): Color {
    val hex = text("color").removePrefix("#")
    return if (hex.length==6) hex.toIntOrNull(16)?.let { Color(it or 0xff000000.toInt()) } ?: fallback else fallback
}

private fun JsonObject.portrait(spot: Boolean): String? {
    val keys = when {
        !spot -> listOf("iconImageUrl","avatarUrl","coverImageUrl")
        text("type")=="player" -> listOf("avatarUrl","iconImageUrl")
        else -> listOf("coverImageUrl","avatarUrl","iconImageUrl")
    }
    return keys.firstNotNullOfOrNull { text(it).takeIf(String::isNotBlank) }
}

@Composable
internal fun PublicCombat(settings: JsonObject,doc: JsonObject,scale: Float) {
    val turns = remember(settings,doc) { publicTurns(doc,settings) }
    val colors = Share.colors
    val space = if (settings["timers"].arrayValue().isEmpty()) 16.dp else 82.dp
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).padding(bottom=space)) {
        if (doc["active"]!=JsonPrimitive(true)) {
            Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                Kicker("Все готово")
                Display("Ожидаем начала боя",32f*scale)
                ShareHint("Очередь появится здесь автоматически.")
            }
            return@BoxWithConstraints
        }
        val shift = if (settings["broadcastMusic"]==JsonPrimitive(true)) 48.dp else 0.dp
        val available = (maxHeight-shift).coerceAtLeast(1.dp)
        val frame = publicCombatFrame(maxWidth.value,available.value,scale,turns.next.size)
        val round = doc["round"].number()
        Box(Modifier.fillMaxSize().padding(top=shift),contentAlignment=Alignment.Center) {
            Column(Modifier.requiredSize(frame.width.dp,frame.height.dp)
                .graphicsLayer { scaleX=frame.scale; scaleY=frame.scale }) {
                Kicker("Дальше ходят")
                Display("Очередь",if (frame.compact) 22f else 28f)
                Spacer(Modifier.height(10.dp))
                TurnQueue(turns.next,settings,frame,round)
                Spacer(Modifier.height(12.dp))
                TimeLine()
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                    Text(if (round == 0) "Внезапность" else "Раунд  $round",Modifier.background(colors.raised,Circle).padding(14.dp,8.dp),
                        fontWeight=FontWeight.Bold,fontSize=13.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(turns.next.size.toString()+" в очереди",color=colors.secondary,fontSize=11.sp)
                }
                Spacer(Modifier.height(if (frame.compact) 24.dp else (frame.height*.4f-frame.card-124f).coerceAtLeast(12f).dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.Bottom) {
                    AnimatedContent(turns.current?.text("uid"),transitionSpec = {
                        (fadeIn(tween(240,70)) + scaleIn(tween(320),initialScale=.86f)) togetherWith
                            (slideOutHorizontally(tween(200)) { -it/3 } + fadeOut(tween(160)))
                    }) { id ->
                        // An outgoing card may only use fields still present on the latest public screen.
                        val actor = turns.current?.takeIf { it.text("uid")==id }
                            ?: turns.next.firstOrNull { it.text("uid")==id }
                        if (actor!=null) ActiveTurn(actor,settings,round,frame.spot.dp)
                        else Box(Modifier.width(frame.spot.dp).height((frame.spot*.75f).dp),contentAlignment=Alignment.Center) {
                            if (id==null) Display("Нет доступного хода",28f)
                        }
                    }
                    if (!frame.compact && turns.retired.isNotEmpty())
                        Retired(turns.retired,frame.graves,Modifier.width((frame.width-frame.spot-24f).coerceAtMost(400f).dp))
                }
                if (frame.compact && turns.retired.isNotEmpty())
                    Retired(turns.retired,frame.graves,Modifier.fillMaxWidth())
            }
        }
    }
}

internal data class CombatFrame(val width: Float,val height: Float,val scale: Float,val compact: Boolean,
    val card: Float,val gap: Float,val slots: Int,val graves: Int,val spot: Float)

internal fun publicCombatFrame(width: Float,height: Float,requested: Float,count: Int): CombatFrame {
    val inset = minOf(width,height)*.03f
    val w = (width-inset*2).coerceAtLeast(1f)
    val h = (height-inset*2).coerceAtLeast(1f)
    val compact = width<620f && width<height
    val scale = if (compact) minOf(requested.coerceIn(.75f,1.25f),w/320f,h/690f)
        else minOf(requested.coerceIn(.75f,1.25f),w/900f,h/760f)
    val logicalWidth = w/scale
    val logicalHeight = h/scale
    val card = if (compact) (logicalWidth*.255f).coerceIn(86f,118f) else (width*.08f).coerceIn(108f,128f)
    val gap = (width*.006f).coerceIn(8f,10f)
    fun slots(reserve: Float) = ((logicalWidth-reserve+gap)/(card+gap)).toInt().coerceAtLeast(1)
    val reserve = if (count>slots(10f)) (if (compact) 54f else 82f) else 10f
    val lower = (logicalHeight-(height*.022f).coerceIn(20f,34f))*.6f
    val spot = if (compact) minOf(logicalWidth,(logicalHeight-card-280f)*4/3) else minOf(700f,maxOf(360f,width*.46f),lower*4/3,logicalWidth-300f)
    val graves = if (compact) ((logicalHeight-card-218f-spot*.75f)/56f).toInt() else ((lower-60)/76).toInt()
    return CombatFrame(logicalWidth,logicalHeight,scale,compact,card,gap,slots(reserve),graves.coerceAtLeast(1),spot)
}

@Composable
private fun TurnQueue(rows: List<JsonObject>,settings: JsonObject,frame: CombatFrame,round: Int) {
    val shown = minOf(frame.slots,rows.size)
    val extra = rows.size-shown
    val size = frame.card.dp
    Box(Modifier.fillMaxWidth().height(size)) {
        if (shown==0) ShareHint("Нет других участников.")
        for (index in 0 until shown) {
            val row=rows[index]
            key(row.text("uid").ifBlank { index.toString() }) {
                val x by animateDpAsState(((frame.card+frame.gap)*index).dp,tween(280))
                val last = index==shown-1 && extra>0
                Box(Modifier.offset { IntOffset(x.roundToPx(),0) }.zIndex((shown-index).toFloat())) {
                    if (last) for (layer in minOf(extra,4) downTo 1) {
                        val shape = RoundedCornerShape(size*.16f)
                        Box(Modifier.offset(x=(layer*7).dp,y=(layer*2).dp).size(size).background(Share.colors.surface,shape)
                            .border(1.dp,Share.colors.muted.copy(alpha=.45f),shape))
                    }
                    NextTurn(row,settings,size,round,frame.scale)
                    if (last) Text("+$extra",Modifier.align(Alignment.CenterEnd).offset(x=38.dp)
                        .background(Share.colors.raised,Circle).border(1.dp,Share.colors.highlight.copy(alpha=.5f),Circle)
                        .padding(8.dp,5.dp),color=Share.colors.highlight,fontWeight=FontWeight.Bold,fontSize=13.sp)
                }
            }
        }
    }
}

private val Circle = RoundedCornerShape(50)

internal fun publicConditions(row: JsonObject, round: Int): List<JsonObject> = buildList {
    if (round == 0 && row["surprised"] == JsonPrimitive(true))
        add(buildJsonObject { put("surprised",true); put("name", "Врасплох"); put("color", "#ffba62") })
    addAll(row["states"].arrayValue().filterIsInstance<JsonObject>().filter { it.text("name").isNotBlank() })
}

@Composable
private fun NextTurn(row: JsonObject,settings: JsonObject,size: Dp,round: Int,scale: Float) {
    val tint = row.accent(Share.colors.highlight)
    val style = RoundedCornerShape(size*.16f)
    val name = row.text("name")
    val avatar = row.portrait(false)
    val health = publicHealth(row,settings)
    Box(Modifier.size(size).clip(style).background(Share.colors.surface)
        .background(Brush.linearGradient(listOf(tint.copy(alpha=.18f),Color.Transparent)))
        .border(1.dp,tint.copy(alpha=.35f),style)) {
        Portrait(row,avatar,tint,Modifier.fillMaxSize().padding(bottom=26.dp,top=4.dp)
            .alpha(health?.portraitAlpha ?: 1f),fit=true)
        row.text("markerLetter").takeIf { it.isNotBlank() }?.let {
            Marker(it,tint,Modifier.align(Alignment.TopEnd).padding(4.dp),20)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.9f))))
            .padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(name,fontSize=11.sp,lineHeight=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            if (health != null) HealthBadge(health, compact = true)
        }
        val states = publicConditions(row,round)
        if (states.isNotEmpty()) {
            val badge = if (scale<.7f) 24.dp else 18.dp
            val space = size-8.dp-(if (row.text("markerLetter").isNotEmpty()) 22.dp else 0.dp)
            val capacity = (space/(badge+2.dp)).toInt().coerceIn(1,3)
            val max = if (states.size>capacity) ((space-23.dp)/(badge+2.dp)).toInt().coerceIn(1,3) else capacity
            Row(Modifier.align(Alignment.TopStart).padding(4.dp).semantics {
                contentDescription = states.joinToString { it.text("name") }
            }, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (condition in states.take(max)) {
                    val color = condition.accent(Share.colors.highlight)
                    Box(Modifier.size(badge).background(Share.colors.surface,Circle).border(1.dp,color,Circle),
                        contentAlignment = Alignment.Center) {
                        ConditionSymbol(condition,color,badge-4.dp)
                    }
                }
                if (states.size > max) Text("+" + (states.size-max), Modifier.background(Share.colors.surface,Circle)
                    .padding(3.dp,1.dp), fontSize = 10.sp, lineHeight = 13.sp)
            }
        }
    }
}

@Composable
private fun TimeLine() {
    val color = Share.colors.accent.copy(alpha=.55f)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("СЛЕДУЮЩИЙ",fontSize=9.sp,color=Share.colors.muted,fontWeight=FontWeight.Bold)
        Canvas(Modifier.weight(1f).height(18.dp)) {
            val middle = size.height/2
            drawLine(color,Offset(0f,middle),Offset(size.width,middle))
            for (i in 0 until (size.width/36.dp.toPx()).toInt()) {
                val x = i*36.dp.toPx()
                drawLine(color,Offset(x,middle),Offset(x,middle+5.dp.toPx()))
            }
            for (d in listOf(-1,1)) drawLine(color,Offset(size.width-5.dp.toPx(),middle+d*5.dp.toPx()),Offset(size.width,middle))
        }
        Text("ПОЗЖЕ",fontSize=9.sp,color=Share.colors.muted,fontWeight=FontWeight.Bold)
    }
}

@Composable
private fun ActiveTurn(row: JsonObject,settings: JsonObject,round: Int,width: Dp) {
    val accent = row.accent(Share.colors.highlight)
    val colors = Share.colors
    val style = RoundedCornerShape(width*.045f)
    val image = row.portrait(true)
    Box(Modifier.width(width).height(width*.75f).shadow(22.dp,style,ambientColor=accent,spotColor=accent)
        .clip(style).background(Brush.radialGradient(listOf(lerp(colors.surface,accent,.19f),colors.surface)))
        .border(1.dp,accent.copy(alpha=.55f),style),contentAlignment=Alignment.BottomStart) {
        val health = publicHealth(row,settings)
        Portrait(row,image,accent,Modifier.matchParentSize().alpha(health?.portraitAlpha ?: 1f))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent,.47f to Color.Transparent,
            .80f to Color.Black.copy(alpha=.60f),1f to Color.Black.copy(alpha=.80f))))
        Column(Modifier.fillMaxWidth().padding(width*.05f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Kicker("Сейчас ходит")
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                row.text("markerLetter").takeIf { it.isNotBlank() }?.let {
                    Marker(it,accent,Modifier,if (width<400.dp) 28 else 38)
                }
                val size = (width.value * .071f).coerceIn(26f,54f)
                Text(row.text("name"), Modifier.weight(1f, fill=false),
                    style=MaterialTheme.typography.displayLarge.copy(
                        color=colors.text, fontSize=size.sp, lineHeight=(size * 1.02f).sp,
                        letterSpacing=(-.018f * size).sp,
                    ),maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (health != null) HealthBadge(health)
                val states = publicConditions(row,round)
                val limit = if (width<420.dp) 4 else 8
                for (state in states.take(limit)) Tag(state.text("name"),state.accent(colors.highlight))
                if (states.size>limit) Tag("+"+(states.size-limit),colors.secondary)
            }
        }
    }
}

@Composable
private fun HealthBadge(health: PublicHealth, compact: Boolean = false) {
    val colors = Share.colors
    val tint = when (health.kind) {
        PublicHealthKind.Healthy -> colors.success
        PublicHealthKind.Wounded -> colors.warning
        PublicHealthKind.Critical -> colors.danger
        PublicHealthKind.Down -> lerp(colors.danger,colors.secondary,.35f)
        PublicHealthKind.Unknown -> colors.secondary
    }
    Row(Modifier.background(colors.surface,Circle).background(tint.copy(alpha=.12f),Circle)
        .border(1.dp,tint.copy(alpha=.48f),Circle)
        .padding(horizontal=if(compact) 4.dp else 10.dp, vertical=if(compact) 2.dp else 5.dp),
        horizontalArrangement=Arrangement.spacedBy(if(compact) 2.dp else 4.dp),verticalAlignment=Alignment.CenterVertically) {
        if (!compact || health.kind == PublicHealthKind.Down) {
            val icon = if (health.kind == PublicHealthKind.Down) Res.drawable.lucide_skull else Res.drawable.lucide_heart
            Icon(painterResource(icon), null, Modifier.size(if (compact) 10.dp else 14.dp), tint=tint)
        }
        val label = if (compact) health.queueLabel else health.label
        val description = if (label == health.label) Modifier else
            Modifier.clearAndSetSemantics { contentDescription = health.label }
        BasicText(label,modifier=description,
            style=MaterialTheme.typography.labelSmall.copy(color=tint,fontWeight=FontWeight.Bold,
                fontSize=if(compact) 10.sp else 11.sp,lineHeight=if(compact) 12.sp else 14.sp),
            autoSize=if(compact) TextAutoSize.StepBased(8.sp,10.sp) else null,
            maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Marker(letter: String,tint: Color,modifier: Modifier,size: Int) {
    Box(modifier.size(size.dp).background(tint,Circle),contentAlignment=Alignment.Center) {
        Text(letter.take(1),fontWeight=FontWeight.Bold,fontSize=(size*.63f).sp,lineHeight=(size*.72f).sp,
            color=if (tint.luminance()>.18f) Color.Black else Color.White)
    }
}

@Composable
private fun Tag(title: String,tint: Color) {
    Text(title,Modifier.background(Share.colors.surface,Circle).background(tint.copy(alpha=.08f),Circle)
        .border(1.dp,tint.copy(alpha=.24f),Circle).padding(10.dp,5.dp),color=tint,
        fontWeight=FontWeight.Bold,fontSize=11.sp,lineHeight=14.sp)
}

internal fun redCombatIcon(key: String) = when (key) {
    "grappled" -> Res.drawable.lucide_link
    "prone" -> Res.drawable.lucide_arrow_down
    "unconscious" -> Res.drawable.lucide_eye_off
    "fire", "fire2", "fire4", "fire6" -> Res.drawable.lucide_flame
    else -> null
}

@Composable
private fun ConditionSymbol(state: JsonObject, tint: Color,size: Dp) {
    val label = state.text("name")
    val code = state.text("code")
    val icon = if (code.startsWith("red:")) redCombatIcon(code.removePrefix("red:")) else null
    if (icon != null) {
        Icon(painterResource(icon),label,Modifier.size(size),tint=tint)
        return
    }
    DisplayGlyph(state.text("svg"),label,tint,Modifier.size(size)) {
        if (state["surprised"]==JsonPrimitive(true))
            Text("!",fontWeight=FontWeight.Bold,color=tint,fontSize=12.sp,lineHeight=13.sp)
        else Box(Modifier.size(6.dp).background(tint,Circle))
    }
}

@Composable
private fun Portrait(row: JsonObject,url: String?,tint: Color,modifier: Modifier,retired: Boolean = false,fit: Boolean = false) {
    val name = row.text("name")
    if (url != null) Artwork(url,name,modifier,character=true,fit=fit || row.text("type")=="player")
    else DisplayGlyph(row.text("avatarSvg"),name,tint,modifier.padding(8.dp)) {
        if (retired) Icon(painterResource(Res.drawable.lucide_skull),null,modifier.padding(7.dp),tint=Share.colors.muted)
        else Artwork(null,name,modifier,character=true,fit=fit)
    }
}

@Composable
private fun Retired(rows: List<JsonObject>,slots: Int,modifier: Modifier) {
    Column(modifier.padding(top=14.dp),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Kicker("Кладбище")
        for (row in rows.take(slots)) {
            val tint = row.accent(Share.colors.muted)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.End)) {
                Text(row.text("name"),Modifier.weight(1f,fill=false),fontSize=15.sp,color=Share.colors.secondary,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Portrait(row,row.portrait(true),tint,Modifier.size(48.dp),true)
                Text("×"+row["count"].number(1),Modifier.widthIn(min=36.dp),fontWeight=FontWeight.Bold)
            }
        }
        if (rows.size>slots) ShareHint("Ещё ${rows.size-slots} групп")
    }
}
