package ru.dndshare.preview.sessions

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*
import kotlin.math.*

// Equal JSON still represents a fresh authorization to refresh combat.
// The encounter can advance without changing the presentation revision.
private class DisplayPermit(val timing:TimerSnapshot) { val state get()=timing.doc }

/** Only consume the server's public projection. Blackout disposes all media immediately. */
@Composable
internal fun PlayerDisplay(code: String, audio: @Composable (String, Int) -> Unit) {
    val repo = LocalSpace.current.sessions
    val nav = LocalNav.current
    // The presentation alone grants visibility. Never retain a material
    // through a failed policy read or wait for a combat request to hide it.
    // Never carry a grant across a return from background, even if the hidden frame was skipped.
    val policy = rememberRequest(repo,code,LocalForegroundStart.current,retainOnFailure=false) { DisplayPermit(readTimers { repo.publicDisplay(code) }) }
    var audioRevision by remember(repo,code) { mutableIntStateOf(0) }
    ScreenUpdates(code,ScreenChannel.Players,policy,3000L) { audioRevision++ }
    val permit = policy.value
    val state = permit?.state
    val visible = state?.get("visible") == JsonPrimitive(true)
    val mode = state?.text("mode")
    val combat = if (visible && mode == "combat") playerTurn(repo,code,requireNotNull(permit)) else null
    val encounter = combat?.value
    val failed = policy.failure != null || combat?.failure != null
    if (state == null || !visible || combat != null && encounter == null) {
        Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment = Alignment.Center) {
            if (failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ShareHeading("Связь с экраном потеряна")
                    ShareTextButton(policy::retry) { Text("Подключиться снова") }
                    ShareTextButton(nav::back) { Text("Назад") }
                }
            } else if (state == null || visible) ShareSpinner(Modifier.size(24.dp))
        }
        return
    }
    val material = state["material"].objectValue()
    val video = mode=="material" && material.text("kind")=="video"
    val scale = state["displayScale"].number(100).coerceIn(75,125)/100f
    val timing=requireNotNull(permit).timing
    val timers=timing.broadcast
    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        // Appearance settings change the session revision without replacing the displayed material.
        key(mode,material["id"],material["kind"],material["assetUrl"],material["content"],material["noteStyle"]) {
            val fade = state.text("transition")=="fade"
            val opacity = remember { Animatable(if (fade) 0f else 1f) }
            LaunchedEffect(Unit) { if (fade) opacity.animateTo(1f,tween(480)) }
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha=opacity.value
                scaleX=.985f+.015f*opacity.value
                scaleY=scaleX
            }) {
                when (mode) {
                    "combat" -> PublicCombat(state,encounter ?: JsonObject(emptyMap()),scale)
                    "material" -> PresentationMaterial(material,scale,if (timers.isEmpty()) 0.dp else 72.dp,state["broadcastMusic"]==JsonPrimitive(true))
                    else -> Column(Modifier.fillMaxSize().background(Share.colors.background).padding(24.dp,64.dp)) {
                        Kicker("Экран показа")
                        Display(state.text("sessionName").ifBlank { "Экран игроков" },36f*scale)
                    }
                }
            }
        }
        if (!video) Weather(state.text("effect"))
        if (combat?.failure != null) {
            ShareTextButton(policy::retry,Modifier.align(Alignment.TopCenter).background(Color.Black.copy(alpha=.85f))) {
                Text("Связь прервана · Обновить")
            }
        }
        if (state["broadcastMusic"]==JsonPrimitive(true))
            Column(Modifier.align(Alignment.TopStart).padding(end=52.dp).background(Share.colors.header.copy(alpha=.92f),MaterialTheme.shapes.medium)) {
                audio(code,audioRevision)
            }
        ShareIconButton(nav::back,Modifier.align(Alignment.TopEnd).background(Color.Black.copy(alpha=.34f),MaterialTheme.shapes.medium)) {
            Icon(painterResource(Res.drawable.lucide_arrow_left),"Закрыть экран",tint=Color.White)
        }
        if (timers.isNotEmpty()) BroadcastTimers(timing,timers,Modifier.align(Alignment.BottomCenter))
    }
}

// Scoped to one uninterrupted visible combat. Dropping this composition
// cancels the reader and discards the turn even if the network replies late.
@Composable
private fun playerTurn(repo: Sessions, code: String, permit: DisplayPermit): Request<JsonObject> {
    val turn = rememberRequest(repo,code) { repo.display(code) }
    var requested by remember(turn) { mutableStateOf(permit) }
    LaunchedEffect(turn,permit) {
        if (requested !== permit) {
            // Coalesce refreshes without starving a slower turn request.
            snapshotFlow { turn.loading }.first { !it }
            requested = permit
            turn.retry()
        }
    }
    return turn
}

