package ru.dndshare.preview.characters

import androidx.compose.runtime.staticCompositionLocalOf
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.client.character.DndDerivedValues
import ru.dndshare.client.character.VampireTotals
import ru.dndshare.client.model.Character
import ru.dndshare.data.Library
import ru.dndshare.data.SavedSheet

internal data class SheetDisplay(
    val saved: SavedSheet, val derived: DndDerivedValues, val library: Library?, val vampire: VampireTotals? = null,
)

internal data class SheetEntry(val id: String, val name: String, val portrait: String?, val template: String?)

/** The last few owned sheets can paint from an already calculated view after the saved document is read. */
internal class SheetDisplayMemory {
    private val displays = linkedMapOf<String, SheetDisplay>()
    var entry: SheetEntry? = null
        private set

    fun select(character: Character, portrait: String?) {
        val template = when {
            character.sourceName?.startsWith("DND", ignoreCase = true) == true -> "DND5"
            character.sourceName?.startsWith("Cyberpunk", ignoreCase = true) == true -> "CYBERPUNK_RED"
            character.sourceName?.startsWith("Vampire", ignoreCase = true) == true -> "VTM20"
            else -> null
        }
        entry = SheetEntry(character.uuid, character.name, portrait, template)
    }

    fun get(id: String, sheet: CharacterSheet): SheetDisplay? = displays[id]?.takeIf {
        it.derived.sheet.userId == sheet.userId && it.derived.sheet.templateName == sheet.templateName &&
            it.derived.sheet.sourceVersionId == sheet.sourceVersionId
    }

    fun forget(id:String) {
        displays.remove(id)
        if (entry?.id==id) entry=null
    }

    fun put(id: String, display: SheetDisplay) {
        displays.remove(id)
        displays[id] = display
        if (displays.size > 3) displays.remove(displays.keys.first())
    }
}

internal val LocalSheetDisplayMemory = staticCompositionLocalOf<SheetDisplayMemory> {
    error("Sheet display memory is missing")
}
