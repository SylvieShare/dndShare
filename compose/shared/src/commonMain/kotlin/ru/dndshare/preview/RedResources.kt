package ru.dndshare.preview

import kotlinx.serialization.json.jsonObject
import ru.dndshare.client.model.*
import ru.dndshare.client.red.RedCore
import ru.dndshare.resources.Res

internal suspend fun redCore() = RedCore(WireJson.parseToJsonElement(Res.readBytes("files/red.json").decodeToString()).jsonObject)

/** Match the same public dictionary entries in creation and on a saved sheet. */
internal fun redWords(typeId:Long?,values:Map<String,List<Suggest>>):Map<String,Suggest> =
    if (typeId==null) emptyMap() else values[typeId.toString()].orEmpty()
        .filter { it.userId==null && !it.code.isNullOrBlank() }.associateBy { it.code.orEmpty() }
