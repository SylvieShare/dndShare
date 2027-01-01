package ru.dndshare.client

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*
import ru.dndshare.client.red.*

class RedWizardTransitionsTest {
    private val draft=RedDraft(name="Ника",role="solo",method="edgerunner",rolls=listOf(5),
        stats=mapOf("INT" to 8),skills=mapOf("science" to 4),life=mapOf("home" to "Старая гавань"),
        roleLife=mapOf("friend" to "Вега"),cart=listOf(RedLine("ammo",10)),nativeRank=5,
        extraSkills=listOf(StartingSpecialization("test","language","Японский",2)),kit=mapOf("weapon" to 1))

    @Test fun reselectingTheSameModeDoesNotResetTheBuild() {
        assertSame(draft,draft.method(draft.method))
        assertSame(draft,draft.role(draft.role))
    }

    @Test fun roleStoriesSurviveReloadWithoutLeakingToAnotherRoleOrTheSheet() {
        val original = RedDraft(role = "solo", roleLife = mapOf("enemy" to "Старая история"),
            home = "Район", stats = mapOf("INT" to 7, "BODY" to 5))
        val next = original.role("rockerboy").copy(roleLife = mapOf("enemy" to "Новая история"))
        val restored = WireJson.decodeFromString(RedDraft.serializer(), WireJson.encodeToString(RedDraft.serializer(), next))
        assertEquals(original.stats,restored.stats)
        assertEquals(original.roleLife,restored.role("solo").roleLife)
        assertEquals(next.roleLife,restored.role("solo").role("rockerboy").roleLife)
        val cleared = restored.role("solo").copy(roleLife = emptyMap()).role("rockerboy").role("solo")
        assertTrue(cleared.roleLife.isEmpty())
        val rules = File(System.getProperty("creation.profiles"), "red.json").readText()
        val core = RedCore(WireJson.parseToJsonElement(rules).jsonObject)
        val doc = core.assemble(restored,listOf(CatalogueItem(1,1,"Предмет")),true)
        val life = doc.getValue("values").jsonObject.getValue("lifepath").jsonObject
        assertEquals(JsonPrimitive("Новая история"),life.getValue("roleSpecific").jsonObject["enemy"])
        assertFalse(doc.toString().contains("Старая история"))
        assertFalse(doc.toString().contains("inactiveRoleLife"))
    }

    @Test fun roleChangesRevalidateTheKeptBasketAgainstTheCurrentMethod() {
        val item = CatalogueItem(1,1,"Радио",data=Json.parseToJsonElement(
            """{"red_key":"radio","red_kind":"gear","facts":{"price":600}}""").jsonObject)
        val basket = RedDraft(cart=listOf(RedLine("radio",1))).role("tech")
        assertEquals(1950.0,redBudget(basket,mapOf("radio" to item)).general)
        assertFailsWith<IllegalArgumentException> { redBudget(basket.method("streetrat"),mapOf("radio" to item)) }
        assertEquals(500.0,redStartingBudget("edgerunner").general)
        assertEquals(800.0,redStartingBudget("complete").fashion)
    }

    @Test fun changeOnlyClearsDependentFields() {
        val other=draft.method("complete")
        assertEquals(draft.roleLife,other.roleLife)
        assertEquals(draft.life,other.life)
        assertTrue(other.stats.isEmpty() && other.skills.isEmpty() && other.rolls.isEmpty())
        assertEquals(draft.cart,other.cart)
        assertEquals(draft.kit,other.kit)
        assertEquals(4,other.nativeRank)
        assertTrue(other.extraSkills.isEmpty())
        val changed=draft.role("tech")
        assertEquals(draft.cart,changed.cart)
        assertTrue(changed.kit.isEmpty())
        assertEquals(draft.method,changed.method)
        assertTrue(changed.skills.isEmpty() && changed.roleLife.isEmpty())
        assertEquals(draft.name,changed.name)
        assertEquals(draft.life,changed.life)
    }
}
