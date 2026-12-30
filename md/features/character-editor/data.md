# Документ персонажа и сохранение

Канонический D&D JSON, semantic accessors и синхронизация. Здесь находится основной frontend-контракт документа.

← [Лист персонажа: устройство и интерфейс](../character-editor.md)

## Канонический документ D&D

The current shape under `data.values` is:

- identity: `name`, `race/subrace {id,name}`, `classes
  [{id,name,level,subclass}]`, `ava {url,upload_id?}`;
- level: `lvl {level,exp}`;
- ability: `STR..CHA {value:{base,bonuses},save_up,save_bonuses,
  check_roll_mode?,save_roll_mode?,skills}`; навык может хранить `roll_mode`.
  Отсутствующий режим или `auto` использует эффекты экипировки, остальные
  значения (`normal`, `advantage`, `disadvantage`) являются явным
  переопределением. В заголовке карточки кнопка «Спас» показывает итоговый
  бонус и значок владения при наличии. У навыков владение отмечено CircleCheck,
  компетентность — Gem: используются те же значки, что в редакторе. Нажатие на
  название с зоной отступа вокруг открывает поповер с описанием, в том числе на
  телефоне и планшете; Enter/Space делают то же. Повторное нажатие, Escape,
  нажатие снаружи или начало свайпа закрывают его. Нажатие на числовой бонус
  сохраняет меню броска. Наведение мышью на любую часть строки через 450 мс
  открывает прежнюю подсказку с описанием, раскладкой бонуса (характеристика,
  владение/мастерство, ручные и автоматические источники) и итогом. Подсказка
  плавно проявляется, заголовок отделён от содержимого, а подписи бонусов и их
  значения выровнены справа по стабильной числовой колонке;
- armor: `{bonuses}` хранит только дополнительные ручные бонусы. Базовый КД,
  Ловкость, щит, помеха Скрытности и владение вычисляются из каталожных
  доспехов в `items.equipped` и не копируются в персонажа;
- numeric tile with bonuses: `speed {base,bonuses}` and `initiative
  {base,bonuses,use_dex}`;
- HP: `{current,max:{base,bonuses},temp,ds_success,ds_failure,
  hitDice:[{die,total,used}],history?:[{kind,gain,level?,classId?,className?,classLevel?}]}`;
  history kinds are `level`, `manual` and `untracked`. History is an audit of base
  contributions; current bonuses remain in `max.bonuses`. Missing history means
  no recorded breakdown. Legacy numeric `max` remains read-compatible;
- spellbook: `{schema_version:2,slot_pools,tabs,grants}`. Each tab is
  `{key,name,class_item_id,casting_ability,mode,save_bonus,attack_bonus,spells}`;
  each editable spell is `{key,id,prepared}`. `class_item_id` is unique among
  non-custom tabs. External readonly spells are independent `grants` with a
  structured `source` and optional casting overrides. Slot totals and usage are
  persisted as editable resources, including zero totals and stocks above nine.
  Loading the sheet or changing class data never recalculates them. Level-up adds
  only positive per-circle differences between class progression before and after
  the level, preserving manual totals and spent slots in both pools. Pact Magic
  circle upgrades remove the old class count from the short-rest pool and grant
  the new circle; slots exceeding that count stay on the old circle;
- inventory: `{equipped:[Entry],sections:[{id,name,items:[Entry],slots?:{[uid]:index}}]}`, where an
  owned item entry is `{uid,item_id,count,params,override}`;
- potions: type-10 owned entries inside inventory spaces, without a separate
  value or block; physical tools are type-14 entries in inventory, while tool proficiency remains in
  `proficiencies['Инструменты']` and is not inferred from ownership;
- wallet: `{order:[suggestId],amounts:{[suggestId]:number}}`;
- race/class/feat abilities: arrays of item references/current counters
  `{id,uid?,count,max_use?,resource_counts?,resource_version?,choices?}`.
  `choices` maps each stable handbook choice key to the selected values, for
  example `{style:['defense'],language:[6]}`; selections belong to this owned
  entry rather than to a hidden class/race rule;
  `count` stores the available charges of a single resource; `resource_counts`
  maps stable keys when one ability owns several independent resources.
  `resource_version` marks counters already migrated to the unified contract.
  Fixed and derived maxima remain handbook rules rather than copied character
  data (only `manual_size` stores `max_use` on the entry).
