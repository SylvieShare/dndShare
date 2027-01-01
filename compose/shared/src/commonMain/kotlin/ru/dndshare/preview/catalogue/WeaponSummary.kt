package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

import ru.dndshare.preview.WeaponDamage
import ru.dndshare.preview.damageMetric

internal fun CardData.weaponDamage(key: String = "attacks"): List<WeaponDamage> =
    data[key].parts().filterIsInstance<JsonObject>().mapNotNull { attack ->
        val type = attack["type"] ?: attack["type_suggest_id"]
        attack.damageMetric(word(12, type.referenceId()).ifBlank { type.objectValue().label() })
    }

internal fun CardData.weaponLabels(key: String, dictionary: Long): List<String> =
    data[key].parts().mapNotNull { value ->
        val entry = value.objectValue()
        entry.text("value").ifBlank { entry.label() }
            .ifBlank { word(dictionary, value.referenceId()) }
            .ifBlank { value.referenceId()?.let { "№$it" }.orEmpty() }
            .takeIf(String::isNotBlank)
    }.distinct()
