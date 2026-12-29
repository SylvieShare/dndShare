package ru.dndshare.data

import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.itemChoices
import ru.dndshare.client.model.*

/** Replay published records through the same instance builder as the master and the player. */
class StockCatalogueTest {
    private val empty=JsonObject(emptyMap())

    @Test fun allPublishedStock() {
        val output=File(System.getProperty("stock.commands"))
        output.parentFile.mkdirs()
        output.delete()
        val commands=mutableListOf<JsonObject>()
        val snapshot=WireJson.parseToJsonElement(File(System.getProperty("stock.catalogue")).readText()).jsonObject
        val items=snapshot.getValue("items").jsonArray.map { it.jsonObject }
            .filter { it["typeId"].referenceId() in StockDraft.types+12L }
            .map { WireJson.decodeFromJsonElement<CatalogueItem>(it) }
        val records=items.associateBy { it.id }
        assertEquals(items.size,records.size)
        val library=Library(HandbookMetadata(),records)
        val types=snapshot.getValue("types").jsonArray.map { it.jsonObject }.associateBy { it["id"].referenceId() }
        for (type in StockDraft.types+12L) {
            val count=types.getValue(type)["countItems"].number()
            assertTrue(count>0)
            assertEquals(count,items.count { it.typeId==type },"Incomplete type $type")
        }
        var variants=0
        var weapons=0
        var chargeCases=0
        val failures=mutableListOf<String>()
        val stock=items.filter { it.typeId in StockDraft.types }
        for (item in stock) try {
            val kinds=magicBaseKinds(item)
            val weapon=MagicEquipmentKind.Weapon in kinds
            if (weapon) weapons++
            val editions=item.compatibility.filter { it.status in setOf("native","compatible") }.map { it.sourceVersionId }
            require(editions.isNotEmpty())
            for (edition in editions) {
                val bases=kinds.fold(listOf(emptyMap<MagicEquipmentKind,Long>())) { sets,kind ->
                    val fixed=chosenBase(item,empty,kind)
                    val candidates=if (fixed!=null) listOf(records.getValue(fixed)) else library.filter(edition,kind.typeId,"")
                        .filter { eligibleMagicEquipmentBase(item,it,kind) }
                    require(candidates.isNotEmpty()) { "No ${kind.title} in $edition" }
                    sets.flatMap { set -> candidates.map { set+(kind to it.id) } }
                }
                val options=itemChoices(item).fold(listOf(empty)) { sets,choice ->
                    sets.flatMap { draft ->
                        val values=characterChoiceOptions(choice,draft,records,library.metadata)
                        require(values.isNotEmpty() && choice["count"].number(1)==1) { "Uncovered choice $choice" }
                        values.map { (id,_) -> changeCharacterChoice(item,draft,choice.text("key"),buildJsonArray { add(id) }) }
                    }
                }
                val charges=initialChargeStocks(item.data).fold(listOf(emptyMap<String,String>())) { sets,r ->
                    val range=if (r.rule.text("mode")=="fixed") r.rule["value"].number().let { it..it }
                        else chargeRange(r.rule.text("formula"))
                    sets.flatMap { set -> range.map { set+(r.key to it.toString()) } }
                }
                for (base in bases) for (choice in options) for (input in charges) {
                    val configured=if (item.typeId==19L) configureMagicItem(null,item,null,base,choice,input,records,library.metadata) else null
                    val draft=StockDraft.catalogue(item,input,configured)
                    check(draft.source==if (item.typeId==1L || weapon) "weapon" else "items")
                    val entry=draft.entry
                    check(entry["count"].number()==1)
                    val received=JsonObject(entry+("uid" to JsonPrimitive("transfer-1")))
                    val resolved=if (draft.source=="weapon") resolveWeapon(received,records) else resolveInventoryItem(received,records)
                    check(resolved?.id==item.id) { "Owner resolved ${resolved?.id} instead of ${item.id}" }
                    for ((kind,id) in base) check(chosenBase(item,entry,kind)==id)
                    val magic=entry["params"].objectValue()["magic"].objectValue()
                    if (choice.isNotEmpty()) check(magic["choices"]==choice)
                    for ((key,count) in input) {
                        val left=if (key.isEmpty()) magic["remaining"] else magic["resource_counts"].objectValue()[key]
                        check(initialChargeValue(magic,key)==count.toInt() && left.number(-1)==count.toInt())
                        chargeCases++
                    }
                    commands+=buildJsonObject {
                        put("id",item.id);put("edition",edition)
                        put("name",draft.name)
                        put("source",draft.source)
                        put("entry",entry)
                    }
                    variants++
                }
            }
        } catch (e:Exception) {
            failures+="#${item.id} ${item.name}: ${e.message}"
        }
        println("Stock: ${stock.size} records, $weapons magic weapons, $variants variants, $chargeCases charge checks")
        assertTrue(weapons>0 && chargeCases>0)
        assertTrue(failures.isEmpty(),failures.joinToString("\n"))
        output.writeText(buildJsonObject {
            put("commands",JsonArray(commands))
            put("items",JsonArray(items.map { item -> buildJsonObject {
                put("id",item.id);put("kind",item.typeId);put("name",item.name);put("data",item.data)
                put("editions",WireJson.encodeToJsonElement(item.compatibility))
            } }))
        }.toString())
    }
}
