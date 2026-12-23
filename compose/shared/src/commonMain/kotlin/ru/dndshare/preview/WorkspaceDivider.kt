package ru.dndshare.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import ru.sylvieshare.ui.Share

// Percentage coordinates of the shared Vue WorkspaceRowDivider, rotated in metric rows.
private val edge = intArrayOf(
    0,44,3,33,7,45,11,15,15,42,20,37,25,53,29,20,
    33,39,38,41,43,23,48,55,52,43,58,35,63,16,68,44,
    73,39,78,53,82,19,87,45,92,34,97,47,100,39,100,68,
    97,77,92,65,87,76,82,59,78,82,73,70,68,75,63,51,
    58,65,52,74,48,84,43,61,38,72,33,70,29,56,25,83,
    20,67,15,73,11,54,7,76,3,63,0,75,
)

@Composable
internal fun WorkspaceDivider(
    modifier: Modifier = Modifier, vertical: Boolean = false,
    ink: Color = Share.colors.outline.copy(alpha = .55f), thickness: androidx.compose.ui.unit.Dp = 3.dp,
) {
    val stops=arrayOf(0f to Color.Transparent,.09f to ink,.91f to ink,1f to Color.Transparent)
    Canvas(if(vertical) modifier.width(thickness) else modifier.fillMaxWidth().height(thickness)) {
        val path=Path()
        for(i in edge.indices step 2) {
            val x=size.width*(if(vertical) 100-edge[i+1] else edge[i])/100f
            val y=size.height*(if(vertical) edge[i] else edge[i+1])/100f
            if (i==0) path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.close()
        drawPath(path,if(vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops))
    }
}
