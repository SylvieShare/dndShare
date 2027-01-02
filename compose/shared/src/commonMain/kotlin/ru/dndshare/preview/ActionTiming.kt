package ru.dndshare.preview

import androidx.compose.runtime.Composable
import ru.dndshare.resources.*
import ru.sylvieshare.ui.Share

@Composable
internal fun actionTiming(kind: String) = when (kind) {
    "action" -> Res.drawable.lucide_swords to Share.colors.highlight
    "bonus_action" -> Res.drawable.lucide_zap to Share.colors.info
    "reaction" -> Res.drawable.lucide_rotate_ccw to Share.colors.warning
    "free" -> Res.drawable.lucide_wind to Share.colors.success
    "special" -> Res.drawable.lucide_sparkles to Share.colors.highlight
    else -> Res.drawable.lucide_clock_3 to Share.colors.secondary
}