- shared class resources: `class_resource_counts` maps a stable pool key to its
  available charges. The class catalogue owns unlock levels, maxima and rest
  rules. Contributions with the same key form one pool and use the highest
  class-provided maximum rather than adding together; this implements the
  shared `channel_divinity` counter for cleric/paladin multiclass characters.

There are no `class/subclass` mirrors, scalar level/stat/hit-dice forms, array
spellbook, flat inventory or array wallet.

Автоматические источники преимущества и помехи собираются независимо. Если
хотя бы один источник даёт преимущество и хотя бы один — помеху, они взаимно
отменяются и итоговый режим становится обычным, независимо от количества
источников. Режим можно временно переопределить в меню текущего броска;
редактор характеристики и навыка не сохраняет выбор режима.
Заголовок характеристики использует размер Group (14/20). Между строкой
заголовка со спасброском и основным модификатором оставлен отступ Small (8),
чтобы цветные области не соприкасались. У подписей режимов броска есть
горизонтальные отступы Xs (4) от краёв пометки.

У навыков и спасбросков преимущество и помеха выделяют фон числовой ячейки
и добавляют отдельную метку слева. Отступ отделяет метку от заливки.
В Compose подсветка нажатия ограничена скруглёнными границами ячейки.
Панель вкладок листа центрирует группу, когда все вкладки помещаются по ширине.
Обычные значения сохраняют свой фон. У основного модификатора число слева, увеличенная пометка справа.
Появление режима не сдвигает числовые значения ни по горизонтали, ни по вертикали.
Пометка показывает зелёный d20 со стрелкой вверх либо красный со стрелкой вниз.
Прозрачные WebP берутся из общего frontend; размер RollModeMarker (28) либо
RollModeMarkerCompact (32). Пометка не увеличивает высоту строки. Подсказка
и доступная подпись содержат название режима и его источник. При взаимной
отмене остаётся нейтральное «=»; для обычного броска пометка не выводится.
Пометка берёт тот же режим,
с которым открывается меню броска. Обычный бросок без конфликта эффектов
отображается без пометки.

Иконка характеристики использует SVG словаря и цвет самой характеристики.
Если локальная метадата содержит
только svgId, общий SvgIcon лениво запрашивает /api/svg/ID. Запросы одного ID
объединяются; рисунок хранится в памяти и public:svg:ID в IndexedDB/SQLite.
Готовый SVG, пришедший вместе с ID до синхронизации, также сохраняется в этот кеш.
Повторный запуск без сети использует сохранённый рисунок. Пока он загружается,
место сохраняет скелетон; подпись и значение характеристики доступны сразу.
Полученный по ID SVG отображается маской как изображение через временный Blob URL,
без вставки загруженной разметки в DOM; URL освобождается при смене иконки или unmount.

`useCharacterRollEffects` предоставляет единый `register/effects/resolve`
контракт: доспехи являются встроенным источником, а способности, состояния и
предметы могут регистрировать дополнительные эффекты без изменения компонентов
характеристик и инструментов.
Нажатие на число навыка, спасброска или модификатора характеристики открывает
меню броска как на карточке, так и в редакторе. При открытом меню выделяется
только область выбранного числа, а не вся карточка характеристики. Квадратная
кнопка «Изменить» находится справа в панели CharacterMenuActions после сводки
и перед секцией «Режим броска»; в режиме чтения её нет.
Под режимом расположен крупный пункт «Бросить». Справа видны к20 и модификаторы.
Формула обновляется сразу при выборе режима и дополнительных бонусов.
В Compose числовые поправки и их источники показаны с иконками в верхней
разбивке. Причины режима и переключатели дополнительных костей расположены
под выбором режима. В редакторе Compose «Отмена» и «Сохранить» закреплены
под прокручиваемой формой. «Сохранить» доступна при валидных изменениях.
В шапке редактора видно исходное имя навыка, в поле вводится его собственное
название. Поправки собраны под общими заголовками, знак каждого числа меняется
кнопкой у цифрового поля. Строки плавно появляются и исчезают, итог обновляется
при изменении значений.
Меню броска закрывается с коротким затуханием и уменьшением к точке привязки.
Кнопки перестают принимать ввод сразу. При уменьшенном движении меню скрывается сразу.
На вебе и Android «Помеха» и
«Преимущество» показаны двумя равными кнопками на всю строку. RollModeOption
использует ChoiceCard layout="inline" и тот же RollModeBadge variant="marker",
что в колонке характеристик: иконка слева, подпись справа, оба элемента
центрированы внутри кнопки. Минимальная высота
RollModeCardMinHeight (48), отступы Compact/Small (6/8). Выключенный фон совпадает
с фоном остальных кнопок. Пояснений «Меньший из…» / «Больший из…» нет.
Выбранная кнопка использует насыщенную
цветную заливку и внутреннюю рамку 2px через selectionIndicator="outline";
галочки нет, размеры при выборе не меняются. Нажатие на другую карточку сразу переключает режим. Повторное
нажатие снимает выбор и возвращает обычный бросок. При открытии меню учитываются
текущие автоматические эффекты. Если эффекты взаимно
отменились, меню открывается без выделенной карточки. Ручной выбор действует
на один бросок и сбрасывается при закрытии. Бросок сохраняет бонусы, цвет,
триггеры и корректировки персонажа.

