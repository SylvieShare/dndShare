package ru.dndshare.client.character

import kotlinx.serialization.json.*

data class ManualActionDraft(
    val title: String = "",
    val type: String = "action",
    val description: String = "",
    val time: ActionTimeDraft = ActionTimeDraft(),
    val requirements: String = "",
) {
    fun selecting(next: String) = copy(
        type = next,
        time = if (next == "timed" && type != next && time.kind.isEmpty()) ActionTimeDraft("minutes","1") else time,
    )

    private fun changesTime(initial: ManualActionDraft) = type == "timed" && (type != initial.type || time != initial.time)

    fun issue(previous: FeatureAction?): String? {
        val initial = read(previous)
        if (title.isBlank()) return "Укажите название действия."
        if (type !in featureActionTypes) return "Выберите тип действия."
        if (changesTime(initial)) time.error?.let { return it }
        val raw = previous?.definition?.get("requirements")
        if (requirements != initial.requirements && raw != null && raw != JsonNull && raw !is JsonArray)
            return "Условия записаны в неизвестном формате."
        return null
    }

    fun changes(previous: FeatureAction?): JsonObject {
        val problem = issue(previous)
        require(problem == null) { problem.orEmpty() }
        val initial = read(previous)
        return buildJsonObject {
            if (previous == null || title != initial.title) put("title",title.trim())
            if (previous == null || type != initial.type) put("action_type",type)
            if (previous == null || description != initial.description) put("description",description)
            if (changesTime(initial)) put("time",time.document(previous?.definition?.get("time")))
            if (requirements != initial.requirements) {
                val before = previous?.definition?.get("requirements").arrayValue()
                val lines = requirements.lineSequence().map(String::trim).filter(String::isNotEmpty).iterator()
                val after = buildJsonArray {
                    for (row in before) {
                        if (row is JsonPrimitive && row.isString) {
                            if (lines.hasNext()) add(lines.next())
                        } else add(row)
                    }
                    while (lines.hasNext()) add(lines.next())
                }
                if (after != JsonArray(before)) put("requirements",after)
            }
        }
    }

    companion object {
        fun read(action: FeatureAction?): ManualActionDraft {
            if (action == null) return ManualActionDraft()
            val definition = action.definition
            return ManualActionDraft(action.title,action.type,action.description,ActionTimeDraft.read(definition["time"]),
                definition["requirements"].arrayValue().filterIsInstance<JsonPrimitive>()
                    .filter { it.isString }.joinToString("\n") { it.content })
        }
    }
}
