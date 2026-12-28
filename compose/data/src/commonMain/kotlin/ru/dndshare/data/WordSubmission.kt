package ru.dndshare.data

import kotlin.uuid.Uuid
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.encodeToJsonElement
import ru.dndshare.client.model.WireJson
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.dndshare.client.model.DictionaryGlyph
import ru.dndshare.client.model.Suggest

/** New words need an id for multipart uploads. Retry only the unconfirmed stage. */
class WordSubmission(private val type:Long,private val before:Suggest?,private val form:WordForm,private val draft:FormDraft?=null) {
    private val action by lazy { Uuid.random() }
    private val lock=Mutex()
    private var created:Suggest?=null
    private var uploaded:Long?=null
    private var completed:Suggest?=null
    val savedId get()=created?.id
    val pendingIcon get()=completed==null && (created!=null || uploaded!=null)

    suspend fun submit(service:CatalogueEdits,onCreated:suspend ()->Unit={}):Suggest=lock.withLock {
        completed?.let { return@withLock it }
        require(type>0 && (before==null || before.typeId==type))
        form.validate(before)
        val svg=form.svg
        val key=if(before==null && created==null)
            draft?.prepareCreation(WireJson.encodeToJsonElement(form).jsonObject) ?: action else null
        val result=if(svg.isNullOrEmpty()) service.word(type,before,form,key)
        else {
            val icon=DictionaryGlyph.from(svg) ?: throw Problem(400,"Не удалось разобрать значок SVG.")
            val row=before ?: created ?: service.word(type,null,form.copy(svg=null),key).also { created=it;onCreated() }
            val id=uploaded ?: service.uploadWordIcon(row,icon).also { uploaded=it }
            service.writeWord(type,row,form,id)
        }
        completed=result
        result
    }
}
