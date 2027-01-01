package ru.dndshare.data

import ru.dndshare.client.character.CatalogueScope
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import ru.dndshare.client.model.*

fun String.searchKey(): String = trim().lowercase().replace('ё', 'е')

fun Suggest.matchesSearch(query: String): Boolean = matchesKey(query.searchKey())

private fun Suggest.matchesKey(term: String): Boolean =
    value.searchKey().contains(term) || code.orEmpty().searchKey().contains(term)

/** Apply the server order before the limit, independently of dictionary download order. */
fun Library.quickWords(term: String): List<Suggest> {
    val query = term.searchKey()
    if (query.length !in 2..120) return emptyList()
    return metadata.suggests.values.asSequence().flatten()
        .filter { it.matchesKey(query) }
        .sortedWith(compareBy<Suggest>({ it.value.searchKey() }, { it.id }, { it.typeId }))
        .take(8).toList()
}

internal val catalogueOrder = compareBy<CatalogueItem>({ it.name.searchKey() }, { it.id })

/** The multi-type endpoint returns at most 30 hits and ignores pagination.
 * Only expand a saturated result when the user explicitly opens the full list. */
suspend fun Catalogue.allMatches(context: GameContext, term: String, books: Set<Long>, sources: CatalogueScope = CatalogueScope()): List<CatalogueItem> {
    val query = term.trim()
    if (query.isEmpty()) return emptyList()
    val preview = page(context, null, query, null, 0, 30, books, sources = sources)
    if (preview.size < 30) return preview.filterNot { it.hidden }.distinctBy { it.id }.sortedWith(catalogueOrder)
    val types = (cachedIndex(context.sourceVersionId) ?: index(context)).types.map { it.id }.distinct()
    val permits = Semaphore(3)
    val results = coroutineScope {
        types.map { type ->
            async {
                permits.withPermit {
                    val rows = linkedMapOf<Long, CatalogueItem>()
                    var offset = 0
                    do {
                        val batch = page(context, type, query, null, offset, 500, books, sources = sources)
                        val before = rows.size
                        for (row in batch) rows[row.id] = row
                        if (batch.size == 500 && rows.size == before)
                            throw Problem(409, "Не удалось получить следующую страницу справочника.")
                        offset += batch.size
                    } while (batch.size == 500)
                    rows.values
                }
            }
        }.awaitAll().flatten()
    }
    return results.filterNot { it.hidden }.distinctBy { it.id }.sortedWith(catalogueOrder)
}
