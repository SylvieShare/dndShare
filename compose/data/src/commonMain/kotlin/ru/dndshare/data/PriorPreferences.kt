package ru.dndshare.data

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

/** Only public catalogue choices. Never use these values to grant access or construct a route. */
data class PriorPreferences(val edition: Long?, val books: Set<Long>, val forceLod:Boolean=false) {
    fun guest(state: AccountState, sources: List<GameSource>): GameContext? {
        if (state.checking || state.user != null || state.edition != null || edition == null) return null
        return sources.firstNotNullOfOrNull { source ->
            source.versions.find { it.id == edition }?.let { GameContext(source.id,source.name,it.id,it.version) }
        }
    }

    companion object {
        fun read(version: String?, raw: String?): PriorPreferences {
            val edition = version?.takeIf { it.length <= 20 }?.toLongOrNull()?.takeIf { it > 0 }
            val ids = try {
                raw?.takeIf { it.length <= 16384 }?.let { WireJson.parseToJsonElement(it) as? JsonArray }
            } catch (_: IllegalArgumentException) { null }
            val books = ids.orEmpty().mapNotNullTo(linkedSetOf()) {
                (it as? JsonPrimitive)?.longOrNull?.takeIf { id -> id > 0 }
            }
            return PriorPreferences(edition,books)
        }
    }
}

interface PriorPreferenceStorage {
    val preferences: PriorPreferences
}
