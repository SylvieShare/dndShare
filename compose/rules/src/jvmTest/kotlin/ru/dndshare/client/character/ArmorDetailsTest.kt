package ru.dndshare.client.character

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.model.*

class ArmorDetailsTest {
    private fun json(raw:String)=Json.parseToJsonElement(raw).jsonObject
    private val empty=CharacterSheet("DND5",1,json("""{"values":{}}"""),1)
    private val result=DefenseValue(-1,-1,-1,13,0,0,emptyList(),0,13)
    private val plain=DndDerivedValues(empty,emptyMap())
    private fun worn(raw:String,shield:Boolean=false):ArmorOption {
        val armor=json(raw)
        val item=CatalogueItem(51,12,"Доспех",data=buildJsonObject {
            put("armor",armor)
            put("required_armor_proficiency",7)
        })
        return ArmorOption(item,armor,shield,0)
    }

    @Test fun describesTheProjectedContributionWithoutChangingIt() {
        val normal=armorDetails(plain,result,emptyList(),null)
        assertEquals("10 + 3 (Ловкость)",normal.formula)
        assertEquals("Щит не экипирован",normal.shieldHint)
        assertEquals("10 − 1 (Ловкость)",armorDetails(plain,result.copy(base=9),emptyList(),null).formula)
        val medium=worn("""{"ac":14,"dex_cap":2}""")
        val heavy=worn("""{"ac":18,"use_dex":false}""")
        val equipped=listOf(medium,heavy)
        val selected=armorDetails(plain,result.copy(body=0,base=16),equipped,null)
        assertEquals("14 + 2 (Ловкость) (макс. +2)",selected.formula)
        assertEquals(1,selected.conflicts.size)
        assertEquals(1,selected.warnings.size)
        assertEquals("Ловкость не учитывается",armorDetails(plain,result.copy(body=1,base=18),equipped,null).formula)
    }

    @Test fun shieldsFollowTheEditionAndNpcDoesNotGainDexterity() {
        val shield=worn("""{"shield":true}""",true)
        val slots=listOf(shield,shield)
        val active=result.copy(shield=0)
        val old=armorDetails(plain,active,slots,null)
        assertTrue(old.shieldHint.isEmpty())
        assertContains(old.warnings.single(),"Помеха")
        val revised=DndDerivedValues(empty.copy(sourceVersion="2024"),emptyMap())
        assertEquals("Щит без владения не увеличивает КД.",armorDetails(revised,active,slots,null).warnings.single())
        val npc=armorDetails(DndDerivedValues(empty,emptyMap(),npcArmorBase=13),result,emptyList(),null)
        assertTrue(npc.formula.isEmpty() && npc.shieldHint.isEmpty())
    }

    @Test fun explainsSelectedAbilityFormulaOnlyForMatchingNumbers() {
        fun stat(mod:Int)=StatValue(10,0,0,10,mod,mod,CheckValue(0,0,0,0,0),emptyMap())
        val formula=json("""{"base":10,"ability_ids":[2,3]}""")
        val scores=mapOf("DEX" to stat(3),"CON" to stat(-1))
        assertEquals("10 + 3 (Ловкость) − 1 (Телосложение)",describeAbilityArmor(formula,scores,12))
        assertEquals("Особая формула КД",describeAbilityArmor(formula,scores,14))
    }
}
