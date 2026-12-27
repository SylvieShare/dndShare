package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.preview.catalogue.*

class EntryFieldsTest {
    private val fields = Json.parseToJsonElement("""
        [{"key":"parent","type":"item","name":"Класс","required":true},
         {"key":"flags","type":"object_array","fields":[
            {"key":"enabled","type":"bool"},
            {"key":"value","type":"int","name":"Ранг","min":1,"max":5,"required":true,
             "show_on":{"key":"enabled","value":true}}
         ]},
         {"key":"generated","type":"int","required":true,"readonly":true}]
    """).jsonArray.map { it.jsonObject }
    private fun check(json: String) = validateForm(fields,Json.parseToJsonElement(json).jsonObject)
    @Test fun objectAndPrimitiveReferencesAreBothAccepted() {
        assertNull(check("""{"parent":42}"""))
        assertNull(check("""{"parent":{"id":42}}"""))
        assertNotNull(check("""{"parent":0}"""))
        assertNotNull(check("{}"))
        val refs = listOf(buildJsonObject { put("type","item_array"); put("key","links") })
        assertNull(validateForm(refs,Json.parseToJsonElement("""{"links":[1,{"id":42}]}""").jsonObject))
        assertNotNull(validateForm(refs,Json.parseToJsonElement("""{"links":[{"id":0}]}""").jsonObject))
    }
    @Test fun nestedConditionsAndBoundsMatchTheVisibleForm() {
        assertNull(check("""{"parent":12,"flags":[{"enabled":false}]}"""))
        assertNull(check("""{"parent":12,"flags":[{"enabled":true,"value":2}]}"""))
        assertNotNull(check("""{"parent":12,"flags":[{"enabled":true}]}"""))
        assertNotNull(check("""{"parent":12,"flags":[{"enabled":true,"value":6}]}"""))
        assertNotNull(check("""{"parent":12,"flags":[{"enabled":true,"value":"-"}]}"""))
    }