@Composable
internal fun PresentationMaterial(material: JsonObject,scale: Float,bottom: Dp,audio: Boolean) {
    val media = LocalMedia.current
    val src = material.text("assetUrl")
    val name = material.text("name")
    when (val kind = material.text("kind")) {
        "note","text" -> {
            val note = if (kind=="note") material.text("noteStyle") else ""
            val (paper,ink) = when (note) {
                "parchment" -> Color(0xffd8c394) to Color(0xff382b1d)
                "letter" -> Color(0xffeee7d7) to Color(0xff2c2924)
                "dossier" -> Color(0xffc9c2ad) to Color(0xff24251f)
                "arcane" -> Color(0xff100e18) to Color(0xffded4ff)
                else -> Share.colors.background to Share.colors.text
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(paper).drawBehind {
                if (note=="arcane") drawRect(Brush.radialGradient(listOf(Color(0xff352852),paper),
                    center=Offset(size.width*.5f,size.height*.2f),radius=size.maxDimension*.72f))
            },contentAlignment=Alignment.Center) {
                val pad = minOf(maxWidth,maxHeight)*.06f
                val width = if (note.isNotBlank()) Modifier.widthIn(max=1200.dp) else Modifier
                val value = material.text("content").ifBlank { name }
                val top = if (audio || value.length>=20) maxOf(54.dp,pad) else pad
                FittedNote(value,(maxWidth.value*.024f).coerceIn(24f,46f)*scale,ink,
                    width.fillMaxSize().padding(start=pad,end=pad,top=top,bottom=maxOf(pad,bottom)))
            }
        }
        "image","map" -> {
            val link = presentationAsset(src)
            if (link==null) { ShareHint("Изображение недоступно.");return }
            val request = rememberRequest(link,media) { media.image(link).decodeToImageBitmap() }
            Loaded(request) { bitmap ->
                Image(bitmap,name,Modifier.fillMaxSize().padding(bottom=bottom),contentScale=ContentScale.Fit)
            }
        }
        "video" -> MaterialVideo(src,Modifier.fillMaxSize().padding(top=52.dp,bottom=bottom))
        else -> ShareHint("Материал недоступен.")
    }
}

@Composable
internal fun MaterialVideo(src:String,modifier:Modifier) {
    val link = presentationAsset(src)
    var failed by remember(link) { mutableStateOf(false) }
    if (link!=null && !failed) PlayerVideo(link,modifier) { failed=true }
    else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            ShareHint("Не удалось воспроизвести видео.")
            if (link!=null) ShareTextButton({ failed=false }) { Text("Повторить") }
        }
    }
}

@Composable
private fun FittedNote(value: String,maximum: Float,ink: Color,modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val bounds = constraints.copy(minWidth=0,minHeight=0)
        val base = MaterialTheme.typography.displayLarge.copy(color=ink,fontWeight=FontWeight.Normal)
        fun style(size: Float) = base.copy(fontSize=size.sp,lineHeight=(size*1.62f).sp)
        val size = remember(measurer,bounds,value,base,maximum) {
            var low=12f
            var high=maximum
            repeat(8) {
                val mid=(low+high)*.5f
                if (measurer.measure(value,style(mid),constraints=bounds).hasVisualOverflow) high=mid else low=mid
            }
            low
        }
        Text(value,Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),style=style(size))
    }
}

internal fun timerLeft(row: JsonObject,server: Long?,elapsed: Long): Long {
    if (row["completed"]==JsonPrimitive(true)) return 0
    val remaining = row.text("remainingMs").toLongOrNull()?.coerceIn(0L,604800000L) ?: 0L
    if (row["paused"]==JsonPrimitive(true)) return remaining
    val end = row.text("endsAt").toLongOrNull()
    // A timer cannot start before the database accepted its last change.
    val changed=row.text("changedAt").toLongOrNull() ?: 0L
    val initial = if (end!=null && server!=null && end>0 && server>0)
        (end-maxOf(server,changed)).coerceIn(0L,604800000L) else remaining
    return (initial-elapsed.coerceAtLeast(0)).coerceAtLeast(0)
}

internal fun timerCaption(ms: Long): String {
    val seconds = (ms.coerceIn(0,604800000)+999)/1000
    val hours = seconds/3600
    val minutes = (seconds/60%60).toString().padStart(2,'0')
    return (if(hours>0) hours.toString().padStart(2,'0') + ":" + minutes else minutes) + ":" + (seconds%60).toString().padStart(2,'0')
}

@Composable
private fun BroadcastTimers(snapshot:TimerSnapshot,rows: List<JsonObject>,modifier: Modifier) {
    val elapsed=timerElapsed(snapshot)
    val server=snapshot.server
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(10.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for (row in rows) {
            val left = timerLeft(row,server,elapsed)
            val duration = row.text("durationMs").toLongOrNull()?.coerceAtLeast(1L) ?: 1L
            val complete = left==0L
            val color = if (complete) Share.colors.danger else Share.colors.highlight
            Column(Modifier.width(256.dp).clip(MaterialTheme.shapes.medium).background(Share.colors.popup)) {
                Row(Modifier.fillMaxWidth().padding(12.dp,10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(row.text("description"),Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(timerCaption(left),color=color,fontSize=21.sp,fontWeight=FontWeight.Bold)
                }
                LinearProgressIndicator({ (1f-left.toFloat()/duration).coerceIn(0f,1f) },
                    Modifier.fillMaxWidth().height(3.dp),color=color)
            }
        }
    }
}
