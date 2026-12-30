package ru.dndshare.client.character

import kotlinx.serialization.json.*
import kotlin.test.*
import ru.dndshare.client.model.*

class EquipmentSourceTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private val armor = CatalogueItem(21,12,"Кольчуга",data=obj("""{"armor":{"ac":16,"use_dex":false}}"""))
    private val charm = CatalogueItem(22,19,"Оберег",data=obj("""{
        "activation":"carried","attunement":"none",
        "hp_bonuses":[{"base":3},{"base":5,"activation":"equipped"}],
        "granted_spells":[{"spell":91,"ability":5}],
        "confirmed_uses":[{"key":"ward","title":"Защита","confirm_label":"Укрыться"}],
        "use_resources":[{"key":"ward","title":"Защита","max_use":3,"dawn_recovery":{"mode":"full"}}]
    }"""))
    private val items = listOf(armor,charm).associateBy { it.id }
    private fun actor(row:String, equipped:Boolean=true):CharacterSheet {
        val slot=if(equipped) """"equipped":[$row]""" else """"sections":[{"id":"bag","items":[$row]}]"""
        return CharacterSheet("DND5",1,obj("""{"values":{"lvl":{"level":5},"hp":{"max":10},
            "items":{$slot}}}"""),3)
    }

    @Test fun nullMagicReferenceKeepsPhysicalArmorAndOfflineSpellOwnership() {
        val sheet=actor("""{"uid":"mail","item_id":21,"magic_item_id":null}""")
        assertEquals(21L,DndDerivedValues(sheet,items).tested().armor.body?.id)
        assertEquals(16,DndDerivedValues(sheet,items).tested().armor.total)
        val owner=actor("""{"uid":"stone","item_id":22,"magic_item_id":null,
            "params":{"magic":{"use_cooldowns":{"ward":1}}}}""",false)
        assertEquals(setOf(22L),featureOwnerIds(owner))
        val grants=syncAbilitySpellGrants(owner,items,emptyList())
        assertEquals(91L,grants.single().referenceId())
        assertEquals(grants,syncAbilitySpellGrants(owner,emptyMap(),grants))
        assertEquals(1,confirmedItemUses(owner,items,"stone").size)
        assertEquals(1,itemUseDawnCandidates(owner,items).size)
        assertEquals(13,DndDerivedValues(owner,items).tested().hpMaximum())
        assertEquals(18,DndDerivedValues(actor("""{"uid":"stone","item_id":21,"magic_item_id":22}"""),items).tested().hpMaximum())
    }

    @Test fun expiryAndEmptyStacksRemoveContributionsButLostMagicKeepsTheBase() {
        for (extra in listOf(""""count":0""",""""params":{"creation":{"expired":true},"magic":{"use_cooldowns":{"ward":1}}}""")) {
            val hero=actor("""{"uid":"stone","item_id":22,$extra}""")
            assertEquals(10,DndDerivedValues(hero,items).tested().hpMaximum())
            assertTrue(resourceControls(hero,items,includeInactive=true).isEmpty())
            assertTrue(itemUseDawnCandidates(hero,items).isEmpty())
            assertTrue(confirmedItemUses(hero,items,"stone").isEmpty())
            assertTrue(syncAbilitySpellGrants(hero,items,emptyList()).isEmpty())
            val mail=actor("""{"uid":"mail","item_id":21,$extra}""")
            assertNull(DndDerivedValues(mail,items).tested().armor.body)
        }
        val lost=obj("""{"uid":"mail","item_id":21,"params":{"magic":{"lost":true}}}""")
        assertTrue(lost.hasPhysicalUnit())
        assertFalse(lost.activeUnit())
        assertEquals(21L,DndDerivedValues(actor(lost.toString()),items).tested().armor.body?.id)
    }
}
