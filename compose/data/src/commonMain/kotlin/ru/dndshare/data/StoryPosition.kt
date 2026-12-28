package ru.dndshare.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import ru.dndshare.client.character.referenceId
import ru.dndshare.client.character.arrayValue
import ru.dndshare.client.model.*

data class StoryOpening(val arc:Long?,val chapter:JsonObject?=null,val scene:JsonObject?=null)

/** A bookmark has no authority to open arbitrary children. Resolve every edge against the live parent. */
@Serializable
data class StoryPosition(val arc:Long?=null,val chapter:Long?=null,val scene:Long?=null) {
    init {
        require(listOfNotNull(arc,chapter,scene).all { it>0 })
        require(scene==null || chapter!=null)
    }

    internal suspend fun open(story:Story):StoryOpening {
        if (chapter==null) return StoryOpening(arc)
        val graph=story.chapters()
        val row=graph["chapters"].arrayValue().filterIsInstance<JsonObject>()
            .find { it["id"].referenceId()==chapter } ?: return StoryOpening(arc)
        val parent=row["arcId"].referenceId()
        val opened=StoryOpening(parent,row)
        if (scene==null) return opened
        val child=story.scenes(chapter)["scenes"].arrayValue().filterIsInstance<JsonObject>()
            .find { it["id"].referenceId()==scene && it["chapterId"].referenceId()==chapter }
        return opened.copy(scene=child)
    }
}
