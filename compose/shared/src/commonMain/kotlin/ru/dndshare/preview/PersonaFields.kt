package ru.dndshare.preview

/** Draft keys are also the suffixes of D&D sheet fields. */
internal object PersonaFields {
    val appearance = listOf("age" to "Возраст", "height" to "Рост", "weight" to "Вес",
        "eyes" to "Глаза", "hair" to "Волосы", "skin" to "Кожа")
    val sheetAppearance = listOf("height","weight","age","eyes","skin","hair").map { key ->
        appearance.single { it.first == key }
    }
    val character = listOf("traits" to "Черты характера", "ideals" to "Идеалы",
        "bonds" to "Привязанности", "flaws" to "Слабости")
    val story = listOf("backstory" to "Предыстория персонажа", "allies" to "Союзники и организации")

    fun sheet(fields: List<Pair<String,String>>) = fields.map { (key,title) -> "person_$key" to title }
}
