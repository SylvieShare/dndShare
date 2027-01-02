package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.maps.TileModel

internal val modelUuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

internal fun decodeMapModels(endpoint:String,entries:JsonArray):List<TileModel> {
    val seen = mutableSetOf<String>()
    return entries.map { element ->
        val raw = element.jsonObject
        val uuid = raw.text("uuid")
        if (!modelUuid.matches(uuid) || !seen.add(uuid)) throw Problem(502,"Неизвестный формат каталога моделей.")
        val normalized=JsonObject(raw+mapOf(
            "id" to JsonPrimitive(uuid),
            "definitionId" to JsonPrimitive(raw.text("definitionId").ifBlank { raw.text("id") }),
            "lightCount" to JsonPrimitive(raw["behaviour"].objectValue()["defaultLights"].arrayValue().size)
        ))
        val model = WireJson.decodeFromJsonElement<TileModel>(normalized)
        // A public display can only request geometry under its own session code.
        val allowed = "/api$endpoint/$uuid/"
        model.copy(lodUrl = model.lodUrl?.takeIf { it.startsWith(allowed) },
            renderUrl = model.renderUrl?.takeIf { it.startsWith(allowed) },
            previewUrl = model.previewUrl?.takeIf { it.startsWith(allowed) })
    }
}

private val identity=setOf("uuid","id","collection","collectionName","sourceCode","sourceName","hidden")
private val editable=setOf("code","variantCode","name","nameEn","groupName","groupNameEn","category","textureDetail",
    "tileType","hasDecor","canStand","placementPoints","wallMode","wallMask","width","height","placementOffset",
    "mountDepth","mountProfile","surfaceHeight","maxHeight","baseSize","referenceDiameter","blockers","tags","supportSlots","behaviour")

/** Preserve the wire definition ID. Map documents themselves refer to the UUID. */
internal fun modelPayload(source:JsonObject,draft:JsonObject):JsonObject {
    require(source.text("uuid").matches(modelUuid) && source.text("id").isNotBlank())
    require(identity.all { source[it]==draft[it] }) { "Коллекцию и идентификаторы модели менять нельзя." }
    require(draft["behaviour"].objectValue()["revision"]==source["behaviour"].objectValue()["revision"])
    return buildJsonObject {
        for (key in identity+editable) draft[key]?.let { put(key,it) }
        if ("variantCode" !in draft) put("variantCode","")
    }
}

class ModelCatalogue internal constructor(private val http:Transport,private val local:LocalStore,user:User?) {
    private val allowed=user?.roles?.contains("ADMIN")==true

    suspend fun list():List<JsonObject> {
        if (!allowed) throw Problem(403,"Нужны права администратора.")
        return http.get<JsonArray>("/maps/models").filterIsInstance<JsonObject>()
            .filter { it.text("uuid").matches(modelUuid) && it.text("id").isNotBlank() }
    }

    suspend fun save(source:JsonObject,draft:JsonObject):JsonObject {
        if (!allowed) throw Problem(403,"Нужны права администратора.")
        val payload=modelPayload(source,draft)
        val uuid=source.text("uuid")
        val fresh=list().singleOrNull { it.text("uuid")==uuid }
        if (fresh==null || modelPayload(fresh,fresh)!=modelPayload(source,source))
            throw Problem(409,"Эта модель уже изменилась. Сохраните свои правки отдельно и откройте модель заново.")
        val result=http.json("/maps/models/"+segment(uuid),"PUT",payload)
        if(result.text("uuid")!=uuid || result.text("id")!=source.text("id"))
            throw Problem(502,"Сервер не подтвердил идентификатор сохранённой модели.")
        local.read("maps:models:v2")?.let { local.replace("maps:models:v2",it,null) }
        return result
    }
}
