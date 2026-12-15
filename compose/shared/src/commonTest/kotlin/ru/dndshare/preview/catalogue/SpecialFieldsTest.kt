package ru.dndshare.preview.catalogue

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.text

class SpecialFieldsTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject

    @Test fun priceHasIndependentAmountAndRangeWithOneCurrency() {
        val schema=listOf(obj("""{"key":"cost","type":"int_by_suggest","name":"Стоимость","allow_range":true,"suggest_type_id":17}"""))
        fun invalid(fields:String)=validateForm(schema,buildJsonObject { put("cost",obj(fields)) })
        assertNull(invalid("""{"min":0,"max":2,"value":1.5,"suggest_id":3}"""))
        assertNull(invalid("""{"min":1,"max":2,"suggest_id":3}"""))
        assertNull(invalid("""{"value":0,"suggest_id":3}"""))
        assertNotNull(invalid("""{"min":2,"max":1,"suggest_id":3}"""))
        assertNotNull(invalid("""{"min":1,"value":3,"suggest_id":3}"""))
        assertNotNull(invalid("""{"value":2}"""))
        assertNotNull(invalid("""{"value":-1,"suggest_id":1}"""))
        val fields=catalogueSpec(schema.first())["fields"].arrayValue()
        assertEquals(17,fields.last().jsonObject["suggest_id"].number())
        assertEquals("suggest",fields.last().jsonObject.text("type"))
    }

    @Test fun movementAndDescriptionRowsAreEditableWithTheCorrectTypes() {
        val speed=obj("""{"key":"speed_opt","type":"speed_opt"}""")
        val features=obj("""{"key":"feats","type":"blocks"}""")
        assertEquals("description",catalogueSpec(features)["fields"].arrayValue().last().jsonObject.text("type"))
        assertNotNull(validateForm(listOf(speed),obj("""{"speed_opt":[{"name":"Полёт","value":-20}]}""")))
        assertNull(validateForm(listOf(speed),obj("""{"speed_opt":[{"name":"Полёт","value":20}]}""")))
    }
}
