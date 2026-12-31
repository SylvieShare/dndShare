package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

data class ImpactEffectChoice(val key:String,val title:String,val condition:String)

internal fun impactEffectChoices(source:CatalogueItem,items:Map<Long,CatalogueItem>):List<ImpactEffectChoice> =
    source.data["status_effects"].arrayValue().filterIsInstance<JsonObject>().mapNotNull { link ->
        val key=link.text("key")
        if (key.isBlank() || link.text("apply_on") !in setOf("","any","impact")) return@mapNotNull null
        val id=link["effect"].referenceId()?.takeIf { it>0 } ?: return@mapNotNull null
        val title=items[id]?.name.orEmpty().ifBlank { link.text("title") }
            .ifBlank { link["effect"].objectValue().text("name") }.ifBlank { "Эффект №$id" }
        ImpactEffectChoice(key,title,link.text("condition").trim())
    }

enum class ChronicleStep { Save, Targets, Impact }

@Serializable
data class TableRoll(val target:JsonObject,val requestId:String,val plan:PreparedD20Roll)

@Serializable
data class ChroniclePending(
    val id:String, val eventId:Long,val owner:Long,val step:ChronicleStep,
    val body:JsonObject,val rolls:List<TableRoll>,
)

/** One result per target. An explicit GM decision can override only an existing roll. */
class ChronicleSaves(save:JsonObject) {
    private val rows=save["results"].arrayValue().filterIsInstance<JsonObject>().associateBy { it.text("key") }
    val halfOnSuccess=save.text("onSuccess")=="half"
    operator fun contains(key:String)=key in rows
    fun outcome(key:String,decision:String=""):String? {
        val row=rows[key] ?: return null
        return decision.ifBlank { if (row["success"]==JsonPrimitive(true)) "success" else "failure" }
    }
}

