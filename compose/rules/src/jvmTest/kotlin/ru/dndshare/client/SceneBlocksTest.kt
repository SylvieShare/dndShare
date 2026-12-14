package ru.dndshare.client

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.session.*

class SceneBlocksTest {
    private fun obj(text:String) = Json.parseToJsonElement(text).jsonObject
    private val source=EncounterBoard(obj("""{"round":4,"turnIndex":1,"active":true,"map":"bay","combatants":[
        {"uid":"a","type":"npc","hpCurrent":5,"initiative":15,"position":"combat","tieBreak":2},
        {"uid":"b","type":"npc","hpCurrent":6,"initiative":10,"position":"combat","tieBreak":3}
    ]}"""))
    private val monster=CatalogueItem(32,6,"Тролль",data=obj("""{"hp":75}"""))
    private val block=obj("""{"type":"combat","data":{"creatures":[
        {"kind":"simple","name":"Страж","ac":12,"hp":8,"hpMax":13,"count":2,"description":"На башне"},
        {"kind":"handbook","itemId":32,"count":1}
    ]}}""")

    @Test fun dialogueNormalizesWithoutDiscardingTheOriginalText() {
        val lines=listOf(obj("""{"left":" Мирра ","right":"Здравствуйте!","color":"#5cd0c8"}"""),
            obj("""{"left":"Другой","right":"Привет!","color":"#5cd0c8"}"""),
            obj("""{"left":"мирра","extra":3}"""))
        val first=dialogueRows(lines)
        assertEquals(first[0].text("color"),first[2].text("color"))
        assertNotEquals(first[1].text("color"),first[2].text("color"))
        val second=dialogueRows(first,"МИРРА",speakerPalette.last())
        assertEquals(speakerPalette.last(),second[2].text("color"))
        assertEquals(" Мирра ",second[0].text("left"))
        assertEquals(3,second[2]["extra"].number())
        assertEquals(second,dialogueRows(second))
    }

    @Test fun reserveImportIsAtomicAndPreservesCurrentTurn() {
        val board=source.importBlock(block,mapOf(32L to monster))
        assertEquals("b",board.current)
        assertEquals(4,board.round)
        assertEquals("bay",board.data.text("map"))
        assertEquals(5,board.rows.size)
        assertEquals(5,board.rows.map { it.text("uid") }.distinct().size)
        assertTrue(board.rows.drop(2).all { it.text("position")=="reserve" })
        assertEquals(13,board.rows[2]["override"].objectValue()["hp"].number())
        assertEquals(8,board.rows[2]["hpCurrent"].number())
        assertEquals("На башне",board.rows[3]["override"].objectValue().text("description"))
        assertEquals(75,board.rows.last()["hpCurrent"].number())
        assertEquals(board.data,applySheetPatches(source.data,board.patches(source.data)))
        assertFailsWith<IllegalArgumentException> { source.importBlock(block,emptyMap()) }
        assertEquals(2,source.rows.size)
    }

    @Test fun limitsCountsAndRetainsIdentityAndUnknownProperties() {
        val old=simpleCreature("Дозорный",10,8,2,1,"Пост")
        val edited=simpleCreature("Дозорный",12,7,9,2,"Пост",old)
        assertEquals(old.text("id"),edited.text("id"))
        assertEquals(8,old["hpMax"].number())
        val creatures=appendSceneEntry(listOf(edited),monster,true,18)
        val repeated=appendSceneEntry(creatures,monster,true,9)
        assertEquals(2,repeated.size)
        assertEquals(20,repeated.last()["count"].number())
        val reward=CatalogueItem(10,2,"Сундук")
        val rows=appendSceneEntry(listOf(obj("""{"itemId":10,"count":997,"label":"X"}""")),reward,false,8)
        assertEquals(999,rows.single()["count"].number())
        assertEquals("X",rows.single().text("label"))
        assertFailsWith<IllegalArgumentException> { appendSceneEntry(rows,monster,false) }
        assertFailsWith<IllegalArgumentException> { appendSceneEntry(rows,reward,true) }
    }
}
