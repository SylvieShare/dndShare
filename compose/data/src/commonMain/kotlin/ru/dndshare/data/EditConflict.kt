package ru.dndshare.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

internal fun String.guardedBy(version:String):String {
    if (version.isBlank()) throw Problem(409,"Версия записи неизвестна. Обновите данные перед сохранением.")
    return this + "?expectedVersion=" + encode(version)
}

open class EditConflict internal constructor(val draft:JsonObject,server:JsonObject) :
    Problem(409,"Запись изменилась в другом окне. Сравните версии перед сохранением.") {
    val differences=fieldDifferences(draft,server)
}

// Paths here are for display only. Never split the underlying atomic sheet operation.
internal fun fieldDifferences(local:JsonElement?,server:JsonElement?,root:List<JsonElement> = emptyList()) =
    buildList<FieldDifference> {
        fun compare(left:JsonElement?,right:JsonElement?,path:List<JsonElement>,depth:Int) {
            if (left==right) return
            when {
                depth>=6 -> add(FieldDifference(path,left,right))
                left is JsonObject && right is JsonObject ->
                    for (key in left.keys+right.keys) compare(left[key],right[key],path+JsonPrimitive(key),depth+1)
                left is JsonArray && right is JsonArray && left.size==right.size -> {
                    for (index in left.indices) {
                        val a=left[index]
                        val b=right[index]
                        if (a==b) continue
                        val label=if (a is JsonObject && b is JsonObject)
                            listOf("title","name","die").firstNotNullOfOrNull { key ->
                                (a[key] as? JsonPrimitive)?.takeIf { it.isString && it==b[key] }?.content
                            } else null
                        val row="№"+(index+1)+(label?.takeIf { it.isNotBlank() }?.let { " · "+it.take(80) } ?: "")
                        compare(a,b,path+JsonPrimitive(row),depth+1)
                    }
                }
                else -> add(FieldDifference(path,left,right))
            }
        }
        compare(local,server,root,0)
    }

// A failed follow-up read must not replace a confirmed write conflict with a network error.
internal suspend fun compareOnConflict(draft:JsonObject,refresh:suspend ()->JsonObject,write:suspend ()->Unit) {
    try { write() } catch (problem:Problem) {
        if (problem.status!=409) throw problem
        val latest=try { refresh() } catch (cancel:CancellationException) { throw cancel } catch (_:Exception) { throw problem }
        throw EditConflict(draft,latest)
    }
}
