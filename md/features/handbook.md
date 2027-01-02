# Handbook

В Compose список оружия и карточка используют одну расшифровку урона. В списке показаны первая кость или фиксированное число, тип урона и свойства. На обложке видны основной и двуручный варианты, подходящие владения и свойства. Остальные атаки приведены под обложкой. При выборе из двух разделов можно сразу переключаться между ними.

В мастере D&D «Все источники» и пустой набор книг различаются. При выключенных источниках остаются личные материалы и записи без книги. В основных списках мастера, включая заклинания класса, доступны только записи текущей редакции и совместимые с ней. «Показывать прежние версии» расширяет выбор записей, которые предоставляет способность, и списки готового листа. Ограничения по книгам сохраняются. Мастер до применения показывает, какие зависимые выборы будут сняты. На готовом листе смена источников оставляет уже добавленные записи на месте.

В предыстории подпись выбора различает владение, физический предмет и оба результата. Если выданный предмет уже показан в поле выбора, он не повторяется в сводке. Независимые экземпляры и их параметры сохраняются. В редакции 2014 закупка за начальное богатство заменяет снаряжение и монеты предыстории. В редакции 2024 замена комплекта предыстории золотом не снимает владение инструментом.

## Содержание

- [Скрытие материалов](#скрытие-материалов)
- [Model](#model)
- [Publication scope](#publication-scope)
- [Current field contracts](#current-field-contracts)
- [UI](#ui)
- [Schemas](#schemas)
- [MCP](#mcp)
- [Версии 2014 и 2024](#версии-2014-и-2024)

## Скрытие материалов

Списки и поиск исключают items с `hidden=true` для всех читателей, включая
администраторов. Счётчики типов и систем учитывают только нескрытые базовые
записи; личные способности также учитывают записи текущего владельца.
Карточка по прямой ссылке остаётся доступна для чтения и редактирования с обычными
правами. После сохранения скрытая запись сразу исчезает из текущего списка.
Магус и Шаман временно скрыты до наполнения правил и фиксации источников.

Композиция форм всех коллекций и результаты их проверки описаны в
[редакторе справочников](catalogue-editor.md). Черты используют общий редактор
зависимостей способностей. Предыстории имеют собственную карточку с владениями,
снаряжением и выборами; все ссылки в ней показываются по названиям.

Frontend lives in `features/handbook`, item details/editors in
`features/items`, shared API in `shared/api/itemsApi.js`. Backend routes are in
`internal/web/items.go` and `suggests.go`; data access is in `internal/store`.

## Правила изменения данных

Для изменений данных итемов предпочитать MCP (`handbook_item_create/update` и
связанные инструменты). SQL-миграции содержат только структурный DDL.
Наполнение справочника, изменения
описаний и механик, переносы форматов JSON и любые добавления/изменения/удаления
записей выполняются отдельно через MCP или явно запускаемые операции с данными.
В startup-миграциях запрещены INSERT, UPDATE, DELETE, MERGE, TRUNCATE, COPY,
анонимные DO-блоки, вызовы процедур и создание таблиц/материализованных
представлений с наполнением данными. Определения runtime-функций и триггеров
являются DDL; их создание не должно запускать преобразование записей.

У эффектов список `application_sources` ведётся вручную в редакторе. При добавлении
или изменении применения нужно актуализировать этот список у эффекта.
Для эффекта, создаваемого заклинанием, используем тот же `icon_image_id` (либо
`icon_svg_id`), что у заклинания: общий ID, без копирования файла и без механизма
наследования. Эффект после завершения другого эффекта использует ту же иконку.

## Model

- `source` — game system.
- `source_version` — concrete rules edition.
- `content_source` — publication/book.
- `custom_item_source` — user-owned provenance for custom handbook content;
  it is not a game system or publication.
- `item_type` — item category and fields schema.
- `item` — handbook entity.
- `suggest_type/suggest` — dictionaries used by fields.

Происхождение персонажа разделено на четыре каталога: тип 8 «Расы», тип 16
«Подрасы» (`parentTypeId=8`), тип 9 «Классы» и тип 17 «Подклассы»
(`parentTypeId=9`). У подрасы `data.race` ссылается на item типа 8, у подкласса
`data.class` — на item типа 9. Обратные readonly-массивы
`race.data.subraces` и `class.data.subclasses` содержат ссылки на item типов 16
и 17. Родительская ссылка варианта обязательна. База нормализует эти поля через
`item.parentId` и транзакционные trigger,
поэтому обе стороны остаются согласованными при создании, переносе и удалении.
При чтении обратный массив собирается в visibility scope пользователя: публичная
базовая запись не хранит и не раскрывает id чужих личных вариантов.
Generic `item.parentId` остаётся внутренним ребром и для будущих вариантов, но
клиенты происхождения работают с явными полями схемы. Items may link to several publications via
`contentSourceIds`. A user item additionally has an explicit `customSourceId`;
the server assigns the owner's default «Мои материалы» source atomically on
creation. The schema allows more non-default personal sources later.

Built-in item types expose `iconImageId/iconImageUrl` from
`item_type.icon_image_id → storage_image`; these rows point to embedded static
collection emblems. Nullable `coverImageId/coverImageUrl` comes from the
independent `item_type.cover_image_id` relation and acts as the collection-wide
cover fallback when an item has no own cover. Every built-in type has this
relation populated in production; the nullable API shape remains technical
storage truth. Item types no longer expose an SVG format.

Item icons are metadata outside rules JSON. `item.svg` is the API projection of
`item.icon_svg_id → svg_storage.data`; raster icons use
`item.iconImageId/iconImageUrl` from `item.icon_image_id → storage_image/S3`.
The database allows at most one format. All item reads, including paged lists
and multi-type search, return the assigned projection.
Bestiary artwork follows the same contract: the import job downloads the
upstream file, writes it under the stable `bestiary/v1/<slug>` key in our S3 and
registers that key/URL in a system `storage_image` row. Imported artwork is
served through `cover_image_id`; the compact icon slot is reserved for explicit
portrait marks such as the shared kobold-family icon. External CDN URLs are
never served by the application and artwork is never stored in `item.data`.
The importer also resolves the upstream book code/name to `content_source` and
replaces the creature's `item_content_source` link on every import. Startup SQL defines structure only; catalogue corrections are explicit data operations.
Publication identity is the trimmed, uppercase code within one game system and
edition. Явная подготовка данных объединяет регистровые дубли, сохраняет ссылки и
normalizes the D&D 5e spell/bestiary catalogue to one Russian display name per
known code; `DMG` and `DMF5E` remain separate because they identify different
books. Repeated bestiary imports refresh the display name from upstream metadata.
The manual idempotent `cmd/bestiary-image-sync` migration copies only legacy
bestiary rows without an object key, so later runs are no-ops. If
an upstream file is already unavailable, its dead URL and item association are
removed and the item falls back to the type cover.

Existing items retain their saved source; startup does not backfill catalogue rows. Personal source
ids are never stored or read in `item.data`, and item/suggest id reads expose
only base rows plus the current user's own rows.

## Publication scope

Character settings store publication selection and whether content with the
edition status `legacy` is shown. Catalogue calls carry `sourceVersionId`,
selected `contentSourceIds` and `allowLegacy`. The word Legacy here describes a
rules-edition content status; it is unrelated to old application data/API.

`GET /api/sources` exposes only `versions[]`; `GET /api/content-sources`
evaluates publication availability from explicit item decisions for a target edition.
Глобальный multi-type поиск также передаёт `sourceVersionId`, поэтому исключает
записи без разрешающего решения для выбранной редакции.

## Current field contracts

- race/class features bind only with `race_ids`, `subrace_ids`, `class_ids`,
  `subclass_ids` arrays of handbook item ids; базовые ссылки относятся к типам
  8/9, а ссылки вариантов — к отдельным типам 16/17;
- race/class features and feats share `choices`: each row has a stable `key`,
  required `count` and an inline, suggest-dictionary, union-of-dictionaries or
  handbook-item source; the chosen values are stored on the character's owned
  ability entry. Dependent item choices can derive and lock a catalogue filter
  from an earlier choice;
- spells bind through `classes: [{id: classItemId}]`;
- feats use `description`, structured `prereq`, `choices`, repeatable/resource,
  spell-grant, passive and derived-effect metadata. The system catalogue
  contains all 42 Player's Handbook 2014 feats;
- `int_by_suggest` stores `{value,suggest_id}`;
- rich descriptions use their single schema key and render through the DnD
  `RichContent` adapter, which resolves dice/item/suggest inline nodes;
- parent/child identity uses item ids, not suggest ids.

Imports must supply current bindings and metadata; startup does not convert rows. A small
read adapter still accepts singular `choice` on externally imported item data,
but all editors and writes use `choices`; there are no admin migration jobs.

Описания черт — самостоятельная справка: все преимущества, требования,
действия, дистанции, ресурсы, условия и исключения сохраняются в `description`.
Краткие `passive_effects` служат памятками на листе и не заменяют полный текст.
Версии 2014/2024 сверяются отдельно. Наличие действия с условиями не означает
автоматического применения его числовых эффектов: реальные ограничения
перечисляются в `automationNote` по [контракту поддержки](item-automation.md).
Проверенные батчи публикуются отдельной операцией
`scripts/feat-review/apply.py`; она сверяет исходные поля, сохраняет посторонние
правки и проверяет чтением данные, источники и медиа после записи.
Границы первой сверки — [аудит черт](../reports/catalogue/feat-review-2026-11-15.md).

## UI

Веб и Android развивают [общий адаптивный дизайн](../frontend/responsive-design.md).
Обзор начинается с групп коллекций без суммарной статистики, пометки «только
чтение», кнопки «Все записи» и общего заголовка «Коллекции». Названия групп,
счётчики отдельных коллекций и словари сохраняются. Плитки компактные:
минимум 160 px/dp с увеличением высоты под текст; название 22, описание 12,
эмблема 96, число записей 32. Сетка выбирает 1/2/3 колонки по доступной ширине
контейнера на границах 600/1200; шапка и панель не отнимают место у текста плиток.


`ViewHandbook` loads item types and collections. Search/filter happens through
the item API before pagination. The publication filter has its own toolbar
button for every collection, is passed as `contentSourceIds`, and its selected
ids persist in browser local storage. List rows use the opaque `--surface`
level with distinct active and selected states.
Landing использует систему и редакцию из глобального игрового контекста и
обновляет коллекции при его изменении. Справа от заголовка на главной странице
справочника расположен общий переключатель системы и редакции из бокового меню.
Выбранная редакция передаётся в коллекцию как
`sourceVersionId`; прямые ссылки сохраняют указанную в URL редакцию.
`useHandbookTitle` формирует `document.title` из текущего состояния: «Справочник»,
название выбранной коллекции или название открытого предмета. Во всех трёх случаях
через точку добавляются система/редакция и версия, например
«Бестиарий · D&D 5e · 2014». На общей странице используется глобальный игровой
контекст; у коллекции и предмета — их система и редакция из `sourceVersionId`,
включая прямые ссылки на редакцию, отличную от глобального выбора.
Переходы назад/вперёд, переименование записи и смена глобальной редакции на общей
странице обновляют заголовок. Закрытие предмета возвращает название коллекции;
после перехода на другую страницу отложенная загрузка не меняет её title.
Типы 1–14 и 16–17 показывают собственную прозрачную растровую эмблему
на landing и во вкладках picker. Эмблема абстрактно обобщает
визуальный язык item этой коллекции. Если у item нет ни собственной картинки,
ни SVG, та же эмблема становится последним fallback в строке списка, глобальном
поиске и picker; detail-шапка независимо использует item- или type-level cover.
Если у итема есть основная 3D-модель, слева от источника появляется переключатель
«3D»: он заменяет обложку интерактивной моделью с вращением и масштабом.
Область просмотра занимает всю высоту обложки; под фигуркой показывается
отдельная подставка из зарегистрированных ресурсов.
Сведения о наличии модели приходят вместе с item; файл загружается по нажатию.
Повторное нажатие возвращает обложку. Подробности — [просмотр моделей](item-models.md#просмотр-в-справочнике).
Эффекты типа 15 используют предметные визуалы и нейтральный fallback коллекции.
«Вещи» (2) и «Магические предметы» (19) используют прозрачный куб со знаком
вопроса, согласованный с их общей обложкой-заглушкой. Эта же иконка видна
у упрощённо созданных предметов в соответствующем блоке листа персонажа.
Специализированная динамическая колба зелья сохраняет приоритет в своей строке.
На landing коллекции собраны по три карточки в строке на широком экране, по две
на среднем и по одной на узком. Текстовая часть карточки резервирует место под
эмблему, поэтому название, описание и список подразделов никогда не заходят
под изображение. Большинство самостоятельных каталогов
собраны в группу «Основные разделы». Встроенные типы 3, 4, 7 и 18 вынесены в
навигационную категорию «Способности и черты»: она не меняет модель данных,
расовые и классовые способности по-прежнему связываются с владельцами через
`race_ids`/`subrace_ids` и `class_ids`/`subclass_ids`, а черты остаются
независимым выбираемым контентом. `parentTypeId` для этой категории не
используется, потому что он означает рекурсивное включение каталога в picker.
В коллекции расовых способностей доступны отдельные фильтры по расе типа 8 и
подрасе типа 16, в коллекции классовых — по классу типа 9 и подклассу типа 17.
Сами каталоги вариантов фильтруются по явным item-полям `race` и `class`.
Каталоги подрас (16) и подклассов (17) скрыты из разделов landing и его
счётчиков для обеих редакций. Их записи, прямые ссылки, карточки внутри
родительской расы/класса и выбор в визарде остаются доступны. Остальные
родительские группы строятся из `parentTypeId`.
Schema filter groups without available
options are not shown. Варианты item-фильтров (в том числе классы заклинаний)
загружаются в редакции текущей коллекции или picker, с его разрешением `allowLegacy`.
При смене редакции прежние варианты сразу убираются, а запоздалый ответ не может
подменить новый список. Фильтр книг ограничивает искомые записи, но не справочник
вариантов: класс из PHB остаётся доступен при поиске заклинаний из другой книги.
Одинаковые названия разных записей не объединяются: фильтрация использует их ID.
`ItemEditModal` is schema-driven and uses shared form primitives; its
create title uses the current item type name. The spell form also accepts a
transparent PNG/WebP icon on create or edit; upload is committed after the item
has an id. `components/ItemPickerModal.vue`
is the standard server-backed picker used by the character wizard/editor;
`components/ItemViewModal.vue` is the standard detail window. Both belong to
the handbook feature because they compose handbook API, stores and renderers.
When a type 3, 4, 7 or 18 item declares actionable `choices`, every character-sheet
picker completes those choices before attaching the item. The same dialog is
used for abilities and feats; malformed empty choice rows do not block adding.
The picker reuses `HandbookCollectionBar` and `HandbookItemList`, so it exposes
the same nested schema filters, publication filter and nested grouping controls
as the full collection page. Grouped picker results also load every server page
before client-side grouping.
В Compose коллекция и окно выбора используют общую панель поиска с двумя
закреплёнными меню. «Фильтры» меняет поля и группировку, «Источники» меняет
книги. Выбор в каждом меню применяется отдельно. Отмена сохраняет исходный
выбор, а сброс затрагивает только открытое меню. На узком экране у меню
остаются иконки с доступными названиями, чтобы в строке было место для поиска.
On phones the picker keeps the result list as its own vertical scroll container,
so list swipes are handled before the surrounding dismissible sheet gesture.
На ширине до 760 px показывается либо список, либо открытая карточка: режима
со списком сверху и карточкой снизу нет. Рабочая область занимает всю доступную
ширину, карточка не имеет внешнего отступа, рамки и скругления оболочки.
Высота рабочей области ограничена доступной высотой viewport; список и карточка
прокручиваются внутри своих областей, поиск и фильтры закреплены над списком.
Во всех форматах заголовок имеет вид «Справочник · [иконка] Коллекция».
Ссылка «Справочник» возвращает к обзору. На телефоне и среднем планшете он
находится в общей шапке, на широком окне — в той же общей шапке. Она присутствует и в обзоре;
типографика «Справочник» не меняется при открытии коллекции. Содержимое шапки
имеет ту же центрированную ширину и отступы, что обзор или рабочая область. Отдельного
заголовка коллекции, даты обновления и общего количества над списком нет;
счётчики плиток обзора и групп сохраняются. Веб сохраняет действие добавления
для авторизованных пользователей; Android остаётся только для чтения.
Переход обзор ↔ коллекция использует направленное смещение и затухание;
уходящая страница не принимает ввод. При reduced motion движение отключается.
На телефоне открытая карточка скрывает список, а кнопка «Назад» в общей шапке
возвращает к нему. На среднем и широком окне список и карточка находятся рядом.
Намеренный свайп вправо на телефоне также возвращает в список.
Вертикальная прокрутка и жесты на интерактивных элементах
остаются доступны.
The outer handbook and centered page wrappers stay transparent so the shared
application background remains visible around the opaque navigation,
list and detail surfaces. Handbook workspaces fill the available viewport below
the mobile application header; on desktop they extend to the bottom because the
application header is replaced by the sidebar.

Collection search is explicitly labelled as handbook search. Grouping controls
live immediately above the result list, not beside the search field. Enabling a
group loads every server page before grouping so no item disappears at a page
boundary; every group starts collapsed. Missing environment values use the
explicit `Среда не указана` group. Bestiary filters include creature type,
size, alignment and environment; spells can be filtered by class item id.
Creature UI calls CR `Уровень опасности`, explains it for new players and uses
semantic icons for AC, HP, proficiency and each movement type.

Details are specialized by type where useful (weapon, spell, enemy, potion,
feat, armor, transport, race, subrace, class and subclass), otherwise the generic field renderer is used.
В Compose на обложке заклинания В/С/М открывают то же меню, что и на листе.
Тип времени сотворения определяет цвет и значок. Явная цена материала
выделена рядом с названием, а условие реакции доступно в описании.
Записи происхождения получают отдельную информативную строку списка, cover-summary
с ключевой механикой и секции описания, владений, заклинательства и снаряжения.
В строках базовых классов и рас нет отдельной колонки кости хитов/бонуса
характеристик и счётчика подклассов/подрас; эти данные остаются в подробной карточке.
Связанные раса/подрасы и класс/подклассы показаны кликабельными карточками и
открываются в стандартном окне справочника. Параметры из cover-summary не
дублируются в секции характеристик; без обложки секция сохраняет полный набор.
Класс и подкласс показывают шкалу уровней 1–20: новые связанные способности,
их `scaling`/`display_scaling`, отложенные `choices`, ASI, выбор подкласса,
классовые ресурсы, дарованные заклинания и прирост хитов. Бонус мастерства не
показывается: он зависит от суммарного уровня персонажа.
На странице класса можно выбрать подкласс для просмотра общего пути.
Расчёты связей, ячеек и известных заклинаний используют правила листа персонажа;
шкала относится к одному классу, не к мультиклассу. Показываются только изменения:
прирост ресурсов и ячеек по кругам, новые выборы и дарованные заклинания без
повтора уже полученных при том же условии. Повышение круга ячеек магии договора
отделено от добавления новых ячеек. Для ячеек используется read-only
`SpellSlotSphere`, для способностей и заклинаний — стандартный `HandbookListItem`.
Количество добавляемых ячеек расположено слева от сферы, круг — под ней.
У одной добавляемой ячейки своего круга подпись `+1` скрыта; доступное описание
сохраняет количество. Формула хитов выстроена в три колонки без переноса ТЕЛ
на первом уровне. Новые способности и усиления собраны в `ClassProgressionFeatures`
на общем `ObjectListItem`: иконка, название, отметка «Новая способность»/«Усиление»
и компактные подписи изменений внутри строки. Несколько усилений одной способности
на уровне объединяются в одну кликабельную строку.
`ClassLevelGains` собирает прирост в горизонтальную строку: слева компактная
карточка хитов на `BaseTile` с сердцем, системным кубиком, фиксированной
альтернативой и модификатором ТЕЛ; справа — изменения ячеек. На первом уровне
показан максимум кости, а не бросок. Блоки переносятся по доступной ширине;
способности и выборы идут ниже. Это read-only представление, без броска по клику.
Способности загружаются по API-фильтру `class_ids.id` (связь — массив объектов),
затем распределяются по уровням и выбранному подклассу в списке способностей.
Постоянные итоги известных заклинаний и подготовки не повторяются. Ошибка загрузки позволяет
повторить запрос и не маскируется под отсутствие умений.
`ItemViewModal` использует `AppModal` без отдельного заголовка; название остаётся
в `ItemDetailHeader`. В модальном контексте строка заголовка резервирует справа
место под крестик через `--item-header-close-inset`, поэтому источник не
перекрывается кнопкой закрытия на desktop и mobile для всех типов записей.
Все публичные записи коллекции «Вещи» используют нормализованное расширенное
описание. Для обычного снаряжения вместо технической заглушки хранится назначение
предмета и, где применимо, игровая механика. Формулы можно бросить прямо из
текста, ссылки на существующие сущности открывают локальную карточку, КД и хиты
получают собственные инлайн-маркеры, а таблицы остаются читаемыми на desktop и
mobile. Внешние и неразрешённые относительные ссылки в базовых описаниях вещей
не сохраняются. Публичные зелья и масла используют тот же rich-контракт:
механика сформулирована без импортированных машинных оборотов, две таблицы
рендерятся нативно, а формулы лечения, хиты, заклинания и состояния раскрываются
как соответствующие инлайн-узлы.
An assigned raster or SVG item icon is shown in list rows, standard pickers,
the global header search and detail/modal headings; raster has priority and the
item-type raster emblem is the final fallback when both item formats are absent.
Spell rows on character sheets show the
raster spell icon when assigned and otherwise keep the school symbol.
Spell detail owns its canonical publication label, so the wrapper does not
render a duplicate source chip for spells; other item types retain the wrapper
source chip when no specialized publication label exists.
Кнопка «Редактировать» находится внизу содержимого непосредственно слева от ID,
включая просмотр с листа персонажа и picker. Она доступна автору записи
(`item.userId` равен id текущего пользователя), `ADMIN` и `HANDBOOK_ADMIN`.
После сохранения открытая карточка и выбранная запись обновляются сразу.

Feature-specific mutations are passed into the fixed footer through the
`actions` slot. Descriptions use the shared rich renderer.
Specialized handbook details use the illustrated shared `DetailSection`
heading for full semantic blocks: a Lucide icon in a compact accent frame, a
high-contrast uppercase label and a fading divider. The pattern covers
bestiary sections, armor rules, item and ability metadata, spell and feat
descriptions, and weapon damage/properties without replacing each type's own
summary layout. Combat sections use a restrained danger/accent tone so they can
be found quickly without competing with their content.

Repeated named entries use the shared `DetailEntryCard`. Its title has a
medium-bold UI face, restrained light-gray color and a thin accent marker;
combat markers inherit the combat tone while prose remains in rich-content
typography. Ordinary card prose is mixed slightly toward `text-muted`; dice,
links and other inline interactive nodes keep their own stronger colors.

### Related player rules

The public task-oriented player guide is a separate top-level section at
`/rules`, not a handbook child. The two features share only deliberate domain
data: short reusable combat actions live in suggest type 24, and the rules view
filters that dictionary to system-owned canonical codes. See
[player-rules](player-rules.md) for the content, search, routing, licensing and
visual contracts.

### Редактор способностей

Тип 18 «Сюжетные способности» хранит дары, благословения и умения, выданные
мастером по ходу приключения. В навигации справочник скрыт, пока в нём нет
публичных или собственных записей текущего пользователя. Прямой picker типа
доступен и для пустого справочника, поэтому первую запись можно создать с листа.

Типы 3, 4 и 18 имеют строго одинаковый `fields`, включая расовые и классовые
привязки. Общий контракт поддерживается метаданными и trigger,
синхронизирующий изменения `fields` между всеми тремя типами. Контент существующих
способностей не переписывается. Копии JSON-схем и SQL-снимок сверяются тестом.

`ItemEditModal` использует общий профиль `features/items/editor/abilityEditorProfile`
для этих трёх типов. Компоновка задана в коде для фиксированного семейства
каталогов; типы полей, подписи, подсказки `hint` и условия `show_on` берутся из
схемы. Слева — название, компактный источник, описание, уровень и подходящие
каталогу привязки. Справа — только добавленные механики. На узком экране колонки
становятся последовательными секциями. Общие form-controls, плитки и окна
приходят из `share-ui`; локальные компоненты отвечают за правила способностей.

«Добавить зависимость» открывает выбор с поиском: заклинания, ресурс, выборы,
действия, эффекты, защиты, прогрессия и другие блоки текущей схемы. Сохранённые
зависимости видны сразу; каждый элемент массива — отдельная карточка. Несколько
действий, заклинаний или отдельных ресурсов добавляются повторным выбором того
же типа зависимости. Объектные настройки и основной ресурс остаются одиночными.
Пустые и старые служебные значения по умолчанию не загромождают форму. Заголовок блока показан один раз в спойлере, без повторной подписи
в начале содержимого; подписи вложенных полей сохранены. Корзинка справа от
заголовка доступна и у свёрнутого блока. Удаление целого блока подтверждается
и применяется при сохранении.
Ресурс имеет явный способ расчёта; переключение убирает конкурирующие режимы.
Вложенные объекты и массивы редактируются рекурсивно, дополнительные поля раскрываются
отдельно, заполненные дополнительные настройки открываются автоматически.
Все поля подписаны; подсказки показываются при наведении, без кнопок «?» и
постоянных пояснений под полями. Привязки классов, рас и их разновидностей
редактируются общим `ItemMultiSelect`: одно окно с поиском, отметкой нескольких
записей и кнопкой «Готово». Отмена не меняет выбор; поиск и загрузка следующих
страниц сохраняют отмеченные записи. Выбранные объекты сразу видны строками
справочника с иконками и характеристиками, просмотром и отдельным удалением.
Редактор определяет такой выбор по `object_array` с единственным полем `id`
типа `item`; массивы с дополнительными параметрами остаются структурированными.
Формат данных остаётся `[{id}]`, ошибки загрузки не удаляют сохранённые ссылки.

Источники публикации выбираются в отдельном
окне только при редактировании базовых записей. У новых и существующих
пользовательских объектов источник не спрашивается и список публикаций не
загружается. При сохранении пользовательской записи `contentSourceIds` не
передаётся: ранее назначенные публикации сохраняются, а новые записи получают
свой системный персональный источник «Мои материалы».

Подробное поведение формы действий и поиска связей описано в
[редакторе зависимостей](ability-editor.md).

## Schemas

Human-readable item-type schemas live in `resources/items/item_N_shema.json`.
Corresponding DB fields are catalogue metadata, maintained separately from DDL.
When changing a field, update both representations and explicitly convert
stored `item.data` before switching consumers and deleting an old key.

Important types include weapons (1), items (2), race/class abilities (3/4),
spells (5), bestiary (6), feats (7), races/classes (8/9), potions (10),
backgrounds (11), armor (12) and transport (13).

Ability types 3, 4, 7 and 18 expose `granted_spells`. Each row references a spell,
its unlock level, an optional casting-ability override and whether the cast is
slotless. An optional `cast_level` fixes the level at which an innate spell is
cast. The same ability types expose level-gated `defenses` rows with a damage
type and resistance/immunity/vulnerability kind. These are the catalogue
authorities for fixed spell and damage-defense grants; the character sheet
derives its read-only external entries and provenance from them.

Race items (type 8) keep fixed skill proficiencies in `skill_prof`. Selection
rules such as `skill_choice` and `lang_choice` also belong to the race record,
not to an ongoing text-only ability.

Mundane armor and shields belong to type 12 and keep the structured
`armor {ac,use_dex,dex_cap,shield,shield_bonus}` rule consumed by character
creation and the sheet. `required_armor_proficiency` is a suggest-type-3
reference, so display and equipment validation use the same canonical
proficiency as character grants. The creation shop does not block a purchase by
proficiency: PHB permits owning equipment the character cannot use effectively.
Type 2 is ordinary adventuring gear,
equipment packs and tools; magical armor remains a magic item rather than being
moved by name. The specialized presentation and image contract is documented
in [armor](armor.md).
Weapon type 1 stores its acceptable proficiency alternatives in
`required_weapon_proficiencies`, a suggest-type-4 array with `match:any` OR
semantics. The specialized presentation, image contract and unarmed-strike
exception are documented in [weapons](weapons.md).
Transport type 13 stores structured movement, propulsion, capacity and optional
vehicle combat data. Mount rows link to their type-6 bestiary creatures rather
than copying stat blocks. The schema, specialized presentation and image rules
are documented in [transport](transport.md); the PHB 2014 starting-shop audit
is documented in [starting-shop](starting-shop.md).

## MCP

Handbook MCP read/write tools mirror the current HTTP/store model. Create/update
must use current field names and item ids. There are no aliases for historical
field names. See [mcp](mcp.md).

Иконка и обложка редактируются в `ItemEditModal` для всех типов объектов.
Файлы выбираются с локальным предпросмотром, сохраняются через item media API;
удаление снимает индивидуальное оформление, возвращая оформление типа.

Магические предметы выделены из вещей в коллекцию 19. Их свойства, общий редактор зависимостей и правила экземпляров описаны в [«Магические предметы»](magic-items.md).

Списки, поиск, диалоги и редакторы показывают общую анимацию загрузки. Ошибки загрузки объектов и словарей предлагают повтор, а догрузка сохраняет уже полученные строки. Suggest-picker разделяет ожидание, ошибку и пустой результат на desktop и mobile.
Общий контракт: [состояния загрузки](../loading-states.md).

В коллекции магических предметов обложка показывает магические свойства;
допустимые оружейные и доспешные основы перечислены через `HandbookListItem`
по две в строку. Общие фильтры поддерживают варианты `select.options`, включая
категории, настройку и назначение предметов. При добавлении экземпляра
`ItemPickerModal` с `configureInstance` требует выбрать допустимую основу;
при выборе ссылок внутри редактора этот режим выключен. Полный контракт —
в [описании магических предметов](magic-items.md#категории-основы-и-карточка).

Class abilities may use `selection_parent_id` to mark options obtained only by
selection. `ability_selection` configures the parent count/replacement progression;
`selection_requirements` contains spell and other-feature-choice prerequisites.
The class roadmap lists the parent and its choice gains, never all options as
automatic features. The ability editor exposes these fields and `spell_modifiers`.
The 32 base [Warlock invocations](warlock-invocations.md) are authored through MCP.

## Версии 2014 и 2024

Совместимость задаётся на конкретной записи независимо от публикаций. Карточка
показывает статус, пояснение, замену и исходник. Редактор управляет решениями по
редакциям и создаёт отдельный вариант для адаптации. Поиск и счётчики применяют
единый SQL scope до пагинации. Прежние версии можно показать для чтения, но
добавление в лист требует native/compatible. [Модель и покрытие](rules-editions.md).

## Каталог RED

Системный визард, формат документа и команды описаны в [контракте RED](cyberpunk-red.md).


## Выборка в Compose

[Словари](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/catalogue/DictionaryWorkspace.kt) поддерживают ссылки `/handbook/dictionary/{тип}/{значение}` и прежние параметры `?type=…&item=…`. Поиск работает по названию и коду. На телефоне карточка занимает место сетки, свайп вправо возвращает к результатам. В широком окне рядом остаются значения и список словарей. Если у значения нет своего изображения, используются доступный значок и обложка типа. Иконки типов входят в локальный кэш словарей.

Пользователь может изменять и удалять свои значения. Роль `HANDBOOK_ADMIN` также даёт доступ к общим значениям и публикации личных. Удаление, публикация и правка общей записи требуют подтверждения. Перед отправкой клиент перечитывает значение и останавливает запись при обнаружении изменений.

Страница и встроенный выбор используют один [список](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/catalogue/CollectionList.kt). Во встроенном выборе типы и ограничения передаёт вызывающая форма. Исключения применяются к загруженным записям. Позиция следующего запроса учитывает все строки ответа, даже если ни одна запись предыдущей страницы не подошла. Для листа проверяется набор книг персонажа, в книге заклинаний учитываются известные заклинания, класс, доступные круги и ограничения изучения.

[Поля выборки](../../compose/data/src/commonMain/kotlin/ru/dndshare/data/CatalogueFilters.kt) определяются схемой. Флаг `group` разрешает группировку независимо от `filter`. Ссылка хранит путь к значению в документе, включая вложенные поля. Подмена через `filter_path` относится только к фильтру. Для массива группу задаёт первое значение, а при фильтрации учитываются все значения.
Ссылочные варианты, подписи значений и групп используют редакцию и разрешение
на записи прежних редакций из вызывающего окна. Выбор книг ограничивает
результаты. Для вариантов ссылочных фильтров доступен весь справочник этой
редакции с учётом разрешения на прежние записи. Это действует и в сети, и в
сохранённом справочнике.

[Группы](../../compose/data/src/commonMain/kotlin/ru/dndshare/data/CatalogueGroups.kt) изначально свёрнуты. В заголовке показано число записей. Раскрытие нескольких групп сохраняется при возврате из карточки. При одновременном показе списка и карточки группа выбранной записи раскрывается. Опасность упорядочивается по числовому значению, включая дроби, а кости по числу граней. Для пустой среды обитания используется подпись «Среда не указана».

При прямом входе в коллекцию Compose до первой выборки читает сохранённые книги текущей редакции. Если пользователь ещё не выбирал книги в Compose, учитываются доступные идентификаторы старого веба. Явные `book` и `contentSourceIds` в ссылке имеют приоритет на время просмотра. Сама ссылка не заменяет предпочтение. При открытии карточки из списка выбранные книги входят в адрес. Ручной сброс сохраняет пустой набор и не даёт старому вебу восстановить прежние книги. У глобального поиска и вложенного выбора записей собственные фильтры.

Ссылка сохраняет `type`, `q`, `filters`, `group`, `contentSourceIds` и `sourceVersionId`. Фильтры и варианты собираются из схемы коллекции. Внутри поля действует объединение, между полями — пересечение. При группировке клиент дочитывает страницы, а при локальной работе использует снимок той же редакции. У памятки 2024 есть вводный текст, оглавление и якоря разделов. Просмотр другой редакции по ссылке не меняет настройки аккаунта.

В Compose список и карточка открытой записи располагаются рядом при ширине
рабочей области больше 760 dp. На узком экране открывается карточка с возвратом
к списку. Параметр `item` выбирает запись в пределах текущей выборки.
Прямые ссылки `/handbook/item/{id}` по-прежнему открывают отдельную карточку.

Общий компонент `EntryCard` собирает заголовок, иллюстрацию и ключевые
показатели из данных типа. Для бестиария это, в частности, защита, хиты и
шесть характеристик, для снаряжения — свойства и стоимость. Содержание
сгруппировано по смыслу. Остальные видимые поля читаются по схеме.
Пустые группы пропускаются, явные нули и отрицательные ответы сохраняются.

## Ссылки между системами

При переходе на коллекцию другой игровой системы приложение сверяет её владельца через список типов. Если запрошенная редакция относится к другой системе, открывается подходящая редакция системы коллекции. Приоритет у выбора профиля, затем у первой доступной редакции. Поисковый запрос, группа и параметры фильтра сохраняются, настройки пользователя не перезаписываются.

В Compose список словарей фильтруется по названию. Из него можно вернуться
к коллекциям. Редакторы записи и значения словаря, а также фильтры открываются
в нижней панели на телефоне. Кнопки действий закреплены под прокручиваемым содержимым.

## Связанные страницы

[Оглавление wiki](../README.md) · [API: справочник и MCP](../api/handbook.md) · [БД: справочник](../database/handbook.md) · [Компоненты справочника и создания](../frontend/catalogue-components.md)
