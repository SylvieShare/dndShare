package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun CharacterSheet.catalogueContext() =
    GameContext(sourceId,sourceName,requireNotNull(sourceVersionId),sourceVersion)

internal fun CharacterSheet.catalogueSources() =
    data["settings"].objectValue()["contentSources"].objectValue()

internal data class QuickCatalogueFilter(val path:String,val values:List<Pair<JsonPrimitive,String>>)

/** Selection contract for catalogue links and sheet editors. The app supplies the renderer. */
internal class CataloguePick(
    val title:String, val context:GameContext, val types:(List<ItemType>)->List<Long>,
    val close:()->Unit, val sources:JsonObject=JsonObject(emptyMap()),
    val allowEditing:Boolean=true, val enabled:Boolean=true, val initialType:Long?=null,
    val defaults:JsonObject=JsonObject(emptyMap()), val quick:QuickCatalogueFilter?=null,
    val restrictions:(CatalogueItem)->List<String> = { emptyList() },
    val accept:(CatalogueItem)->Boolean={true}, val confirm:(CatalogueItem)->String={"Выбрать"},
    val pick:(CatalogueItem)->Unit,
)

internal val LocalCataloguePicker=staticCompositionLocalOf<@Composable (CataloguePick)->Unit> {
    error("Catalogue picker is missing")
}
