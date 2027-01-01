package ru.dndshare.preview.sessions

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.data.Campaign
import ru.dndshare.data.SessionView
import ru.dndshare.preview.appPath

class ParticipantActionsTest {
    private val master = SessionView(Campaign("table","Партия","active"), "gm")
    private val participant = master.copy(myRole="player",myCharUuid="owner")

    private fun player(values: String, allowed: Boolean = true) = buildJsonObject {
        put("charUuid","hero")
        put("canOpenSheet",allowed)
        putJsonObject("data") { put("values",Json.parseToJsonElement(values)) }
    }

    @Test fun healthShortcutRequiresPermissionAndAnActualPool() {
        val zero = player("""{"hp":{"current":0,"max":20}}""")
        assertEquals("/char/hero?tab=health&session=table",appPath(requireNotNull(participantHealthAddress(master,zero))))
        assertNull(participantHealthAddress(participant,zero))
        assertEquals("/char/hero",participantSheetAddress(participant,zero))
        assertNull(participantHealthAddress(master,player("""{"hp":{"current":5}}""",allowed=false)))
        assertNull(participantHealthAddress(master,player("""{"health":["bashing"]}""")))
        assertNull(participantHealthAddress(master,player("""{"hp":{"max":25}}""")))
        val red = master.copy(session=master.session.copy(systemName="Cyberpunk"))
        assertNull(participantHealthAddress(red,player("""{"health":{"current":20}}""")))
        val valid = player("""{"health":{"current":20},"stats":{"BODY":7}}""")
        assertEquals("/char/hero?session=table&tab=health",participantHealthAddress(red,valid))
    }

    @Test fun presetValuesFitTheSessionApi() {
        assertEquals(24,participantColors.distinct().size)
        assertTrue(participantColors.all { it.matches(Regex("#[0-9a-f]{6}")) })
    }
}
