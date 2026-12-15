package ru.dndshare.data

import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

@Serializable
@ConsistentCopyVisibility
data class PendingSequence internal constructor(
    val eventId:Long,val step:SequenceStep,val body:JsonObject,val revision:Int,val author:Long,val owner:Long,
)

fun sequenceTargetKey(row:JsonObject):String? {
    val id=applicationTarget(row) ?: return null
    return if (id.text("kind")=="npc") "npc:"+id.text("encounterId")+":"+id.text("npcUid")
        else "char:"+id.text("charUuid")
}

class SequenceCommands internal constructor(
    private val http:Transport,private val local:LocalStore,private val user:User?,private val encounters:Encounters,
) {
    private val gate=Mutex()
    private val queue=DocumentQueue(local,"table-requests")
    private fun root(view:SessionView)="/sessions/"+segment(view.session.uuid)
    private fun key(view:SessionView)="sequence:"+segment(view.session.uuid)
    suspend fun pending(view:SessionView):PendingSequence?=local.record(key(view))

    fun master(view:SessionView,cast:SpellSequence)=view.master && user!=null &&
        user.id==cast.event["sessionOwnerUserId"].referenceId()
    fun author(cast:SpellSequence)=user!=null && user.id==cast.event["authorUserId"].referenceId()

    private suspend fun savedBattle(view:SessionView) {
        if (encounters.pending(view)!=null) throw Problem(409,"Подтвердите изменения боя перед выбором цели.")
    }

    suspend fun targets(view:SessionView,cast:SpellSequence):List<JsonObject> {
        require(master(view,cast) && cast.can(SequenceStep.Target))
        savedBattle(view)
        return http.json(root(view)+"/save-targets")["targets"].arrayValue().filterIsInstance<JsonObject>()
            .filter { sequenceTargetKey(it)!=null }.distinctBy(::sequenceTargetKey)
    }

    suspend fun submit(
        view:SessionView,cast:SpellSequence,step:SequenceStep,target:JsonObject?=null,
        mode:String="normal",critical:Boolean=false,type:Long?=null,index:Int?=null,
    ):SpellSequence=gate.withLock {
        require(master(view,cast) || (step==SequenceStep.Choose && author(cast)))
        require(cast.can(step,index))
        if (pending(view)!=null) throw Problem(409,"Подтвердите предыдущий шаг в хронике.")
        if (step==SequenceStep.Target || step==SequenceStep.Apply) savedBattle(view)
        val body=buildJsonObject {
            put("clientActionId",Uuid.random().toString())
            if (step==SequenceStep.Apply) {
                val hit=cast.hits[requireNotNull(index)]
                val victim=hit["target"].objectValue()
                val identity=requireNotNull(applicationTarget(victim))
                require(sequenceTargetKey(victim)==victim.text("key"))
                put("eventId",cast.id)
                put("sequenceIndex",index)
                put("targets",buildJsonArray { add(buildJsonObject { put("target",identity) }) })
            } else {
                put("revision",cast.revision)
                put("action",step.action)
                when(step) {
                    SequenceStep.Target -> {
                        val row=requireNotNull(target)
                        require(mode in setOf("normal","advantage","disadvantage"))
                        require(sequenceTargetKey(row) !in cast.used)
                        put("target",requireNotNull(applicationTarget(row)))
                        put("mode",if(cast.needsRoll) mode else "normal")
                    }
                    SequenceStep.Hit -> put("critical",critical)
                    SequenceStep.Choose -> {
                        require(type!=null && type>0 && cast.choices.any { it["id"].referenceId()==type })
                        put("typeId",type)
                    }
                    else -> Unit
                }
            }
        }
        val command=PendingSequence(cast.id,step,body,cast.revision,
            cast.event["authorUserId"].referenceId() ?: 0,cast.event["sessionOwnerUserId"].referenceId() ?: 0)
        val checks=if (step==SequenceStep.Target || step==SequenceStep.Apply)
            mapOf("encounter:"+segment(view.session.uuid) to null) else emptyMap()
        queue.commit(key(view),LocalChange(key(view),null,WireJson.encodeToString(command)),true,checks)
        send(view,command)
    }

    suspend fun retry(view:SessionView,expected:PendingSequence):SpellSequence=gate.withLock {
        if (pending(view)!=expected) throw Problem(409,"Шаг изменился в другом окне. Обновите хронику.")
        send(view,expected)
    }

    private suspend fun send(view:SessionView,command:PendingSequence):SpellSequence {
        val id=command.eventId
        val impact=command.step==SequenceStep.Apply
        if (user==null || !(view.master && user.id==command.owner ||
            command.step==SequenceStep.Choose && user.id==command.author))
            throw Problem(403,"Недостаточно прав для этого шага.")
        val raw=WireJson.encodeToString(command)
        val path=root(view)+if(impact) "/impacts" else "/events/$id/sequence"
        val response=try { http.json(path,"POST",command.body) } catch (e:Problem) {
            if (e.status in setOf(400,403,404,409,413,422)) queue.clearCommand(key(view),raw)
            throw e
        }
        val event=response["event"].objectValue()
        val cast=SpellSequence.read(event)
        val confirmed=if (cast==null || cast.id!=id) false else if (impact) {
            val index=command.body["sequenceIndex"].number(-1)
            val who=command.body["targets"].arrayValue().firstOrNull().objectValue()["target"].objectValue()
            cast.hits.getOrNull(index)?.get("impacts").arrayValue().any {
                it.objectValue().text("key")==sequenceTargetKey(who)
            }
        } else cast.revision>command.revision &&
            command.body.text("clientActionId") in cast.state["requests"].objectValue()
        if (!confirmed || cast==null) throw Problem(502,"Не удалось проверить результат шага. Повторите запрос.")
        queue.clearCommand(key(view),raw)
        return cast
    }
}
