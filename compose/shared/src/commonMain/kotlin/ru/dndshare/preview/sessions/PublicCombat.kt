package ru.dndshare.preview.sessions

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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

internal fun publicHealth(row: JsonObject,settings: JsonObject): String? {
    if (settings["showHealth"]!=JsonPrimitive(true)) return null
    val health = row["health"].objectValue()
    if (health.isEmpty()) return null
    if (settings.text("healthDisplay")=="numbers") {
        val current = health.text("current")
        val maximum = health.text("maximum")
        if (current.toDoubleOrNull()?.isFinite()==true && maximum.toDoubleOrNull()?.isFinite()==true)
            return "$current / $maximum HP"
    }
    return health.text("label").ifBlank { null }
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
        val compact = maxWidth<620.dp
        val pad = (maxWidth*.03f).coerceIn(12.dp,30.dp)
        val card = minOf(maxWidth*(if (compact) .24f else .113f),maxHeight*.12f).coerceIn(84.dp,150.dp)*scale
        val actorWidth = if (compact) maxWidth-pad*2 else minOf(maxWidth*.46f,maxHeight*.70f).coerceAtLeast(290.dp)
        val actorHeight = actorWidth*.75f
        val round = doc["round"].number()
        val availableHeight = maxHeight
        val targetTop = maxHeight*.66f-actorHeight*.33f
        val shift = if (settings["broadcastMusic"]==JsonPrimitive(true)) 48.dp else 0.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=pad,end=pad,top=pad+shift)) {
            Kicker("Дальше ходят")
            Display("Очередь",(if(compact) 22f else 28f)*scale)
            Spacer(Modifier.height(9.dp))
            key(turns.current?.text("uid")) {
                LazyRow(Modifier.fillMaxWidth().height(card),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(turns.next) { row -> NextTurn(row,settings,card) }
                    if (turns.next.isEmpty()) item { ShareHint("Нет других участников.") }
                }
            }
            Spacer(Modifier.height(card*.28f))
            TimeLine()
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                Text("Раунд  $round",Modifier.background(colors.raised,Circle).padding(14.dp,8.dp),
                    fontWeight=FontWeight.Bold,fontSize=13.sp)
                Spacer(Modifier.width(10.dp))
                Text(turns.next.size.toString()+" в очереди",color=colors.secondary,fontSize=11.sp)
            }
            val used = pad+shift+card*1.28f+119.dp
            Spacer(Modifier.height((targetTop-used).coerceIn(12.dp,(availableHeight-actorHeight-used-28.dp).coerceAtLeast(12.dp))))
            if (turns.current!=null) ActiveTurn(turns.current,settings,round,actorWidth,scale)
            else Display("Нет доступного хода",28f*scale)
            if (compact && turns.retired.isNotEmpty()) Retired(turns.retired,Modifier.fillMaxWidth())
        }
        if (!compact && turns.retired.isNotEmpty()) Retired(turns.retired,
            Modifier.align(Alignment.BottomEnd).width(maxWidth*.4f).padding(end=pad,bottom=pad*.5f))
    }
}

private val Circle = RoundedCornerShape(50)

@Composable
private fun NextTurn(row: JsonObject,settings: JsonObject,size: Dp) {
    val tint = row.accent(Share.colors.highlight)
    val style = RoundedCornerShape(size*.16f)
    val name = row.text("name")
    val avatar = row.portrait(false)
    val health = publicHealth(row,settings)
    Box(Modifier.size(size).clip(style).background(Share.colors.surface)
        .background(Brush.linearGradient(listOf(tint.copy(alpha=.18f),Color.Transparent)))
        .border(1.dp,tint.copy(alpha=.35f),style)) {
        if (avatar!=null) Artwork(avatar,name,Modifier.fillMaxSize())
        else Text(name.take(1),Modifier.align(Alignment.Center).offset(y=-(size*.12f)),
            fontSize=(size.value*.16f).sp,color=Share.colors.highlight,fontWeight=FontWeight.Bold)
        if (row.text("markerLetter").isNotEmpty()) Text(row.text("markerLetter"),Modifier.align(Alignment.TopEnd).padding(8.dp))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=if (avatar==null) .09f else .9f))))
            .padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(name,fontSize=11.sp,lineHeight=14.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            if (health!=null) Text(health,Modifier.background(Share.colors.raised,Circle).padding(6.dp,2.dp),
                fontSize=10.sp,lineHeight=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if (row["states"].arrayValue().isNotEmpty()) Text(row["states"].arrayValue().size.toString(),
            Modifier.align(Alignment.TopStart).padding(5.dp).background(Share.colors.accent,Circle).padding(5.dp,1.dp))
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
private fun ActiveTurn(row: JsonObject,settings: JsonObject,round: Int,width: Dp,scale: Float) {
    val accent = row.accent(Share.colors.highlight)
    val colors = Share.colors
    val style = RoundedCornerShape(width*.045f)
    val image = row.portrait(true)
    Box(Modifier.width(width).heightIn(min=width*.75f).shadow(22.dp,style,ambientColor=accent,spotColor=accent)
        .clip(style).background(Brush.radialGradient(listOf(lerp(colors.surface,accent,.19f),colors.surface)))
        .border(1.dp,accent.copy(alpha=.55f),style),contentAlignment=Alignment.BottomStart) {
        if (image!=null) Artwork(image,row.text("name"),Modifier.matchParentSize())
        else Icon(painterResource(Res.drawable.lucide_user_round),null,Modifier.align(Alignment.Center)
            .size(width*.70f),tint=accent.copy(alpha=.88f))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Transparent,.47f to Color.Transparent,
            .80f to Color.Black.copy(alpha=.60f),1f to Color.Black.copy(alpha=.80f))))
        Column(Modifier.fillMaxWidth().padding(width*.05f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Kicker("Сейчас ходит")
            Display(row.text("name"),(width.value*.071f).coerceIn(26f,54f)*scale)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                publicHealth(row,settings)?.let { Tag(it,colors.text) }
                for (state in row["states"].arrayValue().filterIsInstance<JsonObject>())
                    Tag(state.text("name"),state.accent(colors.highlight))
                if (round==0 && row["surprised"]==JsonPrimitive(true)) Tag("Врасплох",colors.warning)
            }
        }
    }
}

@Composable
private fun Tag(title: String,tint: Color) {
    Text(title,Modifier.background(Share.colors.surface,Circle).background(tint.copy(alpha=.08f),Circle)
        .border(1.dp,tint.copy(alpha=.24f),Circle).padding(10.dp,5.dp),color=tint,
        fontWeight=FontWeight.Bold,fontSize=11.sp,lineHeight=14.sp)
}

@Composable
private fun Retired(rows: List<JsonObject>,modifier: Modifier) {
    Column(modifier.padding(top=16.dp),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Kicker("Кладбище")
        LazyRow(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            items(rows) { row ->
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(row.text("name"),fontSize=12.sp,color=Share.colors.secondary)
                    Icon(painterResource(Res.drawable.lucide_x),null,Modifier.size(28.dp),tint=Share.colors.muted)
                    Text("× " + row["count"].number(1),fontWeight=FontWeight.Bold)
                }
            }
        }
    }
}
