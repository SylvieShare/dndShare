package ru.dndshare.preview

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import ru.sylvieshare.ui.Share
import ru.sylvieshare.ui.ShareTitle

@Composable
internal fun Kicker(text: String, size: Int = 9) {
    Text(
        text.uppercase(), color = Share.colors.highlight, fontWeight = FontWeight.ExtraBold,
        fontSize = size.sp, letterSpacing = (size * .12f).sp, lineHeight = (size * 1.4f).sp,
    )
}

@Composable
internal fun Display(text: String, size: Float, height: Float = 1.02f) {
    ShareTitle(text, style = MaterialTheme.typography.displayLarge.copy(
        color = Share.colors.text, fontSize = size.sp, lineHeight = (size * height).sp,
        letterSpacing = (-.018f * size).sp,
    ))
}
