package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.*
import ru.sylvieshare.ui.Share

/** The server supplies a target snapshot. Never fetch another player's sheet for a portrait. */
@Composable
internal fun TargetPortrait(target:JsonObject,size:Dp=36.dp) {
    val npc=target.text("kind")=="npc"
    val name=target.text("name").ifBlank { if (npc) "Существо" else "Персонаж" }
    val image=target.text("imageUrl").takeIf(String::isNotBlank)
    val letter=target.text("letter")
    Box(Modifier.size(size).clearAndSetSemantics {
        contentDescription=listOf(name,letter).filter(String::isNotBlank).joinToString(" · ")
    }) {
        Artwork(image,name,Modifier.fillMaxSize(),fit=true,character=!npc) {
            DisplayGlyph(target.text("svg"),name,Share.colors.secondary,Modifier.fillMaxSize()) {
                Artwork(null,name,Modifier.fillMaxSize(),fit=true,character=true)
            }
        }
        if (letter.isNotBlank()) Box(Modifier.align(Alignment.BottomEnd).background(
            Share.colors.raised,MaterialTheme.shapes.small)) {
            TargetMarker(letter,target.text("color"))
        }
    }
}

@Composable
internal fun TargetMarker(letter:String,color:String,stripe:Boolean=false) {
    val tint=color.removePrefix("#").takeIf { it.length==6 }?.toIntOrNull(16)?.let { Color(it or 0xff000000.toInt()) }
    if (stripe && tint!=null) Box(Modifier.width(4.dp).height(24.dp).background(tint,MaterialTheme.shapes.small))
    if (letter.isNotBlank()) {
        val ink=tint ?: Share.colors.highlight
        Box(Modifier.padding(end=if (stripe) 6.dp else 0.dp).size(if (stripe) 22.dp else 18.dp)
            .background(ink.copy(alpha=.14f),MaterialTheme.shapes.small),contentAlignment=Alignment.Center) {
            Text(letter,style=MaterialTheme.typography.labelLarge,color=ink)
        }
    }
}
