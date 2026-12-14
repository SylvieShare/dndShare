package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.preview.catalogue.validateForm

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
}
