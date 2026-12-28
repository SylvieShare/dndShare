package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*

@Composable
internal fun BookSearch(page:SpellPage,tab:JsonObject,replace:String?=null,close:()->Unit) {
    val sheet=page.sheet
    val key=tab.text("key")
    val items=page.derived.items
    val known=remember(tab) { tab["spells"].arrayValue().mapNotNull { it.referenceId() }.toSet() }
    val rules=remember(sheet,tab,items) { spellBookRules(sheet,tab,items) }
    val defaults=remember(rules) {
        buildJsonObject {
            rules?.casting?.classId?.let { put("classes.id",JsonArray(listOf(JsonPrimitive(it)))) }
            if (rules!=null) put("lvl",JsonArray((0..rules.maximumCircle.coerceIn(0,9)).map(::JsonPrimitive)))
        }
    }
    val circles=remember(rules) {
        QuickCatalogueFilter("lvl",(0..(rules?.maximumCircle ?: 9).coerceIn(0,9)).map {
            JsonPrimitive(it) to if (it==0) "Заговоры" else it.toString()
        })
    }
    val title=if (replace==null) "Добавить заклинание" else "Заменить заклинание"
    LocalCataloguePicker.current(CataloguePick(title,sheet.catalogueContext(),{listOf(5L)},close,
        sources=sheet.catalogueSources(),enabled=page.editor.enabled,defaults=defaults,quick=circles,
        accept={it.id !in known},restrictions={spellBookEligibility(sheet,tab,it,items,replace.orEmpty())},
        confirm={if (replace==null) "Добавить" else "Заменить"}) { chosen ->
        page.editor.edit { listOf(sheet.bookEntry(key,chosen,items,replace)) }
        close()
    })
}
