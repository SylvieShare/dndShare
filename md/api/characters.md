# API: персонажи

Шаблоны, создание и чтение листа, журнал, иконки и сохранение документа.

← [HTTP API](../api.md)

## Персонажи и шаблоны

Сохранение персонажа с удалёнными пользовательскими плитками отклоняется с
HTTP 400 и сообщением «Обновите страницу: плитки больше не поддерживаются».
Это относится к созданию и пакетам изменений документа. Содержимое
плиток в актуальных ответах персонажа отсутствует.

`PUT /api/char/{uuid}/edition` — только владелец неудалённого персонажа.
Тело: `{ "sourceVersionId": 2, "version": 7, "confirmed": true }`.
Все поля обязательны. Редакция должна существовать и принадлежать той же системе;
неверная редакция или отсутствие подтверждения — 400, чужой/удалённый лист — 404,
устаревшая версия — 409. Операция атомарно меняет редакцию, `changed_at` и версию;
содержимое листа не конвертируется. Выбор текущей редакции не увеличивает версию.
Ответ — полный документ в формате `GET /api/char/{uuid}` с новой редакцией и
версией. Событие изменения листа уведомляет сессию, а открытые листы
с контекстом сессии получают документ и профиль расчётов через общий SSE. Без контекста сессии устаревшее окно защищено проверкой версии при
сохранении и требует обновления страницы.

- Public `GET /api/templates` → `{templates:[{id,name}]}`. Он используется
  гостевым wizard до запроса авторизации; template schema/create form/path maps
  не возвращаются.
- `GET /api/chars` → `{chars,sessionsByChar}`; строка персонажа содержит
  nullable `iconImageId/iconImageUrl`.
- `POST /api/chars` принимает
  `{templateId,sourceVersionId,iconImageUploadId?,data}`. `sourceVersionId`
  обязателен и должен существовать. Необязательный `iconImageUploadId` должен
  указывать на активную подготовленную `character_icon` текущего пользователя;
  при создании она связывается с `char.icon_image_id`.
- `PUT /api/chars/creation/{action}` принимает те же поля и возвращает `{uuid,charId}`. Мастер Compose создаёт новый UUID операции для каждого подтверждённого создания. Повтор после обрыва использует тот же UUID и исходный документ, включая порядок полей и идентификаторы предметов. Квитанция принадлежит аккаунту. Первый запрос и запись квитанции выполняются одной транзакцией. Повтор с изменёнными данными, удалённым персонажем или сменой владельца возвращает 409. Неверный UUID или неподходящая иконка при первом запросе дают 400. Автоматического перехода на POST при откате нет.
- `POST /api/chars/poll`
- `GET /api/char/{uuid}` → template/source metadata, data, visibility,
  owner id, technical version и nullable `iconImageId/iconImageUrl`. DB
  template JSON в ответ не включается.
- `GET /api/char/{uuid}/version`
  Чтение листа и его версии доступно анонимно для публичного листа;
  закрытый лист доступен владельцу и мастеру неудалённой сессии, в которой
  участвует этот персонаж. Для остальных запрос возвращает 401.
- `GET /api/char/{uuid}/sessions`
- `GET /api/char/{uuid}/journal` returns the selected accessible journal,
  owner-only source choices and the effective edit/source-selection flags;
- `POST /api/char/{uuid}/journals` creates the character's only personal journal
  or selects and returns it if it already exists (including all sections);
  the UI calls it automatically with an empty name on the owner's first visit
  without a selected accessible journal; the default name is `Личный дневник`.
  Reading the journal endpoint itself does not create data.
  `PUT /api/char/{uuid}/journal-source` selects an eligible personal or session
  journal by UUID. Personal choices are restricted to this character, not other
  characters of the same owner; session choices exclude deleted sessions;
- `PATCH /api/char/{uuid}/data` — пакет `{baseVersion,mutationId,patches,metadata?}`.
- `GET /api/char/{uuid}/changes?after=N` — патчи после версии либо текущий снимок.
- `GET /api/char/{uuid}/history?before=id` — до 50 записей истории, только владельцу или мастеру его сессии.
- `PUT /api/char/{uuid}/public`
- `POST /api/char/{uuid}/icon-image` принимает PNG/WebP-иконку до 5 МБ и
  разрешением не более 256×256 от владельца персонажа либо мастера сессии, в
  которой он участвует. Сервер не масштабирует и не кадрирует изображение;
  валидная загрузка атомарно заменяет прежнюю.
- `DELETE /api/char/{uuid}/icon-image` снимает назначенную компактную иконку и
  очищает больше не используемый объект хранилища.
- `POST /api/char/{uuid}/clone` — требует входа и права просмотра исходного
  листа (владелец, публичный лист или мастер его сессии). Создаёт копию
  для текущего пользователя и возвращает `{uuid}`; сессии и запросы передач
  не копируются.
