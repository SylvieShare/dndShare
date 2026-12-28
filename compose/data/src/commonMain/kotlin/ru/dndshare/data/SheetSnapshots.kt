package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

fun interface PriorSheetStorage {
    suspend fun snapshots(owner:Long,id:String):PriorRecord?
}

class LocalSheetVersion internal constructor(
    internal val id:String, internal val baseline:SavedSheet, internal val stamp:String,
    internal val index:Int, val legacy:Boolean, val title:String, val document:JsonObject,
    val copyId:String?,internal val attempt:String?,
) {
    val matches=baseline.sheet.data==document
    val unconfirmed get()=attempt!=null
}

data class LocalVersions(val rows:List<LocalSheetVersion>,val warning:String?)

/** The only write here is creation of a new, private character. The old browser database,
 * the open sheet and its undo stack are never modified, even during recovery. */
class SheetSnapshots internal constructor(
    private val http:Transport, private val local:LocalStore, private val owner:Long?,
    private val characters:Characters, private val prior:PriorSheetStorage?,
) {
    private val gate=Mutex()
    private fun changed():Nothing=throw Problem(409,"Лист или снимки изменились. Откройте историю заново.")
    private fun receipt(id:String,stamp:String)="snapshot-copy:$id:$stamp"

    private suspend fun verify(id:String,expected:SavedSheet):CharacterSheet {
        if (owner==null || expected.sheet.userId!=owner || characters.masterSession!=null)
            throw Problem(403,"Снимки доступны только владельцу.")
        if (characters.synced(id)!=expected || expected.rejected || expected.draft.blocked!=null) changed()
        val remote=http.get<CharacterSheet>("/char/"+segment(id))
        if (remote.userId!=owner) throw Problem(403,"Владелец листа изменился.")
        if (remote.version!=expected.sheet.version || remote.templateName!=expected.sheet.templateName ||
            remote.sourceVersionId!=expected.sheet.sourceVersionId || remote.data!=expected.sheet.data) changed()
        return remote
    }

    private fun history(saved:SavedSheet):List<Pair<String,JsonObject>> = buildList {
        var current=saved.sheet.data
        for (step in saved.draft.undo.asReversed().take(3)) {
            // Stop at the first divergent guard. Never attribute subsequent remote values to an old version.
            current=try {
                applySheetPatches(current,historyEdit(step,current,false).patches)
            } catch (_:IllegalArgumentException) { break }
            if (current!=saved.sheet.data && none { it.second==current }) add(step.undo.id to current)
        }
    }

    suspend fun list(id:String,expected:SavedSheet):LocalVersions = gate.withLock {
        val remote=verify(id,expected)
        val rows=mutableListOf<LocalSheetVersion>()
        var warning:String?=null
        suspend fun append(stamp:String,index:Int,legacy:Boolean,title:String,data:JsonObject) {
            val state=local.read(receipt(id,stamp))
            rows+=LocalSheetVersion(id,expected,stamp,index,legacy,title,data,
                state?.takeIf { it.startsWith("created:") }?.substringAfter(':'),
                state?.takeIf { it.startsWith("sending:") })
        }
        for ((i,pair) in history(expected).withIndex()) {
            append("undo:${remote.version}:${pair.first}",i,false,listOf("До последней правки","Две правки назад","Три правки назад")[i],pair.second)
        }
        if (prior!=null) try {
            val record=prior.snapshots(remote.userId,id)
            if (record!=null) {
                val originals=WireJson.parseToJsonElement(record.value).jsonArray
                require(originals.size<=3)
                for ((i,raw) in originals.asReversed().withIndex()) {
                    val data=raw as? JsonObject
                    if (data==null || !matchesTemplate(data,remote.templateName)) {
                        warning="Один из снимков прежнего сайта не подходит для этого листа."
                        continue
                    }
                    val label=listOf("Последний","Предыдущий","Самый ранний")[i]
                    append("vue:${record.fingerprint}:$i",i,true,label,data)
                }
            }
        } catch (failure:Exception) {
            failure.explanation()
            warning="Не удалось прочитать снимки прежнего сайта. Исходные данные сохранены."
        }
        if (characters.synced(id)!=expected) changed()
        LocalVersions(rows,warning)
    }

    suspend fun copy(version:LocalSheetVersion,retryConfirmed:Boolean=false):String = gate.withLock {
        val id=version.id
        require(!version.matches)
        if (version.copyId!=null || version.unconfirmed && !retryConfirmed)
            throw Problem(409,"Проверьте список персонажей перед повторной отправкой.")
        val base=verify(id,version.baseline)
        if ((base.sourceVersionId ?: 0)<=0) throw Problem(409,"У листа нет редакции.")
        if (version.legacy) {
            val record=prior?.snapshots(base.userId,id) ?: changed()
            if ("vue:${record.fingerprint}:${version.index}"!=version.stamp ||
                WireJson.parseToJsonElement(record.value).jsonArray.asReversed().getOrNull(version.index)!=version.document)
                changed()
        } else {
            val pair=history(version.baseline).getOrNull(version.index) ?: changed()
            if (version.document!=pair.second || version.stamp!="undo:${base.version}:${pair.first}") changed()
        }
        val next=copyDocument(base,version.document)
        val key=receipt(id,version.stamp)
        val sending=version.attempt ?: ("sending:"+Uuid.random().toString())
        val sheet=WireJson.encodeToString(version.baseline)
        // Keep the same request id across restarts and lost replies. Never fall back to public creation.
        if (!local.replacePair(LocalChange(key,version.attempt,sending),LocalChange("sheet:$id",sheet,sheet),sheetConditions(id)))
            throw Problem(409,"Копия уже запрошена или лист изменился. Обновите список.")
        try {
            val result=http.json("/char/"+segment(id)+"/snapshot-copy","POST",buildJsonObject {
                put("baseVersion",base.version)
                put("clientActionId",sending.removePrefix("sending:"))
                put("data",next)
            })
            val created=segment(result.text("uuid"))
            local.commit(key,sending,"created:"+created)
            created
        } catch (problem:Problem) {
            if (problem.status in setOf(400,403,404,409,413,422)) {
                local.replace(key,sending,version.attempt)
                throw problem
            }
            throw Problem(problem.status,"Не удалось подтвердить создание копии. Проверьте список персонажей.")
        }
    }
}

private fun matchesTemplate(data:JsonObject,template:String):Boolean {
    val values=data["values"] as? JsonObject ?: return false
    return when (template) {
        "DND5" -> "char_name" !in values && "identity" !in values && data.text("system")!="cyberpunk-red" &&
            listOf("name","stats","hp","classes").any { it in values }
        "VTM20" -> "char_name" in values
        "CYBERPUNK_RED" -> data.text("system")=="cyberpunk-red" && values["identity"] is JsonObject
        else -> false
    }
}

private fun copyDocument(base:CharacterSheet,data:JsonObject):JsonObject {
    require(matchesTemplate(data,base.templateName))
    val values=data.getValue("values").jsonObject
    val name=base.copy(data=data).name.take(100)+" · снимок"
    val updated=when (base.templateName) {
        "CYBERPUNK_RED" -> "identity" to JsonObject(values.getValue("identity").jsonObject+("handle" to JsonPrimitive(name)))
        "VTM20" -> "char_name" to JsonPrimitive(name)
        else -> "name" to JsonPrimitive(name)
    }
    return JsonObject(data+("values" to JsonObject(values+updated)))
}
