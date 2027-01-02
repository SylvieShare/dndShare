package ru.dndshare.preview

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.red.RedDamageKind
import ru.dndshare.preview.sessions.redTargetSP
import ru.dndshare.preview.sessions.redTargetValues

class RedOutcomesTest {
    private fun row(raw:String)=Json.parseToJsonElement(raw).jsonObject

    @Test fun pickerOnlyReadsHealthFromAnAvailableSnapshot() {
        val zero=row("""{"kind":"character","snapshot":{"values":{"health":{"current":0}}}}""")
        assertNotNull(zero.redTargetValues())
        assertNull(row("""{"kind":"character","snapshot":{"values":{"health":{"current":null}}}}""").redTargetValues())
        assertNull(row("""{"kind":"character","charUuid":"other"}""").redTargetValues())
        assertNull(redTargetSP(zero,null,"body"))
        val npc=row("""{"kind":"npc","snapshot":{"combatant":{"override":{"ac":17,"redArmor":{"body":9,"head":0}}}}}""")
        assertEquals(9,redTargetSP(npc,null,"body"))
        assertEquals(0,redTargetSP(npc,null,"head"))
        assertNull(npc.redTargetValues())
        assertNull(redTargetSP(row("""{"kind":"npc"}"""),null,"body"))
    }

    @Test fun criticalFailureSubtractsTheExtraDieAndPreservesTheOutcomeForTheMaster() {
        val roll=row("""{"total":-3,"dice":[1,6],"critical":"failure","base":2,"dv":0,"success":false,"luckSpent":1}""")
        val event=buildJsonObject { put("red",roll) }
        val parts=redEventParts(event)
        assertEquals(redDiceParts(roll),parts)
        assertEquals(listOf("+","-","+"),parts.map { it["sign"]?.jsonPrimitive?.content })
        assertEquals(listOf(10,10),parts.take(2).map { it.getValue("sides").jsonPrimitive.int })
        assertEquals("Провал · DV 0 · Удача −1",redEventOutcome(event))
        assertEquals(redRollSummary(roll),redEventOutcome(event))
    }

    @Test fun weaponMultiplierAndSecondaryDiceAreNotExtraD10Checks() {
        val roll=row("""{"dice":[4,6],"expression":"2d6 × 3 + 2","base":2,"total":32,"damageOptions":{},
            "opponentDice":[1,8],"damageDice":[4,2]}""")
        val parts=redDiceParts(roll)
        assertEquals(JsonPrimitive(6),parts.first()["sides"])
        assertEquals(JsonPrimitive("×"),parts[1]["sign"])
        assertEquals(JsonPrimitive(3),parts[1]["value"])
        assertEquals(JsonPrimitive(2),parts.last()["value"])
        assertEquals(JsonPrimitive("-"),redDiceParts(roll,"opponentDice")[1]["sign"])
        assertEquals(JsonPrimitive(6),redDiceParts(roll,"damageDice")[1]["sides"])
        val injury=row("""{"kind":"injury","red":{"title":"Травма","diceSides":6,"dice":[1,4],"base":0,"total":5}}""")
        assertEquals("Травма",redEventOutcome(injury))
        assertEquals(2,redEventParts(injury).size)
        assertTrue(redEventParts(injury).all { it["sides"]==JsonPrimitive(6) })
    }

    @Test fun noHitPointLossStillShowsArmorWear() {
        val acid=redImpactSummary(row("""{"red":{"location":"body","beforeSP":11,"afterSP":10,"protection":11},"total":0,"hpLost":0}"""))
        assertEquals(RedImpactSummary(0,"Тело · 10 SP (−1)",""),acid)
        val data=row("""{"damageRoll":true,"red":{"total":0,"expression":"0","dice":[],"effect":"Кислота","damageOptions":{"ablationOnly":true,"ablation":1}}}""")
        assertTrue(redEffectOnly(data))
        assertEquals(RedDamageKind.ArmorWear,redEventDamageKind(data))
        assertFalse(redEffectOnly(row("""{"damageRoll":true,"result":{"total":0}}""")))
        val message=redEventOutcome(data)
        assertEquals("Только износ · 1 SP · Кислота",message)
    }

    @Test fun theManualEffectDoesNotAdvertiseApplyingZeroDamage() {
        val manual=row("""{"damageRoll":true,"redDamage":{"armorMode":"ignore","ablation":0},
            "red":{"total":0,"expression":"0","dice":[],"effect":"Отдельная проверка",
            "damageOptions":{"armorMode":"ignore","ablation":0}}}""")
        assertEquals(RedDamageKind.ManualEffect,redEventDamageKind(manual))
        assertEquals("Отдельная проверка",redEventOutcome(manual))
        val delayed=row("""{"damageRoll":true,"red":{"total":5,"dice":[5],"effect":"Последствие при пробитии"}}""")
        assertEquals(RedDamageKind.Damage,redEventDamageKind(delayed))
        val wear=row("""{"damageRoll":true,"redDamage":{"ablationOnly":true},"red":{"total":0,"dice":[]}}""")
        assertEquals(RedDamageKind.ArmorWear,redEventDamageKind(wear))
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
