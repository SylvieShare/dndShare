package ru.dndshare.preview.catalogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal data class LevelChange(val level:Int,val hp:String,val features:List<CatalogueItem>,val changes:List<String>)

/** Use the same slot progression as the sheet. No advancement is applied. */
internal fun classLevels(job:CatalogueItem,variant:CatalogueItem?,available:List<CatalogueItem>):List<LevelChange> {
    val items=listOfNotNull(job,variant).associateBy { it.id }
    val matching=available.filter { feature->
        val owners=feature.data["class_ids"].parts().mapNotNull { it.referenceId() }
        val variants=feature.data["subclass_ids"].parts().mapNotNull { it.referenceId() }
        !feature.hidden && (owners.isEmpty() || job.id in owners) &&
            (variants.isEmpty() || variant?.id in variants)
    }
    val ability=job.data.text("asi_levels").split(',').mapNotNull { it.trim().toIntOrNull() }
    val die=job.data.text("hit_die").lowercase().removePrefix("d").removePrefix("к").toIntOrNull()
    var last=emptyMap<String,Int>()
    return (1..20).map { level->
        val entry=buildJsonObject {
            put("id",job.id)
            put("level",level)
            if(variant!=null) put("subclass",buildJsonObject { put("id",variant.id) })
        }
        val pools=spellSlotPools(listOf(entry),items)
        val next=mutableMapOf<String,Int>()
        val changes=buildList {
            if(level in ability) add("Улучшение характеристик")
            if(level==job.data["subclass_level"].number()) add(variant?.name ?: "Выбор подкласса")
            for((key,rows) in pools) for (raw in rows.arrayValue()) {
                val row=raw.objectValue()
                val circle=row["level"].number()
                val count=row["total"].number()
                val name=if(key=="short_rest") "Магия договора" else "Ячейки"
                val index="$key/$circle"
                next[index]=count
                val gain=count-(last[index] ?: 0)
                if(gain>0) add("$name · $circle круг · +$gain")
            }
            for (feature in matching) {
                val data=feature.data
                if (level<=data["level"].number(1)) continue
                for (field in listOf("scaling","display_scaling","choices")) {
                    for (step in data[field].parts().filterIsInstance<JsonObject>().filter { it["level"].number()==level }) {
                        val note=step.text("text").ifBlank { step.label() }.ifBlank { step.text("value") }
                        add(feature.name+" · "+if(note.isNotBlank()) plain(note) else "Усиление")
                    }
                }
            }
        }
        last=next
        val hp=if (die==null) "" else if(level==1) "$die + ТЕЛ" else "1к$die или ${die/2+1} + ТЕЛ"
        LevelChange(level,hp,matching.filter { it.data["level"].number(1)==level },changes.distinct())
    }
}

@Composable
internal fun CardReader.ClassPath(repo:Catalogue,local:Library?) {
    val context=LocalEdition.current ?: return
    val job=if(card.kind==9L) card.item else names[card.data["class"].referenceId()] ?: return
    val variants=job.data["subclasses"].parts().mapNotNull { names[it.referenceId()] }.filterNot { it.hidden }
    var selected by rememberSaveable(card.item.id) { mutableStateOf<Long?>(null) }
    val variant=if(card.kind==17L) card.item else variants.find { it.id==selected }
    var show by rememberSaveable(card.item.id) { mutableStateOf(false) }
    DetailHeading("Развитие по уровням",Mark.Level)
    ShareValueRow("Уровни 1–20",if(show) "Свернуть" else "Показать",filled=true,onClick={show=!show})
    if(show) {
        if (variants.isNotEmpty() && card.kind==9L) ChooseRow("Подкласс",
            listOf("" to "Только класс")+variants.map { it.id.toString() to it.name },
            listOf(selected?.toString().orEmpty())) { selected=it.toLongOrNull() }
        val options=rememberRequest(repo,job.id,local,context) {
            val filter=buildJsonObject { put("class_ids.id",JsonArray(listOf(JsonPrimitive(job.id)))) }
            local?.filter(context.sourceVersionId,4L,"",filters=filter) ?: buildList {
                do {
                    val batch=repo.page(context,4L,"",null,size,100,filters=filter)
                    val added=batch.filterNot { row -> any { it.id==row.id } }
                    addAll(added)
                } while (batch.size==100 && added.isNotEmpty())
            }
        }
        Loaded(options) { raw ->
            val levels=remember(raw,job,variant) { classLevels(job,variant,raw) }
            for (row in levels) NamedBlock("${row.level} уровень",Mark.Level) {
                if (row.hp.isNotBlank()) ShareHint("Хиты · "+row.hp)
                row.changes.forEach { Text(it,fontSize=14.sp) }
                for(feature in row.features) CatalogueRow(feature,null,false) { open(feature) }
            }
        }
    }
}
