package ru.dndshare.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import kotlin.math.roundToInt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.dndshare.data.FileUsage
import kotlin.time.Instant
import ru.sylvieshare.ui.*

internal fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0) return "Неизвестно"
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var index = 0
    var divisor = 1L
    while (index < units.lastIndex && bytes / divisor >= 1024) { divisor *= 1024; index++ }
    val whole = bytes / divisor
    val digits = when {
        index == 0 || whole >= 100 -> 0
        whole >= 10 -> 1
        else -> 2
    }
    val factor = when (digits) { 2 -> 100L; 1 -> 10L; else -> 1L }
    val remainder = ((bytes % divisor) * factor + divisor / 2) / divisor
    val decimals = (remainder % factor).toString().padStart(digits,'0').trimEnd('0')
    val number = (whole + remainder / factor).toString() + if (decimals.isEmpty()) "" else ",$decimals"
    return "$number " + units[index]
}

private val storageMonths = listOf("янв.","февр.","мар.","апр.","мая","июн.","июл.","авг.","сент.","окт.","нояб.","дек.")
private val localStamp = Regex("""(\d{2})\.(\d{2})\.(\d{4}),\s*(\d{2}:\d{2}):\d{2}""")

internal fun storageDate(raw: String, local: (Double) -> String): String {
    if (raw.isBlank()) return ""
    val time = runCatching { Instant.parse(raw).epochSeconds.toDouble() }.getOrNull() ?: return ""
    val stamp = local(time)
    val (day,month,year,clock) = localStamp.matchEntire(stamp)?.destructured ?: return stamp
    val label = storageMonths.getOrNull(month.toInt()-1) ?: return ""
    return "${day.toInt()} $label $year г., $clock"
}

internal fun usagePercent(bytes: Long, total: Long): String {
    if (total <= 0L || bytes <= 0L) return "0%"
    if (bytes >= total) return "100%"
    val tenths = (bytes.toDouble() / total * 1000).roundToInt()
    return when {
        tenths == 0 -> "<0,1%"
        tenths == 1000 -> ">99,9%"
        tenths % 10 == 0 -> "${tenths / 10}%"
        else -> "${tenths / 10},${tenths % 10}%"
    }
}

@Composable
internal fun UsageChart(data: FileUsage, admin: Boolean = false) {
    val colors = Share.colors
    val entries = data.breakdown.orEmpty().filter { it.bytes > 0 || !admin && it.count > 0 }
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
        ShareDonutChart(entries.filter { it.bytes > 0 }.map { ShareSegment(it.bytes.toDouble(),tint(it.kind)) },
            "Использование хранилища по типам файлов",Modifier.widthIn(max = if (admin) 220.dp else 230.dp)
                .weight(1f, fill = false),total=data.usedBytes.toDouble()) {
            Column(Modifier.fillMaxWidth(.7f), horizontalAlignment = Alignment.CenterHorizontally) {
                ShareTitle(formatBytes(data.usedBytes),fontSize = if (admin) 24.sp else 19.sp,fontWeight=FontWeight.Bold)
                ShareHint(if (admin) "учтено" else "занято")
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (part in entries) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.padding(top=6.dp).size(8.dp).background(tint(part.kind), CircleShape))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(part.label + " · " + part.count,style = MaterialTheme.typography.labelLarge)
                        val unknown = part.bytes == 0L && data.files.orEmpty().any { it.kind == part.kind && it.fileSize == null }
                        if (unknown) Text("Размер неизвестен",color=colors.warning,fontSize=11.sp,lineHeight=14.sp)
                        else Text(formatBytes(part.bytes) + " · " + usagePercent(part.bytes,data.usedBytes),
                            color=colors.secondary,fontSize=12.sp,lineHeight=16.sp)
                    }
                }
            }
        }
    }
}
