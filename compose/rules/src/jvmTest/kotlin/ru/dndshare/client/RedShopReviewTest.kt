package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedShopReviewTest {
    private val core = RedCore(WireJson.parseToJsonElement(
        File(System.getProperty("creation.profiles"), "red.json").readText()).jsonObject)
    private fun product(id: Long, key: String, kind: String, facts: String) =
        CatalogueItem(id, 20, key, data=buildJsonObject {
            put("red_key", key)
            put("red_kind", kind)
            put("facts", Json.parseToJsonElement(facts))
        })
    private val link = product(1,"cyberware-neural-link","cyberware",
        """{"foundation":true,"price":500,"slots":5,"humanity":7}""")
    private val plug = product(2,"cyberware-interface-plugs","cyberware",
        """{"cyberCategory":"neuralWare","size":1,"price":100,"humanity":7}""")
    private val coat = product(3,"coat","clothing","""{"price":100}""")
    private val stock = listOf(link,plug,coat)
    private val items = stock.associateBy { it.redKey }

    @Test fun failedPurchaseKeepsBothBalancesAndCanBeRepaired() {
        val invalid = RedDraft(cart=listOf(RedLine(link.redKey,6), RedLine("coat",9,"fashion")))
        val review = redBudgetReview(invalid,items)
        assertEquals(RedBudget(-450.0,-100.0),review.remaining)
        assertEquals(2,review.issues.size)
        assertNull(review.offer(plug))
        assertFailsWith<IllegalArgumentException> { redBudget(invalid,items) }
        val adjusted = invalid.copy(cart=listOf(RedLine(link.redKey,1),RedLine("coat",1,"fashion")))
        assertEquals(RedBudget(2050.0,700.0),redBudget(adjusted,items))
        val hidden = redBudgetReview(adjusted,items+("coat" to coat.copy(hidden=true)))
        assertTrue(hidden.issues.single().contains("coat"))
        assertEquals(2050.0,hidden.remaining.general)
    }

    @Test fun projectedHumanityAndSlotCostsMatchSavedDocument() {
        val draft = RedDraft(cart=listOf(RedLine(link.redKey,1),RedLine(plug.redKey,2)))
        val result = core.reviewLoadout(draft,stock)
        assertNull(result.issue)
        assertEquals(39,result.humanity)
        assertEquals(listOf(RedSlotUse(link.name,2,5)),result.slots)
        val saved = core.assemble(draft,stock,true).getValue("values").jsonObject
        val implants = RedImplants(RedPlay(saved, core, stock.associateBy { it.redKey }))
        assertEquals(result.humanity, implants.current)
        assertEquals(54, result.humanityLimit)
        assertEquals(implants.cap, result.humanityLimit)
        fun error(lines: List<RedLine>) = core.reviewLoadout(draft.copy(cart=lines),stock)
        assertNotNull(error(listOf(RedLine(plug.redKey,1))).issue)
        assertNotNull(error(listOf(RedLine(link.redKey,1),RedLine(plug.redKey,6))).issue)
        val depleted = error(listOf(RedLine(link.redKey,1),RedLine(plug.redKey,9)))
        assertTrue(depleted.issue.orEmpty().contains("человечности"))
        assertNull(depleted.humanity)
        assertTrue(depleted.slots.isEmpty())
    }

    @Test fun staleKitSelectionIsReportedInsteadOfBeingSilentlyReplaced() {
        val role = core.roles.first { r -> r["kit"].arrayValue().any { "choice" in it.jsonObject } }
        val field = role["kit"].arrayValue().first { "choice" in it.jsonObject }.jsonObject.text("choice")
        val draft = RedDraft(role=role.text("key"),method="streetrat",kit=mapOf(field to 999))
        assertEquals("Выберите вариант комплекта.", core.reviewLoadout(draft,stock).issue)
    }
}
