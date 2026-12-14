package ru.dndshare.preview.tools

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.*
import ru.dndshare.client.character.*
import ru.dndshare.client.model.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

private data class Statistic(val key: String, val label: String, val icon: DrawableResource? = null)

@Composable
internal fun Statistics(doc: JsonObject,refresh: () -> Unit) {
    val main = listOf(Statistic("users","Пользователей",Res.drawable.lucide_user_round),
        Statistic("characters","Персонажей",Res.drawable.lucide_scroll_text),
        Statistic("templates","Шаблонов",Res.drawable.lucide_book_open),
        Statistic("logs","Ошибок в логах",Res.drawable.lucide_info))
    val library = listOf(Statistic("baseItems","Базовых предметов"), Statistic("userItems","Пользовательских предметов"),
        Statistic("baseSuggests","Базовых словарей"), Statistic("userSuggests","Пользовательских словарей"))
    val storage = doc["storage"].objectValue()
    val data = FileUsage(storage["fileCount"].number(),storage.text("usedBytes").toLongOrNull() ?: 0L,
        storage["unknownFileCount"].number(),storage.records("breakdown").map {
            StorageBreakdown(it.text("key"),it.text("label"),it.text("bytes").toLongOrNull() ?: 0L,it["fileCount"].number())
        })
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        StatGrid(doc,main)
        Spacer(Modifier.height(6.dp))
        Kicker("Справочник")
        StatGrid(doc,library)
        Spacer(Modifier.height(6.dp))
        Kicker("Хранилище")
        ShareTile(Modifier.fillMaxWidth(),padding=PaddingValues(20.dp)) {
            UsageChart(data,admin=true)
            ShareValueRow("Общий объём",formatBytes(data.usedBytes),filled=true)
            ShareValueRow("Всего объектов",data.fileCount.toString(),filled=true)
            ShareHint(if(data.unknownFileCount>0) "Размер неизвестен · " + data.unknownFileCount
                else "Размер известен для всех учтённых объектов.")
        }
        ShareTextButton(refresh) { Text("Обновить статистику") }
    }
}

@Composable
private fun StatGrid(doc: JsonObject, rows: List<Statistic>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth>=880.dp -> 4
            maxWidth>=420.dp -> 2
            else -> 1
        }
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for (group in rows.chunked(columns)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                for (entry in group) {
                    val accent = entry.key=="users"
                    val colors = Share.colors
                    val tint = when {
                        accent -> colors.highlight
                        entry.key=="logs" && doc[entry.key].number()>0 -> colors.warning
                        else -> colors.text
                    }
                    val shape = MaterialTheme.shapes.medium
                    Column(Modifier.weight(1f).heightIn(min = if (entry.icon==null) 100.dp else 132.dp)
                        .background(if (accent) colors.accent.copy(alpha=.06f) else colors.surface,shape)
                        .border(1.dp,if (accent) colors.accent.copy(alpha=.32f) else colors.border,shape)
                        .padding(horizontal=20.dp,vertical=17.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        if (entry.icon != null) {
                            Icon(painterResource(entry.icon),null,Modifier.size(22.dp),
                                tint = when(entry.key) { "users" -> colors.highlight; "logs","characters" -> colors.warning; else -> colors.info })
                        }
                        Text(doc.text(entry.key).ifBlank { "—" },fontSize=35.sp,lineHeight=40.sp,
                            color=tint,fontWeight=FontWeight.Bold)
                        Text(entry.label,fontSize=12.sp,lineHeight=16.sp,color=colors.secondary)
                    }
                }
            }
        }
    }
}
