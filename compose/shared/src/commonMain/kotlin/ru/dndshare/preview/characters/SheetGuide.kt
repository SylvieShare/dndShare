package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import ru.dndshare.client.character.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun sheetGuide(sheet: CharacterSheet, owner: Boolean, ready: Boolean, sidePanels: Boolean): GuideSession {
    val window = LocalWindow.current
    val device = if (window == ShareWindow.Phone) "mobile" else "desktop"
    val edition = sheet.sourceVersionId?.takeIf { owner && it > 0 }
    val profile = edition?.let { GuideResult("character","edition:$it",device,"completed",DndGuideRevision) }
    val pages = remember(sheet.templateName,sidePanels,device) {
        sheetPages(sheet.templateName,sidePanels,window == ShareWindow.Phone)
    }
    return rememberGuide(profile,pages,ready)
}

internal const val CalculatorTarget = "sheet-health-editor"

internal fun sheetPages(template: String, sidePanels: Boolean, phone: Boolean) = buildList {
    fun section(tab: SheetTab, title: String, text: String) {
        add(GuidePage(title,text,"sheet-tab-"+tab.name,tab.name))
    }
    add(GuidePage(if (phone) "Лист персонажа на телефоне" else "Ваш лист персонажа",
        "В шапке видны имя и главные показатели. Меню открывает настройки, отмену правок, историю и печать. Во время обучения лист не меняется.", "sheet-heading"))
    if (template == "DND5") {
        if (!sidePanels) add(GuidePage(if (phone) "Разделы под рукой" else "Разделы листа на планшете",
            "Переключайте разделы значками или смахивайте страницу вбок. Подпись показывает активную вкладку. Нажмите на портрет, чтобы открыть меню персонажа.", "sheet-tabs","Stats"))
        if (sidePanels) add(GuidePage("Характеристики и проверки",
            "Характеристики остаются слева. Нажмите на модификатор, спасбросок или навык, чтобы увидеть источники бонусов и выбрать режим броска.", "sheet-stats"))
        else section(SheetTab.Stats,"Характеристики и проверки",
            "Нажмите на модификатор, спасбросок или навык, чтобы увидеть источники бонусов, преимущество и помеху. Кнопка изменения открывает настройку.")
        add(GuidePage("Здоровье всегда рядом",
            "Сердце показывает текущие и максимальные хиты. Временные хиты идут отдельно. При нуле доступны спасброски от смерти.", "sheet-health"))
        add(GuidePage("Управление здоровьем",
            "Введите число или выражение и выберите урон, лечение или временные хиты. При уроне первыми расходуются временные хиты. В окне также есть максимум и кости хитов. Сейчас это пример.",CalculatorTarget))
        section(SheetTab.Actions,"Оружие и атаки",
            "В строках атаки и урона видны кубики и прибавки. Нажмите на формулу для броска. Для второй руки положительный модификатор урона требует подходящего боевого стиля. Отрицательный модификатор сохраняется.")
        section(SheetTab.Magic,"Магия",
            "Выберите источник заклинаний и проверьте доступные ячейки. Нажмите на атаку или урон для броска. Если заклинаний ещё нет, начните с добавления источника или заклинания.")
        section(SheetTab.Inventory,"Предметы и кошелёк",
            "Откройте вещь, чтобы изменить количество или перенести её. Для ручного перемещения удерживайте ячейку. В кошельке можно прибавлять и вычитать монеты.")
        section(SheetTab.Features,"Способности",
            "Здесь видны защиты, владения и способности. В карточке способности можно выбрать недостающие варианты, проверить заряды и способ восстановления.")
        section(SheetTab.Personality,"Личность",
            "Добавьте портрет, опишите внешность, убеждения и связи героя. Длинные записи можно редактировать прямо в листе или в отдельном окне.")
        section(SheetTab.Diary,"Записи между играми",
            "Личные заметки находятся в начале вкладки. Ниже расположен дневник сессии, если он доступен персонажу.")
    } else {
        val body = if (template == "VTM20")
            "На вкладках находятся характеристики, здоровье и запасы крови и воли. Отмечайте состояние персонажа после каждого события."
        else "На вкладках находятся характеристики, навыки и снаряжение. Проверки навыков позволяют потратить удачу."
        add(GuidePage("Показатели и ресурсы",body,"sheet-heading"))
    }
    add(GuidePage("Сохранение и повторный показ",
        "Изменения сохраняются автоматически. Без сети правки остаются на устройстве. Статус синхронизации и повторный запуск подсказок доступны в меню листа.", "sheet-settings"))
}
