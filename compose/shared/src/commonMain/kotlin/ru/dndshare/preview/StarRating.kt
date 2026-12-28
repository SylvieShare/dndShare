package ru.dndshare.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.Share
import kotlin.math.*

/** Fractional display for averages and five accessible choices for personal ratings. */
@Composable
internal fun StarRating(value:Double,enabled:Boolean,change:((Int)->Unit)?) {
    val active=Share.colors.warning
    val inactive=Share.colors.outline
    val score=value.coerceIn(0.0,5.0)
    Row(if (change==null) Modifier.semantics { contentDescription="Средняя оценка "+score+" из 5" }
        else Modifier.selectableGroup()) {
        for (n in 1..5) {
            val fraction=(score-n+1).coerceIn(0.0,1.0).toFloat()
            val target=if (change==null) Modifier.size(24.dp).padding(2.dp) else Modifier
                .size(38.dp).semantics { contentDescription="Ваша оценка "+n+" из 5" }
                .selectable(selected=score==n.toDouble(),enabled=enabled,role=Role.RadioButton) { change(n) }
                .padding(6.dp)
            Canvas(target) {
                val star=Path()
                for (i in 0..9) {
                    val angle=(i*PI/5-PI/2).toFloat()
                    val length=size.minDimension*(if(i%2==0) .5f else .24f)
                    val x=center.x+cos(angle)*length
                    val y=center.y+sin(angle)*length
                    if (i==0) star.moveTo(x,y) else star.lineTo(x,y)
                }
                star.close()
                drawPath(star,inactive)
                if (fraction>0f) clipRect(right=size.width*fraction) { drawPath(star,active) }
            }
        }
    }
}
