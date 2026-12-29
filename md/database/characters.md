# БД: персонажи и инвентарь

Хранение документа персонажа и журнал переноса физических счётчиков в инвентарь.

← [База данных и миграции](../database.md)

## Персонажи

[Квитанции мастера создания](../../internal/store/schema/026_character_creation_receipts.sql) хранят идентификатор аккаунта, UUID операции, номер персонажа, время и SHA-256 исходных параметров без второй копии листа. [Создание](../../internal/store/character_creation.go) блокирует параллельные запросы одной операции до конца транзакции. Повтор возвращает того же персонажа только при совпадении параметров и владельца. Связь с аккаунтом каскадная. Отсутствие внешнего ключа на персонажа намеренно сохраняет защиту от повторного создания после физического удаления.

[Квитанции создания из снимка](../../internal/store/schema/024_character_snapshot_receipts.sql) хранят идентификатор исходного листа, UUID операции, ссылку на созданную копию и хеш версии с данными запроса. В квитанции нет второго экземпляра документа. [Транзакция восстановления](../../internal/store/character_snapshot.go) блокирует строку исходного персонажа и сохраняет новую строку с public_visible=false. Для повтора после мягкого удаления сервер не создаёт ещё одну копию. При физическом удалении строки связанные квитанции удаляются внешним ключом.

`char_template` содержит только `id` и `name`. `char` хранит владельца,
template id, `source_version_id`, JSON документа, public/deleted flags,
техническую `version`, timestamps и nullable `icon_image_id → storage_image`.
Иконка является отдельным квадратным представлением персонажа для компактных
списков; основной портрет остаётся в каноническом JSON `values.ava`. Иконку
можно атомарно заменить или снять; отвязанный объект очищается только после
проверки остальных ссылок на `storage_image`.

Игровая система определяется через `source_version → source`. Создание
персонажа требует конкретный `source_version_id`; сервер не подставляет версию
по умолчанию.

Канонический D&D JSON:

- `values.race/subrace` — `{id,name}`;
- `values.classes` — `[{id,name,level,subclass}]`; отдельных зеркал
  `class/subclass` нет;
- `values.lvl` — `{level,exp}`;
- `STR..CHA.value` — `{base,bonuses}`;
- `speed` — `{base,bonuses}`;
- `initiative` — `{base,bonuses,use_dex}`;
- `ava` — `{url,upload_id?}`;
- `hp.hitDice` — `[{die,total,used}]`;
- `spells` — `{schema_version:2,slot_pools,tabs,grants}`;
  `tabs` содержит независимые пользовательские вкладки
  `{key,name,class_item_id,casting_ability,mode,save_bonus,attack_bonus,spells}`.
  Непустой `class_item_id` уникален среди вкладок и связывает повышение уровня
  с item базового класса; `mode` принимает `known`, `prepared` или `spellbook`.
  Обычная запись заклинания имеет `{key,id,prepared}` и принадлежит ровно одной
  вкладке, поэтому один item заклинания можно независимо хранить у нескольких
  классов. `grants` — отдельный readonly-список внешних даров с `source` и
  необязательными `tab_key`, `casting_ability`, `cast_level`, `slotless` и
  `counts_as_known`. `slot_pools {long_rest:[...],short_rest:[...]}` хранит
  общие ячейки по типу восстановления, а не по классу. Количество и расход
  сохраняются без пересчёта при загрузке; повышение уровня прибавляет только
  положительный классовый прирост к текущим значениям. При повышении круга
  Магии договора классовое количество переносится из старого короткого круга
  в новый с сохранением расхода; избыток сверх него остаётся в старом. Миграция
  `117_spell_slot_additions.sql` удаляет устаревший флаг авторасчёта, сохраняя
  все пулы и увеличивая версию изменённых листов;
- `items` — `{equipped,sections}`;
- `money` — `{order,amounts}`.
- `abilities_race`, `abilities_class`, `abilities_feats` — item-reference arrays
  with the available usage counter in `count`; a manual per-character maximum is
  present only when the handbook item enables `manual_size`.
- `class_resource_counts` — available charges keyed by a shared class-resource
  identity. Unlock levels, progression and rest rules remain on type-9 class
  items in `class_resources`; equal keys across multiclass entries are one pool.

Vue-компоненты читают только этот контракт. Подготовка или преобразование
документов выполняется отдельной операцией с данными; startup создаёт структуру
и не переписывает JSON персонажей.

## Упаковки и текущие ограничения

`item.data.purchase_quantity` задаёт количество в упаковке. CHECK
`item_purchase_quantity_positive` допускает только положительное целое число.
Цена и вес справочника описывают упаковку, а `entry.count` хранит поштучное
количество.

`values.counters` не является частью текущего формата.
`character_without_inventory_counters` запрещает его запись; физические вещи
хранятся в обычных секциях инвентаря, доступные заряды — в полях ресурсов.
Миграции не переносят и не удаляют содержимое листов. Исторические журналы
прежних операций в существующей БД сохраняются, приложение их не изменяет.

## История изменений

`character_change` хранит `char_id`, `from_version`, `to_version`, уникальный
для персонажа `mutation_id`, хэш запроса, nullable `author_user_id`,
`transaction_id`, metadata, прямые `patches`, обратные `inverse` и `created_at`.
JSON и история записываются в одной транзакции; удаление персонажа из БД
каскадно удаляет техническую историю. Действия до введения таблицы не
восстанавливаются. Метаданные редакции, иконки, публичности и концентрации
сохраняются с прежним и новым значением; для служебной операции автор может
быть `null`. [Общий контракт](../document-sync.md) описывает чтение,
идемпотентность и отличие от хроники сессии.

Для атомарного d20 персонажа `character_change.mutation_id` совпадает с
`clientActionId`; `request_hash` связывает ID с подготовленным броском и патчами.
`metadata[].diceReceipt` хранит исходные `{version,roll,eventId}`, а `roll` —
читаемое событие. Эти данные коммитятся вместе с документом, `session_event`
и кармической шкалой; отдельная таблица повторов не требуется.

## Связанные страницы

[Оглавление wiki](../README.md) · [База данных и миграции](../database.md)
