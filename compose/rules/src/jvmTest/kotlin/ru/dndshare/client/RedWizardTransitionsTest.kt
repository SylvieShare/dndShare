package ru.dndshare.client

import kotlin.test.*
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
        assertTrue(changed.cart.isEmpty() && changed.kit.isEmpty())
        assertEquals(draft.method,changed.method)
        assertTrue(changed.skills.isEmpty() && changed.roleLife.isEmpty())
        assertEquals(draft.name,changed.name)
        assertEquals(draft.life,changed.life)
    }
}
