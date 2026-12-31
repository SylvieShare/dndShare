package ru.dndshare.preview

import kotlin.test.*
import kotlinx.serialization.json.*
import ru.dndshare.data.ChronicleSaves
import ru.dndshare.preview.sessions.impactHint
import ru.dndshare.preview.sessions.changedByMaster

class ImpactHintTest {
    @Test fun onlyAnOppositeDecisionOnTheSameTargetIsAnOverride() {
        val saves=ChronicleSaves(Json.parseToJsonElement("""{"results":[
            {"key":"npc:72:a","success":true},{"key":"char:a","success":false}]}""").jsonObject)
        fun changed(key:String,outcome:String)=saves.changedByMaster(buildJsonObject {
            put("key",key)
            put("outcome",outcome)
        })
        assertTrue(changed("char:a","success"))
        assertTrue(changed("npc:72:a","failure"))
        assertFalse(changed("npc:72:a","success"))
        assertFalse(changed("npc:71:a","failure"))
        assertFalse(changed("char:a",""))
    }

    @Test fun labelAndSubmissionShareTheDecisionForEachTarget() {
        val save=Json.parseToJsonElement("""{"onSuccess":"half","results":[
            {"key":"char:a","success":true},{"key":"char:b","success":false}]}""").jsonObject
        val rows=ChronicleSaves(save)
        assertEquals("success",rows.outcome("char:a"))
        assertEquals("Успех · половина урона",rows.impactHint("char:a","",true,false))
        assertEquals("Провал · полный урон и эффект",rows.impactHint("char:b","",true,true))
        assertEquals("failure",rows.outcome("char:a","failure"))
        assertEquals("Провал · полный урон",rows.impactHint("char:a","failure",true,false))
        assertEquals("Успех · без эффекта",rows.impactHint("char:b","success",false,true))
        assertEquals("Успех · без урона и эффекта",
            ChronicleSaves(JsonObject(save-"onSuccess")).impactHint("char:a","",true,true))
        assertNull(rows.outcome("char:other","success"))
        assertEquals("",rows.impactHint("char:other","",true,false))
    }
}
