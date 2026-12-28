package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*
import ru.dndshare.client.model.Suggest

class PracticeRollTest {
    @Test fun actionExamplesKeepOfficialOrderAndExcludePrivateDuplicates() {
        val personal=Suggest(1,24,"Личное",code="attack",userId=5)
        val attack=Suggest(2,24,"Атака",code="attack")
        val dodge=Suggest(3,24,"Уклонение",code="dodge")
        val rows=listOf(personal,dodge,attack,attack.copy(id=4),dodge.copy(id=5,code="other"))
        assertEquals(listOf(attack,dodge),officialActions(listOf("attack","help","dodge"),rows))
        assertTrue(officialActions(listOf("attack"),listOf(personal)).isEmpty())
    }

    @Test fun keptFaceAndDiscardedIndexAgreeWithTheNotice() {
        for (mode in listOf("advantage","disadvantage")) for (a in 1..20) for (b in 1..20) {
            val result=practiceD20(mode,listOf(a,b))
            val kept=if(mode=="advantage") maxOf(a,b) else minOf(a,b)
            assertEquals(kept+5,result.total)
            assertEquals(kept,result.selected)
            val dropped=result.displayParts().first().getValue("dropped").jsonArray.single().jsonPrimitive.int
            assertEquals(if(kept==a) 1 else 0,dropped)
        }
        assertEquals(17,practiceD20("normal",listOf(12)).total)
    }

    @Test fun damageRequiresAHitAndOnlyDiceDoubleOnCritical() {
        for(natural in 1..20) {
            val bow=BowExample(natural)
            assertEquals(natural>=9,bow.hit)
            assertEquals(natural==20,bow.critical)
            if (!bow.hit) assertFailsWith<IllegalArgumentException> { bow.damage(listOf(6)) }
            else if (bow.critical) {
                assertEquals(12,bow.damage(listOf(6,3)).total)
                assertFailsWith<IllegalArgumentException> { bow.damage(listOf(6)) }
            } else assertEquals(9,bow.damage(listOf(6)).total)
        }
    }
}
