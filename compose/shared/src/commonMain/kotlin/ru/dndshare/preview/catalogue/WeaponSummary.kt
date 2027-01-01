package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal data class WeaponDamage(val count: Int, val sides: Int?, val type: String) {
    val formula get() = if (sides == null) count.toString() else "${count}к$sides"
}

internal fun CardData.weaponDamage(key: String = "attacks"): List<WeaponDamage> =
    data[key].parts().filterIsInstance<JsonObject>().mapNotNull { attack ->
        if (attack.isEmpty()) return@mapNotNull null
        val die = attack.text("dice_id").lowercase().removePrefix("d").removePrefix("к").toIntOrNull()
        val type = attack["type"] ?: attack["type_suggest_id"]
        val label = word(12, type.referenceId()).ifBlank { type.objectValue().label() }
        WeaponDamage(attack["count"].number(1).coerceAtLeast(1), die?.takeIf { it > 1 }, label)
    }

internal fun CardData.weaponLabels(key: String, dictionary: Long): List<String> =
    data[key].parts().mapNotNull { value ->
        val entry = value.objectValue()
        entry.text("value").ifBlank { entry.label() }
            .ifBlank { word(dictionary, value.referenceId()) }
            .ifBlank { value.referenceId()?.let { "№$it" }.orEmpty() }
            .takeIf(String::isNotBlank)
    }.distinct()
