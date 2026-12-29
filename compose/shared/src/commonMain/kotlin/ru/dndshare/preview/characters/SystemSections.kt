package ru.dndshare.preview.characters

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import kotlinx.serialization.json.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import androidx.compose.ui.unit.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.resources.*

@Composable
internal fun SystemSections(labels: List<String>,icons: List<DrawableResource>,selected: Int,
    distribute:Boolean=labels.size<=6, motion: ShareTabMotion? = null, choose: (Int) -> Unit) {
    val wide = LocalWindow.current == ShareWindow.Desktop
    Box(Modifier.fillMaxWidth().background(Share.colors.header).padding(horizontal=12.dp,vertical=4.dp),
        contentAlignment=Alignment.Center) {
        if (wide) {
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                labels.forEachIndexed { index,title ->
                    val active = index==selected
                    val tint = if (active) Share.colors.highlight else Share.colors.secondary
                    Row(Modifier.background(if (active) Share.colors.selection else Share.colors.header,MaterialTheme.shapes.small)
                        .clickable(role=androidx.compose.ui.semantics.Role.Tab) { choose(index) }
                        .heightIn(min=54.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        Icon(painterResource(icons[index]),null,Modifier.size(22.dp),tint=tint)
                        Text(title,fontSize=14.sp,fontWeight=FontWeight.Bold,color=tint)
                    }
                }
            }
        } else ShareIconTabs(labels,selected,choose,
            selectedLabelOnly=LocalWindow.current==ShareWindow.Phone,distribute=distribute, position={ motion?.position }, centered=true) { index ->
            Icon(painterResource(icons[index]),null,Modifier.size(21.dp))
        }
    }
    HorizontalDivider(color=Share.colors.border)
}

@Composable
internal fun StringLine(
    label: String,initial: String,enabled: Boolean,modifier: Modifier=Modifier,
    prominent: Boolean=false,gold: Boolean=false,commit: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    Row(modifier.clickable(enabled, onClickLabel="Изменить "+label) { editing=true }.heightIn(min=if(prominent) 38.dp else 36.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if (!prominent) Text(label,color=Share.colors.secondary,fontSize=12.sp,fontWeight=FontWeight.Bold)
        Text(initial.ifBlank { if (prominent) label else "—" },
            color=when { gold -> androidx.compose.ui.graphics.Color(0xffc8a04a)
                initial.isBlank() -> Share.colors.muted;else -> Share.colors.text },
            fontSize=if (prominent) 20.sp else 14.sp,maxLines=2,modifier=Modifier.weight(1f,fill=false))
        if (enabled) Icon(painterResource(Res.drawable.lucide_pencil),null,Modifier.size(13.dp),tint=Share.colors.muted)
    }
    if (!prominent) HorizontalDivider(color=Share.colors.border)
    if (editing) {
        var next by remember { mutableStateOf(initial) }
        ShareDialog(onDismissRequest={ editing=false },title={ ShareHeading(label) },
            text={ ShareLabeledField(next,{ next=it.take(240) },label) },
            confirmButton={ ShareButton({ commit(next.trim());editing=false },enabled=enabled && next.trim()!=initial &&
                (next.isNotBlank() || !gold)) { Text("Сохранить") } },
            dismissButton={ ShareTextButton({ editing=false }) { Text("Отмена") } })
    }
}
