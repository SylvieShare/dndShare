package ru.dndshare.data

import ru.dndshare.client.model.CatalogueItem

/** Server offsets count every delivered row, including excluded and duplicate records. */
class CatalogueCursor {
    private val seen=mutableSetOf<Long>()
    var offset=0
        private set
    var more=true
        private set

    fun consume(batch:List<CatalogueItem>,limit:Int,accept:(CatalogueItem)->Boolean):List<CatalogueItem> {
        require(limit>0)
        val fresh=batch.distinctBy { it.id }.filterNot { it.id in seen }
        val visible=fresh.filter(accept)
        fresh.mapTo(seen) { it.id }
        offset+=batch.size
        more=batch.size==limit && fresh.isNotEmpty()
        return visible
    }
}