    private fun obj(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private val resource = obj("""{"key":"class_resources","name":"Ресурсы","type":"object_array","fields":[
        {"key":"key","type":"text"},{"key":"title","type":"text"},{"key":"level","type":"int","default":1},
        {"key":"scaling","name":"Прогрессия","type":"object_array","fields":[
            {"key":"level","type":"int"},{"key":"uses","type":"int"}]}]}""")

    @Test fun defaultsAndKeysAreLocalToEachRowAndManualKeysAreStable() {
        val fields = resource.children()
        val key = rowKey("class_resources",fields)
        val defaults = rowDefaults(fields)
        assertEquals(obj("""{"level":1}"""),defaults)
        val branch = EntryBranch("class_resources")
        val siblings = listOf(obj("""{"key":"yarost"}"""),defaults)
        val titled = obj("""{"title":"Ярость","level":1,"extra":{"keep":true}}""")
        val auto = branch.update(defaults,titled,key,siblings,1)
        assertEquals(JsonPrimitive("yarost_2"),auto["key"])
        assertEquals(titled["extra"],auto["extra"])
        val renamed = branch.update(auto,JsonObject(auto+("title" to JsonPrimitive("Щит героя"))),key,siblings,1)
        assertEquals(JsonPrimitive("shchit_geroya"),renamed["key"])
        val manual = branch.update(renamed,JsonObject(renamed+("key" to JsonPrimitive("guard"))),key,siblings,1)
        val next = JsonObject(manual+("title" to JsonPrimitive("Запас")))
        assertEquals(next,branch.update(manual,next,key,siblings,1))
        assertEquals(next,EntryBranch().update(manual,next,key,siblings,1))
        assertNull(rowKey("other",fields))
        assertEquals("value",rowKey("variants",listOf(obj("""{"key":"value"}"""))))
    }

    @Test fun countersAndKeysAreCheckedAmongSiblingsOnly() {
        fun issue(rows:String) = validateForm(listOf(resource),obj("""{"class_resources":[$rows]}"""))
        val a = """{"key":"a","scaling":[{"level":3,"uses":1}]}"""
        assertNull(issue(a + "," + a.replace(":\"a\"",":\"b\"")))
        assertTrue(issue(a + "," + a).orEmpty().contains("1 и 2"))
        assertNotNull(issue("""{"key":" "}"""))
        assertNotNull(issue("""{"key":"b","level":21}"""))
        assertNotNull(issue("""{"key":"b","scaling":[{"level":0}]}"""))
        assertNotNull(issue("""{"key":"b","scaling":[{"level":1,"uses":-1}]}"""))
        assertTrue(issue("""{"key":"b","scaling":[{"level":1},{"level":1}]}""").orEmpty().contains("Прогрессия"))
    }

    @Test fun movingRowsKeepsTheirExpandedChildren() {
        val root = EntryBranch()
        val rows = root.rows("class_resources",2)
        val first = rows.first()
        first.open = true
        first.expanded["scaling"] = true
        rows.add(1,rows.removeAt(0))
        val moved = root.rows("class_resources",2)
        assertSame(first,moved[1])
        assertEquals(true,moved[1].open)
        assertEquals(true,moved[1].expanded["scaling"])
        assertNull(moved[0].open)
    }

    @Test fun changingCategoryOrSpellModeClearsOnlyIncompatibleValues() {
        val armor = obj("""{"category":"medium","armor":{"ac":14,"dex_cap":2,"extra":42}}""")
        val shield = changedField(armor,12,"category",JsonPrimitive("shield"))
        assertEquals(obj("""{"shield":true,"shield_bonus":2,"extra":42}"""),shield["armor"])
        val heavy = changedField(shield,12,"category",JsonPrimitive("heavy"))
        assertEquals(obj("""{"shield":false,"use_dex":false,"extra":42}"""),heavy["armor"])
        val range = obj("""{"kind":"ranged","shape":"cone","distance":30,"size":20,"unit":"feet","custom":3}""")
        assertEquals(obj("""{"kind":"custom","custom":3}"""),changedField(range,5,"range.kind",JsonPrimitive("custom")))
        assertEquals(range,changedField(range,5,"range.kind",JsonPrimitive("ranged")))
        val scaling = obj("""{"scaling":"slot","addon":[{}],"addon_instances":3,"dices":[{}]}""")
        assertEquals(obj("""{"dices":[{}]}"""),changedField(scaling,5,"damage.scaling",null))
        assertFalse(obj("{}").shownInEditor(shield["armor"]!!.jsonObject,12,"armor.ac",shield))
        assertTrue(obj("{}").shownInEditor(shield["armor"]!!.jsonObject,12,"armor.shield_bonus",shield))
    }

    @Test fun spellAndEquipmentProfilesValidateRelatedValues() {
        assertTrue(validCatalogueFormula("2д4 + 1к6 + 2"))
        assertFalse(validCatalogueFormula("2d6 +"))
        assertNotNull(catalogueProfileIssue(1,obj("""{"range_min":60,"range_max":30}""")))
        assertNotNull(catalogueProfileIssue(19,obj("""{"type":"оружие"}""")))
        assertNotNull(catalogueProfileIssue(5,obj("""{"range":{"kind":"ranged","distance":0}}""")))
        assertNotNull(catalogueProfileIssue(5,obj("""{"time":{"kind":"custom","text":" "}}""")))
        assertNotNull(catalogueProfileIssue(5,obj("""{"item_creation":[{"choose_count":true,"outputs":[]}]}""")))
        val table = """{"damage":{"roll_table":{"count":2,"sides":2,"rows":[{"value":1,"damage_type":2},{"value":2,"damage_type":3}]},
            "attack_chain":{"trigger":"matching_damage"}}}"""
        assertNull(catalogueProfileIssue(5,obj(table)))
        assertNotNull(catalogueProfileIssue(5,obj(table.replace("count\":2","count\":1"))))
        assertNotNull(catalogueProfileIssue(5,obj(table.replace("value\":2","value\":1"))))
    }
}
