package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.character.PresetAction
import ru.dndshare.client.model.*

/** A small, replaceable dependency snapshot, separate from the durable document queue.
 * Only one entry per owned sheet. An explicit handbook download takes precedence. */
@Serializable
private data class SheetLibraryRecord(
    val userId:Long,val system:Long,val edition:Long?,val references:Set<Long>,val library:Library,
)

private fun libraryKey(id:String)="sheet-library:"+segment(id)

/** Deletion and loss of ownership revoke both local companion records. */
internal suspend fun LocalStore.forgetSheetExtras(id:String) {
    clear(personalDraftPrefix(id))
    clear(priorPersonalPrefix(id))
    val key=libraryKey(id)
    read(key)?.let { replace(key,it,null) }
}

class SheetLibraries internal constructor(private val repo:Catalogue,private val local:LocalStore,private val user:User?) {
    suspend fun load(id:String,sheet:CharacterSheet,refs:Set<Long> = repo.referenceIds(sheet.data)):Library {
        if (sheet.sourceId>0) repo.offline(sheet.sourceId)?.let { return it }
        val owner=user?.id?.takeIf { it==sheet.userId }
        val key=libraryKey(id)
        val previous=if (owner==null) null else optional { local.read(key) }
        fun cached():Library? {
            val raw=previous ?: return null
            val record=runCatching { WireJson.decodeFromString<SheetLibraryRecord>(raw) }.getOrNull() ?: return null
            if (record.userId!=owner || record.system!=sheet.sourceId || record.edition!=sheet.sourceVersionId ||
                record.references!=refs) return null
            return record.library
        }
        try {
            val references = if (sheet.templateName == "DND5") refs + PresetAction.entries.map { it.art } else refs
            val items=try { repo.sheetItems(references) } catch (e:Problem) {
                if (e.status==0 || e.status>=500) cached()?.let { return it }
                throw e
            }
            val words=try { repo.suggestions(setOf(3L,4L,5L,6L,10L,12L,14L,15L,16L,17L)) }
                catch (e:Problem) {
                    if (e.status in listOf(401,403,404)) throw e
                    cached()?.metadata?.suggests.orEmpty()
                }
            val result=Library(HandbookMetadata(suggests=words),items)
            if (owner!=null) optional {
                val record=SheetLibraryRecord(owner,sheet.sourceId,sheet.sourceVersionId,refs,result)
                val raw=WireJson.encodeToString(record)
                if (raw!=previous) local.replace(key,previous,raw.takeIf { it.encodeToByteArray().size<=4*1024*1024 })
            }
            return result
        } catch(e:Problem) {
            if (previous!=null && e.status in listOf(403,404)) optional { local.replace(key,previous,null) }
            throw e
        }
    }

    private suspend fun <T> optional(block:suspend ()->T):T?=try { block() }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { null } // A full cache must not invalidate a successful online read.
}
