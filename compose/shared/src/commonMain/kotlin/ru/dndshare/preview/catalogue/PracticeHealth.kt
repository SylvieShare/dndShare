package ru.dndshare.preview.catalogue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import ru.dndshare.client.model.text
import ru.dndshare.preview.*
import ru.dndshare.preview.HealthGem
import ru.sylvieshare.ui.*

@Composable
internal fun HealthExample(rows: List<JsonObject>) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val state=rows.getOrNull(selected)?.text("value") ?: return
    val wounded=state=="wounded"
    val stable=state=="stable"
    val current=if (wounded) 18 else 0
    val color=when {
        wounded -> Share.colors.success
        stable -> Share.colors.info
        else -> Share.colors.warning
    }
    Kicker("Состояние примера")
    ScrollTabs(rows.map { it.text("label") },selected) { selected=it }
    ShareTile(Modifier.fillMaxWidth(),color=color.copy(alpha=.09f),padding=PaddingValues(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            HealthGem(current/24f,color,!wounded && !stable,false)
            Column(Modifier.weight(1f)) {
                ShareTitle("Хиты Лиры",fontWeight=FontWeight.Bold)
                ShareHint(when {
                    wounded -> "В сознании"
                    stable -> "Стабильна, без сознания"
                    else -> "Без сознания"
                })
            }
            ShareHeading("$current / 24")
        }
        LinearProgressIndicator(progress={ current/24f },color=color,modifier=Modifier.fillMaxWidth())
        if (wounded) Text("+3 временных хита расходуются первыми.")
        else {
            SaveProgress("Успехи",if(stable) 3 else 1,Share.colors.success)
            SaveProgress("Провалы",if(stable) 0 else 1,Share.colors.danger)
        }
    }
    Text(when {
        wounded -> "При 0 хитов Лира теряет сознание, если урон не убил её сразу."
        stable -> "Лира больше не делает спасброски от смерти. После стабилизации счётчики сбрасываются."
        else -> "В начале своего хода Лира делает спасбросок от смерти."
    })
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        HealthOutcome("3 успеха","Стабилизация",Share.colors.success,Modifier.weight(1f))
        HealthOutcome("3 провала","Смерть",Share.colors.danger,Modifier.weight(1f))
    }
}

@Composable
private fun SaveProgress(label:String,count:Int,color:Color) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("$label · $count из 3",Modifier.weight(1f))
        repeat(3) { Spacer(Modifier.size(11.dp).background(if(it<count) color else Share.colors.outline,CircleShape)) }
    }
}

@Composable
private fun HealthOutcome(label:String,result:String,color:Color,modifier:Modifier) {
    Column(modifier.background(color.copy(alpha=.08f),MaterialTheme.shapes.small).padding(10.dp)) {
        ShareHint(label)
        Text(result,color=color,fontWeight=FontWeight.Bold)
    }
}
