package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.model.*
import ru.dndshare.preview.*

internal data class RedDictionary(
    val skills:Map<String,Suggest> = emptyMap(),
    val stats:Map<String,Suggest> = emptyMap(),
)
internal val LocalRedDictionary=staticCompositionLocalOf { RedDictionary() }

@Composable
internal fun redDictionary(sheet:CharacterSheet):RedDictionary {
    val catalogue=LocalSpace.current.catalogue
    val request=rememberRequest(catalogue,sheet.sourceId,sheet.sourceVersionId) {
        val version=sheet.sourceVersionId ?: return@rememberRequest RedDictionary()
        val local=catalogue.offline(sheet.sourceId)?.metadata
        val dictionaries=local?.suggestTypes ?: (catalogue.cachedIndex(version) ?: catalogue.index(
            GameContext(sheet.sourceId,sheet.sourceName,version,sheet.sourceVersion))).dictionaries
        val labels=dictionaries.filter { it.name=="Характеристики" || it.name=="Навыки" }
        val values=local?.suggests ?: catalogue.suggestions(labels.map { it.id }.toSet())
        fun byCode(title:String):Map<String,Suggest> {
            val id=labels.firstOrNull { it.name==title }?.id ?: return emptyMap()
            return values[id.toString()].orEmpty().filter { it.userId==null && !it.code.isNullOrBlank() }
                .associateBy { it.code.orEmpty() }
        }
        RedDictionary(byCode("Навыки"),byCode("Характеристики"))
    }
    return request.value ?: RedDictionary()
}
