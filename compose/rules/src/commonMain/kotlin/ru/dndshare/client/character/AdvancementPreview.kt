package ru.dndshare.client.character

import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

fun advancementPreview(plan: LevelAdvancement): CharacterSheet {
    if (plan.input["advance"] != JsonPrimitive(true)) return plan.sheet
    val values = plan.sheet.values.toMutableMap()
    values["lvl"] =
        JsonObject(values["lvl"].objectValue() + ("level" to JsonPrimitive(plan.total + 1)))
    values["classes"] = JsonArray(plan.classesAfter())
    advancementProficiencies(plan, values, preview = true)
    applyLevelImprovement(plan, values, preview = true)
    projectAdvancementAbilities(plan, values, preview = true)
    if (plan.charClass != null) applyAdvancementSpellbook(plan, values, preview = true)
    return plan.sheet.copy(data = JsonObject(plan.sheet.data + ("values" to JsonObject(values))))
}
