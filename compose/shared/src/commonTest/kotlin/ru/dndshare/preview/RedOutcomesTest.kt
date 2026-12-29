package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*

class RedOutcomesTest {
    private fun row(raw:String)=Json.parseToJsonElement(raw).jsonObject

    @Test fun noHitPointLossStillShowsArmorWear() {
        val acid=redImpactSummary(row("""{"red":{"location":"body","beforeSP":11,"afterSP":10,"protection":11},"total":0,"hpLost":0}"""))
        assertEquals(RedImpactSummary(0,"Тело · 10 SP (−1)",""),acid)
        val data=row("""{"damageRoll":true,"red":{"total":0,"expression":"0","dice":[],"effect":"Кислота","damageOptions":{"ablationOnly":true,"ablation":1}}}""")
        assertTrue(redEffectOnly(data))
        assertFalse(redEffectOnly(row("""{"damageRoll":true,"result":{"total":0}}""")))
        val message=redEventOutcome(data)
        assertEquals("Только износ · 1 SP · Кислота",message)
    }

    @Test fun actualDamageIsCappedAndArmorIsNotTemporaryHealth() {
        val stun=assertNotNull(redImpactSummary(row("""{"red":{"location":"head","beforeSP":7,"afterSP":7,
            "protection":4,"deflected":2,"nonlethal":true},"absorbed":4,"total":22,"hpLost":3}""")))
        assertEquals(3,stun.damage)
        assertEquals("Голова · 7 SP",stun.armor)
        assertEquals("Защита 4 SP · Соло отразил 2 · Оглушение · Броня поглотила 4",stun.notes)
        val legacy=redImpactSummary(row("""{"damage":[{"defense":"SP 8"}],"absorbed":7,"total":0}"""))
        assertEquals(RedImpactSummary(0,"SP 8","Броня поглотила 7"),legacy)
        assertNull(redImpactSummary(row("""{"damage":[{"defense":"resistance"}],"absorbed":7}""")))
    }
}
