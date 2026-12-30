# Лист персонажа: устройство и интерфейс

Точка входа для работы с листом: доступ, реестр шаблонов, раскладка и режимы просмотра. Формат документа, игровые механики и взаимодействие игроков вынесены в тематические страницы.

## Содержание

- [Реестр настроек](#реестр-настроек)
- [Отрисовка листа](#отрисовка-листа)
- [Общие UI-требования](#общие-ui-требования)
- [Форматированные описания](#форматированные-описания)
- [Проверки](#проверки)
- [Загрузка листа](#загрузка-листа)
- [Первое знакомство с листом](#первое-знакомство-с-листом)
- [Единые плитки и режим просмотра](#единые-плитки-и-режим-просмотра)
- [Загрузка мобильных панелей и локальных снимков](#загрузка-мобильных-панелей-и-локальных-снимков)
- [Группы строк на листе персонажа](#группы-строк-на-листе-персонажа)

## Разделы

| Страница | Содержание |
| --- | --- |
| [Базовые действия](character-editor/basic-actions.md) | Памятка хода и действий D&D 2014/2024, доступная без сети. |
| [Шапка и навигация](character-editor/header.md) | Общая композиция, вкладки, HP и меню персонажа в вебе и Android. |
| [Документ персонажа и сохранение](character-editor/data.md) | Канонический D&D JSON, semantic accessors и синхронизация. Здесь находится основной frontend-контракт документа. |
| [Создание, уровень и отдых](character-editor/progression.md) | Идентичность, мультиклассирование, создание документа, повышение уровня и восстановление ресурсов. |
| [Способности, ресурсы и эффекты](character-editor/abilities.md) | Источники способностей, выборы, защитные и производные эффекты, виджеты и действия листа. |
| [Инвентарь и оружие на листе](character-editor/equipment.md) | Экземпляры вещей, экипировка, вес, оружейные броски и композиция предметных меню. |
| [Карточки оружия и сортировка](character-editor/weapon-presentation.md) | Общий макет оружия и базовых атак, одна/две колонки и перенос удержанием. |
| [Магия и редакция персонажа](character-editor/magic.md) | Меню заклинаний, параметры бросков, цепочки атак и профиль правил редакции. |
| [Взаимодействие игроков из листа](character-editor/interactions.md) | Передача вещей и денег, чат, вызовы и права участников текущей сессии. |
| [Галерея личности](character-editor/gallery.md) | Дополнительные фотографии, пропорции превью, загрузка, просмотр и внешний экран. |

Лист с выключенной «Публичной ссылкой» доступен владельцу и мастеру сессии,
в которой участвует персонаж. Доступ мастера действует для неудалённой сессии
и не зависит от публичности листа; проверка применяется также к чтению версии.
Другие игроки могут открывать чужой лист только при включённой публичной ссылке.

Лист находится в `frontend/src/features/character-editor`. Его размещение описано
обычными Vue-компонентами для каждой системы; Android отображает тот же frontend.
JSON документа персонажа хранит значения и игровые связи, а не дерево интерфейса.

## Реестр настроек

`settings/index.js` связывает `char_template.name` с определением полей,
семантическими accessors, именем системы/редакции и простым payload создания.
Поддерживаются D&D 5e (`DND5`) и VTM V20 (`VTM20`). Определения находятся в
`settings/dnd/definition.js` и `settings/vtm/definition.js`; они содержат параметры
игровых контролов и названия вкладок, без контейнеров или рекурсивных layout-узлов.
Неизвестная система отклоняется. Сервер возвращает descriptor шаблона без UI-схемы.

## Отрисовка листа

В [клиенте Compose](../../compose/README.md) при ошибке локального расчёта D&D, RED или [V20](character-editor/v20.md) можно повторить расчёт на той же вкладке либо вернуться к предыдущему экрану. При переходе из сессии доступен возврат к ней. Пока не получен корректный результат, устаревшие показатели не используются для новых действий из блока расчётов.

`ViewCharacter.vue` управляет страницей, `useCharacterData` — данными, правами,
контекстом и сохранением. `CharacterTabPane` выбирает компонент системы.
`components/sheet` содержит явные композиции D&D/VTM; `CharacterBlock` связывает
один игровой контрол с его значением и событиями, но не строит контейнеры.
Существующие предметные блоки и механики остаются в `blocks/generic`, `blocks/dnd`
и `blocks/vtm`. Создание и сессионное окно используют те же композиции.

Есть три формата доступного окна: телефон до 600, планшет 600–1199 и большой
от 1200 CSS px / dp. В телефонном и среднем D&D-формате первая вкладка — «Статы»; над содержимым находится навигация
`IconNavigation`, как в сессии. Во всех трёх форматах один `CharacterSheetTabs`
использует compact на телефоне и stacked на планшете/desktop. На компактных
окнах он находится в шапке, на desktop — в обычном потоке центральной колонки. Desktop-вкладки меняют только
центральную колонку, боковые колонки остаются на месте.
Вид шапки, строка вкладок, плитка HP и её меню описаны в
[контракте шапки и навигации](character-editor/header.md).
Телефон и средний формат используют одинаковые разделы и общий свайп-пейджер страницы/модального листа. Соседние вкладки следуют за пальцем, вертикальная прокрутка сохраняется отдельно в каждой панели; свайпы и клики учитывают reduced motion. Шапка во всех форматах показывает иконку персонажа слева от имени.
Иконка отрисовывается без подложки. Изображение берётся из iconImageUrl, затем из ava.url, затем отображается монограмма.
Ошибка загрузки изображения также показывает монограмму. Размер иконки задаёт
SheetHeaderIcon (48), имя использует роль SheetHeader (20/25).
На телефоне шапка содержит кнопку возврата. Статы занимают всю ширину в одну,
две или три колонки с минимальной шириной SheetStatMin; колонки балансируются
по высоте с подбором групп характеристик; внутри каждой колонки порядок остаётся стабильным. Ширины и крупные числа заданы общими
токенами. У VTM есть собственные прямые композиции трёх форматов.
Характеристики используют скруглённую подложку Surface без обводки.
Верх блока состоит из иконки слева, названия с модификатором и базовым значением
в средней колонке и спасброска справа, напротив обеих строк. Иконки берутся из
словаря характеристик через `ItemIcon`: растровая картинка имеет приоритет,
размеры задают SheetStatIcon и SheetStatCompactIcon. Модификатор использует
SheetStat и SheetStatCompact; базовое значение меньше и приглушено.
Модификатор и левая полоса используют оттенок характеристики.
Кнопки бросков имеют нейтральную подложку и общие минимальные размеры 52×28,
в компактном формате 64×32. Спасбросок имеет ту же видимую высоту 28/32;
его прозрачная область нажатия занимает высоту верхней части характеристики.
Бонус использует SheetSave 13/16 и SheetSaveCompact 14/18, подпись — Context.
Подпись приглушена, итоговый бонус выделен
насыщенностью и основным контрастом. Подпись записана как «СПАС», от значения
её отделяет приглушённый декоративный `|`. Минимальная ширина спасброска на 12 больше
базовой кнопки значения. Точки владения и компетентности
оптически выровнены с текстом, без сдвига цифр. Для WebP-метки режима выделен
слот 28/32 px: зелёный d20 со стрелкой вверх либо красный со стрелкой вниз.
У характеристики метка справа, у навыков и спасбросков — слева вне цветной
поверхности. Числа не сдвигаются при смене режима; подписи под меткой нет.
При взаимной отмене Compose показывает «=» с доступной подписью и оба источника в меню. Ручной режим убирает пояснение. В меню характеристики, спасброска и навыка «Бросить» закреплено под прокручиваемым списком поправок.
Название уменьшается пропорционально измеренной ширине текста, если не помещается.
Оба клиента открывают отдельное окно редактирования выбранного значения.
Модальный лист открывает **Базу** и компактные вкладки также на телефоне,
чтобы имя, HP и редактирование личности были доступны сразу.

Desktop and mobile share block definitions but have separate placement
compositions. The desktop base layout moves class, race and feat entries out of the
side column into the visible inner **Способности** tab alongside **Оружие**,
**Магия** and **Снаряжение**. It shows expanded cards with a 64×64 handbook icon
and the full description inline. Class abilities, racial abilities and feats
each own one shared tile; entries inside it do not create nested backgrounds or
outlines and are divided by thin separators. Their rich descriptions use the
same muted `--text-2` tone as action-row descriptions. Each tile header has a compact
dashed plus control for adding an entry and no edit pencil. The tiles reactively
load handbook records for entries added by another sheet flow, so a feat gained
during level-up appears immediately without a reload. Clicking an ability opens
the shared row-action menu with **Посмотреть**, an owner-only
**Использовать** action when the ability has exactly one available resource,
and owner-only **Удалить**. Use spends that same normalized resource shown in
the resources block and records `resource_used`; abilities with several
independent resources remain usable from the resources block so the target
counter is explicit. Short- and long-rest recovery are shown immediately to the
right of the ability name with the same cup and moon icons as action rows.
Feature widget toggles record `feature_state`, while
linked spell-effect changes record `status_effect`; both are accepted by the
atomic character-save event contract. The desktop base page is one continuous
three-column row: characteristics on the left, identity/HP/statuses/inner tabs
in the flexible centre, and utilities plus feature widgets, actions, resources,
defenses and proficiencies in the right column. Both side columns use the same
20 px inner padding, so their content has matching spacing from the centre; the
right utility content remains 320 px wide. AC, initiative, menu, speed,
proficiency bonus and rest share one `BaseTile` in a gapless 3×2 grid with
1 px internal dividers. All six cells use `UtilityCell` over the shared
`ActionButton quiet`: the whole cell has the same hover, focus and keyboard
activation. Metric headings use `MorphTileHeader` without pencils; inline dice
buttons are hidden. Clicking initiative or proficiency bonus opens a
`RowActionMenu` with owner-only «Изменить» and «Бросить кубик», which remains
available on read-only sheets. AC and speed open their editors directly; menu
and rest keep their own menus. «Меню» and «Отдых» center their icon and label
vertically within the cell using equal 12 px top and bottom padding. All six icons use
a fixed 20×20 px area and the same 4 px gap before the value or label. Cells
have 12 px bottom padding and 70 px row
height; the separate full-width level tile below remains 64 px high. The former
whole-tile morph editor is not used.
The renamed mobile **Способности** tab uses the expanded cards as well and
starts with prominent feature widgets, actions, resources, defenses and
proficiencies. The mobile D&D stats tab uses a 12px top-level column gap. Tab state
is encoded in the route query. `CharacterTabPane.vue` owns
one tab pane; swipe/drag logic is extracted into composables. On mobile, each
tab owns its nested scroll position and keeps `--bg` as its canvas. Content is
split into semantic `--surface` blocks instead of painting a whole tab: every
weapon is a card; spell parameters, slots and each spell level are separate
cards; inventory spaces share one tile while utility widgets are separate; the personality
profile declares the `Основное`, `Облик`, `Характер` and `История` tile groups
in `DndPersonality.vue`. The character route hides the global app header in compact
windows and gives the full viewport to its own toolbar; that toolbar menu has
an explicit **К персонажам** action, including on read-only public sheets. Its
desktop shell also occupies the full viewport because application navigation is
provided by the fixed side rail and does not reserve a global top-header offset.
Above the desktop sheet, `CharacterWorkspaceHeader` reuses `WorkspaceHeader`
from the map editor: the left side has a character-list return action and the
character name/subtitle; the right side has the session link, current chapter,
players and event counters. The header uses the same title typography and Surface chrome as the application
and session headers. Its inner content follows the centered width of the active
sheet tab; controls, tutorial targets and session actions remain in place.
The header stays above the sheet scroller, and long
names truncate within it. Without a session the header keeps its identity and
return action. The former session tile is removed from the desktop utility
column. On phones the header holds identity, HP and session actions; the collapsible summary sits above the tabs. The full portrait lives in the inner **Личность** tab beside the
appearance fields. The class list stays below the name and race and wraps by
whole class entries without increasing the sheet width; an individual entry
that is wider than the available row is ellipsized. The active tab still registers its DOM scroller
through `useAppHeaderCollapse` so
each compact pane keeps its own scroll position; regular routes
keep the header in document flow. Completed tab changes are pushed into the
`tab` route query. Browser Back and Forward therefore restore prior tabs (even
after rapid history navigation), while **К персонажам** provides a direct exit
to the character list.
Все форматы используют стабильные имена разделов в `?tab=spells` и аналогичных
значениях. Раскрытие Fold сохраняет выбранный раздел, если он присутствует в новом
формате; иначе выбирается начальный раздел. Back/Forward и перезагрузка
восстанавливают раздел по имени. В desktop сохраняется одна непрерывная композиция
из характеристик слева, карточки/разделов в центре и инструментов справа.
Every weapon uses its own shared desktop/mobile `BaseTile`.
Кошелёк расположен сверху справа внутри общей карточки предметов на desktop
и mobile: иконка кошелька и суммы монет без отдельного заголовка и подложки.
Иконка владельца открывает калькулятор мышью и с клавиатуры; режим просмотра
показывает статичную иконку. Кошелёк доступен и во время загрузки инвентаря.
Его изменения сохраняются через `charCtx.updateValues` в прежний `values.money`.
В разделе снаряжения доступны кошелёк и рюкзаки. Запасы учитываются количеством
предметов в ячейках; отдельные пользовательские плитки и их редактор удалены,
включая представление для печати.

Все пространства предметов собраны в одном `BaseTile`: разделённые заголовками
и линиями с названием рюкзаки без режима списка и отдельной области «Экипировано».
Справа в заголовке каждого пространства показаны иконка гири, суммарный вес
и единица «фунт.», без текстовой подписи. Счётчика предметов рядом с названием нет.
Сумма включает надетые вещи в этом пространстве и учитывает количество,
неполные упаковки, длину и ручной вес
экземпляра; вещи без заданного веса не добавляют вес. Пустое пространство
показывает «0 фунт.». Разделитель перед удалением есть только вместе с кнопкой.
Число колонок зависит от ширины пространства (ячейка от 72 px, зазор 8 px).
В пустой ячейке сумка плавно сменяется плюсом при наведении/фокусе; меню предлагает
справочник и собственный предмет. Форма своего предмета позволяет задать
необязательный неотрицательный вес одной штуки в фунтах, включая дроби и ноль.
«Изменить» сохраняет или очищает этот вес; он входит в сумму пространства
и подсказку всей стопки. `prefers-reduced-motion` отключает переход.
Наведение на предмет показывает описание, стоимость и вес; нажатие открывает
меню с названием, отделённым стандартным разделителем. Скругление источника
остаётся прежним при открытом меню.
Рамки всех ячеек имеют толщину 2 px. Упрощённые вещи отмечены пунктиром
того же цвета, что обычная рамка. У надетого упрощённого предмета рамка
остаётся пунктирной и становится фиолетовой. Количество больше
единицы показано в чипе, прижатом к правому верхнему краю. Длинное число сокращается, полный счёт доступен
в подсказке и описании для screen reader. Сверху слева общий чип показывает
иконки футболки («Можно надеть») и ладони («Можно использовать»). Та же ладонь
обозначает «Использовать» у способностей и «Использовать на…» у предметов. Надетая
футболка подсвечена акцентом; фиолетовая рамка сохраняется. Теги отражают
механики справочника, видны владельцу и читателю, а у просроченной созданной
вещи значок применения скрыт. Пресет одежды не добавляет механик экипировки.
Пункт «Экипировать» доступен владельцу у оружия, доспехов и магических предметов,
которым нужна экипировка (включая отдельные зависимости `activation=equipped`).
У уже надетого экземпляра доступен «Снять». Обычные вещи и зелья этого пункта
не имеют. Надетая вещь остаётся в своей ячейке с фиолетовой рамкой 2 px;
экипировка меняет состояние экземпляра целиком, сохраняя UID, количество,
параметры и заряды. Настройка на персонажа остаётся отдельным действием.
`items.equipped` остаётся источником механик КД и магии. `sections[].slots`
хранит позиции всех вещей пространства, включая UID из `equipped`; исходные
надетые вещи без позиции показываются в первом пространстве. Перенос между
сетками меняет физическое место, сохраняя статус экипировки. Сетка допускает
пустоты и обмен занятых ячеек; под последним рядом с хотя бы одним предметом
всегда показывается один полностью пустой ряд. Пустое пространство содержит один ряд.
Изменение ширины меняет только число колонок, а не сохранённые индексы.
Удаление пространства удаляет все его вещи, включая надетые. Viewer видит
раскладку и статус, но не может переносить, добавлять или менять экипировку.
Escape, отмена жеста и отпускание вне ячеек отменяют перенос.
Fixed equipment utilities and personality groups use independent surfaces,
spell parameters/slots use separate `MorphTile` cards, and diary collections keep
their own cards while notes have a dedicated surface. The desktop character
page uses the flat application background. The central tab stays transparent and its cards do
not merge back into one large tile. Desktop tab labels share
the same muted, fixed-weight typography so the active, fully rounded 3px underline
changes state without shifting label geometry; the tab group has no outer
horizontal padding and aligns directly with the central column. Mobile uses the
same outer `tab` route contract.
The sticky mobile tab chrome ends with a narrow static masked blur and subtle
`--scrim` darkening over the scrolling content; only that 18px strip uses
`backdrop-filter`, with a plain dark gradient as the unsupported-browser
fallback.
The character viewport keeps its pre-keyboard height while a rich-text or form
editor is focused. `useCharacterViewport` owns the visual/layout viewport
synchronization and document-scoped focus handling needed by editors teleported
outside the page root.
Character autosave starts one second after the latest edit. The settings menu
shows only pending or active saving; idle success is silent, while a failed save
opens a separate retryable alert. Custom-action requirements preserve spaces
and blank lines while typing, then trim empty rows when the field loses focus.
For an owner, clicking the HP tile opens its vertical editor with a container
morph from the clicked tile. The editor keeps the source tile width instead of
falling back to the narrow no-origin panel width. Its desktop face places the
heart and current/maximum/temporary numbers to the left of the health bar; it
does not render a textual health category or hit-die availability. Maximum HP is stored as
`max {base,bonuses}`. Below the calculator, the editor shows a maximum summary
with base and bonus totals, compact read-only ability contributions, and hit-die
pools with their type, remaining count and spend/restore controls. Single-class
and multiclass characters use the same pool layout; there is no die-type picker.
Base editing and manual bonuses live under **Настройка хитов**. In Compose, restoring positive HP from zero clears both death save counters in the same edit. Temporary HP alone preserves them.
The calculator’s **Урон** and **Лечение** buttons queue `hp_changed` in the
active session chronicle, atomically with the sheet save. The event records
the requested amount, actual HP change, temporary-HP absorption and before/after
current, temporary and maximum HP. Damage uses temporary HP first and stops at
zero; healing stops at the resolved maximum. An action that changes no HP does
not create an event; hit-die and maximum settings remain manual configuration.
Hovering, focusing or tapping **Максимум хитов** opens a scrollable history with
class name, class level, total character level and HP gained. Character creation
records level 1; subsequent level-ups append their actual accepted HP gains.
Manual base edits append signed corrections. Existing unrecorded base is shown
as **База без истории**; past rolls and class order are never reconstructed.
Current ability and manual bonuses are listed separately in the history and
included in its total. The history uses `share-ui/BasePopover` above the morph
layer because it must support scrolling and touch, unlike the non-interactive
`ItemTooltip`. Healing, rests, level-up,
print and encounter projections use the resolved total; encounter writes never
overwrite the maximum's source structure.
The desktop effect summary sits inside the shared icon/name/HP `BaseTile`,
directly below HP, has 15 px left and bottom insets, and has no frame or
background of its own. The inset is owned by the rendered summary component,
because placement styles cannot fall through its fragment roots. Active catalogue
effects, non-zero exhaustion and heroic inspiration share one horizontally
scrollable row of 64×64 icons. Catalogue
cells render either raster `iconImageUrl` or SVG; missing media falls back to a
monogram rather than a colour dot. A frameless copy block to the icon's right
shows the item name, its dedicated `data.thesis`, and an optional live level.
The thesis is deliberately one short phrase and is rendered in full without a
line clamp. Owners add entries through the dashed **Состояние** cell at the
right edge, after active entries. Clicking an active
entry opens one row-action menu with handbook view and removal; exhaustion and
catalogue effects that declare a level also expose increment/decrement actions.
Catalogue levels are copied into runtime status parameters, so changing one
character never mutates the shared item. Exhaustion and inspiration are system
effect items with their own icons and covers, while their live level/flag remain
in the existing rules-owned character fields for rest compatibility.
The D&D header opens health from any section and shows active conditions in the compact summary or wide header. The larger condition icons are frameless
and show the condition description on hover. Empty and zero values render no placeholder.
Heroic inspiration is stored as the boolean `values.inspiration`.

КД использует единый контур Lucide Shield в вебе и Android. Окна служебных показателей
называют конкретную характеристику боя и показывают её итог. Портрет находится в «Облике»
во всех форматах. Формы действий, ресурсов и защит подстраивают высоту под содержимое. В режиме чтения пустые поля и группы личности скрыты.
В D&D, RED и V20 нажатие встроенной формулы делает локальный бросок. Владелец может открыть результат и нажать «Отправить в хронику». Для чужого листа, редактирования мастером чужого персонажа и предпросмотра персонажа публикация от его имени недоступна. При устаревшей ссылке на партию выберите доступную сессию вручную. Если ответ потерялся, «Проверить отправку» использует те же значения кубиков и идентификатор операции. При отзыве доступа результат не переносится в другую сессию. [Расчёт формулы](../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/SheetRolls.kt) не требует показателей D&D. [Окно результата](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/characters/RollPanel.kt) общее, а перебросы с расходом ресурса зависят от правил конкретной системы.

В листе D&D блок «Заметки» расположен в начале вкладки «Дневник», перед лентой записей. [Редактор личных полей Compose](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/characters/PersonalTextEditor.kt) сохраняет неподтверждённый текст владельца по персонажу и полю на устройстве. После возврата нажмите на поле с пометкой «Черновик». Если текст в листе менялся, сравните обе версии. «Продолжить правку» меняет только локальную основу черновика, «Готово» подтверждает изменение листа, «Отмена» удаляет локальную правку. Встроенный текст и изменения развёрнутой панели сохраняются в одном черновике владельца. При открытии поля после прерывания восстанавливается панель. «Применить» переносит текст во встроенный редактор без отправки на сервер, отмена панели оставляет прежнее встроенное значение. Правки в отдельных окнах элементов и ячеек входят в черновик после подтверждения этих окон.
Ошибка доступа к дневнику отличается от сбоя загрузки; публичность листа не открывает
закрытые записи кампании. Недоступный предмет в справочной выдаче помечается в своей ячейке.

## Общие UI-требования

Длинные текстовые значения, в том числе имя персонажа, переносятся внутри
доступной ширины. Карандаш редактирования в `InputText` переходит на следующую
строку при нехватке места; непрерывное длинное имя не вызывает overflow.

General-purpose labels, text, number, textarea and action rows use
the form primitives exported by `@sylvieshare/share-ui`; rule-specific
calculators, stat controls and file inputs may
own specialized controls. Regular windows use `AppModalFrame`, whose title,
close button and mobile handle remain fixed while the body scrolls. Direct
`AppModal` usage is reserved for specialized fullscreen workspaces. Confirm and one-line prompt use
`ConfirmDialog` and `TextPromptDialog`. Item detail uses
`ItemViewModal`, formatted descriptions use `InputDescription`/`RichContent`,
sortable collections use `useSortable`. Full selection rules are documented in
[frontend](../frontend.md).

Spellbook settings use `DndSpellbookSettingsModal`; both character settings
entry points reuse `ContentSourcesModal`. The wizard and character settings use
the item editor's `ItemSourcePicker` through `ContentSourceSelector`: a compact
trigger in the wizard and an embedded list in the settings dialog. “Выбрать все”
selects all books, independent of search; clearing it selects none. Character
settings retain the dynamic `all` mode and a separate Legacy switch.
Handbook item viewing and search are
independent `features/handbook` components. Character-specific item actions are
supplied through the detail modal footer instead of being implemented by the
handbook renderer.

Окна предметов восстанавливают фокус без прокрутки исходного листа. Общий
`RowActionMenu` раскрывается короткой анимацией из точки trigger с учётом
`prefers-reduced-motion`. Блок зелий отделён нижним отступом, а секция ячеек
заклинаний имеет явный заголовок и на desktop, и на mobile.

## Форматированные описания

Android на Capacitor использует тот же InputDescription внутри общего Vue-интерфейса.
Редактирование описаний личности выполняется inline, с плавным изменением высоты;
карандаш находится рядом с подписью. Заголовки групп внутри личности скрыты,
поля отделяются увеличенными промежутками и приглушёнными подписями.


Заметки и описания личности сохраняют HTML по одному ключу схемы. Vue использует InputDescription и адаптер RichContent. Ссылки, формулы бросков, предметы и словарные значения можно добавить, изменить или удалить целиком. В Compose короткое нажатие внутри подписи открывает меню вставки. Панель под текстом показывает текущую вставку и её цель. Нажмите на счётчик, чтобы выбрать другую вставку и выделить её в тексте. Одинаковые подписи различаются порядком и адресом или формулой. При смене цели остаётся исходное форматирование. [Формула из описания](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/RichRoll.kt) бросается локально. В описании действия одинаковые подписи с одинаковым набором слагаемых дают один пункт меню. Среднее значение необязательно, в бросок оно не входит. Владелец D&D может отправить уже полученный результат в хронику из карточки. В предпросмотре редактора отправка недоступна.
В [редакторе Compose](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/RichEditor.kt) замена текста учитывает исходное выделение и позицию курсора. Если у двух вставок одинаковая подпись, сохраняется адрес или формула именно оставшейся вставки. При автокоррекции за пределами выделения редактор сверяет неизменившиеся части текста. Частичное удаление ссылки или броска запрещено. Границы абзацев, включая пустые, хранятся отдельно от переносов строк. В таблицах, цитатах и пунктах списка можно править вложенные абзацы. Если структура не менялась, заменяется только содержимое выбранной ячейки. В режиме «Блоки» неподдерживаемые фрагменты остаются в порядке документа с пометкой «Только чтение». При изменении соседнего блока их исходная разметка сохраняется, ссылки доступны в просмотре. Цитаты из абзацев и других цитат показываются с линией и отступом для каждого уровня. В режиме «Блоки» можно изменять до шести вложенных уровней, более глубокие структуры защищены от перезаписи.

Открытое из меню заклинания справочное описание получает живой контекст именно
этой записи: характеристику её класса или врождённого источника, бонус
мастерства, уровень персонажа, базовый либо закреплённый круг, Сл и атаку.
Встроенные блоки `calculation` после расчётных фраз показывают формулу и её
результат, обновляясь при изменении характеристик. Без выбранной характеристики
результат, зависящий от неё, не подставляется. Само превью не делает бросок и
не расходует ячейку. В отдельном справочнике без персонажа остаётся формула.
Расчёты хранятся как часть расширенного описания; их можно вставить или изменить
в редакторе через «Расчёт». Каталог содержит 25 таких вставок в 24 заклинаниях,
включая «Героизм» 2014/2024, число исцелений «Исцеляющего духа», КД копии
«Отражений» и расстояние толчка «Длани Бигби».
`scripts/spell-description-calculations.py` готовит проверяемый план по точным
фразам, сохраняя HTML-разметку; публикация через `scripts/spell-rules/apply.py`
проверяет исходное описание на конфликт и читает каждую запись после изменения.

`person_alignment` is a fixed nine-value D&D enum rendered by the shared 3×3
alignment popover in both the character sheet and the creation wizard. The
popover uses `ChoiceCard layout="icon"`: each value has its own Lucide icon above
a compact caption. The selected value has an accent surface and a checkmark;
the three-column grid fits narrow windows without truncating names. Selection
still saves the same enum string, and Escape dismisses the popover.
The [Compose print view](character-editor/print.md) uses the current sheet totals. Vue prints open spell-slot circles and gives inline rich
dice formulas a quieter paper style inside feature and spell descriptions.
Print CSS uses semantic `--font-print-ui`, `--font-print-display` and
`--font-print-prose` stacks. Their current Arial/Georgia values deliberately
preserve pagination; replacing them requires a rendered page-by-page review.

## Проверки

Pure mechanics have Vitest coverage next to their modules. Required checks:

```bash
cd frontend
npm test -- --run
npm run build
```

## Загрузка листа

Страница и полноэкранный CharacterSheetModal до получения ответа показывают
общий скелетон листа. Готовые данные не скрываются при фоновом обновлении.
Вкладки подготавливаются независимо от посещения и сохраняются до закрытия
листа: переход через сабхеадер в любую готовую вкладку использует её существующий
экземпляр. До готовности доступен каркас; подготовка откладывается на время
жеста/его завершения. В вебе очередь использует idle-задачи, в Android —
порционную Compose precomposition с общим бюджетом кадра.

Заклинания и предметы показывают скелетон только неготовой записи; доступные
карточки и поля остаются интерактивными. Завершившаяся ошибка прекращает
скелетон и позволяет повторить запрос. Анимации загрузки веба учитывают
`prefers-reduced-motion`, статические нативные каркасы не создают фоновой
анимации скрытых вкладок.

Общий контракт: [состояния загрузки](../loading-states.md).

## Первое знакомство с листом

Собственный лист запускает обучение с отдельным прогрессом для редакции и
мобильной/компьютерной раскладки. Повтор доступен в меню листа и настройках
аккаунта. Сценарий открывает UI без изменения игровых данных; при изменении
блоков и навигации его необходимо актуализировать одновременно.
Контракт и проверки: [обучение](tutorials.md).

## Единые плитки и режим просмотра

`BaseTile` — поверхность без встроенной полосы и заголовка. Полосы сохранены
отдельным `TileAccentStrip`. Морф-плитки и блоки параметров/ячеек магии используют
`MorphTile`: единый заголовок, опциональный карандаш и слот справа для метрик
или действий. Малые плитки используют `compactHeader` с уменьшенным текстом
и карандашом. У характеристик карандаш скрыт через `showEditIcon=false`,
редактор открывается нажатием названия, включая Enter/Space в вебе.
Общего отступа под заголовком нет. Действия справа обрабатываются независимо от заголовка. В режиме просмотра
редактирующие карандаши скрыты; броски остаются доступны по существующим правилам.

Над содержимым центральной колонки desktop, а на mobile сверху каждой вкладки,
показан «Режим просмотра», если нет права редактировать. Для гостя пояснение
«Вы не авторизованы», для вошедшего пользователя — «Этот персонаж принадлежит
другому игроку». На собственном листе блок скрыт.

В меню чужого листа на обоих устройствах есть «Клонировать себе». Авторизованный
пользователь создаёт собственную копию доступного ему листа и сразу переходит
к ней. Гостю предлагается вход/регистрация, затем действие можно повторить.
Копия получает имя с «(копия)», собственный UUID и владельца; участие в сессии
и запросы передачи не копируются. Закрытый лист доступен для клонирования
только владельцу или мастеру сессии, имеющему право просмотра.

При открытом собственном листе игрок получает уведомления о предложениях
предметов своим персонажам (статус `pending`), входящих сообщениях и вызовах,
а также об ответе соперника на свой вызов. Собственные действия и посторонние
события, принятие/отказ по обычным передачам не вызывают всплывашек. Успешное применение зелья или эффекта показывает уведомление с результатом; его кубики и эффекты остаются в хронике, включая применение на себя. Входящая передача
предлагает «Открыть события» для принятия или отказа.
Разрешённые строки хроники из общего SSE обновляют историю; изменения предложений обновляют список передач. Список передач
сам отправляет входящие предложения в общую очередь, даже при ошибке хроники.
Незавершённые адресованные предложения показываются и при первой загрузке;
дедупликация по пользователю, сессии и eventId не даёт двум источникам повторить
карточку. Обычная начальная история загружается без уведомлений. Собственный бросок не дублируется
уведомлением хроники после сохранения листа.

Поповер группы называется «Другие игроки», исключает текущего персонажа;
счётчик отражает этот же список. Иконки группы и событий стоят рядом слева.
В поповере событий передачи идут строками с горизонтальными разделителями,
без отдельных плиток. Строка имеет вид «{иконка и имя отправителя} предлагает
{иконка и имя предмета}», ниже — доступные действия. Подписи «Ожидает вашего
решения» нет; исходящая передача сохраняет состояние ожидания. Нажатие на
предмет закрывает поповер и открывает штатный `ItemViewModal`: справочную запись
по id или описание собственного предмета без id. Справочные иконки загружаются
пакетом; отсутствие рисунка заменяется иконкой предмета. `senderImageUrl` берётся
из текущей иконки персонажа отправителя с fallback на портрет.

## Загрузка мобильных панелей и локальных снимков

Все вкладки подготавливаются при открытии листа, включая ещё не посещённые. Геометрические контейнеры остаются для swipe; готовые панели сохраняют экземпляры и положение прокрутки. Изменение формата окна во время перехода сохраняет семантический раздел, выбранный через сабхеадер.

[Локальные снимки листа и восстановление копии](character-snapshots.md) доступны владельцу.

## Группы строк на листе персонажа

КД, скорость, инициатива и мастерство находятся отдельной группой в шапке.
В конце группы — меню кубиков; состояния размещаются после показателей.
Уровень и опыт доступны через меню плитки, отдых и настройки — в действиях шапки.
Показатели используют `ActionButton layout="stacked" variant="quiet"` для hover, focus,
disabled и клавиатурное нажатие. Заголовки используют `MorphTileHeader` без
карандаша. Общие `RowActionMenu` и `RowActionSubmenu` сохраняют подсветку
открытого trigger без отдельной внутренней рамки. Значения меню и редакторов
рассчитываются одними функциями `utilityValues`.

`share-ui/SectionList` задаёт общую плитку, заголовок и разделители между строками
оружия, базовых атак и кругов заклинаний. `embedded` используется для категорий
способностей и типов действий внутри существующих плиток. Разделители работают
на корнях слотов, включая обёртки `RowActionMenu`, а не на вложенных карточках.
`footer` содержит добавление оружия до отдельной группы базовых атак;
`listAttrs` передаёт атрибуты сортировки, `transitionName` сохраняет анимацию
строк заклинаний. Табличный вариант оружия передаётся через `body`.
Предметное содержимое строк, меню, права и броски остаются в DnD-компонентах.

Заголовок `MorphTile` не задаёт нижний отступ. Модификатор характеристики
идёт сразу следом, а навыки отделены от него отступом Spacing.Xs (4).
Малые плитки КД, инициативы,
скорости и бонуса умения включают `compactHeader`; их содержимое помещается
в строку сетки высотой 64px.

Плитки редактирования листа используют `MorphTile`; общие faces для статов,
ресурсов, защит, действий, владений, денег, статусов, истощения, счётчиков и
заданий используют его `embedded`-представление с тем же заголовком. HP, уровень
и предметная строка оружия могут оставаться без заголовка. Параметры магии и
ячейки используют заголовок `MorphTile` напрямую. `TileAccentStrip` заменяет
бывший prop `BaseTile.strip` в листе, morph-превью, правилах и NPC боя.

Общие представления сами владеют оболочкой `MorphTile`: это
действия, характеристики, малые статы, защиты, ресурсы, владения, деньги, сводка
статусов, истощение, счётчики, задания, HP и уровень. Контроллеры не оборачивают
их второй плиткой; morph-origin берётся с корневого `$el` представления.
У характеристик самостоятельный `MorphTile :outlined="false"` сохраняет подложку.
В превью используется `embedded`.
Карточка характеристики и её превью показывают цветную полосу слева. У остальных
блоков в раскрытом редакторе `panel` переключает представление в `embedded`.
При наличии цветная полоса вставляется через слот `decoration`.
Контейнеры коллекций и самостоятельные компактные варианты сохраняются.

`CampaignBadge` остаётся обычным `BaseTile`: иконка `ScrollText`, как в боковом меню,
и название сессии в одной строке с выравниванием по центру,
две `ActionButton iconOnly quiet` рядом слева следующего ряда. `CharacterTransferDialogs`
открывает игроков/события в `BasePopover`; отправка выбирает получателя
в `RowActionSubmenu` через `ItemTransferAction` с иконками 48 px;
общая начинка находится в `CharacterTransferContent`.

`CharacterReadOnlyNotice` объясняет права просмотра наверху центральной колонки
и мобильных вкладок. `CloneCharacterAction` переиспользуется обоими меню;
права и исходный UUID берутся из `charCtx`, действие выполняется через API.

Меню листа персонажа использует `CharacterMenuPopover` поверх общего
`BasePopover`: локальная часть ограничивает размер содержимого и управляет
фокусом, общая библиотека отвечает за портал, позиционирование и закрытие.
Выбор редакции использует `ActionMenuItem`, `AppModalFrame`, `ConfirmDialog`
и общие эмблемы систем, без отдельного набора базовых контролов.

Окно характеристики содержит базовое значение и его бонусы и использует автоматическое сохранение валидных изменений
в обоих клиентах. В Android убраны действия отмены/сохранения; очередь и
восстановление описаны в контракте нативного клиента. Названия навыков и
колонку кнопок разделяет свободное пространство. Одна точка рядом с названием
навыка или подписью спасброска обозначает владение, две точки рядом с
названием навыка обозначают мастерство. Пунктир действий добавления сохраняется.


## Данные при изменении ширины

Справочные записи открытого листа принадлежат контексту персонажа. Блоки
оружия, инвентаря, магии и классов при перестроении композиции используют
готовый кеш и общую очередь запросов. Это не глобальный кеш: другой персонаж
получает свой контекст. Повторные запросы не дублируют ещё выполняемую загрузку
того же предмета; ошибка оставляет доступным повтор. При изменении ширины
активная секция сохраняется, а уже готовые записи не заменяются скелетонами.
Текущая вкладка нового контейнера подготавливается сразу; остальные — по
прежнему в фоне, без подготовки новых страниц во время свайпа.

## Взаимодействия листа

Открытое меню удерживает спокойную подсветку объекта до закрытия, включая подменю:
акцентная заливка и тонкий контур без сдвига карточки и тяжёлой тени. Меню показывает
название объекта; при изменении размеров повторно ограничивается границами окна.
В компактном вебе и Android строки действий имеют минимум 48 px/dp.
Закрывающиеся веб-меню сразу исключаются из ввода и accessibility tree.

Нажатие на атаку или урон оружия/заклинания сразу открывает соответствующие параметры.
Название сохраняет общее меню. Выбор параметров не делает бросок и не расходует ресурс.
Под универсальным уроном видна подпись «Одной рукой / двумя руками».
Вверху меню характеристики, спасброска и навыка слева показан кубик d20 цвета соответствующей характеристики,
справа — итоговый модификатор и состав бонуса. Внутри кубика поднимаются пузырьки,
когда в системе включена анимация.
«Изменить» открывает только выбранную характеристику, спасбросок или навык. У переименованного
навыка рядом с новым названием приглушён исходный заголовок в скобках. Владение выбирают
в группе с тремя значками. Сохранённые пользовательские навыки доступны в листе.
Добавление навыков из редактора скрыто. Постоянный режим броска определяют эффекты. В каждом из трёх редакторов валидные изменения сохраняются автоматически. Название бонуса, числовое поле и удаление расположены в одной строке. Справа от заголовка показан итог — значение характеристики либо полный модификатор навыка или спасброска. Ширина окна ограничена общим токеном stat-editor-width. У значка сессии зелёная точка обозначает действующую связь, синяя — подключение, красная — потерю связи. Вне сессии точка скрыта.
Тонкий разделитель и отступ отделяют сводку от группы «Режим броска».
Кнопки «Помеха» и «Преимущество» стоят рядом на всю ширину: кубик со стрелкой
как у характеристики слева, подпись справа. Выбор выделен внутренней рамкой,
выключенные кнопки используют общий фон. Бонусы вынесены ниже в группу
«Дополнительные эффекты» с компактными кнопками и иконками источников.
Размеры и поведение описаны в [контракте бросков](character-editor/data.md).
Справа от «Бросить» показана формула с текущим модификатором, режимом и выбранными
дополнительными эффектами; она обновляется до подтверждения броска.
В меню владельца тонкая линия отделяет «Изменить» от кнопки «Бросить». В режиме чтения показана только группа броска. В шапке редактора название, итог и крестик выровнены по одной строке. Вертикальная линия отделяет итог от закрытия.

На вкладке оружия каждая запись занимает отдельную плитку. Повторного заголовка
«Оружие» и линии над списком нет; доступное имя секции сохраняется. Блоки применений магического
предмета продолжают ячейку свойств по её ширине. Каждый блок имеет своё скругление, отступ между ними равен зазору между показателями атаки и урона (4 px/dp). В раскладке Android этот отступ задаёт один столбец между видимыми блоками. Скрытые механики места не занимают. Ячейки атаки и урона принимают общую высоту по содержимому. Оттенок поверхности и иконка обозначают вид механики. На Android связанные эффекты и памятки оружия учитывают те же условия активации и настройки экземпляра, что в вебе.

В инвентаре подписи предметов видны под изображением в две строки. «Увеличить на 1»,
«Уменьшить на 1» и «Удалить предмет» разделяют изменение количества и удаление стопки.
Пустые действия, ресурсы, защиты и владения предлагают компактное добавление владельцу.
В «Личности» пустые поля используют «Указать», дневник — заметную кнопку «Новая запись».

Морф раскрывается за 300 ms и закрывается за 200 ms из общих motion-токенов.
Редакторы показывают сохранение, подтверждённое сохранённое состояние или ошибку с повтором;
ожидающая отправка Android не считается подтверждением сервера. Reduced motion сохраняется.

## Галерея личности

[Галерея](character-editor/gallery.md) в конце «Личности» собирает дополнительные фотографии в отдельной плитке с переносом по строкам. В её описании разобраны пропорции превью, загрузка, полноэкранный просмотр и показ на внешнем экране.

## Связанные страницы

[Оглавление wiki](../README.md) · [API: персонажи](../api/characters.md) · [БД: персонажи и инвентарь](../database/characters.md) · [Обучение листу персонажа и сессии](tutorials.md)
