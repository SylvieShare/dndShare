package ru.dndshare.preview

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.data.FileUsage
import ru.sylvieshare.ui.*

internal fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0) return "Неизвестно"
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var index = 0
    var divisor = 1L
    while (index < units.lastIndex && bytes / divisor >= 1024) { divisor *= 1024; index++ }
    val whole = bytes / divisor
    val decimals = ((bytes % divisor) * 10 + divisor / 2) / divisor
    val number = when (decimals) {
        0L -> whole.toString()
        10L -> (whole + 1L).toString()
        else -> "$whole,$decimals"
    }
    return "$number " + units[index]
}

@Composable
internal fun UsageChart(data: FileUsage, admin: Boolean = false) {
    val colors = Share.colors
    val entries = data.breakdown.orEmpty().filter { it.bytes > 0 }
    fun tint(key: String) = when (key) {
        "image", "systemImages" -> colors.accent
        "userImages" -> colors.info
        "video" -> if (admin) colors.warning else colors.info
        "music", "systemMusic" -> colors.success
        "userMusic" -> colors.danger
        "svg" -> colors.highlight
        else -> colors.muted
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ShareDonutChart(entries.map { ShareSegment(it.bytes.toDouble(),tint(it.kind)) },
            "Использование хранилища по типам файлов",Modifier.widthIn(max = if (admin) 220.dp else 160.dp)
                .weight(1f, fill = false),total=data.usedBytes.toDouble()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatBytes(data.usedBytes),fontSize = if (admin) 24.sp else 16.sp,fontWeight=FontWeight.Bold)
                ShareHint(if (admin) "учтено" else "занято")
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (part in entries) {
                Text(part.label + if (admin) " · " + part.count else "",color = tint(part.kind),
                    style = MaterialTheme.typography.labelLarge)
                ShareHint(formatBytes(part.bytes))
            }
        }
    }
}
