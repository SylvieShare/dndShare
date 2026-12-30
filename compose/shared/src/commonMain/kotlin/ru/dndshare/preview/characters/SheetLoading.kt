package ru.dndshare.preview.characters

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.dndshare.client.character.CharacterSheet
import ru.dndshare.preview.LocalReducedMotion
import ru.sylvieshare.ui.*

@Composable
internal fun rememberSheetLoadingDelay(route: String): State<Boolean> = key(route) {
    produceState(false) {
        delay(150)
        value = true
    }
}

@Composable
internal fun SheetLinkLoading() {
    // A direct link identifies the character, not the game. Never render
    // interactive D&D tabs while identity or the sheet is still unknown.
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min=73.dp).padding(horizontal=8.dp),
            verticalAlignment=Alignment.CenterVertically) {
            SheetBack(dnd=false,wide=false,preview=false)
        }
        Row(Modifier.align(Alignment.Center).padding(24.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if (!LocalReducedMotion.current) ShareSpinner(Modifier.size(22.dp))
            ShareTitle("Открываем лист…")
        }
    }
}

@Composable
internal fun SheetPlaceholder(modifier: Modifier) {
    Box(modifier.background(lerp(Share.colors.raised, Share.colors.text, .055f), MaterialTheme.shapes.small))
}

@Composable
internal fun SheetLoading(
    sheet: CharacterSheet?, entry: SheetEntry?, template: String?, selected: String, preview: Boolean,
    tabMotion: ShareTabMotion, select: (SheetTab) -> Unit,
) {
    if (template.isNullOrBlank()) {
        SheetLinkLoading()
        return
    }
    val dnd = template == "DND5"
    val wide = dnd && LocalSheetSidePanels.current
    val tabs = availableSheetTabs(dnd, wide, preview, selected)
    val tab = tabs.find { it.name == selected } ?: tabs.first()
    Column(Modifier.fillMaxSize().semantics { contentDescription = "Загружаем лист персонажа" }) {
        SheetLoadingHeader(sheet, entry, dnd, wide, preview)
        Row(Modifier.fillMaxSize().clipToBounds()) {
            if (wide) {
                Column(Modifier.width(SheetStatsWidth).fillMaxHeight().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) { StatLoadingCards(sheet) }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (dnd) SheetTabs(tabs, tab, tabMotion, select)
                Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 1320.dp).fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (dnd && tab == SheetTab.Stats) StatLoadingCards(sheet)
                    else TabLoadingCards(tab)
                }
            }
            if (wide) Column(Modifier.width(SheetUtilitiesWidth).fillMaxHeight().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LoadingTile {
                    SheetPlaceholder(Modifier.size(74.dp, 18.dp))
                    SheetPlaceholder(Modifier.size(100.dp, 12.dp))
                }
                LoadingTile {
                    repeat(3) { SheetPlaceholder(Modifier.size(96.dp, 14.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TabLoadingCards(tab: SheetTab) {
    when (tab) {
        SheetTab.Magic -> {
            LoadingTile {
                SheetPlaceholder(Modifier.size(134.dp, 12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    repeat(4) { SheetPlaceholder(Modifier.size(32.dp)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(2) {
                    LoadingTile(Modifier.weight(1f)) {
                        SheetPlaceholder(Modifier.fillMaxWidth(.7f).height(11.dp))
                        SheetPlaceholder(Modifier.size(45.dp, 23.dp))
                    }
                }
            }
            repeat(2) { LoadingEntry(formula = true) }
        }
        SheetTab.Actions -> repeat(3) { LoadingEntry(formula = true) }
        SheetTab.Inventory -> {
            SheetPlaceholder(Modifier.fillMaxWidth().height(40.dp))
            repeat(3) { LoadingEntry() }
        }
        SheetTab.Personality -> {
            LoadingTile { SheetPlaceholder(Modifier.fillMaxWidth().height(118.dp)) }
            repeat(2) { LoadingEntry() }
        }
        else -> repeat(3) { LoadingEntry() }
    }
}

@Composable
private fun LoadingEntry(formula: Boolean = false) {
    LoadingTile {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPlaceholder(Modifier.size(40.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SheetPlaceholder(Modifier.fillMaxWidth(.58f).height(15.dp))
                SheetPlaceholder(Modifier.fillMaxWidth(.38f).height(10.dp))
            }
        }
        if (formula) SheetPlaceholder(Modifier.fillMaxWidth().height(52.dp))
    }
}

@Composable
private fun LoadingTile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    ShareTile(modifier.fillMaxWidth(), padding = PaddingValues(12.dp), gap = 8.dp, content = content)
}
