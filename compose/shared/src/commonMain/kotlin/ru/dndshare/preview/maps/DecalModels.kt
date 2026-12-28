package ru.dndshare.preview.maps

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.Res

internal class DecalAssets {
    val textures=mutableStateMapOf<String,TexturePixels>()
    var missing by mutableStateOf(false)
}

internal class DecalTool {
    var palette by mutableStateOf(false)
    var selected by mutableStateOf<DecalImage?>(null)
    var editing by mutableStateOf<Decal?>(null)
    var copying by mutableStateOf<Decal?>(null)
    var moving by mutableStateOf<Decal?>(null)
    var drag by mutableStateOf<Decal?>(null)
    var cancelDrag by mutableIntStateOf(0)
    var rotation by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    val placing get()=selected!=null || moving!=null || copying!=null
    fun cancel() {
        selected=null; moving=null; copying=null; error=null
        rotation=0;drag=null;cancelDrag++
    }
    fun hit(view:RenderedScene?,pos:androidx.compose.ui.geometry.Offset,camera:MapCamera,scene:Scene,rows:List<Decal>,
            ready:Boolean,write:(Decal,Boolean)->Unit):Boolean {
        if (view==null) return false
        if (!placing) {
            val x=(pos.x*view.frame.width/camera.viewWidth).toInt()
            val y=(pos.y*view.frame.height/camera.viewHeight).toInt()
            val index=view.frame.decalAt(x,y) ?: return false
            val decal=rows.getOrNull(index) ?: return false
            if (ready) editing=decal
            return true
        }
        if (!ready) return true
        val point=view.surface(pos,camera,scene)
        if (point==null) {
            error="Выберите поверхность загруженной модели."
            return true
        }
        val old=moving
        val result=runCatching {
            old?.copy(hit=point) ?: copying?.copy(id=kotlin.uuid.Uuid.random().toString(),hit=point) ?: Decal.create(requireNotNull(selected),point)
        }.getOrNull()
        if (result==null) {
            error="Не удалось разместить декаль в этой точке."
            return true
        }
        try {
            val adjusted=if (rotation==0) result else result.copy(rotation=(result.rotation+rotation)%360)
            write(adjusted,old!=null)
            cancel()
        } catch (_: IllegalArgumentException) {
            error="Карта изменилась. Выберите поверхность заново."
        }
        return true
    }
}

internal suspend fun decalBytes(url:String,media:Media):ByteArray {
    require(allowedDecal(url))
    return if (url.startsWith("/api/")) media.image(url)
    else Res.readBytes("files/decals/"+url.substringAfterLast('/').removeSuffix(".svg")+".png")
}

/** Keep only active textures. Visibility filtering is applied before loading any public image. */
@Composable
internal fun decalAssets(images:List<String>,public:Boolean):DecalAssets {
    val media=LocalMedia.current
    val space=LocalSpace.current
    val state=remember(space,public) { DecalAssets() }
    LaunchedEffect(images,media,state) {
        loadDecalAssets(images,media,state)
    }
    return state
}

internal suspend fun loadDecalAssets(images:List<String>,media:Media,state:DecalAssets) {
    state.missing=false
    val active=images.toSet()
    state.textures.keys.toList().filterNot { it in active }.forEach { state.textures.remove(it) }
    var budget=4*1024*1024-state.textures.values.sumOf { it.argb.size }
    var remaining=32*1024*1024
    for (url in active) {
        if (url in state.textures) continue
        if (remaining<=0 || budget<=0) { state.missing=true;break }
        val decoded=try {
            withContext(Dispatchers.Default) {
                val bytes=decalBytes(url,media)
                remaining-=bytes.size
                if (bytes.size>8*1024*1024 || bytes.size<24) return@withContext null
                val mime=if (bytes.first()==(-119).toByte()) "image/png" else "image/webp"
                decodeMaterial(EmbeddedTexture(bytes,mime),media,budget)
            }
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { null }
        if (decoded==null) state.missing=true else {
            state.textures[url]=decoded
            budget-=decoded.argb.size
        }
        yield()
    }
}

internal fun decalLayers(scene:Scene,rows:List<Decal>,images:Map<String,TexturePixels>):Map<Int,PaintedOwner> {
    if (rows.isEmpty()) return emptyMap()
    val owners=rows.withIndex().groupBy { it.value.hit.anchor }
    return buildMap {
        for ((key,piece) in scene.pieces.withIndex()) {
            val model=piece.frame ?: continue
            if (piece.mesh==null) continue
            val entries=owners[piece.anchor] ?: continue
            val layers=entries.mapNotNull { (i,d) ->
                images[d.imageUrl]?.let { DecalLayer(i,model,d,it) }
            }
            if (layers.isNotEmpty()) put(key,PaintedOwner(layers,piece.normals,scene.sun))
        }
    }
}
