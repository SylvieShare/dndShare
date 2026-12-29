package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*

internal data class RichRoll(val formula:String,val label:String,val parts:List<DiceTerm>) {
    val expression=buildString {
        for ((i,part) in parts.withIndex()) {
            if (i>0 || part.operator!="+") append(part.operator)
            if (part.sides==null) append(part.amount)
            else {
                if (part.amount!=1) append(part.amount)
                append('d').append(part.sides)
            }
            if (part.color!=null) append("{|").append(part.color).append('}')
        }
    }

    // Reserve room for the same spaces, operators and count used by DiceExpression.
    val width=parts.mapIndexed { i,part ->
        val operand=if (part.sides==null) part.amount.toString().length*11
            else 26+if (part.amount==1) 0 else 21+part.amount.toString().length*11
        operand+if (i==0 && part.operator=="+") 0 else 21
    }.sum()+8
}

internal fun richRoll(data:JsonObject,label:String):RichRoll? {
    val raw=data.text("formula").trim()
    if (raw.length !in 1..80) return null
    val terms=runCatching { parseDiceTerms(raw) }.getOrNull() ?: return null
    if (terms.none { it.sides!=null }) return null
    val title=data.text("label").trim().ifBlank { label.trim() }.ifBlank { raw }
    return RichRoll(raw,title,terms)
}

internal fun descriptionRolls(html:String):List<RichRoll> =
    inlinePattern.findAll(html.replace(unsafeRichContent,"")).mapNotNull { tag ->
        val attrs=richAttributes(tag.groupValues[1])
        if (attrs["data-rich-node"]!="dice") return@mapNotNull null
        val data=decodePayload(attrs["data-rich-payload"].orEmpty()) ?: return@mapNotNull null
        richRoll(data,decodeEntities(tag.groupValues[2]))
    }.distinctBy { it.parts to it.label }.toList()

internal class RichRollOrigin(val item:CatalogueItem?=null,val action:String="") {
    private val usable=item?.data?.get("usable").objectValue()
    private fun terms(key:String)=usable.text(key).takeIf { it.isNotBlank() }?.let {
        runCatching { parseDiceTerms(it) }.getOrNull()
    }
    private val healing=terms("healing")
    private val temporary=terms("temporary_hp")
    fun kind(roll:RichRoll)=when(roll.parts) {
        healing -> "heal"
        temporary -> "temporary_hp"
        else -> "formula"
    }
    fun request(roll:RichRoll):SheetRollRequest {
        val title=listOf(action.trim(),roll.label).filter(String::isNotBlank).distinct().joinToString(" · ")
        return SheetRollRequest(title.take(255).dropLastWhile { it.isHighSurrogate() },kind=kind(roll),formula=roll.formula,
            sourceItemId=item?.id?.takeIf { it>0 },sourceName=item?.name.orEmpty(),repeatable=false)
    }
}

internal val LocalRichRollOrigin=compositionLocalOf { RichRollOrigin() }
internal val LocalSheetFormula=compositionLocalOf<DescriptionRollHandler?> { null }

@Composable
internal fun rememberDescriptionRoll(): (RichRoll)->Unit {
    val origin=LocalRichRollOrigin.current
    val sheet=LocalSheetFormula.current
    val overlay=LocalDescriptionOverlay.current
    val notices=overlay?.notices ?: LocalNotices.current
    return remember(origin,sheet,notices,overlay) {
        { roll:RichRoll ->
            val request=origin.request(roll)
            try {
                if (sheet==null) notices.roll(roll.formula,rollDice(roll.formula),request.title)
                else sheet.roll(request,overlay)
            } catch (problem:IllegalArgumentException) {
                notices.post(AppNotice("Проверьте формулу",problem.message.orEmpty()))
            }
        }
    }
}
