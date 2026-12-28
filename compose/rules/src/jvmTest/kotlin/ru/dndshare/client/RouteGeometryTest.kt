package ru.dndshare.client

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.maps.*
import ru.dndshare.client.model.text

class RouteGeometryTest {
    private val source=Json.parseToJsonElement("""{"routes":[{"id":"r","name":"Маяк","color":"#abcdef",
      "points":[{"id":"a","x":0.1,"y":0.2},{"id":"p","x":0.2,"y":0.6,"control":true},
      {"id":"q","x":0.3,"y":0.8,"control":true},{"id":"b","x":0.5,"y":0.2},
      {"id":"c","x":0.8,"y":0.2},{"id":"return","refId":"a"}]}]}""").jsonObject
    private val atlas=Atlas(source)
    private val route=atlas.route("r")
    private val legs=route.legs()

    @Test fun bendsAreLocalAndReverseWithTheirVisits() {
        assertEquals(3,legs.size)
        val reversed=atlas.reorder("r",0,1).value.jsonObject.rows("points")
        assertEquals(listOf("b","q","p","a","c","return"),reversed.map { it.text("id") })
        val moved=atlas.reorder("r",1,2).value.jsonObject.rows("points")
        assertEquals(listOf("a","c","b","return"),moved.map { it.text("id") })
        assertEquals(listOf("a","b","c","return"),atlas.clearBends(legs[0]).value.jsonObject.rows("points").map { it.text("id") })
        assertFailsWith<IllegalArgumentException>{atlas.clearBends(legs[1])}
    }

    @Test fun cubicTwoPointBendIsIndependentAndBounded() {
        val curves=legs[1].curves(100f,100f) { Waypoint(it.decimal("x")*100,it.decimal("y")*100) }
        assertEquals(24.8f,curves.single().first.y,.001f)
        assertEquals(65f,curves.single().at(.5f).x,.001f)
        for (leg in legs) for (curve in leg.curves(100f,100f) { Waypoint(1f,0f) }) {
            assertEquals(Waypoint(1f,0f),curve.at(.5f))
        }
        val bounded=legs[1].curves(100f,100f) { Waypoint(it.decimal("x")*100,100f) }.single()
        assertEquals(100f,bounded.first.y)
    }

    @Test fun oneMarkerShowsBothVisitsAndPartyIsIndependentOfTheRoutePath() {
        val markers=atlas.markers("r")
        assertEquals(3,markers.size)
        val last=markers.single { it.last }
        assertEquals(listOf(1,4),last.numbers)
        assertEquals("return",last.visit.text("id"))
        assertFalse(atlas.canVisit("r","a"))
        assertTrue(atlas.canVisit("r","b"))
        assertFailsWith<IllegalArgumentException>{atlas.visit("r","return")}
        val changed=atlas.updateRoute("r","Порт","#123456",listOf(10,11)).value.jsonObject
        assertEquals(route["points"],changed["points"])
        assertEquals("[10,11]",changed["playerIds"].toString())
        assertFailsWith<IllegalArgumentException>{atlas.updateRoute("r","Порт","#123456",listOf(10,10))}
    }
}
