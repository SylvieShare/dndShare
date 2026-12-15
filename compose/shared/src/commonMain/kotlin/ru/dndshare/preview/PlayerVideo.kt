package ru.dndshare.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun PlayerVideo(address: String,modifier: Modifier,failed: () -> Unit)
