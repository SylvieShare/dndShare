package ru.dndshare.preview

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.URL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Read-only access to the draft. Every change must be made through the wizard. */
@RunWith(AndroidJUnit4::class)
class WizardJourneyTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    private fun find(matcher:SemanticsMatcher):SemanticsNodeInteraction {
        val matches=ui.onAllNodes(matcher,useUnmergedTree=true)
        ui.waitUntil(15000) { matches.fetchSemanticsNodes().isNotEmpty() }
        return matches.onFirst()
    }

    private fun press(label:String,scroll:Boolean=false) {
        // The text is a child. Disabled and clickable semantics belong to its button.
        val buttons=ui.onAllNodes(hasText(label) and hasClickAction() and isEnabled())
        ui.waitUntil(15000) { buttons.fetchSemanticsNodes().isNotEmpty() }
        val target=buttons.onFirst()
        if(scroll) target.performScrollTo()
        target.assertIsDisplayed()
        if(scroll) target.performTouchInput { click() } else target.performClick()
    }

    private fun account(id:Long):PreviewApplication {
        check(ui.activity.packageName=="ru.dndshare.preview.smoke")
        val app=ui.activity.application as PreviewApplication
        ui.waitUntil(20000){
            val account=app.client.account.state.value
            !account.checking && account.user?.id==7L && account.edition?.sourceVersionId==id
        }
        return app
    }

    private fun open(){
        ui.runOnUiThread {
            val activity=ui.activity
            activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("dndshare-preview://open/chars/new"),
                activity,MainActivity::class.java))
        }
    }

    @Test fun createFromEmptySlot(){
        assumeTrue(InstrumentationRegistry.getArguments().getString("fixture")=="red-journey")
        val app=account(4L)
        val raw=URL("http://127.0.0.1:18645/api/test/red-journey").openStream().bufferedReader().use { it.readText() }
        val plan=Json.parseToJsonElement(raw).jsonObject
        fun value(key:String)=plan.getValue(key).jsonPrimitive.content
        val key="account:7:red-wizard:4"
        AndroidStorage(app).use { storage ->
            fun saved()=runBlocking { storage.read(key) }?.let { Json.parseToJsonElement(it).jsonObject }
            assertNull(saved())
            assertNull(runBlocking { storage.read(key+":creation") })
            open()
            fun advance(step:Int) {
                press("Далее")
                ui.waitUntil(10000) { saved()?.get("step")==JsonPrimitive(step) }
            }
            press(value("title"),true)
            if(value("role")!="solo") press("Изменить")
            find(hasText("‹  К выбору роли"))
            advance(1)
            find(hasSetTextAction() and hasContentDescription("Родной район")).performTextReplacement("Порт")
            ui.waitUntil(5000) { saved()?.get("home")==JsonPrimitive("Порт") }
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            advance(2)
            if(value("method")!="complete"){
                press(value("methodTitle"),true)
                press("Изменить")
            }
            advance(3)
            if(value("method")!="complete") press("Бросить кубики",true)
            else {
                val lower = ui.onNodeWithContentDescription("Интеллект −1")
                val raise = ui.onNodeWithContentDescription("Интеллект +1")
                raise.assertIsNotEnabled()
                lower.performScrollTo().performClick()
                ui.waitUntil(5000) { saved()?.get("stats")?.jsonObject?.get("INT")==JsonPrimitive(5) }
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                raise.assertIsEnabled().performClick()
                ui.waitUntil(5000) { saved()?.get("stats")?.jsonObject?.get("INT")==JsonPrimitive(6) }
            }
            advance(4)
            val edits=plan.getValue("edits").jsonArray
            if(edits.isNotEmpty()){
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                for(row in edits){
                    val edit=row.jsonObject
                    val rank=edit.getValue("rank").jsonPrimitive.int
                    val skill=edit.getValue("key").jsonPrimitive.content
                    val index=edit.getValue("index").jsonPrimitive.int
                    val meter=ui.onAllNodesWithContentDescription("Ранг $rank",useUnmergedTree=true)[index]
                    meter.performScrollTo().assertIsEnabled().performTouchInput { click() }
                    ui.waitUntil(5000) { saved()?.get("skills")?.jsonObject?.get(skill)==JsonPrimitive(rank) }
                }
            }
            advance(5)
            advance(6)
            find(hasSetTextAction() and hasContentDescription("Псевдоним")).performTextReplacement(value("name"))
            ui.waitUntil(5000){ saved()?.get("name")==plan["name"] }
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            val snapshot=saved()
            press("Предпросмотр")
            press("К созданию")
            find(hasText("Создать"))
            assertEquals(snapshot,saved())
            press("Создать")
            find(hasText("Инициатива",substring=true))
            ui.waitUntil(10000) { saved()==null }
            assertNull(runBlocking { storage.read(key+":creation") })
        }
    }

    @Test fun createBardFromEmptySlot(){
        val args=InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("fixture")=="dnd-journey")
        val id=requireNotNull(args.getString("edition")).toLong()
        require(id==1L || id==2L)
        val alternative=args.getString("alternative")=="true"
        val pair=alternative && id==2L
        val app=account(id)
        val key="account:7:wizard:$id"
        AndroidStorage(app).use { storage ->
            fun saved()=runBlocking { storage.read(key) }?.let { Json.parseToJsonElement(it).jsonObject }
            assertNull(saved())
            assertNull(runBlocking { storage.read(key+":creation") })
            open()
            fun advance(step:Int) {
                press("Далее")
                ui.waitUntil(10000) { saved()?.get("step")==JsonPrimitive(step) }
            }
            advance(1)
            press("Полуэльф",true)
            if(args.getString("heritage")=="true"){
                press("Родительский вариант",true)
                ui.waitUntil(5000){ saved()?.get("raceVariant")==JsonPrimitive("cold") }
                press("Южный род",true)
                find(hasText("Размер персонажа")).assertExists()
                press("Маленький",true)
                ui.waitUntil(5000){ saved()?.get("raceVariant")==JsonPrimitive("s") }
                press("Северный род",true)
                find(hasText("Северное сияние")).assertExists()
                ui.waitUntil(5000){ saved()?.get("raceVariant")==JsonPrimitive("") }
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                press("Подробные правила",true)
                find(hasText("Полярная ночь",substring=true)).assertExists()
                assertEquals(JsonPrimitive(""),saved()?.get("raceVariant"))
                press("Скрыть правила",true)
                find(hasText("С 3-го уровня")).assertExists()
                find(hasText("Ледяное зеркало")).assertExists()
                press("Северное сияние",true)
            }
            advance(2)
            press("Бард",true)
            if(args.getString("training")=="true"){
                fun expertise()=saved()?.get("choices")?.jsonObject?.get("9870|focus")?.jsonArray
                    ?.map { it.jsonPrimitive.content }?.toSet().orEmpty()
                fun specialize(label:String){
                    val choices=ui.onAllNodes(hasText(label) and hasClickAction())
                    ui.waitUntil(5000){ choices.fetchSemanticsNodes().size==2 }
                    choices[1].performScrollTo().performTouchInput { click() }
                }
                ui.onNodeWithText("Набор травника").assertDoesNotExist()
                press("Атлетика",true)
                specialize("Атлетика")
                press("Воровские инструменты",true)
                ui.waitUntil(5000){ expertise()==setOf("skill:1","tool:1") }
                find(hasText("STR · Компетентность")).assertExists()
                find(hasContentDescription("Описание · Атлетика")).performScrollTo().performTouchInput { click() }
                find(hasText("Владение · Бард")).assertIsDisplayed()
                ui.waitUntil(5000) { ui.onAllNodesWithText("+2",useUnmergedTree=true).fetchSemanticsNodes().size >= 2 }
                find(hasText("Итого")).assertIsDisplayed()
                ui.onNodeWithText("Компетентность · Компетентность").assertDoesNotExist()
                press("Закрыть")
                assertEquals(setOf("skill:1","tool:1"),expertise())
                press("Атлетика",true)
                ui.waitUntil(5000){ expertise()==setOf("tool:1") }
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                press("Акробатика",true)
                specialize("Акробатика")
                ui.waitUntil(5000){ expertise()==setOf("skill:2","tool:1") }
                find(hasText("DEX · Компетентность")).assertExists()
            }
            if(args.getString("magic")=="true"){
                find(hasText("Доменный дар")).assertExists()
                ui.onNodeWithText("Поздний дар").assertDoesNotExist()
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                press("Искра",true)
                press("Луч",true)
                find(hasText("Вне основных школ · 1 / 1")).assertExists()
                assertEquals(JsonPrimitive("9840"),saved()?.get("choices")?.jsonObject?.get("cantrips")?.jsonArray?.single())
                press("Все школы",true)
                press("Иллюзия",true)
                ui.onNodeWithText("Волна").assertDoesNotExist()
                find(hasText("Луч")).assertExists()
                press("Зеркало",true)
                ui.waitUntil(5000){ saved()?.get("choices")?.jsonObject?.get("spells1")?.jsonArray?.size==2 }
            }
            if(alternative) press("Школа легенд",true)
            if(pair){
                press("Монеты",true)
                press("Клинок · 2",true)
                press("Учебный клинок",true)
                ui.waitUntil(5000){ saved()?.get("equipmentChoices")?.toString()?.contains("9805")==true }
                press("Клинок · 1",true)
                press("Кинжал",true)
                ui.waitUntil(5000){ saved()?.get("equipmentChoices")?.toString()?.contains("9806")==true }
            }else{
                find(isToggleable() and isOff()).performScrollTo().performTouchInput { click() }
                ui.waitUntil(5000){ saved()?.get("buyEquipment")==JsonPrimitive(true) }
            }
            if(alternative){
                val old=requireNotNull(saved())
                press("Школа песен",true)
                ui.waitUntil(5000){ saved()?.get("selected")?.jsonObject?.get("subclass")==JsonPrimitive(9821) }
                val next=requireNotNull(saved())
                for(field in listOf("equipmentChoices","buyEquipment","wealth","cart")) assertEquals(field,old[field],next[field])
            }
            advance(3)
            press("Артист",true)
            if (id == 2L) {
                ui.onNodeWithText("Далее").assertIsNotEnabled()
                press("Сила +2",true)
                press("Ловкость +1",true)
                ui.waitUntil(5000) { saved()?.get("backgroundAsi")?.jsonObject?.get("DEX") == JsonPrimitive(1) }
            }
            advance(4)
            if(args.getString("scores")=="true"){
                press("Покупка",true)
                find(hasText("27 / 27")).assertIsDisplayed()
                val up=ui.onAllNodesWithContentDescription("База +1",useUnmergedTree=true).onFirst()
                repeat(5){ up.performScrollTo().performTouchInput { click() } }
                find(hasText("Следующий шаг · 2 очк.")).assertIsDisplayed()
                up.performScrollTo().performTouchInput { click() }
                find(hasText("20 / 27")).assertExists()
                press("Кубики",true)
                press("Бросить 4к6 × 6",true)
                ui.waitUntil(5000){ saved()?.get("rolls")?.jsonArray?.size==6 }
                val rolls=requireNotNull(saved()).getValue("rolls")
                val totals=rolls.jsonArray.map { series ->
                    val dice=series.jsonArray.map { it.jsonPrimitive.int }
                    assertEquals(4,dice.size)
                    assertTrue(dice.all { it in 1..6 })
                    dice.sum()-dice.min()
                }
                assertEquals(totals.sortedDescending(),totals)
                press("Перебросить",true)
                press("Отмена")
                assertEquals(rolls,saved()?.get("rolls"))
                press("Покупка",true)
                find(hasText("27 / 27")).assertExists()
                press("Кубики",true)
                find(hasText("Перебросить")).assertExists()
                assertEquals(rolls,saved()?.get("rolls"))
                press("Набор",true)
                press("Быстрая сборка",true)
                press("База",true)
                press("Не назначено")
                ui.waitUntil(5000){ saved()?.get("assignments")?.jsonObject?.size==5 }
                ui.onNodeWithText("Далее").assertIsNotEnabled()
            }
            press("Быстрая сборка",true)
            if(id==2L){
                val down=ui.onAllNodesWithContentDescription("Предыстория −1",useUnmergedTree=true)
                down[0].performScrollTo().assertIsEnabled().performTouchInput { click() }
                ui.waitUntil(5000) { saved()?.get("backgroundAsi")?.jsonObject?.get("STR")==JsonPrimitive(1) }
                ui.onAllNodesWithContentDescription("Предыстория +1",useUnmergedTree=true)[0]
                    .performScrollTo().assertIsEnabled().performTouchInput { click() }
                ui.waitUntil(5000) { saved()?.get("backgroundAsi")?.jsonObject?.get("STR")==JsonPrimitive(2) }
            }
            if(!pair){
                advance(6)
                find(hasContentDescription("Купить · Учебный клинок")).performScrollTo().performTouchInput { click() }
                ui.waitUntil(5000){ saved()?.get("cart")?.jsonArray?.size==1 }
                press("Назад")
                ui.waitUntil(5000){ saved()?.get("step")==JsonPrimitive(4) }
                advance(6)
            }
            advance(5)
            if(args.getString("scores")=="true"){
                for(label in listOf("Назад","Предпросмотр","Создать")){
                    val results=mutableListOf<TextLayoutResult>()
                    find(hasText(label)).assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                        it(results)
                    }
                    val layout=results.single()
                    // Compose may report the entire available paragraph width for a
                    // wrap-content button. Check the actual rendered line bounds.
                    assertEquals(label,1,layout.lineCount)
                    assertFalse(label,layout.isLineEllipsized(0))
                    assertEquals(label,label.length,layout.getLineEnd(0,visibleEnd=true))
                    assertTrue(label,layout.getLineLeft(0)>=0 && layout.getLineRight(0)<=layout.size.width+1f)
                    assertTrue(label,layout.getLineBottom(0)<=layout.size.height+1f)
                }
            }
            find(hasSetTextAction()).performTextReplacement("Руна")
            ui.waitUntil(5000){ saved()?.get("name")==JsonPrimitive("Руна") }
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            val snapshot=saved()
            press("Предпросмотр")
            val hp=if(id==2L)13 else 11
            fun checkSheet(){
                find(hasContentDescription("Хиты $hp из $hp")).assertIsDisplayed()
                find(hasText("35")).assertIsDisplayed()
            }
            checkSheet()
            find(hasText("Предпросмотр черновика · только чтение")).assertIsDisplayed()
            // A system Back while the IME is still visible only dismisses the IME.
            ui.waitUntil(5000) {
                val root=ui.activity.window.decorView
                androidx.core.view.ViewCompat.getRootWindowInsets(root)
                    ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == false
            }
            ui.waitForIdle()
            androidx.test.espresso.Espresso.pressBack()
            find(hasText("Создать"))
            assertEquals(snapshot,saved())
            press("Создать")
            checkSheet()
            ui.waitUntil(10000) { saved()==null }
            assertNull(runBlocking { storage.read(key+":creation") })
            ui.activityRule.scenario.recreate()
            checkSheet()
        }
    }
}
