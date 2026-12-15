package ru.dndshare.preview.characters

import ru.dndshare.preview.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.character.creation.creationStats
import ru.dndshare.client.model.*
import ru.dndshare.client.red.redRoleSummary
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StatCards(editor: SheetEditor, derived: DndDerivedValues) {
    @Composable fun card(id: String) {
        val checks = remember(derived,id) { derived.checks(id) }
        val values = derived.metrics.stats.getValue(id)
        val meta = derived.metadata.suggests["16"]?.firstOrNull { it.id==creationStats.indexOf(id)+1L }
        val title = meta?.value?.takeIf(String::isNotBlank) ?: checks.ability.title
        val tint = meta?.color?.removePrefix("#")?.takeIf { it.length==6 }?.toIntOrNull(16)
            ?.let { Color(it or 0xff000000.toInt()) } ?: statPalette[creationStats.indexOf(id)]
        var editing by remember { mutableStateOf<String?>(null) }
        if (editing!=null && editor.owner) {
            StatEditor(editor,derived,id,editing?.takeIf(String::isNotBlank)) { editing=null }
        }
        ShareTile(Modifier.fillMaxWidth().padding(horizontal=4.dp), padding=PaddingValues(0.dp), gap=0.dp) {
            Row(Modifier.fillMaxWidth().padding(end=12.dp).heightIn(min=82.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(54.dp).background(tint,RoundedCornerShape(2.dp)))
                if (!meta?.iconImageUrl.isNullOrBlank()) {
                    Artwork(meta.iconImageUrl,title,Modifier.padding(start=10.dp).size(28.dp),handbook=true,fit=true)
                }
                Column(Modifier.weight(1f).padding(start=10.dp)) {
                    Row(Modifier.clickable(enabled=editor.enabled && editor.owner,onClickLabel="Изменить · $title") {
                        editing=""
                    }.padding(top=6.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(if(title==id) title else "$title · $id",Modifier.weight(1f,fill=false),
                            fontSize=14.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold,color=Share.colors.secondary)
                        if(editor.owner) Icon(painterResource(Res.drawable.lucide_pencil),null,
                            Modifier.padding(start=5.dp).size(13.dp),tint=Share.colors.muted)
                    }
                    Row(Modifier.fillMaxWidth().clickable(onClickLabel="Проверка · $title") {
                        editor.rolls.prompt(checks.ability)
                    }.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(signed(values.modifier),fontSize=30.sp,lineHeight=36.sp,fontWeight=FontWeight.Bold,color=tint)
                        Text("  (${derived.score(id)})",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    }
                }
                CheckButton(checks.save,"СПАС",tint) { editor.rolls.prompt(checks.save) }
            }
            if (checks.skills.isNotEmpty()) WorkspaceDivider()
            for ((i,skill) in checks.skills.withIndex()) key(checks.skillKeys[i]) {
                val code=checks.skillKeys[i]
                val desc=derived.metadata.suggests["15"]?.firstOrNull { it.id==skill.skill }?.desc.orEmpty()
                val passive=if(skill.skill==10L || skill.skill==9L) values.skills[code]?.passive else null
                var showing by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(start=14.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        Column(Modifier.fillMaxWidth().clickable { showing=true }.padding(vertical=9.dp)) {
                            Text(skill.title,fontSize=14.sp,lineHeight=18.sp)
                            if (passive!=null) Text("Пассивно · $passive",fontSize=11.sp,lineHeight=15.sp,color=Share.colors.muted)
                        }
                        if (showing) ActionMenu({ showing=false },anchored=true,title={ ShareHeading(skill.title) },
                            confirmButton={
                                if(editor.owner) ShareTextButton({ showing=false; editing=code },enabled=editor.enabled) {
                                    Text("Редактировать")
                                }
                                ShareButton({ showing=false; editor.rolls.prompt(skill) }) { Text("Проверка") }
                            }) {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                if(desc.isNotBlank()) RichDescription(desc)
                                ShareHint("$title · "+signed(skill.bonus)+when(skill.proficiencyRank) {
                                    2 -> " · Экспертиза"
                                    1 -> " · Владение"
                                    else -> ""
                                })
                            }
                        }
                    }
                    CheckButton(skill,"",tint) { editor.rolls.prompt(skill) }
                }
            }
            if (checks.skills.isNotEmpty()) Spacer(Modifier.height(6.dp))
        }
    }
    if (LocalWindow.current==ShareWindow.Tablet) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            for (group in listOf(listOf("STR","DEX","INT"),listOf("CON","WIS","CHA"))) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    for (id in group) key(id) { card(id) }
                }
            }
        }
    } else for (id in creationStats) key(id) { card(id) }
}

private val statPalette = listOf(Color(0xffed9186),Color(0xff79d3ac),Color(0xffffb578),
    Color(0xff91bcfa),Color(0xffccb3ff),Color(0xfff099c1))

@Composable
private fun CheckButton(request:SheetRollRequest,label:String,tint:Color,roll:()->Unit) {
    val trained=request.proficiencyRank>0
    Box(Modifier.heightIn(min=42.dp).clip(MaterialTheme.shapes.small)
        .clickable(onClickLabel=request.title,onClick=roll),contentAlignment=Alignment.Center) {
        Row(Modifier.widthIn(min=54.dp).background(if(trained) tint.copy(alpha=.12f) else Share.colors.raised,
            MaterialTheme.shapes.small).padding(horizontal=10.dp,vertical=6.dp),
            horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
            if (label.isNotEmpty()) Text("$label  |  ",fontSize=11.sp,lineHeight=16.sp,color=Share.colors.secondary)
            if (trained) repeat(request.proficiencyRank.coerceAtMost(2)) {
                Box(Modifier.padding(end=5.dp).size(6.dp).rotate(45f).background(tint))
            }
            Text(signed(request.bonus),fontSize=14.sp,lineHeight=17.sp,fontWeight=FontWeight.Bold,
                color=if(trained) tint else Share.colors.text)
        }
    }
}
