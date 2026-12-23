package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val redCoral=Color(0xffff6474)
internal val redCyan=Color(0xff56dfd5)
internal val redGold=Color(0xffffca65)
internal val redPanel=CutCornerShape(topEnd=14.dp,bottomStart=6.dp)
internal val redControl=CutCornerShape(topEnd=7.dp)

@Composable
internal fun SheetPalette(red:Boolean,content:@Composable ()->Unit) {
    if (!red) { content();return }
    val palette=Share.colors.copy(background=Color(0xff12141a),surface=Color(0xff1e212a),
        header=Color(0xff191b23),raised=Color(0xff292e39),active=Color(0xff373e4c),
        popup=Color(0xff242832),text=Color(0xfff3f5fa),muted=Color(0xffa1aabc),
        secondary=Color(0xffc2c9d8),accent=Color(0xffbc2c46),highlight=redCoral,
        danger=redCoral,warning=redGold,info=redCyan,selection=redCoral.copy(alpha=.15f))
    ShareTheme(colors=palette,sizes=Share.sizes,typography=MaterialTheme.typography) {
        CompositionLocalProvider(LocalContentColor provides palette.text) {
            Box(Modifier.fillMaxSize().background(palette.background)) { content() }
        }
    }
}

@Composable
internal fun RedTitle(text:String,modifier:Modifier=Modifier,end:@Composable ()->Unit={}) {
    Row(modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(4.dp,15.dp).background(redCoral))
        ShareTitle(text,Modifier.weight(1f),fontSize=17.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
        end()
    }
}

@Composable
internal fun RedPanel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    Column(modifier.fillMaxWidth().clip(redPanel).background(Share.colors.surface).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
}

@Composable
internal fun RedIcon(icon:DrawableResource,tint:Color=Share.colors.secondary,label:String?=null) {
    Icon(painterResource(icon),label,Modifier.size(18.dp),tint=tint)
}

@Composable
internal fun RedNavigation(tabs:List<String>,selected:Int,motion:ShareTabMotion,choose:(Int)->Unit) {
    val icons=listOf(Res.drawable.lucide_layout_grid,Res.drawable.sheet_tab_stats,
        Res.drawable.sheet_tab_weapons,Res.drawable.sheet_tab_red_cyberware,Res.drawable.sheet_tab_red_net,
        Res.drawable.sheet_container_box,Res.drawable.sheet_tab_red_roles,Res.drawable.lucide_user_round,
        Res.drawable.sheet_edit_note)
    if (LocalWindow.current!=ShareWindow.Phone) {
        SystemSections(tabs,icons,selected,motion=motion,choose=choose)
        return
    }
    val visible=listOf(0,1,2,5)
    var more by remember { mutableStateOf(false) }
    val index=visible.indexOf(selected).takeIf { it>=0 } ?: 4
    Column(Modifier.fillMaxWidth().background(Share.colors.header)) {
        ShareIconTabs(listOf("Сводка","Навыки","Бой","Вещи","Ещё"),if(index==4)-1 else index,
            { if(it==4)more=true else choose(visible[it]) },Modifier.padding(horizontal=7.dp,vertical=4.dp),
            selectedLabelOnly=false,distribute=true,centered=true) { i ->
            Icon(painterResource(if (i==4) Res.drawable.lucide_ellipsis else icons[visible[i]]),null,Modifier.size(19.dp))
        }
        HorizontalDivider(color=Share.colors.border)
    }
    androidx.compose.animation.AnimatedVisibility(index == 4) {
        Row(Modifier.fillMaxWidth().clickable { more=true }.padding(horizontal=16.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            RedIcon(icons[selected],redCoral)
            Text(tabs[selected],Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
            RedIcon(Res.drawable.lucide_chevron_right)
        }
    }
    if (more) ActionMenu(onDismissRequest={ more=false },title={ ShareHeading("Разделы персонажа") },
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            for ((i,label) in tabs.withIndex()) {
                Row(Modifier.fillMaxWidth().clip(redControl)
                    .background(if(i==selected) Share.colors.selection else Share.colors.surface)
                    .clickable(role=Role.Tab) { more=false;choose(i) }.heightIn(min=48.dp).padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    RedIcon(icons[i],if(i==selected) redCoral else Share.colors.secondary)
                    Text(label,Modifier.weight(1f))
                    if(i==selected) RedIcon(Res.drawable.lucide_circle_check,redCoral)
                }
            }
        }},confirmButton={ShareTextButton({more=false}) {Text("Закрыть")}})
}
