package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import kotlin.uuid.Uuid

@Serializable
data class BoardPoint(val x:Float,val y:Float) {
    init { require(x.isFinite() && y.isFinite()) }
}

@Serializable
data class BoardCamera(val scale:Float,val center:BoardPoint,val fitted:Boolean=false) {
    init { require(scale in .15f..3.2f) }
}

@Serializable
data class BoardShift(val id:Long,val from:BoardPoint,val to:BoardPoint) {
    init { require(id>0 && from!=to) }
}

@Serializable
data class BoardMove(val changes:List<BoardShift>,val token:String=Uuid.random().toString()) {
    init { require(changes.size in 1..200 && changes.distinctBy { it.id }.size==changes.size) }
}

data class PriorCamera(val scale:Float,val pan:BoardPoint)
data class BoardState(val camera:BoardCamera?,val pending:BoardMove?,val inherited:PriorCamera?=null)
enum class BoardMatch { Original, Applied, Changed, Missing }

/** Only positions and the camera are persisted, never the text or assets of a private graph. */
class StoryBoards internal constructor(private val local: LocalStore, private val prior:PriorSession?=null) {
    private fun positionKey(view:SessionView):String {
        require(view.master)
        return "story-position:"+segment(view.session.uuid)
    }

    suspend fun restore(view:SessionView,story:Story):StoryOpening {
        val key=positionKey(view)
        require(story.session.uuid==view.session.uuid)
        val saved=try { local.record<StoryPosition>(key) }
        catch (_:IllegalArgumentException) { StoryPosition() }
        return saved?.open(story) ?: prior?.openStory(view,story) ?: StoryOpening(null)
    }

    suspend fun save(view:SessionView,position:StoryPosition) = local.cache(positionKey(view),position)

    fun board(view:SessionView,kind:StoryKind,parent:Long):StoryBoard {
        require(view.master && parent>0 && kind.level.isNotBlank())
        return StoryBoard(local,"story-board:"+segment(view.session.uuid)+":"+kind.level+":"+parent,kind,parent,view.session.uuid,prior)
    }
}

class StoryBoard internal constructor(
    private val local:LocalStore, private val key:String,val kind:StoryKind,val parent:Long,private val room:String,private val prior:PriorSession?=null,
) {
    private val moves="$key:move"
    private val camera="$key:camera"
    private fun encode(command:BoardMove)=WireJson.encodeToString(command)
    suspend fun state():BoardState {
        val current=local.record<BoardCamera>(camera)
        return BoardState(current,local.record(moves),if (current==null) prior?.camera(room,kind,parent) else null)
    }
    suspend fun saveCamera(value:BoardCamera) {
        val raw=local.read(camera)
        local.replace(camera,raw,WireJson.encodeToString(value))
    }
    suspend fun discard(command:BoardMove) = local.commit(moves,encode(command),null)
    suspend fun stage(command:BoardMove) = local.commit(moves,null,encode(command))

    fun match(command:BoardMove,graph:JsonObject):BoardMatch {
        val points=graph[kind.endpoint].arrayValue().filterIsInstance<JsonObject>()
            .filter { kind!=StoryKind.Chapter || it["arcId"].referenceId()==parent }
            .associate { it["id"].referenceId() to BoardPoint(it.text("positionX").toFloatOrNull() ?: 0f,
                it.text("positionY").toFloatOrNull() ?: 0f) }
        return when {
            command.changes.any { it.id !in points } -> BoardMatch.Missing
            command.changes.all { points[it.id]==it.to } -> BoardMatch.Applied
            command.changes.all { points[it.id]==it.from } -> BoardMatch.Original
            else -> BoardMatch.Changed
        }
    }

    private suspend fun read(story:Story) = when(kind) {
        StoryKind.Chapter -> story.chapters()
        StoryKind.Scene -> story.scenes(parent)
        StoryKind.Block -> story.blocks(parent)
        else -> error("Invalid board")
    }

    /** Read before writing and after any ambiguous response. Never replay a shift as another delta. */
    suspend fun deliver(story:Story,command:BoardMove):JsonObject {
        require(story.session.uuid==room)
        val raw=encode(command)
        suspend fun checkPending() {
            if (local.read(moves)!=raw) throw Problem(409,"Перемещение изменилось в другом окне. Обновите холст.")
        }
        checkPending()
        val before=read(story)
        val result=when (match(command,before)) {
            BoardMatch.Missing -> throw Problem(409,"Карточка удалена или перенесена. Обновите холст.")
            BoardMatch.Changed -> throw Problem(409,"Положение изменено другим редактором. Сверьте позиции перед новым переносом.")
            BoardMatch.Applied -> before
            BoardMatch.Original -> {
                checkPending()
                try {
                    story.move(kind,parent,command,before)
                } catch (error:Problem) {
                    if (error.status!=0 && error.status!=409 && error.status !in 500..599) throw error
                }
                read(story)
            }
        }
        if (match(command,result)!=BoardMatch.Applied)
            throw Problem(409,"Сервер не подтвердил новые позиции. Проверьте холст.")
        if (!local.replace(moves,raw,null) && local.read(moves)!=null)
            throw Problem(409,"В другом окне начато новое перемещение.")
        return result
    }

    /** Resolve an ambiguous response by comparing endpoints, direction and label with the same graph. */
    suspend fun link(story:Story, before:StoryLink?, next:StoryLink?):JsonObject {
        require(story.session.uuid==room && (before!=null || next!=null))
        require(before?.id==next?.id || next==null)
        val current=read(story)
        fun edges(graph:JsonObject)=graph["edges"].arrayValue().filterIsInstance<JsonObject>().map { StoryLink.read(kind,it) }
        fun done(graph:JsonObject):Boolean {
            val rows=edges(graph)
            return when {
                next==null -> rows.none { it.id==before?.id }
                before==null -> rows.any { it.copy(id=null)==next }
                else -> next in rows
            }
        }
        if (done(current)) return current
        if (before!=null && before !in edges(current)) throw Problem(409,"Связь уже изменилась. Обновите холст.")
        if (next!=null) {
            val ids=current[kind.endpoint].arrayValue().map { it.objectValue() }
                .filter { kind!=StoryKind.Chapter || it["arcId"].referenceId()==parent }.map { it["id"].referenceId() }
            if (next.from !in ids || next.to !in ids) throw Problem(409,"Одна из карточек больше не на холсте.")
        }
        try {
            if (next==null) story.unlink(kind,requireNotNull(before?.id))
            else story.edge(kind,parent,next.from,next.to,next.label,next.both,next.id)
        } catch (failure:Problem) {
            if (failure.status!=0 && failure.status!=409 && failure.status !in 500..599) throw failure
        }
        val fresh=read(story)
        if (!done(fresh)) throw Problem(409,"Связь не подтверждена. Проверьте другой переход между карточками.")
        return fresh
    }
}

data class StoryLink(val id:Long?,val from:Long,val to:Long,val label:String="",val both:Boolean=false) {
    init { require((id==null || id>0) && from>0 && to>0 && from!=to) }
    companion object {
        fun read(kind:StoryKind,row:JsonObject):StoryLink {
            val (_,_,from,to)=kind.edgeFields()
            return StoryLink(requireNotNull(row["id"].referenceId()),requireNotNull(row[from].referenceId()),
                requireNotNull(row[to].referenceId()),row.text("label"),row["bidirectional"]==JsonPrimitive(true))
        }
    }
}
