# Character list and creation

## Содержание

- [Скрытые материалы в создании персонажа](#скрытые-материалы-в-создании-персонажа)
- [Files](#files)
- [List contract](#list-contract)
- [Creation entry points](#creation-entry-points)
- [Full D&D wizard](#full-dd-wizard)
- [Navigation and destructive actions](#navigation-and-destructive-actions)
- [Создание D&D 2024](#создание-dd-2024)

## Скрытые материалы в создании персонажа

Каталоги визарда используют общие выборки API, которые исключают `item.hidden=true`.
Магус и Шаман временно недоступны для выбора. Это не удаляет класс из ранее
созданных персонажей: получение записей по ID продолжает работать.

## Files

- `features/character-list/pages/ViewListCharacters.vue` — grouped list.
- `features/character-list/components/CharBox.vue` — card.
- `features/character-list/pages/ViewCreateCharacter.vue` — full D&D wizard.
- `features/character-list/components/CharacterCreateWizardModal.vue` — the
  same full wizard in a fullscreen session modal.
- `features/character-list/components/CharacterCreateModal.vue` — compact
  embedded creation used from the invitation flow and for systems with simple
  creation.
- `features/character-list/composables/useDndCreateWizard.js` — wizard state
  and orchestration.
- `features/character-list/components/wizard/` — presentation steps and compact
  D&D wizard.
- `features/character-editor/settings/dnd/creation/` — pure assembly/grant
  engine shared by both D&D presentations.

## List contract

В Compose список, приглашение в сессию и шапка листа берут названия ролей RED из общего индекса. Сборка формирует его из поля `templates` того же [набора правил](../../compose/shared/content/rules/red.json). Загрузка карточки не требует чтения полного файла RED. Для неизвестных пользовательских ролей сохранён исходный ключ.

Название «Персонажи» и действие «Новый персонаж» находятся в одной строке
AppHeader. Отдельного сабхеадера списка нет. Действие использует HeaderCreateAction:
на телефоне видна короткая подпись «Новый», доступное имя остаётся полным.
PageHeaderPortal переносит только действие и скрывает его при уходе с кешированной страницы.

`GET /api/chars` returns `chars` and batched `sessionsByChar`. Cards are grouped
by `sourceId/sourceName`, show the concrete rules edition and the most recently
changed session. В обоих клиентах список не имеет поля поиска; название и действие создания находятся в сабхеадере.

The list route remains cached for scroll/transition continuity, but every
reactivation consumes the fresh router prefetch (or refetches directly). A
character created on `/chars/new` therefore appears on return without reloading
the browser.

Card display data comes only from per-setting accessors in
`features/character-editor/settings/index.js`. `CharBox` receives
`displayName/avatar/subtitle/level/abilities` plus the character's independent
`iconImageUrl`; the icon takes priority and the setting avatar is the fallback.
The card does not know JSON paths and does not receive template `pathValues`.
D&D and VTM both have registered accessors.

The D&D card includes `CharStatRadar`; its six scores and suggest metadata also
come from `dndAccessors`. Opening a card seeds `charSeed.js`, so the editor can
render before the network response while preserving the same API-shaped data.

## Creation entry points

Кнопка «Новый персонаж» на `/chars` открывает меню установленных систем.
D&D и Cyberpunk RED открывают полноразмерный визард с выбранной системой
в адресе. Vampire V20 открывает компактную форму. Выбор действует для
создаваемого персонажа.

The session workspace embeds the full wizard for the session's system in
`CharacterCreateWizardModal`; successful creation
attaches the character to the current session, refreshes its participant rail
and closes the modal without opening the character sheet or changing the route.
The invitation screen keeps the compact `CharacterCreateModal` based on
`MorphSheet`. For VTM the compact modal calls the registered `createData(name)`.
The compact D&D flow uses its own `dnd-create-compact-v1` draft and step
normalization. It restores on opening and clears only after successful creation;
it never reads or overwrites the full wizard draft. Its catalogue requests receive
the explicit edition ID and its rules version from the parent before loading.
Each character card can show at most one attached session. Joining another
session requires a warning and confirmed transfer; the previous membership is
then removed by the server.

Both Vue flows resolve `sourceVersionId` from `/api/sources` and send it explicitly
to `POST /api/chars`. The server rejects a missing/unknown version; there is no
default-version fallback.

В полноразмерном визарде боковой список шагов отделён верхним отступом от
общей шапки создания. В обоих визардах «Создать неполноценного» находится
рядом со «Сбросить» в шапке. У обеих кнопок подпись расположена под иконкой.
При ширине до 920 px шаги обеих систем располагаются в
горизонтальной прокручиваемой строке. При переходе текущий шаг остаётся видимым,
а возможность перейти к следующему шагу определяется правилами выбранной системы.

`/chars/new` is public. An anonymous visitor can complete every wizard step;
authentication is requested only by the final create action, after which the
draft remains in place. Successful creation seeds the character-sheet route
with the returned document so the first render does not wait for a second GET.
The wizard boot data is public as well: `GET /api/templates`, sources, handbook
items and suggests must load without a session.

## Создание Vampire V20 в Compose

Адрес `/chars/new/vtm-v20` открывает форму личности. В Vue компактная форма в списке запрашивает только имя. В Compose сразу доступны клан, натура, маска, амплуа, сир, слабость клана и заметки. Обязательно только имя. В браузере изображения можно перетащить на область портрета или иконки. Портрет сохраняется в `values.ava`, квадратная иконка передаётся отдельно как `iconImageUploadId`.

«Предпросмотр» открывает доступный только для чтения лист. Закрытие предпросмотра или перезагрузка вкладки возвращает к черновику этой системы. До подтверждения сервер не создаёт персонажа.

## Сборка системного визарда

Из черновиков Vue мастер переносит идентификаторы загрузок для портрета и иконки. Старые адреса не используются. Портрет хранится в `values.ava`, а идентификатор иконки передаётся при создании как `iconImageUploadId`. Если API явно отклоняет иконку, мастер предлагает убрать только эту ссылку. Отмена сохраняет весь черновик. Удаление ссылки не удаляет файл из хранилища и не отправляет повторный запрос. Для создания требуется ещё одно подтверждение.

Если другое окно изменило черновик, приложение отклоняет запись устаревшей версии. «Остаться» оставляет правки на экране до выхода из мастера. Они не сохранены. «Загрузить черновик» внизу экрана повторно открывает подтверждение, затем загружает актуальные данные этой редакции. Если запись удалена, открывается пустой мастер. Повторная запись из старого редактора запрещена даже после удаления записи в другом окне.

Перед созданием персонажа в Compose мастер сохраняет готовый запрос рядом с черновиком аккаунта и редакции. В запросе уже зафиксированы идентификаторы предметов, данные листа, иконка и приглашение, если оно было. При потере ответа откройте мастер той же редакции. «Повторить» отправляет сохранённый документ без повторных расчётов. «К персонажам» открывает список для проверки. «Забыть запрос» с отдельным подтверждением оставляет черновик, но при создании из него будет использована новая операция. Если предыдущая операция уже завершилась, возможен второй персонаж. Просмотр листа не создаёт запрос. Предложение повторить появляется только после запуска создания.

Предпросмотр создаётся в памяти. При перезагрузке вкладки браузера или пересоздании экрана Android клиент возвращается к сохранённому мастеру, включая создание по приглашению. В истории браузера хранится только маршрут возврата, без документа персонажа. Прямая ссылка на предпросмотр без предыдущего мастера не восстанавливает чужой лист.

Каждая редакция D&D и RED хранит отдельный черновик. Мастер фиксирует данные в момент подтверждения и использует их для предпросмотра, входа или создания. После успешного создания удаляется только отправленный черновик, если его содержимое с тех пор не изменилось. Любая более новая запись, включая автоматическое снятие недоступных вариантов в этом же окне, остаётся для следующего открытия.

При возврате на Android приложение проверяет возраст локальной версии, даже если между остановкой и запуском окна не было кадра. Для актуального справочника без локальных изменений сетевой запрос не нужен.

Открытый мастер D&D перечитывает справочник своей системы после сохранения полной версии. Во время загрузки страниц или после сбоя остаётся предыдущий набор. При изменении доступности мастер проверяет текущий черновик, сохраняет остальные ответы и показывает, что снято. Личные записи доступны независимо от выбранных книг. Скрытые записи исключаются.

Окно черты хранит только её ответы. При подтверждении оно применяет доступные поля к текущему черновику. Обычная черта и черта происхождения с одним идентификатором редактируются отдельно. Отмена не откатывает изменения справочника.

Новый лист D&D начинает с полным здоровьем. Предпросмотр и создание используют `initialDocument` с общим движком Go. Стартовый максимум учитывает активные бонусы происхождения, класса, черт и снаряжения. В базовом максимуме и истории уровня остаётся только прирост от класса и Телосложения. При повторном открытии бонусы не удваиваются, текущее здоровье существующего персонажа не пересчитывается.

В мастере D&D на Compose смена книг сначала показывает недоступные элементы. Отмена сохраняет исходный черновик. При подтверждении фильтр и исправленные выборы записываются вместе. После загрузки полного каталога мастер тем же способом проверяет старый черновик. При отсутствии данных проверка не удаляет выборы.

При потере подкласса или разновидности сохраняются доступные выборы родительской ветви, имя, портрет, распределение характеристик и стартовое богатство. Источники проверяются по описаниям выборов из справочника. Личные записи остаются доступны. В повторяемом выборе комплекта недоступная позиция освобождается без сдвига соседей. Позиции корзины, которые больше нельзя купить из выбранных книг, снимаются, остаток рассчитывается заново. Предварительные требования к чертам проверяются отдельно от смены книг.

Запись в creationSystems связывает систему и источник с компонентом визарда для меню и маршрута.
WizardFrame задаёт обоим визардам одинаковые боковые рамки, отступы и оформление нижних действий. На телефоне боковые рамки скрываются. WizardFrame принимает список шагов, текущий и последний доступный индексы, выводит общую шапку
и навигацию. Система предоставляет содержимое шага, нижние действия и диалоги через слоты,
выводит шаг через WizardStepOutlet по компоненту в описании шага или одноимённому слоту,
владеет черновиком, проверками и сборкой персонажа. WizardShop принимает предметы, категории
и функцию группировки. Слоты item, budget, cart и extras задают предметные строки, валюту,
корзину и дополнительные выборы каждой системы.

## Full D&D wizard

The fixed steps are: Версия → Раса → Класс → Предыстория → Характеристики →
Личность. Когда игрок заменяет стартовый комплект начальным богатством,
между Характеристиками и Личностью появляется единственный дополнительный шаг
Магазин; отдельного шага Снаряжение нет. The desktop layout keeps the main step content in
a responsive column capped at 1120px, giving race and class covers a wider media
area. A separate 220px step rail floats directly
to that column's left; there is no permanent right preview. The rail shows the
primary current value for each step (for example,
the chosen race, class/subclass or background) without repeating its mechanical
details. When at least one required choice is still missing, the header offers
“Создать неполноценного” and opens the existing confirmation before building
the partial sheet. The action disappears once every step validates.
Личность — последний шаг: рядом с созданием доступен необязательный
«Предпросмотр листа». Он собирает текущий черновик тем же `buildPayload`, открывает
настоящий полноэкранный лист с его вкладками в `ownerMode=false` и ничего не
записывает на сервер. Вкладки, броски, подсказки и read-only карточки предметов
остаются доступны, а входы в редакторы и обработчики изменений заблокированы;
отдельного обязательного шага обзора нет.
Создание, неполный персонаж и предпросмотр используют одну сборку данных:
`useDndCreateSpells` передаёт в неё актуальные ID даруемых классом и подклассом
заклинаний, доступных на первом уровне персонажа. Если таких заклинаний нет,
передаётся пустой список.
Neither race nor class repeats a «Результат выбора» block below its controls:
the selected illustrated card already contains the base result and dependent
choices remain visible in their own sections. Ability descriptions remain
available from the illustrated cards on hover. On narrow screens the workspace becomes
one column, while the navigation footer stays pinned to the visible bottom edge.

Раскрытие расы, класса, предыстории и роли RED сразу размещает выбранную
карточку и детали в начале области прокрутки. Общий компонент меняет
прозрачность панели за 180 мс и учитывает системное отключение анимаций.
Возврат к выбору восстанавливает позицию списка и фокус на карточке.
«О расе», «Выборы расы», описание и выборы класса, а также детали
предыстории используют одну поверхность с акцентной полосой слева.

Only the capped central column owns an opaque `--bg` surface across its header,
work area and footer, with continuous side borders framing it on desktop. The
floating step rail and the space outside that column remain on the global dotted
application canvas.

The personality step is composed as a character portrait rather than a flat form:
the portrait and a deliberately compact secondary icon sit beside identity,
alignment and the complete appearance group; character and story continue in
icon-labelled sections below. Both
images use the shared crop workspace and are stored in the local wizard draft after
upload. The portrait becomes `values.ava`; the square 256×256 icon is submitted as
`iconImageUploadId` and linked to the new character's independent `icon_image_id`.
When no icon is selected, character cards and sessions continue to fall back to the
portrait.

Предпросмотр из мастера использует уже собранный документ и локальную библиотеку непосредственно в [компоненте листа](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/characters/SheetPage.kt). Для этого режима исключены повторное чтение документа, обход ссылок для загрузки библиотеки и перезапрос при восстановлении соединения. Расчёт показателей и подготовка изображений остаются общими с обычным листом. Экран обозначен для служб доступности как «Предпросмотр персонажа».

При выборе компетентности в Compose мастер проверяет владение без эффекта проверяемого ответа. Единый список навыков и инструментов различает ключи вида `skill:1` и `tool:1`. При замене навыка, предыстории или другого источника мастер снимает зависимый выбор только при потере последнего владения. Если нет нужной записи словаря, отсутствие владения не предполагается. Расчёт в подробностях навыка использует те же источники, что и создаваемый лист. Несколько источников одного ранга перечислены в одной строке и не суммируются.

В Compose список вариантов берётся из выбранной разновидности, если она задаёт собственные варианты, иначе из основной расы. Смена источника снимает выбор даже при совпадении ключей. При исключении книги мастер сообщает о потерянном варианте. Карточка размера показывает пояснение, а для защиты значок и цвет берутся из словаря типов урона. «Подробные правила» раскрываются без изменения выбора.

В «Заклинаниях происхождения» мастер показывает заклинания выбранной ветки, включая будущие уровни и служебные способности с `choice_only`. Для повторных ссылок используется первый уровень получения. Уровень получения и круг заклинания отображаются отдельно. В лист первого уровня попадают только доступные сейчас заклинания. На шаге класса показаны его собственные дарованные заклинания и заклинания его способностей.

The race step loads base races from handbook type 8 and subraces from the
separate type 16. It resolves the available variants through the synchronized
`race.data.subraces[]` / `subrace.data.race` links, without treating children of
type 8 as subraces. The race step uses full-width illustrated rows. Each built-in race has a consistent
landscape portrait of a male and female character; beside it the row shows a short
mechanics-free portrait from `item.data.short_description`, every base-race grant
and the choices that will follow (for
example a language or feat) without applying any subrace grants. Available subraces
are shown by name in a separate compact chip row instead of the generic
“После выбора: подраса” label. Before selection, race abilities are individually hoverable and use
the shared item tooltip for their handbook descriptions. After selection,
the chosen keyed row uses a FLIP layout transition to move from its list position
into the full-width hero above individual ability tiles and the
expanded `item.data.description`. The selected hero does not repeat the ability
list. `RaceAbilityList` opens each ability in the handbook modal, including future
abilities marked with their required level; only eligible features are granted
to the created character. Lore omits duplicated creature type, size and speed.
Creature type appears in the header; size and height notes accompany the choices.
Subrace choices follow, while the
remaining rows disappear. A dedicated “Назад / К выбору расы” action reverses the
morph and returns to the full list without changing the current content scroll.
Skill choices carried by the race record (for example the Half-Elf's two skill
choices) use the same shared skill picker as the class
“Владение навыками” section: checkbox cards show the governing ability and the
live modifier (including proficiency or expertise as soon as it is selected),
enforce the pick limit and expose skill descriptions on hover.
The back action sits to the right of the step title, above the illustration,
on race, class and background steps at desktop and mobile widths.
The reverse render restores the captured `.cc-main` scroll position
on Vue's next layout frame, preventing a transient content-height change from
resetting a partially scrolled step. The other rows fade away while the detailed
content rises in after the move; reduced-motion disables the sequence. Race and
subrace cards read only the handbook `coverImageUrl`; the compact icon is never
stretched into their illustration slot, and an item without a cover falls back
to a monogram. Built-in illustrations are not frontend static assets: they live
in system `storage_image` rows assigned through `item.cover_image_id` and arrive
with the ordinary handbook item response.
The nine 2014 subraces have matching original paired portraits. Subrace choice
cards use a 3:2 media treatment in an exact two-column desktop grid, collapsing to
one column on phones. `RaceSubracePicker` sits inside “Выборы расы”. Each card
contains a concise description below its name and ability bonus. Selecting one
keeps all cards visible and shows only that subrace’s full lore and individual
abilities below the grid. A lore description identical to the visible card text
is omitted; ability rules open in the standard handbook modal, without inline
paragraphs beneath the tiles.
Base-race abilities remain above the race lore and do not duplicate subrace abilities.

PHB 2024 Drow, High Elf and Wood Elf are separate type-16 records with their own
icon/cover slots. The base elf no longer lists all lineage lore or grants an
aggregate Elf Lineage ability. Eleven abilities belong to specific subraces;
level-three/five spells remain visible with level labels, but are not granted
to a level-one character. Only the chosen subrace supplies the casting-ability
choice. The selected race header includes the subrace speed (35 ft for Wood Elf).
Catalogue reloads refresh race/subrace snapshots from saved drafts while retaining
valid selections; obsolete variants are cleared and require a new subrace choice.
Restoring a draft preserves its current step, assigned scores, racial choices,
feats, class/background selections and personality fields. Refreshing catalogue
records for the same race/subrace IDs does not reset their dependent choices;
those choices reset only when the selected race, subrace or variant changes.
Class, subclass and background snapshots are refreshed by ID as well. Existing
choices survive a refresh of the same record. A removed or filtered-out record
clears the corresponding selection and displays an explanation requiring a new
choice. A failed spell request during restoration releases the hydration guard;
further edits persist, and catalogue loading can be retried without replacing them.
Selection retains the regular card surface; only its border, status and shadow
signal selection, so nested fact and subrace chips keep sufficient contrast.
The concise “Раса” label is presented as a display-font page heading with a short
accent rule. After selection, “Выборы расы” is split into lightly framed groups so
ability scores, language, feat and feature choices do not visually merge. Floating
ability-score choices use a stronger six-tile desktop grid (three/two columns at
narrower breakpoints), a prominent completion counter and distinct selected and
locked states.
`RaceVariantPicker` presents lineage/size options using shared tiles and selectable
content rows. Each option shows its benefits and height note; a separate
“Подробные правила” disclosure expands the rules without selecting that option.
Forest and Rock Gnomes (2024) and six Goliath ancestries use separate type-16
records in `RaceSubracePicker`, with their own abilities. `RaceVariantPicker`
presents dragonborn variants and independent size choices (including tieflings);
selection continues to store the existing variant key.

On phones, choosing a race scrolls the newly revealed lore and dependent choices
into view with a smooth transition instead of leaving them below the viewport.

The class step follows the same selection flow. Base classes come from type 9,
subclasses from type 17, and the wizard joins them through
`class.data.subclasses[]` / `subclass.data.class`. Base classes are full-width rows
whose illustration reads `coverImageUrl` and falls back to a monogram when no
cover is assigned. A row presents its short handbook description,
hit die, primary abilities, saving throws, proficiencies, level-one features and
available archetype names; feature descriptions use the shared hover tooltip.
Dependent equipment, skill, tool-proficiency, feature, archetype and spell choices are announced in
the row but each type is rendered as its own accent-edged section only after selection. The selected
row moves to the top, the other classes leave the list, and the same stable back and
scroll-restoration behaviour as the race step returns to the catalogue. Archetype
choices use compact dedicated cards rather than class covers: each card reads the
handbook item's `iconImageUrl`/`svg` (with a monogram fallback), shows a shortened
plain-text description and lists only the level-one features, proficiencies and
granted spells owned by that archetype. The selected card keeps its accent surface
and explicit status while the full handbook description remains below the grid.
At every responsive width the workspace keeps its header and footer inside the
viewport and gives vertical scrolling exclusively to `.cc-main`; scroll chaining
to the document is contained. Equipment-column radios occupy their visible label
geometry, so focusing a column title cannot move the document to an off-screen
one-pixel control.
`item.data.tool_prof_choice {count,from}` describes a class-owned choice from
suggest type 5. PHB 2014 bard uses it to require three distinct concrete musical
instruments. The picker deliberately omits skill ability/modifier columns,
persists its IDs in `classToolProficiencyIds`, blocks forward navigation until
all three are chosen and writes their labels to the character's tool proficiency
bucket. The broad `Музыкальные инструменты` category is not granted.
The selected class is followed by a separate three-paragraph lore article; the
compact card uses `item.data.short_description` and does not repeat mechanics in
that prose. Race and class screens share `IllustratedChoiceStage`, which owns the
display heading, keyed list transition, scroll restoration, detail reveal and the
back action positioned over the selected card image. New systems can reuse this
shell while supplying their own cards and dependent-choice content.

Cantrip and first-circle selection uses a dedicated spell tile. It shows the
spell's enlarged handbook icon without a backing disc (or a magic-glyph fallback), name, circle, school, casting
time and range. The tile body changes the selection, while its separate question
button opens the full handbook entry without affecting the chosen spells. Selected
tiles retain their accent state; choices over the current limit remain readable
and keep the handbook action available. Automatically granted archetype spells
use the same tile in a selected read-only state, including their icon and handbook
action. Race and class abilities whose shared item-choice contract points to
spells use this tile as well, so choices such as the High Elf Wizard cantrip do
not fall back to the generic radio-list presentation in either the full or the
compact creation wizard. The responsive grid is
capped at three tiles per row, then falls back to
two and one so longer spell names retain useful width. Every available option is
rendered directly in its circle section; the creation picker has no search or
client-side filtering. The catalogue request is narrowed server-side to the
selected class and circles zero and one, then follows every API page instead of
silently stopping at the 500-item catalogue boundary. Every non-zero known-spell
or cantrip allowance must be filled exactly before the Class step can advance;
the blocking hint reports the current and required counts. A prepared-spell tier
whose creation allowance is zero remains intentionally optional. Changing class
clears the previous class's spell picks so overlapping spell ids cannot satisfy
the new class accidentally.

Class starting equipment is resolved against handbook items before rendering.
Fixed grants and every concrete branch use item rows that can open the
full handbook card; “any weapon/tool/focus” clauses use the same row inside a
searchable dropdown and persist the selected item id. On the Class step, weapon
rows use a taller presentation with a 64×64 handbook icon; the name, primary
damage die, localized properties, count, price and weight form two readable
columns to its right. The left column pairs the name with damage below it; the
right column pairs the compact count/price/weight group with properties below it.
Every localized property is a separate hover target. When its suggest entry has
a description, hovering that property opens the shared tooltip with the property
name and its own description.
Armor rows on the same Class step use the same taller 64×64-icon layout. The
second line exposes the armor category and AC (or shield bonus); the trailing
Stealth disadvantage marker is rendered only when `stealth_disadvantage` is true.
Other item and tool rows reserve the same 64×64 icon geometry while keeping
their own metadata composition. Groups with exactly two alternatives use a two-column
desktop layout with a single vertical divider and a shield-check marker on the
selected branch; three or more alternatives are separated horizontally, and
the columns collapse to the same horizontal separators on mobile. The group
title continues into a fading rule rather than introducing another nested card.
Items in the active branch retain the shared row's hover-like accent state;
fixed grants use the same treatment because they are selected automatically.
Weapon rows show localized property names on the right. In class alternatives,
the row body selects its branch and a separate question-mark action opens the
handbook card without changing that selection; re-clicking an active branch
does not clear its concrete picker values.
Concrete item selectors remain visible before branch
selection; choosing an item activates that branch, while switching columns
clears the previous column's concrete picks. Pick-kind labels are carried by the
selector placeholder instead of occupying a separate title column. A class may instead enable
“Закупиться потом в магазине”. This disables both the class kit and background
possessions, rolls the PHB 2014 class-wealth formula and replaces the later
Equipment step with a searchable five-catalogue shop. Its cart compares all
prices in copper, persists the individual dice and purchases in the draft, and
places unspent gp/sp/cp into the created character's wallet.
Every granted or purchased owned-item reference carries canonical
`{item_id,count,params}` data through the draft and creation assembler. Concrete
parameters are part of the stack identity: equal rope references of the same
length merge, while different lengths remain separate. Built-in packs grant
50-foot hemp rope and the sailor background grants 50-foot silk rope through
`params.length_ft`; the shared handbook cards themselves have no fixed length.

The background step also works with handbook item references (type 11), not
suggest values. Its catalogue is an exact two-column desktop grid that collapses
to one column at 700px and below. Every card uses only `coverImageUrl`, followed
by the background name, its short handbook description and granted skills; a
missing cover produces a monogram instead of stretching `iconImageUrl`. Selection
uses the shared `IllustratedChoiceStage`: the chosen card expands into a
full-width horizontal row, the other backgrounds leave the catalogue, and a
back action restores the two-column list without changing the content scroll.
The existing skill, language and feature summary appears below the expanded
card. Starting money uses the shared character-sheet money face inside a
dedicated accent tile: currency name, color and SVG come from suggest type 17,
with a larger amount and coin icon instead of a compact text fact. Every granted
tool and possession is stored on the background as a
canonical handbook item id and rendered through `ItemReferenceRow`; activating
the row opens `ItemViewModal`. Concrete weapons therefore keep their combat
data and use the same roomy 64px-icon weapon row everywhere in the wizard,
including backgrounds and the starting shop. Category choices such as “one
gaming set” or “one musical instrument” are stored as data-driven
`item_choices`. The Background step renders every active choice with the shared
searchable equipment selector and cannot advance until the choice is complete.
The selected handbook item replaces the generic tool row. A choice is shown
exactly once and carries an explicit «Владение», «Предмет» or «Владение +
предмет» badge. Where the background grants a tool proficiency, the character
stores the concrete name (for example, `Кости`) instead of the generic category
(`Игровой набор`). If that option also grants a physical item, it is assembled
as a type-14 entry in the ordinary inventory; ownership and proficiency never
duplicate one another in the UI. Equipment-only choices are omitted when class wealth replaces
starting equipment.

Class equipment, background grants and the starting shop use the same roomy
`ItemReferenceRow` geometry. Long names wrap instead of truncating, vertical
padding stays close to the 64px icon, and the narrow right rail stacks the
handbook-details action, cost and weight from top to bottom. Item categories
change only their inner facts: weapons show damage and properties, armor shows
its AC rules, while ordinary gear keeps its own metadata.

The PHB 2014 audit identifies mechanical item/tool choices for nine base
backgrounds: Acolyte (holy symbol and devotional text), Charlatan (con prop),
Criminal and Noble (gaming set), Entertainer (musical instrument), Folk Hero
and Guild Artisan (artisan's tools), Outlander (musical instrument), and Soldier
(gaming-set proficiency plus dice/cards equipment). All other base-background
item and tool grants are fixed. The background equipment area separates weapons and other possessions into
independent grids, so a roomy weapon row never stretches an adjacent compact
item. Each grid uses two desktop columns and one mobile column. In starting-shop
mode the equipment rows and money row are
replaced by an explicit note that class wealth owns them. Built-in background covers live in system
`storage_image` rows assigned through the generic `item.cover_image_id` relation.

Key rules:

- race/class/subrace/subclass are handbook item references;
- all binding fields are arrays of item ids;
- content publication scope is carried through every catalogue query;
- choices granted by a race or class are completed on that source step;
- proficiency-bound union choices are restricted to proficiencies already
  selected on the character; Rogue Expertise can therefore choose either a
  proficient skill or thieves' tools during creation;
- class and background starting equipment use handbook ids; the background
  schema stores parameterized `tool_items`, `equipment_items` and
  `starting_coins` directly, while `item_choices` describes concrete selectable
  item ids and the generic grants they replace;
- the starting-shop path is mutually exclusive with class/background equipment,
  and its remaining class wealth is the only starting wallet amount;
- handbook weapons added by the class, background or equipment step are written
  to the dedicated weapon block; other additions use the canonical sectioned
  inventory model;
- starting armor and shields are written to `items.equipped` and initialize the
  sheet's structured AC rule, including a medium-armor Dexterity cap;
- descriptions are edited/rendered through the shared rich-description pair;
- feat and item selection uses the handbook `ItemPickerModal`;
- the Personality step's dice action uses the shared race-aware name generator,
  preferring the selected subrace and avoiding an unchanged consecutive result;
- the Personality step uses the same fixed 3×3 D&D alignment enum as the sheet,
  with a distinct icon above each compact caption and a checkmark on the selected value;
- creation, advancement and the sheet resolve the active spellcasting profile
  at the class level. A subclass with later spellcasting leaves the class
  profile active until that level. All three use the same school allowance.
  Creation reads first-level progression, falling back to explicit counts.
  The class owns the tab, including when it exists only to link a direct
  class or domain grant. Future grants stay out of the first-level sheet.
  Cantrips and known spells start unprepared. Leveled prepared spells and
  2014 spellbook selections start prepared. The 2024 spellbook starts with
  the selected entries unprepared. Class grants remain separate from picks.
- every spell selected in the creation wizard is written directly into its
  class tab; old sheets are migrated once on the server and are not repaired by
  runtime heuristics;
- spell-slot progression is read from `caster_progression` on class/subclass
  handbook data rather than inferred from English or localized names;
- fixed racial, class-feature and feat `granted_spells` are added even for a
  non-caster, remain read-only, retain their source and use their configured
  per-spell casting ability and cast level instead of guessing them from the
  class-wide spellcasting settings;
- one-time racial grants live directly on race/subrace data: `lang_choice`,
  `skill_choice`, fixed `skill_prof`, and weapon/tool proficiencies. Textual
  ability cards represent ongoing rules only and are not duplicated on the
  finished sheet;
- resets and incomplete-create decisions use shared `ConfirmDialog`;
- the draft persists in `localStorage` and is cleared after successful create.

Handbook item pickers opened from the character sheet reuse the full collection
controls. Their teleported schema-filter and content-source popovers inherit a
layer just above the picker modal, rather than the global page-popover default,
so both menus remain visible and interactive over fullscreen item search.

Race and class rows include visual artwork; the class result block records the
resolved class choices below the controls. Handbook equipment rows can open
their full item card. Skill choices use description tooltips; spell tiles show
the school label and their detail action uses a question-mark help icon.
Character name belongs to the Personality step;
age/height/weight fields show race-aware recommendations and the larger
background fields keep enough vertical room for prose. Pressing an unavailable
Next action scrolls to and pulses the first incomplete field.
Subclass UI is present during creation only for classes that actually choose a
subclass at level 1. Later-level archetypes are deliberately not announced or
previewed in the creation wizard; they appear in the level-up flow when needed.

На шаге характеристик смена способа очищает распределение, сохраняя выпавшие
кубики. В Compose [общие правила](../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/creation/CreationScores.kt)
используют бюджет 27 очков, базовые значения от 8 до 15 и отдельную цену
повышения. Переходы с 13 на 14 и с 14 на 15 стоят по два очка. Прибавки расы,
черт и предыстории на бюджет не влияют. Быстрая сборка назначает стандартный
набор по приоритетам класса.

Первые шесть бросков 4к6 выполняются без подтверждения, повторный бросок
требует согласия. В каждом результате отбрасывается ровно один младший кубик.
Новые серии сортируются по убыванию суммы трёх оставшихся. Общая анимация
бросков не меняет результат. При восстановлении сохраняются исходный порядок
серий и привязка по позиции, в том числе для равных сумм. Прежние черновики
без отдельных граней показывают только сохранённые суммы.

«Не назначено» освобождает число. Для пустой характеристики предлагаются
свободные позиции. Для заполненной дополнительно доступен явный обмен с другой
характеристикой. Карточка показывает итог, модификатор, базу, прибавки и
отметку ключевой характеристики. Из словаря 16 берутся изображение или SVG и
цвет. На узком экране карточки выстраиваются в одну колонку.

Vue uses `buildCharacterData`. Compose uses [assembleCharacter](../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/creation/CharacterAssembler.kt). Both produce current D&D data:
`classes` (without `class/subclass` mirrors), object stats, object speed,
`hp.hitDice`, object spells, weapon entries, sectioned inventory and object
money. Creation does not emit historical variants for older readers.

## Navigation and destructive actions

List ↔ sheet uses router navigation. Clone calls
`POST /api/char/{uuid}/clone`; delete calls `DELETE /api/char/{uuid}` after a
shared confirmation dialog. Feature code must not use browser confirm/prompt or
implement a second card-to-sheet data resolver.

Первая загрузка списка и выбора персонажа при вступлении использует общий LoadingState. Ошибка списка останавливает ожидание и предлагает повтор; она не отображается как пустой список.
Общий контракт: [состояния загрузки](../loading-states.md).

Draft persistence uses `usePersistedDraft`: changes are coalesced for 300ms (maximum 1000ms), with a final flush on pagehide, visibility hidden and scope disposal. Clearing after successful creation cancels the pending write so the deleted draft is not restored. `useDndCreateCatalog` owns catalog loading/source changes; `useDndCreateSpells` owns selected and granted spells. The wizard remains the public coordinator.

## Создание D&D 2024

В мастере доступны 2014 и 2024. Профиль 2024 получает ASI и Origin feat из
предыстории; вид не добавляет прежние расовые ASI. Поддерживаются варианты видов,
дополнительная Origin feat человека, выборы черт и стартовые воззвания колдуна.
Предыстория предлагает свой комплект или 50 зм независимо от класса. Класс
предлагает комплект или магазин с фиксированной суммой из записи класса. В магазине можно выбрать дополнительный режим броска по формуле класса из 2014. Волшебник выбирает начальную
книгу, затем отмечает подготовленные заклинания в листе. Книги и редакция
ограничивают все новые выборы. [Точный объём поддержки](rules-editions.md).

Прибавки расы 2014 и предыстории 2024 используют общий `AbilityBonusPicker`.
Предыстория предлагает режимы +2/+1 и +1/+1/+1 только среди разрешённых
характеристик. Занятые характеристики и исчерпанные варианты недоступны сразу;
повторное нажатие снимает выбор. Смена режима сбрасывает распределение, а
сохранённый черновик восстанавливает соответствующий режим. Этот же компонент
используется при повышении уровня с учётом текущих значений и максимума 20.

Черта происхождения показана стандартной строкой справочника с иконкой,
названием, категорией и требованиями. Нажатие или Enter открывает `ItemViewModal`;
настройка выборов остаётся отдельным действием. Если предыстория разрешает выбор
черты, используется стандартный picker с закреплённым фильтром `category=origin`.

The technical type “subrace” also represents 2024 lineages/ancestries. The UI
uses “Происхождение”; Goliath choices describe a goliath of Cloud, Fire, Frost,
Hill, Stone or Storm giant ancestry, not a playable giant. Each has its own
benefit and preserves the proficiency-bonus/long-rest usage rule. Gnome
spellcasting choices belong to the selected Forest/Rock lineage only.

Tiefling heritage uses three type-16 children, independently of the two size
options. Each child owns its lore, resistance and spells. `RaceSpellList` shows
real spell tiles with character acquisition levels and opens the handbook modal.
The links come from `granted_spells`, the same records used to grant spells on
creation and level-up. The shared casting choice belongs to Otherworldly Presence.
Acquisition levels appear in the left column («С n-го уровня») on desktop and
mobile. The base-race spell list is omitted; those links remain in the ability
reference modal. The three tiefling magic features have `choice_only`: the wizard
shows their expanded spell list once, while creation still grants the feature
and its level-appropriate spells to the character sheet.

`choice_only` abilities retain their rule/selection source and saved character
references, but creation and level-up do not repeat their feature tile beside
selection controls. Audited cases: Human 2024 Skillful/Versatile, Elf 2024 Keen
Senses, Dragonborn 2024 ancestry, and High Elf 2014 wizard cantrip. Their existing
skill/feat/ancestry/spell choices remain required. The human 2024 feat picker
starts with removable `category: ["origin"]`; eligibility still rejects other
categories even after that default filter is cleared. Human 2014 has no category
filter. No permanent racial choices at later levels were found in this audit;
Aasimar celestial forms are chosen on use, and level-gated spells use grants.

Dragonborn 2024 ancestry cards use the existing suggest-12 damage glyph and
color, including while selected. A variant carries `damage_type` for presentation
and `defenses` for the creation grant. Only the selected variant contributes to
`values.defenses`; it is visible/editable in the sheet defense block immediately.
The separate resistance ability is retired from new choices; its ID remains
resolvable for existing characters. No resistance is added before ancestry selection.

## Создание RED

Системный визард, формат документа и команды описаны в [контракте RED](cyberpunk-red.md).


## Связанные страницы

[Оглавление wiki](../README.md)
