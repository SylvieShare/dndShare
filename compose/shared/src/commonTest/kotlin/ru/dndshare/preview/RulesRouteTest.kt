package ru.dndshare.preview

import kotlin.test.*
import ru.dndshare.client.model.GameContext

class RulesRouteTest {
    @Test fun explicitPathsIgnoreOtherVersionNamesAndFragments() {
        assertEquals(RulesBook.Red,rulesBook("/rules/cyberpunk/red#2014"))
        assertEquals(RulesBook.Classic,rulesBook("/rules/dnd5e/2014/changes-2024#combat"))
        assertEquals(RulesBook.Revised,rulesBook("/rules/dnd5e/2024#2014"))
        assertNull(rulesBook("/rules/dnd5e/20240"))
        assertNull(rulesBook("/rules/new-game/2014"))
        assertNull(rulesBook("/rules/cyberpunk/unknown"))
        assertEquals("new game · test edition",unavailableEdition("/rules/new-game/test-edition#2014"))
        assertEquals("Vampire: The Masquerade · V20",unavailableEdition("/rules/vampire-tm/v20"))
    }

    @Test fun handbookLinkKeepsOnlyTheMatchingEdition() {
        val red=GameContext(3,"Cyberpunk",4,"RED")
        assertEquals("/rules/cyberpunk/red",red.rulesRoot())
        assertEquals("/rules/vampire-tm/v20",GameContext(2,"Vampire: TM",3,"V20").rulesRoot())
        assertEquals("/rules/dnd5e/2014",GameContext(1,"DND5e",1,"2014").rulesRoot())
        assertEquals("/handbook?sourceVersionId=4",appPath(red.handbookForRules("/rules/cyberpunk/red#health")))
        assertEquals("/handbook",red.handbookForRules("/rules/dnd5e/2024"))
        assertEquals("/handbook",appPath("/handbook?sourceVersionId=-5"))
    }
}
