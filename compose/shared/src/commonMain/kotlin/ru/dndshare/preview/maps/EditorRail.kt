package ru.dndshare.preview.maps

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.maps.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private data class Tab(val key:String,val title:String,val icon:DrawableResource,val divider:Boolean=false)

private val tabs=listOf(
    Tab("tiles","Плитки",Res.drawable.lucide_layers),
    Tab("props","Объекты",Res.drawable.lucide_box),
    Tab("decals","Декали",Res.drawable.lucide_sticker),
    Tab("lights","Освещение",Res.drawable.lucide_lightbulb,true),
    Tab("areas","Области",Res.drawable.lucide_group),
    Tab("cameras","Камеры",Res.drawable.lucide_camera),
    Tab("settings","Настройки",Res.drawable.lucide_settings,true),
    Tab("performance","Нагрузка",Res.drawable.lucide_gauge),
    Tab("selection","Выбор",Res.drawable.lucide_scan),
)

@Composable
internal fun EditorRail(active:String?,unlocked:Boolean,narrow:Boolean,choose:(String)->Unit) {
    val size=if (narrow) 63.dp else 75.dp
    Column(Modifier.width(size).fillMaxHeight().background(Share.colors.background)
        .verticalScroll(rememberScrollState()).padding(vertical=6.dp,horizontal=5.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        for (tab in tabs) {
            if (tab.divider) HorizontalDivider(Modifier.width(40.dp).padding(vertical=6.dp),color=Share.colors.outline)
            val chosen=tab.key==active
            val allowed=unlocked || tab.key in listOf("performance","cameras","settings")
            val tint=when {
                !allowed -> Share.colors.muted.copy(alpha=.6f)
                chosen -> Color.White
                else -> Share.colors.secondary
            }
            Column(Modifier.fillMaxWidth().height(if(narrow) 58.dp else 64.dp)
                .background(if (chosen) Share.colors.accent else Color.Transparent,RoundedCornerShape(10.dp))
                .clickable(enabled=allowed) { choose(tab.key) },
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Icon(painterResource(tab.icon),null,Modifier.size(22.dp),tint=tint)
                Spacer(Modifier.height(5.dp))
                Text(tab.title,color=tint,fontSize=if(narrow) 9.sp else 10.sp,lineHeight=12.sp,
                    fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
    VerticalDivider(color=Share.colors.border)
}

@Composable
internal fun ModelShelf(
    models:List<TileModel>,objects:Boolean,chosen:String?,unlocked:Boolean,
    select:(TileModel)->Unit,other:()->Unit,drag:ShelfDrag,drop:(TileModel,GridCell)->Unit,close:()->Unit,
) {
    Column(Modifier.width(273.dp).fillMaxHeight().background(Share.colors.header)) {
        Row(Modifier.fillMaxWidth().background(Share.colors.surface).padding(10.dp,6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(if(objects) "Объекты" else "Плитки",Modifier.weight(1f),fontWeight=FontWeight.Bold)
            ShareIconButton(close) {
                Icon(painterResource(Res.drawable.lucide_panel_left_close),"Свернуть панель карты",Modifier.size(18.dp))
            }
        }
        Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (objects) ShareSecondaryButton(other,enabled=unlocked) { Text("Встроенные объекты") }
            key(objects) { ModelList(models,objects,chosen,unlocked,select,drag,drop) }
        }
    }
    VerticalDivider(color=Share.colors.border)
}
