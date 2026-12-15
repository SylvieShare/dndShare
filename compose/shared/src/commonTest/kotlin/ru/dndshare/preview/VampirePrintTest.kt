package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.preview.characters.*

class VampirePrintTest {
    @Test fun printUsesCalculatedExperienceAndKeepsLargeBalances() {
        val raw=Json.parseToJsonElement("""{"values":{
            "char_name":"Агата","clan":"Тореадор",
            "xp_total":{"base":128,"bonuses":[{"readonly":true,"value":4},{"value":-3}]},
            "xp_spent":15,"money":{"amounts":{"1":3000000000}},
            "notes":"<p>Запись</p>","clan_weakness":"<p>Слабость</p>",
            "health":["bashing","lethal","aggravated"]
        }}""").jsonObject
        val character=CharacterSheet("VTM20",1,raw,5)
        val rows=printSections(DndDerivedValues(character,emptyMap()))
        val identity=rows.single { it.name=="Личность" }.values.toMap()
        assertEquals("Запись",identity["Заметки"])
        assertEquals("Слабость",identity["Слабость клана"])
        val amounts=rows.single { it.name=="Запас крови и опыт" }.values.toMap()
        assertEquals("129",amounts["Всего опыта"])
        assertEquals("15",amounts["Потрачено"])
        assertEquals("3000000000",amounts["Доллары"])
        val health=rows.single { it.name=="Здоровье" }.values
        assertEquals(7,health.size)
        assertEquals(listOf("Ушиб","Летальное ранение","Тяжёлое ранение"),health.take(3).map { it.second })
        assertEquals(raw,character.data)
    }
}
