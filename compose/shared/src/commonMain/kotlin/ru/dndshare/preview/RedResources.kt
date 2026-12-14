package ru.dndshare.preview

import kotlinx.serialization.json.jsonObject
import ru.dndshare.client.model.WireJson
import ru.dndshare.client.red.RedCore
import ru.dndshare.resources.Res

internal suspend fun redCore() = RedCore(WireJson.parseToJsonElement(Res.readBytes("files/red.json").decodeToString()).jsonObject)
