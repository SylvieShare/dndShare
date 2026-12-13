package ru.dndshare.preview

import androidx.compose.runtime.staticCompositionLocalOf

fun interface SheetPrinter {
    fun print(title: String, document: String)
}

internal val LocalPrinter = staticCompositionLocalOf<SheetPrinter?> { null }
