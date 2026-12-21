package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.red.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** The input belongs to the resource, independent of the current number of columns. */
@Composable
internal fun RedCondition(editor:SheetEditor,hp:RedHealth) {
    val resources=remember(hp) { hp.resources() }
    var editing by remember { mutableStateOf<RedResource?>(null) }
    val health=resources.first()
    val compact=LocalWindow.current==ShareWindow.Phone
    val space=Arrangement.spacedBy(9.dp)
    val cards: @Composable RowScope.(Int)->Unit = { index ->
        val resource=resources[index]
        Vital(editor,resource,hp,Modifier.weight(1f),compact && index==0) { editing=resource }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=space) {
        if (compact) Row(Modifier.fillMaxWidth()) { cards(0) }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=space) {
            if(!compact) cards(0)
            cards(1)
            cards(2)
        }
    }
    if (health.notice.isNotBlank() && health.current<=0) Text(health.notice,color=redCoral)
    editing?.let { original ->
        val current=resources.single { it.key==original.key }
        ResourceDialog(editor,current,original) { editing=null }
    }
}

@Composable
private fun Vital(editor:SheetEditor,resource:RedResource,hp:RedHealth,modifier:Modifier,wide:Boolean,edit:()->Unit) {
    val kind=resource.key
    val n=resource.current
    val cap=resource.range.last
    val color=when(kind) { "health"->redCoral; "luck"->redGold;else->redCyan }
    val icon=when(kind) { "health"->Res.drawable.lucide_heart; "luck"->Res.drawable.lucide_dices;else->Res.drawable.lucide_activity }
    val allowed=editor.enabled
    val detail=when {
        n>cap -> "Выше предела на "+(n-cap)
        kind=="humanity" && resource.notice.isNotBlank() -> resource.notice
        kind=="humanity" -> "Эмпатия "+hp.stats.score("EMP")
        kind=="health" -> hp.stats.condition+if(hp.stats.penaltyForWounds>0) " · −"+hp.stats.penaltyForWounds else ""
        else -> if(LocalWindow.current==ShareWindow.Phone)"Осталось из $cap" else "Потрачено · "+(cap-n).coerceAtLeast(0)
    }
    Column(modifier.then(if(wide) Modifier else Modifier.fillMaxHeight())
        .clip(redPanel).background(Share.colors.surface)
        .clickable(enabled=allowed,role=Role.Button,onClickLabel="Ввести · "+resource.label,onClick=edit)
        .padding(horizontal=if(wide)13.dp else 10.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            RedIcon(icon,color)
            Text(resource.label,Modifier.weight(1f),color=Share.colors.text,
                fontSize=if(wide)14.sp else 13.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold)
            if (wide) Text(detail,fontSize=12.sp,lineHeight=15.sp,color=if(hp.stats.penaltyForWounds>0) color else Share.colors.secondary)
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            if (editor.owner) Step("−",resource.label,allowed && n>resource.range.first) {
                if (n-1 !in resource.range) edit() else editor.edit { listOf(resource.edit(n-1)) }
            }
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.Center) {
                Text(n.toString(),fontSize=if(n in -99..999) 28.sp else 16.sp,
                    fontWeight=FontWeight.Bold,lineHeight=34.sp,color=color)
                if (wide || !editor.owner || LocalWindow.current!=ShareWindow.Phone)
                    Text(" / $cap",fontSize=15.sp,color=Share.colors.secondary)
            }
            if (editor.owner) Step("+",resource.label,allowed && n<cap) {
                if (n+1 !in resource.range) edit() else editor.edit { listOf(resource.edit(n+1)) }
            }
        }
        Segments(color,n,cap)
        if (!wide) Text(when {
            kind=="humanity" && n>cap -> "Макс. $cap · EMP "+hp.stats.score("EMP")
            kind=="humanity" && n>=0 -> "Макс. $cap · "+detail
            else->detail
        },color=if(n>cap || n<0) redGold else Share.colors.secondary,fontSize=12.sp,lineHeight=15.sp)
    }
}

@Composable
private fun Step(mark:String,title:String,active:Boolean,click:()->Unit) {
    Box(Modifier.size(40.dp).clip(redControl).background(Share.colors.raised)
        .clickable(active,role=Role.Button,onClick=click)
        .semantics {contentDescription="$title $mark 1"},contentAlignment=Alignment.Center) {
        Text(mark,fontSize=20.sp,fontWeight=FontWeight.Bold,
            color=if(active) Share.colors.text else Share.colors.muted.copy(alpha=.45f))
    }
}

@Composable
private fun Segments(color:Color,current:Int,cap:Int) {
    val inactive=Share.colors.active
    val fill by animateFloatAsState(if (cap > 0) (current.toFloat() / cap).coerceIn(0f, 1f) else 0f, tween(240))
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val n=if(cap in 1..12) cap else 12
        val ratio=fill
        val cut=2.dp.toPx()
        val step=(size.width-cut)/n
        fun cell(x:Float,w:Float,tint:Color) {
            if(w<=0f)return
            drawPath(Path().apply {
                moveTo(x+cut,0f);lineTo(x+cut+w,0f);lineTo(x+w,size.height)
                lineTo(x,size.height);close()
            },tint)
        }
        for(i in 0 until n) {
            val width=step-2.dp.toPx()
            cell(i*step,width,inactive)
            cell(i*step,width*(ratio*n-i).coerceIn(0f,1f),color)
        }
    }
}