/** Persist the prepared dice and identities only. Retry reuses server d20 receipts. */
class ChronicleCommands internal constructor(
    private val http:Transport,private val local:LocalStore,private val user:User?,
    private val encounters:Encounters,private val catalogue:Catalogue,
) {
    private val queue=DocumentQueue(local,"table-requests")
    private val gate=Mutex()
    private fun root(view:SessionView)="/sessions/"+segment(view.session.uuid)
    private fun key(view:SessionView)="chronicle:"+segment(view.session.uuid)
    suspend fun pending(view:SessionView):ChroniclePending?=local.record(key(view))
    fun master(view:SessionView,event:JsonObject)=view.master && user!=null &&
        event["sessionOwnerUserId"].referenceId()==user.id && event["id"].referenceId()?.let { it>0 }==true &&
        event.text("sessionUuid").let { it.isBlank() || it==view.session.uuid }

    suspend fun scales(view:SessionView):List<JsonObject> {
        require(view.master)
        return http.json(root(view)+"/karmic-dice")["scales"].arrayValue().filterIsInstance<JsonObject>()
    }

    suspend fun targets(view:SessionView,event:JsonObject):List<JsonObject> {
        require(master(view,event))
        if (encounters.pending(view)!=null) throw Problem(409,"Сначала сохраните изменения боя.")
        return http.combatTargets(view)
    }

    suspend fun effects(event:JsonObject):List<ImpactEffectChoice> {
        val id=event["data"].objectValue()["source"].objectValue()["itemId"].referenceId() ?: return emptyList()
        val items=catalogue.sheetItems(setOf(id))
        return impactEffectChoices(items[id] ?: return emptyList(),items)
    }

    suspend fun submit(view:SessionView,event:JsonObject,step:ChronicleStep,chosen:List<JsonObject>,
                       plans:Map<String,PreparedD20Roll> = emptyMap(),effect:String="",outcome:String=""):JsonObject=gate.withLock {
        require(master(view,event))
        val data=event["data"].objectValue()
        require(data["sequence"] !is JsonObject)
        val save=data["savingThrow"].objectValue()
        val rows=ChronicleSaves(save)
        val id=requireNotNull(event["id"].referenceId())
        val actionId=Uuid.random().toString()
        val targets=chosen.associateBy { requireNotNull(sequenceTargetKey(it)) }
        require(targets.size==chosen.size && chosen.size<=50 && (step==ChronicleStep.Targets || chosen.isNotEmpty()))
        val rolls=mutableListOf<TableRoll>()
        val body=buildJsonObject {
            when (step) {
                ChronicleStep.Save -> {
                    require(save["ability"].number() in 1..6 && save["dc"].number() in 1..100)
                    for ((key,row) in targets) {
                        val plan=plans.getValue(key)
                        require(key !in rows && plan.request.kind=="saving_throw" && plan.request.ability==save["ability"].number().toLong())
                        rolls.add(TableRoll(requireNotNull(applicationTarget(row)),Uuid.random().toString(),plan))
                    }
                }
                ChronicleStep.Targets -> {
                    require(data["attackRoll"]==JsonPrimitive(true))
                    put("targets",JsonArray(chosen.map { requireNotNull(applicationTarget(it)) }))
                }
                ChronicleStep.Impact -> {
                    require(outcome in setOf("","success","failure") && (outcome.isBlank() || chosen.size==1))
                    val applied=data["impacts"].arrayValue().map { it.jsonObject.text("key") }
                    put("eventId",id)
                    put("clientActionId",actionId)
                    put("effectKey",effect)
                    put("targets",buildJsonArray {
                        for ((key,row) in targets) add(buildJsonObject {
                            require(key !in applied)
                            put("target",requireNotNull(applicationTarget(row)))
                            rows.outcome(key,outcome)?.let { put("outcome",it) }
                        })
                    })
                }
            }
        }
        val request=ChroniclePending(actionId,id,requireNotNull(user).id,step,body,rolls)
        val record=key(view)
        queue.commit(record,LocalChange(record,null,WireJson.encodeToString(request)),true,
            mapOf("encounter:"+segment(view.session.uuid) to null, "impact:"+view.session.uuid to null))
        send(view,request)
    }

    suspend fun retry(view:SessionView,expected:ChroniclePending):JsonObject=gate.withLock {
        if (pending(view)!=expected) throw Problem(409,"Хроника изменилась в другом окне.")
        send(view,expected)
    }

    private suspend fun roll(view:SessionView,row:TableRoll):JsonObject {
        val response = http.tableD20(view, row.requestId, "saving_throw", row.plan.mode,
            row.target.text("charUuid").ifBlank { null }, row.target.text("npcUid").ifBlank { null })
        val result = resolvePreparedD20(row.plan, response.dice)
        val karma = response.karma
        return buildJsonObject {
            put("target",row.target)
            put("result",diceResultData(result.copy(karmicDice=karma)))
        }
    }

    private suspend fun send(view:SessionView,request:ChroniclePending):JsonObject {
        if (!view.master || user?.id!=request.owner) throw Problem(403,"Действие доступно мастеру.")
        val raw=WireJson.encodeToString(request)
        val base=root(view)
        val eventPath=base+"/events/"+request.eventId
        val response=try {
            when(request.step) {
                ChronicleStep.Save -> {
                    val results=request.rolls.map { roll(view,it) }
                    http.json("$eventPath/saves","POST",buildJsonObject { put("results",JsonArray(results)) })
                }
                ChronicleStep.Targets -> http.json("$eventPath/attack-targets","PUT",request.body)
                ChronicleStep.Impact -> http.json("$base/impacts","POST",request.body)
            }
        } catch(e:Problem) {
            if (e.status in listOf(400,403,404,409,413,422)) queue.clearCommand(key(view),raw)
            throw e
        }
        val event=response["event"].objectValue()
        val data=event["data"].objectValue()
        val confirmed=when(request.step) {
            ChronicleStep.Save -> {
                val keys=data["savingThrow"].objectValue()["results"].arrayValue().map { it.jsonObject.text("key") }
                request.rolls.all { sequenceTargetKey(it.target) in keys }
            }
            ChronicleStep.Targets -> data["attackTargets"].arrayValue().map { sequenceTargetKey(it.objectValue()) }.toSet()==
                request.body["targets"].arrayValue().map { sequenceTargetKey(it.objectValue()) }.toSet()
            ChronicleStep.Impact -> {
                val keys=data["impacts"].arrayValue().map { it.jsonObject.text("key") }
                request.body["targets"].arrayValue().all { sequenceTargetKey(it.jsonObject["target"].objectValue()) in keys }
            }
        }
        if (event["id"].referenceId()!=request.eventId || !confirmed) throw Problem(502,"Результат ещё не подтверждён.")
        queue.clearCommand(key(view),raw)
        return event
    }
}
