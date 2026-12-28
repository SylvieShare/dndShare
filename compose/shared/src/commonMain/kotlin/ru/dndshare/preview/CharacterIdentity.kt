package ru.dndshare.preview

import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.redRoleSummary

internal fun Character.portraitUrl(): String? {
    val fields = data["values"].objectValue()
    return iconImageUrl?.takeIf(String::isNotBlank) ?: fields["ava"].objectValue().text("url").ifBlank {
        fields["identity"].objectValue()["avatar"].objectValue().text("url")
    }.takeIf(String::isNotBlank)
}

internal fun Character.who(roles: Map<String,String>): String {
    val values = data["values"].objectValue()
    val career=redRoleSummary(values,roles)
    if (career.isNotBlank()) return career
    val classes = values["classes"].arrayValue().joinToString(" / ") { it.objectValue().label() }
    return listOf(values["race"].objectValue().label(),classes).filter(String::isNotBlank).joinToString(" · ")
}
