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

    internal suspend fun open(story:Story, fallbackChapter:Long?=null):StoryOpening {
        if (chapter==null && fallbackChapter==null) return StoryOpening(arc)
        val chapters=story.chapters()["chapters"].arrayValue().filterIsInstance<JsonObject>()
        fun resolve(id:Long?)=id?.let { target -> chapters.find { it["id"].referenceId()==target } }
        val row=resolve(chapter) ?: resolve(fallbackChapter) ?: return StoryOpening(arc)
        val parent=row["arcId"].referenceId()
        val opened=StoryOpening(parent,row)
        // A fallback chapter must never inherit the old chapter’s scene.
        if (scene==null || chapter==null || row["id"].referenceId()!=chapter) return opened
        val scenes=try {
            story.scenes(chapter)
        } catch (failure:Problem) {
            // The chapter may have been deleted after loading the arc graph.
            if (failure.status==404) return StoryOpening(parent)
            throw failure
        }
        val child=scenes["scenes"].arrayValue().filterIsInstance<JsonObject>()
            .find { it["id"].referenceId()==scene && it["chapterId"].referenceId()==chapter }
        return opened.copy(scene=child)
    }
}
