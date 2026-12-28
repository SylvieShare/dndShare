package ru.dndshare.preview.sessions

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

internal val roundChoices=mapOf("rock" to "Камень","scissors" to "Ножницы","paper" to "Бумага")

@Composable
internal fun RoundResult(event:JsonObject) {
    val data=event["data"].objectValue()
    if (data.text("status")!="completed") return
    val winner=data.text("winnerCharUuid")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for (role in listOf("sender","recipient")) {
            if (role=="recipient") Kicker("VS")
            val name=data.text(role+"Name").ifBlank { "Игрок" }
            val image=event.text(if (role=="sender") "actorImageUrl" else "recipientImageUrl")
            val choice=data.text(role+"Choice")
            val won=winner.isNotBlank() && data.text(role+"CharUuid")==winner
            val color=when {
                winner.isBlank() -> Share.colors.warning
                won -> Share.colors.success
                else -> Share.colors.secondary
            }
            ShareTile(Modifier.weight(1f),color=lerp(Share.colors.surface,color,.12f),
                padding=PaddingValues(8.dp),gap=5.dp) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Artwork(image,name,Modifier.size(28.dp),fit=true,character=true)
                    Icon(painterResource(when(choice) {
                        "rock" -> Res.drawable.lucide_gem
                        "paper" -> Res.drawable.lucide_file
                        "scissors" -> Res.drawable.lucide_scissors
                        else -> Res.drawable.lucide_circle_off
                    }),null,Modifier.size(22.dp),tint=color)
                }
                ShareTitle(name,fontWeight=FontWeight.Bold)
                Text(roundChoices[choice].orEmpty(),color=color)
                if (won) ShareHint("Победа")
            }
        }
    }
    if (winner.isBlank()) ShareHint("Ничья")
}