В Vue справа от «Бросить» в меню характеристики, навыка и спасброска показана
итоговая формула общими компонентами кубиков. Она использует тот же `d20Expression`, что
и бросок: текущий модификатор, один или два d20 по выбранному режиму и включённые
дополнительные эффекты. Переключение режима или эффекта сразу обновляет превью;
само превью не бросает кубики и не изменяет персонажа.
В Compose единая команда «Бросить» автоматически выбирает сессию. При отсутствии
сессии или связи до отправки результат рассчитывается на устройстве. После
отправки серверного броска отсутствие ответа оставляет запрос на получение
того же результата.

Дополнительные правила броска идут отдельным рядом «Дополнительные эффекты»,
без верхнего разделителя. `RollBonusOptions`
показывает иконку исходного состояния (`source_status.item`) или предмета/способности
(`source_item`), название и формулу бонуса в компактных ChoiceCard layout="icon".
Клик по имени, иконке, формуле и пробел с клавиатуры переключают
только участие правила в текущем броске. Само состояние не изменяется.
Включённый эффект выделен фоном и внутренним контуром. Пустая группа скрыта.

Для инструмента в меню снаряжения доступен бросок с выбором одной из шести
характеристик; владение инструментом автоматически добавляет бонус мастерства,
а режим броска использует те же автоматические эффекты характеристики.

Spell preparation applies only to editable spells of level 1 and higher in a
tab whose mode is `prepared` or `spellbook`. Cantrips never offer preparation
actions, and stale flags on cantrips or `known` tabs are cleared after handbook
details load. The row menu toggles preparation; prepared spells receive compact
accent brackets. Permanently granted archetype/domain spells are not modelled
as a second preparation flag: they live in the readonly grants list.

An ability, class feature or feat may contribute spells through its handbook
`granted_spells` contract. Each source creates its own entry in `spells.grants`,
shown under the slot pools and outside editable tabs. It cannot be reordered,
prepared or deleted. `source` records the feature displayed to the player;
`casting_ability` overrides the linked tab ability for this grant, `slotless`
avoids spending a slot, and `cast_level` fixes a rules-defined cast level.
Removing an automatic source removes only its grant; an independently learned
copy in a tab remains. Creation, level-up, live sheet and print use this model.

В Compose [доступность даров](../../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/LiveSpellGrants.kt) проверяется для текущей версии листа. «Магия», «Бой», печать, расчёт броска и команда сотворения учитывают конкретный экземпляр предмета. Устаревший дар не позволяет применить заклинание. Изученная копия на вкладке остаётся доступной. При отсутствии описания источника автоматическая запись остаётся в документе и возвращается в список после проверки справочника.

Смена экипировки и изменение доступных даров сохраняются одной правкой. Это работает и у персонажа без черт. Открытие листа не меняет документ. Для ручного пересчёта источников предусмотрена кнопка «Обновить черты и дары».

Открытое окно сотворения в Compose [помнит круг и источник ячейки](../../../compose/rules/src/commonMain/kotlin/ru/dndshare/client/character/SpellSlotSelection.kt). Если после загрузки новой версии листа выбранный запас исчерпан, кнопка подтверждения недоступна до явного выбора другой ячейки или отключения расхода. Появление свободной ячейки другого источника не меняет прежний выбор. В режиме ручной отметки без расхода доступны круги от базового до девятого. Замена записи или смена режима подготовки закрывает старое меню.

Spellbooks are stored in the current tabs-based contract. Components neither
recognize nor write previous shared-list/source-setting fields. Preparation
of older data is an explicit operation outside structural migrations.

## Семантические accessors

`settings/dnd/accessors.js` and the VTM accessors define:

- `displayName`, `avatar`, `subtitle`, `level`;
- `hp`, `ac`, `initiativeBonus`, states;
- D&D ability radar;
- `headerTitle`, `listFields`, HP write path.

