package ru.dndshare.preview.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import ru.dndshare.data.StoredFile
import ru.dndshare.preview.*
import ru.dndshare.resources.*
import ru.sylvieshare.ui.*

@Composable
internal fun StorageFileRow(file: StoredFile) {
    val colors = Share.colors
    val (label,icon,tint) = when (file.kind) {
        "image" -> Triple("Изображение",Res.drawable.lucide_image,colors.highlight)
        "music" -> Triple("Музыка",Res.drawable.lucide_audio_lines,colors.success)
        "video" -> Triple("Видео",Res.drawable.lucide_camera,colors.info)
        else -> Triple("Файл",Res.drawable.lucide_save,colors.muted)
    }
    val media = LocalMedia.current
    val date = remember(file.createdAt,media) { storageDate(file.createdAt,media::localTimestamp) }
    val size = file.fileSize
    val known = size != null && size >= 0
    ShareTile(Modifier.fillMaxWidth(),color = colors.raised.copy(alpha=.55f),padding = PaddingValues(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val shape = RoundedCornerShape(9.dp)
            Artwork(file.url.takeIf { file.kind == "image" },label,
                Modifier.size(46.dp).clip(shape).background(colors.surface).border(1.dp,colors.border,shape),
                fallback = { Icon(painterResource(icon),null,Modifier.size(22.dp),tint=tint) })
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(file.name.ifBlank { label },fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(listOf(label,date).filter(String::isNotEmpty).joinToString(" · "),
                    color=colors.secondary,fontSize=11.sp,lineHeight=15.sp)
                if (!known) Text("Размер неизвестен",color=colors.warning,fontSize=11.sp,lineHeight=15.sp)
            }
            if (known) Text(formatBytes(size),color=colors.secondary,fontSize=12.sp,lineHeight=16.sp)
        }
    }
}
