package ru.dndshare.preview.characters

import androidx.compose.runtime.*
import ru.dndshare.client.character.*
import ru.dndshare.data.*
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

@Composable
internal fun sheetGuide(sheet: CharacterSheet, owner: Boolean, ready: Boolean): GuideSession {
    val window = LocalWindow.current
    val device = if (window == ShareWindow.Phone) "mobile" else "desktop"
    val edition = sheet.sourceVersionId?.takeIf { owner && it > 0 }
    val profile = edition?.let { GuideResult("character","edition:$it",device,"completed",DndGuideRevision) }
    val pages = remember(sheet.templateName,window) {
        buildList {
            add(GuidePage("Ваш лист персонажа",
                if (sheet.templateName=="DND5") "В шапке видны имя и показатели, а в сессии доступны игроки и события. В настройках можно отменить правку, открыть историю и печать."
                else "В шапке собраны имя и основные показатели. В настройках можно отменять изменения, открыть историю и подготовить лист для печати.",
                "sheet-heading"))
            if (sheet.templateName == "DND5") {
                if (window != ShareWindow.Desktop) add(GuidePage("Разделы листа",
                    "Для перехода между разделами нажимайте значки под шапкой. Список вкладок можно прокручивать по горизонтали.",
                    "sheet-tabs","Stats"))
                add(GuidePage("Характеристики и проверки",
                    "В блоках характеристик собраны модификаторы, спасброски и навыки. Перед проверкой можно задать преимущество или помеху.",
                    if (window == ShareWindow.Desktop) "sheet-stats" else "sheet-tabs","Stats"))
                add(GuidePage("Здоровье",
                    "Нажмите на сердце, чтобы изменить хиты и временные хиты. Во время обучения значения остаются прежними.",
                    "sheet-health"))
                add(GuidePage("Действия",
                    "Здесь находятся доступные атаки и действия. Посмотрите условия и параметры броска перед его выполнением.",
                    "sheet-tabs","Actions"))
                add(GuidePage("Магия",
                    "Здесь собраны известные заклинания и ячейки. Проверьте круг и остаток ячеек перед использованием.",
                    "sheet-tabs","Magic"))
                add(GuidePage("Снаряжение",
                    "Выберите вещь для работы с количеством или переноса. Чтобы переместить её вручную, удерживайте ячейку и перетащите в другую.",
                    "sheet-tabs","Inventory"))
                add(GuidePage("Способности",
                    "Незавершённый выбор можно дополнить здесь. Заменить изученную способность можно при повышении уровня.",
                    "sheet-tabs","Features"))
                add(GuidePage("Дневник",
                    "Записывайте важные события и подсказки, которые понадобятся на следующей встрече.",
                    "sheet-tabs","Diary"))
            } else {
                val body = if (sheet.templateName == "VTM20")
                    "На вкладках листа находятся характеристики, здоровье и запасы крови и воли. Отмечайте состояние персонажа после каждого события."
                else "На вкладках листа находятся характеристики, навыки и снаряжение. Проверки навыков позволяют потратить удачу."
                add(GuidePage("Показатели и ресурсы",body,"sheet-heading"))
            }
            add(GuidePage("Сохранение и повторный показ",
                "Изменения листа сохраняются автоматически. Без сети правки останутся на этом устройстве. В этом меню можно пройти обучение ещё раз.",
                "sheet-settings"))
        }
    }
    return rememberGuide(profile,pages,ready)
}