Consumers pass `{templateId,data}` and resolve the setting. They must not scan
block schema or know storage paths independently.

## Сохранение и синхронизация

Лист использует `char.version` и [общую очередь патчей](../../document-sync.md).
Сервер принимает изменённые узлы по стабильным ID и хранит прямые и обратные
изменения персонажа вместе с автором и транзакцией. Ввод сохраняется через
400 мс, HP и состояния — сразу. Потеря ответа повторяет тот же пакет;
независимые изменения объединяются после 409, конфликт одного узла сохраняет
черновик. Закрытие предупреждения не разблокирует конфликт. Явная загрузка с
сервера после подтверждения очищает очередь. Ctrl/Cmd+Z вне текстового поля
отменяет локальное JSON-действие, Ctrl/Cmd+Shift+Z повторяет его.

Готовность сохранения определяется загруженным `serverDocument`, а не только
числом версии: состав сессии может прийти по SSE раньше GET листа с той же
версией. Такая последовательность не блокирует отправку правок владельца или
мастера. Более свежий состав сохраняет приоритет над устаревшим GET; базой
остаётся серверный JSON без добавленных только для отображения пустых полей.
Закрытие листа отправляет оставшуюся очередь после текущего запроса и только
затем останавливает менеджер. При ошибке связи действует тот же повтор пакета.

В контексте сессии общий SSE передаёт состав и хронику; открытый лист получает
свою разрешённую проекцию без отдельного периодического запроса версии.
Передачи и другие предметные команды сначала дожидаются сохранения локальных
правок, затем обновляют серверное состояние. Техническая версия не является
уровнем персонажа или редакцией правил. Отдельного окна истории пока нет.

## Фотографии личности

values.person_photos — список дополнительных фотографий: uid, imageId, url,
name и необязательные thumbnailId/thumbnailUrl. uid стабилен и используется
селектором патчей. imageId ссылается на storage_image; это не ссылка на item.
Миниатюра является производным изображением, а не другим полем описания.

Загрузка использует POST /api/storage/images. Для крупных фотографий клиент
готовит WebP до 4096 px по длинной стороне и отдельную миниатюру до 320 px.
Маленькая фотография может использовать один файл для обоих размеров.
В документ добавляется готовая пара URL; двоичные файлы в JSON не помещаются.
Удаление убирает запись из списка через обычную версионную очередь, не удаляет
общий файл из S3 и поддерживает локальное восстановление/undo документа.

## Лимиты ресурсов в Compose

Снимок восстановления передаёт в Go формулу лимита способности, её уровень, множитель, прибавку и нижнюю границу. Расчёт от характеристики использует постоянное значение с поправками. Округление вниз следует за суммированием, в том числе при дробной прибавке. Сводка листа, виджеты, предпросмотр отдыха и печать используют полученные пределы. При создании и изменении черновика локальный расчёт остаётся в Kotlin.

## Сравнение конфликтующих полей в Compose

При изменении одного поля на двух устройствах лист сохраняет локальную версию до решения
владельца. В «Сравнить правки» видны оба значения и название поля. Текст заметок
показывается без HTML-тегов. Через «Показать разметку» можно сравнить исходный формат,
в том числе когда видимый текст совпадает. Переключение представления ничего не записывает.
Для простой правки выбор локальной версии создаёт новую операцию поверх актуального
серверного листа. Выбор серверной версии пропускает спорную правку. Перед применением
клиент повторно сверяет исходные данные. Если они успели измениться, сравнение нужно открыть заново.

## Повторное открытие без связи

После чтения собственного D&D-листа Compose сохраняет в локальном профиле один заменяемый набор записей, которые использует этот лист, и связанные словари. Они нужны для печати и повторного открытия после завершения процесса. Приоритет остаётся за целиком скачанным справочником. Если его нет, резервный набор подходит только тому же владельцу, системе, редакции и набору ссылок. Сетевой сбой или ответ 5xx допускает чтение набора. При потере доступа, удалении или смене владельца он удаляется. Записи чужого листа в эту таблицу не попадают. Предел одного набора — 4 МиБ. В него не входят тексты заметок и журнал правок персонажа.

Наличие набора не даёт возможности выполнять серверные действия без сети. Состояние концентрации запрашивается отдельно.

## Связанные страницы

[Оглавление wiki](../../README.md) · [Лист персонажа: устройство и интерфейс](../character-editor.md) · [API: персонажи](../../api/characters.md) · [БД: персонажи и инвентарь](../../database/characters.md)