- `POST /api/char/{uuid}/snapshot-copy` принимает `{baseVersion, clientActionId, data}` и возвращает `{uuid}`.
  Доступ есть только у владельца исходного листа. Сервер берёт его шаблон и редакцию под блокировкой,
  создаёт закрытую копию без участия в сессии, сохраняет квитанцию. Повтор с тем же UUID операции,
  версией и данными возвращает тот же результат. Изменённый запрос под тем же UUID, удалённая копия
  или несовпадение базовой версии при первом запросе дают 409. Восстановление не использует общее создание персонажа.
- `DELETE /api/char/{uuid}`

Owned storage images can be read through authenticated
`GET /api/storage/images/{id}`. The same-origin stream exists for browser image
editing/canvas use and does not expose another user's object. A multipart upload
to `POST /api/storage/images` with `purpose=character_icon` accepts only PNG/WebP
up to 256×256 and records a staged icon that can be consumed by character create.

Editor определяет систему и её параметры полей по `templateName` через setting registry; размещение задаётся компонентами Vue/Compose.
`PATCH /api/char/{uuid}/data` использует [общий протокол](../document-sync.md).
Ответ `{fromVersion,version,mutationId,patches}` подтверждает атомарный пакет.
События передаются в `metadata[].events`, каждое содержит
`{sessionUuid,type,action,data,visibility,clientActionId}`. Проверки участника,
автора и видимости выполняются в той же транзакции. Повтор `mutationId` с тем
же содержимым возвращает прежнее подтверждение без повторной хроники;
другое содержимое — 400. Устаревшая база — 409. Неавторизованный читатель
публичного листа получает из `/changes` только текущий снимок.

История доступна владельцу и мастеру сессии этого персонажа через `loadCharWritable`. Публичная видимость сама по себе такого доступа не даёт. Ответ помечен `Cache-Control: no-store`, размер страницы до 50 записей.

История содержит `{id,fromVersion,version,mutationId,authorUserId,
transactionId,metadata,patches,inverse,createdAt}`. `before` — ID последней
прочитанной строки для следующей страницы, порядок обратный. Для metadata
изменений JSON-патчи пусты; прежнее и новое значение находятся в metadata.

## Атомарный бросок персонажа

`POST /api/char/{uuid}/dice-roll` выполняет d20 владельца в активной сессии.
Тело содержит `version`, `clientActionId`, `sessionUuid`, снимок `prepared`,
`patches` и `before`. `prepared` фиксирует режим, плоский бонус, уже брошенные
бонусные кости, корректировки и данные события. `before` хранит для каждого
патча его путь, наличие и прежнее значение; пути используют стабильные селекторы.
Для спасброска состояния Android может передать `statusSave` с `dc` (1–100)
и тремя массивами состояний: исходным `before` и исходами `success`, `failure`.
Сервер сверяет исходное состояние, выбирает ветвь по итоговому результату
броска и сохраняет лист, событие и квитанцию одной транзакцией. Повтор
с тем же идентификатором действия возвращает сохранённый результат.

Сервер проверяет владельца, участие, версию и прежние значения, затем одной
транзакцией получает кармический d20, применяет расход/состояния и записывает
хронику. Ошибка любого шага отменяет также изменение кармической шкалы.
Ответ `{version,roll,eventId}` сохраняется в `character_change.metadata.diceReceipt`.
Повтор того же `clientActionId` возвращает исходный результат, включая после
закрытия сессии. Другое содержимое с тем же ID и устаревшее состояние отклоняются
без нового расхода/броска. Бонусы снимка сохраняют правила исходной проверки,
даже если временный эффект уже закончился.

Android хранит команду до подтверждения; принятие ответа и публикация локального
результата выполняются одной Room-транзакцией. Платный переброс повторно проверяет
живой ресурс, использует сохранённые правила и не предлагает повторную цепочку
перебросов. Локальные броски без активной сессии используют очередь документа.

Необязательный `weaponUse` связывает атаку с особым применением конкретного
экземпляра. `{uid,start,previous}` начинает снимок шагов, а `{uid,id}` обновляет
его атаку после переброса. Бросок и оплата коммитятся вместе со снимком; ранее
сыгранные шаги сохраняются. Закрытое или заменённое применение отклоняется
до расхода и изменения кармической шкалы.

## Команды Cyberpunk RED

Системный визард, формат документа и команды описаны в [контракте RED](../features/cyberpunk-red.md).


## Связанные страницы

[Оглавление wiki](../README.md) · [HTTP API](../api.md) · [Документ персонажа и сохранение](../features/character-editor/data.md) · [БД: персонажи и инвентарь](../database/characters.md)
