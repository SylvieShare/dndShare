package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.preview.catalogue.*

class PracticeRollTest {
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
