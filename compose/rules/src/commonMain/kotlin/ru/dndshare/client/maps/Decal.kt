package ru.dndshare.client.maps

import kotlinx.serialization.json.*
import kotlin.math.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class DecalImage(val name:String,val url:String,val category:String,val aspect:Float=1f)
val builtinDecals = listOf(
    Triple("blood-splash","Брызги крови","traces"),Triple("blood-pool","Лужа крови","traces"),
    Triple("mud","Грязь","traces"),Triple("rune","Руна","graffiti"),
    Triple("arrow","Стрелка","graffiti"),Triple("wanted","Разыскивается","posters"),
).map { (id,name,category) -> DecalImage(name,"/images/maps/decals/$id.svg",category) }

private val decalRoute=Regex("/api/map-decal-images/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
private val decalTint=Regex("#[0-9a-fA-F]{6}")
fun allowedDecal(url:String)=builtinDecals.any { it.url==url } || decalRoute.matches(url)

fun decalImage(row:JsonObject):DecalImage? {
    val width=row["pixelWidth"].number()
    val height=row["pixelHeight"].number()
    val url=row.text("imageUrl")
    if (width !in 1..2048 || height !in 1..2048 || !decalRoute.matches(url) || url.substringAfterLast('/')!=row.text("id"))
        return null
    return DecalImage(row.text("name"),url,"custom",width.toFloat()/height)
}

/** A transform from owner model space to board space, including rotation, mirroring and uniform scale. */
class OwnerFrame(project:(Vertex)->Vertex) {
    private val origin=project(Vertex(0f,0f,0f))
    private val x=project(Vertex(1f,0f,0f))-origin
    private val y=project(Vertex(0f,1f,0f))-origin
    private val z=project(Vertex(0f,0f,1f))-origin
    val scale=sqrt(x.dot(x))
    init { require(scale>.0001f) }
    fun world(point:Vertex)=origin+x*point.x+y*point.y+z*point.z
    fun vector(n:Vertex)=(x*n.x+y*n.y+z*n.z).unit()
    fun local(world:Vertex):Vertex {
        val delta=world-origin
        return Vertex(delta.dot(x)/x.dot(x),delta.dot(y)/y.dot(y),delta.dot(z)/z.dot(z))
    }
    fun localNormal(n:Vertex)=Vertex(n.dot(x),n.dot(y),n.dot(z)).unit()
}

data class DecalAnchor(val kind:String,val id:String)
data class DecalHit(val anchor:DecalAnchor,val position:Vertex,val normal:Vertex)
data class Decal(
    val id:String, val name:String,val imageUrl:String,val category:String,val hit:DecalHit,
    val width:Float,val height:Float,val depth:Float=.15f,val rotation:Float=0f,val opacity:Float=1f,val color:String="#ffffff",
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")) && name.length<=100 && allowedDecal(imageUrl))
        require(category in setOf("traces","graffiti","posters","custom"))
        require(hit.anchor.kind in setOf("tile","object") && hit.anchor.id.isNotBlank())
        val p=hit.position
        require(p.x in -256f..256f && p.y in -256f..256f && p.z in -256f..256f)
        val n=hit.normal
        require(n.x in -1f..1f && n.y in -1f..1f && n.z in -1f..1f && abs(n.dot(n)-1f)<=.01f)
        require(width in .02f..16f && height in .02f..16f && depth in .01f..2f)
        require(rotation in -360f..360f && opacity in 0f..1f && decalTint.matches(color))
    }

    /** Decals use local [x, elevation, z], unlike map camera wire vectors. */
    fun json()=buildJsonObject {
        fun vector(v:Vertex)=buildJsonArray { add(v.x);add(v.y);add(v.z) }
        put("id",id);put("name",name);put("category",category);put("imageUrl",imageUrl)
        put("anchor",buildJsonObject { put("kind",hit.anchor.kind);put("id",hit.anchor.id) })
        put("position",vector(hit.position));put("normal",vector(hit.normal))
        put("width",width);put("height",height);put("depth",depth);put("rotation",rotation)
        put("opacity",opacity);put("color",color)
    }

    companion object {
        fun create(image:DecalImage,hit:DecalHit)=Decal(Uuid.random().toString(),image.name,image.url,image.category,
            hit,1f,(1f/image.aspect).coerceIn(.02f,16f))

        fun read(row:JsonObject):Decal? = runCatching {
            fun vector(key:String):Vertex {
                val v=row[key].arrayValue()
                require(v.size==3)
                return Vertex(v[0].jsonPrimitive.float,v[1].jsonPrimitive.float,v[2].jsonPrimitive.float)
            }
            val ref=row["anchor"].objectValue()
            val hit=DecalHit(DecalAnchor(ref.text("kind"),ref.text("id")),vector("position"),vector("normal"))
            Decal(row.text("id"),row.text("name"),row.text("imageUrl"),row.text("category"),hit,
                row.decimal("width"),row.decimal("height"),row.decimal("depth"),row.decimal("rotation"),
                row.decimal("opacity"),row.text("color"))
        }.getOrNull()
    }
}

fun JsonObject.saveDecal(decal:Decal,replacing:Boolean=false):SheetPatch {
    require(text("kind")=="tiles")
    val owner=decal.hit.anchor
    val key=if(owner.kind=="tile") "tiles" else "objects"
    require(rows(key).any { it.text("id")==owner.id && it.text("modelId").isNotBlank() }) {
        "Поверхность больше недоступна."
    }
    val all=rows("decals")
    require((if (replacing) all.any { it.text("id")==decal.id } else all.size<512 && all.none { it.text("id")==decal.id })) {
        "Состав декалей изменился или достигнут предел в 512 изображений."
    }
    val path=sheetPath("document","decals")
    if (this["decals"] !is JsonArray) return SheetPatch(path=path,value=JsonArray(listOf(decal.json())))
    val address=path+sheetSelector("id",JsonPrimitive(decal.id))
    val updated=if (replacing) JsonObject(all.first { it.text("id")==decal.id } + decal.json()) else decal.json()
    return SheetPatch(if (replacing) "set" else "insert",address,updated)
}

fun JsonObject.deleteDecal(id:String):SheetPatch {
    val all=rows("decals")
    require(all.any { it.text("id")==id })
    val path=sheetPath("document","decals")
    return SheetPatch("remove",if (all.size==1) path else path+sheetSelector("id",JsonPrimitive(id)))
}

/** Preserve the grab offset along the original relief when the pointer crosses a parallel face. */
fun Decal.dragTo(grab:DecalHit,next:DecalHit):Decal? {
    if (grab.anchor!=hit.anchor) return null
    if (next.anchor!=hit.anchor || next.normal.dot(hit.normal)<.98f) return copy(hit=next)
    val motion=next.position-grab.position
    val change=motion-hit.normal*motion.dot(hit.normal)
    return runCatching { copy(hit=hit.copy(position=hit.position+change)) }.getOrNull()
}
