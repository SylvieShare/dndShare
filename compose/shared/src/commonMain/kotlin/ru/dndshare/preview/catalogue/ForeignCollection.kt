package ru.dndshare.preview.catalogue

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal fun collectionEdition(sourceId:Long?,active:GameContext,sources:List<GameSource>,preferred:GameContext?):Long? {
    if(sourceId==null || sourceId==active.sourceId) return null
    val versions=sources.singleOrNull { it.id==sourceId }?.versions.orEmpty()
    return (versions.find { it.id==preferred?.sourceVersionId } ?: versions.firstOrNull())?.id
}

@Composable
internal fun ForeignCollection(active:GameContext,type:Long,repo:Catalogue) {
    val space=LocalSpace.current
    val nav=LocalNav.current
    val link=nav.current
    val localOnly=LocalOffline.current
    val request=rememberRequest(repo,type,active,link) {
        val sources=space.cachedSources().ifEmpty { if (localOnly) emptyList() else space.sources() }
        val preferred=space.user?.gameContext
        val source=if (localOnly) repo.downloadedSourceForType(type,sources.map { it.id }) else repo.sourceForType(type)
        val id=collectionEdition(source,active,sources,preferred)
        if(id==null) "" else ListSelection.read(link).route(
            type,id,linkArgument(link,"q").orEmpty(),linkArgument(link,"item")?.toLongOrNull(),
        )
    }
    Loaded(request) { route->
        if (route.isBlank() || route.length>1024) {
            ShareHint("Эта коллекция недоступна для выбранной системы.")
            ShareTextButton({nav.replace("/handbook")}) { Text("К справочнику") }
        } else LaunchedEffect(route) { if(nav.current==link) nav.replace(route) }
    }
}
