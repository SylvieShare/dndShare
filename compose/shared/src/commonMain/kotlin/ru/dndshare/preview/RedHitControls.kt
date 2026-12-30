package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.red.RedHit
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

/** A mixed group has no single protection value or head multiplier. */
@Composable
internal fun RedHitControls(hit:RedHit,sp:Int?=null,headMultiplier:Int?=null,change:(RedHit)->Unit) {
    val modes=listOf("full","half","ignore")
    val head=if (headMultiplier==null) "Голова" else "Голова ×$headMultiplier"
    ShareEditorSegments(listOf("Тело",head),if (hit.location=="head") 1 else 0,true,{
        change(hit.copy(location=if (it==0) "body" else "head"))
    }) { i,color ->
        Icon(painterResource(if (i==0) Res.drawable.lucide_user_round else Res.drawable.lucide_skull),
            null,Modifier.size(18.dp),tint=color)
    }
    ShareEditorSegments(listOf("Полная","Половина","Обход"),modes.indexOf(hit.mode),true,{
        change(hit.copy(mode=modes[it]))
    }) { i,color ->
        val label=if (sp==null) listOf("SP","½ SP","0 SP")[i] else "${hit.copy(mode=modes[i]).protection(sp)} SP"
        Text(label,color=color,fontSize=15.sp,fontWeight=FontWeight.Bold)
    }
    val kind=when { hit.nonlethal -> 2; hit.critical -> 1; else -> 0 }
    ShareEditorSegments(listOf("Обычный","Критический","Оглушение"),kind,true,{
        change(hit.copy(critical=it==1,nonlethal=it==2))
    }) { i,color ->
        val icon=when(i) {
            0->Res.drawable.lucide_crosshair
            1->Res.drawable.lucide_skull
            else->Res.drawable.lucide_activity
        }
        Icon(painterResource(icon),null,Modifier.size(18.dp),tint=color)
    }
    when {
        hit.nonlethal -> ShareHint("Не снижает HP ниже 1. Без износа и травмы.")
        hit.mode=="ignore" -> ShareHint("Броня и отражение урона не действуют. Износа нет.")
        else -> Counter("Износ при пробитии",hit.wear,0..10) { change(hit.copy(wear=it)) }
    }
}
