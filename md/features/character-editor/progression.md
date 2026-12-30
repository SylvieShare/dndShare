# Создание, уровень и отдых

Идентичность, мультиклассирование, создание документа, повышение уровня и восстановление ресурсов.

При расчёте условий классов и прироста хитов в Go передаются постоянные характеристики, включая [значения из старых модификаторов](data.md#характеристики-dd-прежнего-формата). Временные состояния в эту базу не входят.

← [Лист персонажа: устройство и интерфейс](../character-editor.md)

## Максимум хитов при повышении и отдыхе

[Расчёт повышения](../../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/LevelAdvancement.kt) сначала применяет новый уровень класса, выдачу и замену способностей. Предпросмотр получает итоговый максимум из того же расчёта, который формирует пакет записи. В историю базы попадает только подтверждённая прибавка. Текущие хиты увеличиваются на эту прибавку в пределах нового максимума. Временные хиты сохраняются.

До подтверждения повышение уровня остаётся в форме. При пересоздании окна Android сохраняются режим, опыт, класс, подкласс, выборы, ручная прибавка или результат броска. [Форма](../../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/characters/LevelUp.kt) восстанавливается только для того же владельца, персонажа, редакции и версии листа. Предпросмотр и пакет записи рассчитываются заново. Отмена очищает ввод. Закрытие страницы браузера и выход из аккаунта не гарантируют сохранение незавершённого повышения.

Повышение уровня записывается одной правкой. Сохранение после обрыва связи повторяет запрос с прежним идентификатором. Отмена и повтор восстанавливают классы, хиты, заряды и магию вместе. Если другое устройство изменило те же хиты, проверьте обе версии перед разрешением конфликта. Проверка через API описана в [профиле compose-db](../../testing.md#веб-сборка-compose-с-настоящим-api).

Например, у персонажа 4-го уровня с базой 29 и способностью +2 за уровень есть 37 из 37 хитов. При ручной прибавке 9 база становится 38. Способность даёт 10 к максимуму на 5-м уровне. Итог составляет 46 из 48. Проверка в браузере — `node scripts/smoke.mjs --dev --signed-in --level-up --level-health` из каталога compose.

Минимум 0 применяется после суммирования базы, ручных поправок и активных бонусов. При базе 10, штрафе −15 и способности +8 максимум равен 3. Окно отдыха использует итог ядра Go. При коротком отдыхе кость хитов не уменьшает текущее здоровье, даже если максимум уже снизился. При фактическом переходе с нуля к положительным хитам сбрасываются обе шкалы спасбросков от смерти. Нулевое лечение и временные хиты их сохраняют.

## Стартовый комплект класса в Compose

Мастер подбирает вещи из общего справочника текущей редакции с учётом выбранных книг.
Для прямых ссылок и поиска по имени доступны публичные видимые записи типов 1, 2, 12, 13, 14 и 19.
Среди одноимённых записей выше приоритет у товара стартового магазина, затем у доспеха,
затем у записи с иллюстрацией или SVG. При равенстве берётся меньший идентификатор.
Можно найти вариант по русскому или английскому названию и открыть описание до выбора.

В редакции 2024 отсутствие обязательного предмета в постоянной части или выбранной
ветке блокирует завершение полного листа. Доступную альтернативу с золотом можно выбрать отдельно.
В неполный лист недоступная ссылка не попадает. Восстановленный выбор проверяется
по вариантам текущего комплекта. При переносе из Vue поддерживаются идентификатор и название.

## Владения и снаряжение предыстории

В Compose мастер, проверка выбора и сборка листа используют один набор выдач предыстории.
Список `tool_items` иллюстрирует владения. В инвентарь попадают строки `equipment_items`.
Если один выбор даёт и владение, и предмет, он применяется отдельно к каждому списку.
Замена сохраняет позицию первой подходящей строки и параметры прочих экземпляров.
Сохранённый выбор должен входить в доступные варианты текущей редакции и книг.

В редакции 2014 покупка за стартовое золото класса заменяет вещи и монеты предыстории.
В редакции 2024 выбор между комплектом предыстории и золотом независим от покупок класса.
Недоступный обязательный предмет блокирует завершение с комплектом. Владения инструментами
сохраняются в обоих режимах. Кошелёк показывает все положительные суммы пяти валют.

## Черты в мастере Compose

Редакция 2024 учитывает фиксированную черту предыстории в пределах доступных книг.
Если она исключена, мастер предлагает изменить книги или предысторию.
Сохранённый выбор из другой предыстории не подменяет ссылку. Языки, полученные через
зависимый эффект черты, вычисляются из её действующего выбора и исчезают при снятии
источника. Владения, записанные независимо от черты, сохраняются.
Правила [дарованных заклинаний](magic.md#заклинания-на-листе) действуют и при создании.

## Идентичность и мультиклассирование

`DndCharIdentity.vue` edits name and race/subrace in the «Персонаж» modal.
Classes are read-only `ObjectListItem` rows with handbook icons, subclass names
and each class's effective level. «Редактировать классы» opens the shared
`DndClassesEditorModal`, also available from the level block through
«Изменить уровни вручную». The manual editor shows a warning recommending the
regular level-up flow: manually changing classes does not replay progression
or adjust previously granted abilities, HP and spells.

Regular level-up uses the shared `AbilityBonusPicker`, also used by racial
bonuses in 2014 creation and background bonuses in 2024. Its ability buttons
show the current and selected resulting scores, disable bonuses exceeding 20
before selection, and prevent choosing more abilities than the ASI mode permits.
The existing choice between +2, +1/+1 and a feat remains unchanged.

Прибавка характеристики от черты ограничивается её категорией: обычные черты
увеличивают значение максимум до 20, эпические дары (`epic_boon`) — до 30.
В Compose мастер создания, повышение уровня и правка черты на листе используют
общий расчёт `featAbilityBonuses`. Фиксированные прибавки, выбор характеристики
и бонусы выбранных вариантов применяются последовательно с проверкой предела.
Источник каждой строки связан с конкретным экземпляром черты. В Vue предел определяет
`featAbilityScoreLimit`. Уже имеющееся
значение выше предела обычной черты не уменьшается; недопустимая прибавка равна
нулю. Получение дара не пересчитывает ранее сохранённые повышения задним числом.

The editor keeps a separate draft of classes, subclasses and levels. It allows
replacing, adding and deleting class rows, clearing a subclass, and changing the
level of any class, including a single class. Changing a class clears its former
subclass. At least one selected class is required; duplicates, invalid levels
and a total above 20 block saving. Catalogue load failures keep the draft and
offer retry. Stored references outside the current catalogue scope are preserved.
«Сохранить» applies `classes` and their summed `lvl.level` together through the
sheet's normal save flow, preserving XP. «Отменить», Escape and closing discard
this draft. Saving this separate editor from «Персонаж» applies classes immediately;
the identity form's own save/cancel controls affect only name and race/subrace.

Classes use only `values.classes`; each row carries a subclass and level.
`classEntriesOf` reads this list, `classesLabel` renders it. For an existing single
class, `lvl.level` controls the effective level; manual saving synchronizes both
values, including when multiclass is reduced to one class.
Списки происхождения больше не выводят варианты из базовых каталогов: расы
загружаются из типа 8, подрасы — из типа 16 с фильтром `data.race`; классы — из
типа 9, подклассы — из типа 17 с фильтром `data.class`. Тот же контракт
используют generic-блоки `InputItem` и окно повышения уровня.

Clicking the editable portrait opens actions for upload, crop, clear and a
separate character-icon upload. An icon is uploaded directly without the crop
workspace; its original file is limited to 5 MiB and dimensions must not exceed
256×256. Browser-readable formats (including JPEG/PNG) are converted to WebP
through the shared `imageUpload` pipeline before sending; existing WebP is not
re-encoded. The portrait's original limit remains 8 MiB; the crop editor uses the
same WebP encoder (quality 0.9, transparency retained). The creation wizard uses
this pipeline too and bounds its cropped icon to 256×256. It is stored outside
character JSON, while the portrait keeps its existing crop flow and sheet aspect.
The desktop summary prefers that icon and falls back to the portrait; the full
portrait block is rendered in the **Личность** tab.
Character cards and session participants prefer the icon and fall back to the
portrait when it is absent. Drag-and-drop for the portrait enters the same crop
flow instead of bypassing it. Portrait action popovers use a layer above the
fullscreen session sheet. After every owner edit, the browser keeps the
three latest character-data snapshots in per-character local storage. Storage
failures do not interrupt editing or the normal debounced server save. The
sheet does not install a global `Ctrl+Z`/`Cmd+Z` handler; focused text editors
retain browser-native undo.

## Повышение уровня и отдых

`DndLevelUpModal` computes the target class, gained features, subclass choice,
HP gain, ASI/feat, proficiency changes and spell-slot differences. It emits one
map of canonical block updates. `hp.hitDice` pools equal die types and is the
only hit-dice representation.

Static proficiencies declared by a newly selected subclass are applied by the
same data contract as class proficiencies. An archetype such as Assassin
therefore grants its tool proficiencies during level-up without an
archetype-specific branch.
При добавлении класса фиксированные владения добавляются один раз. В Vue выбор
навыка и инструмента оставался напоминанием. В Compose окно повышения, предпросмотр
и запись используют один список вариантов. Навыки берутся из `skill_choice.from`,
музыкальные инструменты барда из `tool_prof_choice.from`. Владения, полученные
напрямую или через эффекты, помечаются как освоенные. Если уже освоены все
варианты полного списка, выбирать повторно не нужно. Если часть справочника
не загрузилась и выбрать нечего, мастер предлагает обновить данные.

Подкласс выбирается после достижения указанного уровня класса. Уже назначенный
подкласс нельзя подменить через форму повышения. Выданные ранее способности
сохраняют потраченные заряды. Начальный максимум новых ресурсов берётся
из характеристик и уровней после повышения, включая прибавку выбранной черты.
При подмене или исчезновении варианта набора повышение не записывается.

`lib/levelUp.js`, `lib/hitDice.js`, `lib/rest.js` and
`lib/characterResources.js` are pure and unit-tested.
Spellcasting ability and slot contribution are explicit handbook data
(`spellcasting.ability` and `caster_progression`). Full, half, third and pact
casters are never inferred from a localized name or catalogue id. A subclass
spellcasting ability takes precedence over the base class when the spell block
is created. `characterResources.js` defines the resource-source
contract (`itemIds`, `collect`, `setAvailable`, `restore`). Manual resources and
race/class/feat ability counters implement the same contract; another domain,
such as charged magic items, can join the aggregate by registering another
source adapter without changing the resources or rest blocks. Contributed rows
are visible and usable in the shared resources tile, but read-only in its
editor because their title, maximum and rest rules belong to the source item.
Every read-only editor row uses the stable label `Источник: способности`;
the resource title already carries the exact handbook item name.
Ability rules can derive the maximum from a live ability modifier, a class-level
multiplier or `scaling[].uses`; `use_resources` contributes several independent
rows. Level-gated short-rest recovery and partial recovery use the same source
contract, so the rest action has no class- or feature-specific branches.
Each ability resource owns `resource_color`; nested counters may override it.
Unconfigured custom abilities receive a stable color derived from their item id,
so resources from one domain do not collapse into a single class/race/feat color.
Short/long rest uses this same aggregate contract to update current spell slots,
all matching resources, ability counters and hit-dice pools without scalar
mirrors. Long rest also restores resources marked for short-rest recovery.
Completing either rest publishes one `rest_completed` session event with its
kind and recovery summary when the sheet has an attached session context. Hit-die
rolls remain normal `dice_roll` events; opening or cancelling a rest does not
write history.

The experience editor always shows its level-up action. With enough XP it is
accented and opens the normal level-up flow immediately. With insufficient XP it
is muted but clickable: `ConfirmDialog` shows the exact shortfall and target XP
and offers to continue. The confirmed XP top-up stays in the level-up draft;
applying the level-up saves XP and progression together, and cancelling either
dialog changes neither. XP above the required threshold is preserved. At level
20 the action remains visible as the disabled «Максимальный уровень» button.
The total level has no direct numeric input;
manual changes go through the shared class editor and its progression warning.

The level-up dialog is 960 px wide on desktop (twice the standard dialog),
with HP and automatic gains in a side column and abilities, subclass, ASI and
spell choices in the main column. Narrow screens stack these sections. The
footer stays visible with the final apply action. Granted abilities and spells
use `LevelUpItemRow` with the handbook's list renderer and open their full
handbook descriptions. HP uses the shared `MorphTile`, `MultiToggle`, number
field and `SystemDie`: fixed average, an actual roll or a manual final gain
including Constitution. The selected roll mode requires a completed roll;
manual mode does not add Constitution a second time. The minimum gain is 1 HP.
Spell slot gains apply with level-up, without a checkbox. `ClassLevelGains`
shows positive class progression deltas with `SpellSlotSphere` and an explicit
+1 for a single slot. The same deltas are added to saved totals; they are never
computed against the character's current stock. Pact Magic circle changes show
an upgrade: remove up to the previous class count from the old short-rest circle,
then grant that count at the new circle. Spent slots transfer first; excess slots
and their remaining usage stay on the old circle. Existing slots at the new
circle and all long-rest slots are preserved. If the old class slots were manually
reduced or removed, the new circle still receives the class count, with usage
transferred only from slots that existed. Any count increase is added separately.
Starting character creation still grants the selected class's initial slots.

Class spell selection separates new cantrips, new leveled spells and the
existing list. Each addition group spans the main column and contains its
selected/available counter, remaining choices, selected handbook rows and add
action. Groups with no available additions are hidden; completing a group keeps
its selected rows visible for review and cancellation. Cantrips and leveled
spells stay in their own groups instead of a separate combined list below.
The budget fills the handbook's known-spell limit after accounting for
existing class spells and external grants marked `counts_as_known`. An already
overfilled list is preserved and has no new choices. When the handbook lacks a
progression, the UI explicitly says that the count is unspecified; level-one
counts are not treated as limits at later levels. The seeded 2014 Bard has the
complete 1–20 known-spell progression (migration 104), so a complete level-one
list receives one new leveled spell and no cantrips at level two.

For known-spell classes, one existing leveled spell may optionally be replaced
when gaining another level in that casting class. Replacement does not consume
an addition; cantrips do not use this replacement action. The old spell stays
until a replacement is selected, and the replacement can be changed or undone.
New choices can be cancelled independently. A spellbook only gains new entries
according to `level_up_choices` and retains old entries and their preparation;
new book entries start unprepared. Prepared classes can
update multiple spells. Pickers keep the class list, circle, school-exception
and duplicate constraints. Cancelling a picker changes nothing. Loading errors
block applying the draft and offer retry, preventing a failed catalogue request
from clearing the existing spell list. New spells may be chosen later in the
sheet; unfilled addition counters do not block level-up.

## Создание документа

The dedicated D&D wizard and compact session creation both call the pure engine
under `settings/dnd/creation`. `blankValues`, grants, progression, equipment and
`buildCharacterData` are the only producers of new D&D documents. Catalogue
weapons added during creation are emitted into `values.weapon`; potions and
physical tools remain type-10/type-14 entries in inventory together with the
other catalogue additions and text-only starting-equipment rows. Background tool
proficiency is assembled independently into `values.proficiencies`. See
[character-list](../character-list.md) for the UI flow.
Class data may declare `tool_prof_choice {count,from}` with suggest type 5 IDs.
The PHB 2014 bard uses this contract to require three distinct concrete musical
instrument choices on the Class step; it no longer grants the broad
`Музыкальные инструменты` category. The selected suggest labels are written to
`values.proficiencies['Инструменты']` and survive wizard draft persistence.

## Меню отдыха и рассвета

Блок магии наблюдает за сохранёнными `slot_pools`: после отдыха он сразу
синхронизирует отображение и остатки для следующего броска без перезагрузки листа.
Короткий отдых восстанавливает пул `short_rest`, длинный — оба пула.

Одна кнопка «Отдых» открывает короткий отдых, длинный отдых и рассвет.
Иконка луны и подпись стоят в одной строке с выравниванием по вертикальному
центру, без стрелки раскрытия.
В режиме «По одной» каждый бросок сразу списывает кость и применяет лечение. [Промежуточный итог](../../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/ShortRest.kt) хранится в листе вместе с изменением здоровья. Закрытие окна сохраняет потраченные кости. Ячейки и ресурсы восстанавливаются только при завершении. Повторное открытие показывает последний бросок и сумму лечения. Если начать длинный отдых, его подтверждение очищает промежуточный итог. Рассвет его не меняет.

В режиме «Несколько» игрок указывает верхний предел расхода костей каждого вида. При подтверждении [план отдыха](../../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/RestPlan.kt) бросает их в порядке групп на листе. При полных хитах кости недоступны, но восстановить ресурсы можно. Нулевое лечение тратит кость. Как только достигнут максимум, следующие кости остаются у персонажа. В результатах видны бросок и фактический прирост, в хронике учитываются только потраченные кости. Подтверждение сохраняет один пакет с итогами обеих частей отдыха. Повторная доставка не перебрасывает кости.

При длинном отдыхе [ядро Go](../../../internal/sheetrules/recovery.go) задаёт лимит по редакции. В 2014 возвращается до половины общего запаса с округлением вниз, минимум одна из потраченных костей. В 2024 возвращаются все потраченные кости. Лимит распределяется по порядку групп на листе. Предпросмотр и результат показывают доступные кости до и после отдыха для каждой изменившейся группы.

Рассвет показывает израсходованные
ресурсы с настроенным `dawn_recovery`, включая магические предметы в рюкзаке и
без настройки. Подтверждение восстанавливает каждый экземпляр отдельно, бросает
нужную формулу, ограничивает результат максимумом и сохраняет один patch.
В окне остаются результаты (до → после и выпавшее число); повторное нажатие
в этом окне не бросает кости заново. Отмена до подтверждения ничего не меняет.
Хиты, кости хитов, ячейки заклинаний и ресурсы отдыха рассветом не затрагиваются.

## Связанные страницы

[Оглавление wiki](../../README.md) · [Лист персонажа: устройство и интерфейс](../character-editor.md) · [D&D 2014 и 2024](../rules-editions.md) · [Обучение листу персонажа и сессии](../tutorials.md)
