package ru.dndshare.preview.characters

import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal fun SheetEditor.changeResource(resource:ResourceControl,next:Int,items:Map<Long,CatalogueItem>,
    committed:()->Unit={}) {
    if (!enabled) return
    val event=resource.changeEvent(next,items) ?: return
    checked(committed,metadata=listOf(event).eventMetadata(eventSession)) {
        resourceChangePatches(sheet,resource,next,items)
    }
}

internal fun SheetEditor.confirmUse(use:ConfirmedItemUse,items:Map<Long,CatalogueItem>,committed:()->Unit) {
    val resource=use.resource ?: return
    if (!enabled || use.error.isNotBlank()) return
    val event=resource.changeEvent(resource.value-use.cost,items,use) ?: return
    checked(committed,metadata=listOf(event).eventMetadata(eventSession)) {
        confirmItemUsePatches(sheet,items,use.uid,use.key)
    }
}

internal fun SheetEditor.changeSlot(pool:String,level:Int,used:Int,committed:()->Unit={}) {
    if (!enabled) return
    val row=sheet.values["spells"].objectValue()["slot_pools"].objectValue()[pool].arrayValue()
        .map { it.objectValue() }.singleOrNull { it["level"].number()==level } ?: return
    val event=slotChangeEvent(pool,level,row["total"].number(),row["used"].number(),used) ?: return
    checked(committed,metadata=listOf(event).eventMetadata(eventSession)) {
        listOf(spellSlotUsedPatch(sheet,pool,level,used))
    }
}

internal fun SheetEditor.toggleFeature(widget:FeatureWidget,items:Map<Long,CatalogueItem>) {
    checked({},metadata=listOf(widget.toggleEvent(items)).eventMetadata(eventSession)) {
        featureWidgetPatches(sheet,widget.key,items)
    }
}
