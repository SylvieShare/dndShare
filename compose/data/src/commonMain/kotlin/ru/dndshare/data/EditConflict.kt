package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

internal fun String.guardedBy(version:String):String {
    if (version.isBlank()) throw Problem(409,"Версия записи неизвестна. Обновите данные перед сохранением.")
    return this + "?expectedVersion=" + encode(version)
}

class EditConflict internal constructor(val draft:JsonObject,server:JsonObject) :
    Problem(409,"Запись изменилась в другом окне. Сравните версии перед сохранением.") {
    val differences=buildList<FieldDifference> {
        fun compare(left:JsonElement?,right:JsonElement?,path:List<JsonElement>,depth:Int) {
            if (left==right) return
            if (left is JsonObject && right is JsonObject && depth<6) {
                for (key in left.keys+right.keys) compare(left[key],right[key],path+JsonPrimitive(key),depth+1)
            } else add(FieldDifference(path,left,right))
        }
        compare(draft,server,emptyList(),0)
    }
}

// A failed follow-up read must not replace a confirmed write conflict with a network error.
internal suspend fun compareOnConflict(draft:JsonObject,refresh:suspend ()->JsonObject,write:suspend ()->Unit) {
    try { write() } catch (problem:Problem) {
        if (problem.status!=409) throw problem
        val latest=try { refresh() } catch (cancel:CancellationException) { throw cancel } catch (_:Exception) { throw problem }
        throw EditConflict(draft,latest)
    }
}
