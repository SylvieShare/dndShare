# Auth

Read this before touching `features/auth`.

Components live in:

- `features/auth/components/UserBox.vue`
- `features/auth/components/UserBoxFormAuth.vue` — only `Войти` / `Регистрация` triggers in the sidebar, rail or drawer. They share the transient Pinia controller `frontend/src/stores/authDialog.js`.
- `features/auth/components/AppAuthDialogs.vue` — the single owner of login and registration forms in `AppModalFrame`, credentials, requests, error timers and the `dndshare:request-auth` listener. It is mounted once in `AppNavigationShell`, independently of the drawer and viewport changes. Submit buttons use `--accent`; error motion respects reduced motion and timers/listeners are cleared on unmount.
- `features/auth/components/UserBoxInfo.vue`

Auth state is managed by the Pinia `account` store in `frontend/src/stores/account.js`.
Its authenticated user projection includes `hasCharacters`, which comes from
the auth API and is updated immediately after character creation or deletion so
global navigation can switch between `Создать персонажа` and `Персонажи`.

Successful login and registration set two persistent `HttpOnly`, `SameSite=Lax`
session cookies with a 30-day `Max-Age`, so authentication survives a browser
restart. The server rejects sessions older than the same 30-day lifetime and
cleans expired rows at startup. Password changes revoke previous sessions.
Logout is a state-changing `POST`, not `GET`, and deletes the current server
session and both cookies. Login is limited per client/login pair; registration is
limited per client IP.

The public character wizard dispatches `dndshare:request-auth` from its create
actions; `AppAuthDialogs` opens the regular login modal and explains that login
or registration is required to create the character. The `clone-character`
reason explains that the clone action must be repeated after signing in.
Both hints survive the switch from login to registration. The controller stores
only the selected dialog and its reason, without persistence or credentials.
Multiple sidebar triggers share one dialog; closing the drawer or resizing the
window keeps the active form and its values. Standalone routes retain their
existing shell boundary and do not mount an additional auth host.

## Возврат к работе в Compose

Два окна могут получить одинаковый ответ для списка персонажей, схемы справочника или библиотеки карт. Если первая запись в кеш опередила вторую, проигравшее окно заново читает значение с проверкой владельца. Точное совпадение считается успехом. При отличии сохранённые данные другого окна не перезаписываются. Смена владельца отменяет чтение даже при совпадении содержимого. Для правок, очередей, учётных данных и черновиков сохраняется строгая проверка версии.

При запуске браузерного клиента [BrowserEntry](../../compose/shared/src/wasmJsMain/kotlin/ru/dndshare/preview/BrowserEntry.kt) начинает проверку владельца перед созданием области рисования. [Общий интерфейс](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/App.kt) ждёт результат той же проверки. На приватном маршруте до её завершения нет гостевой боковой панели и запроса списка игровых систем для гостя. Локальные карточки персонажей не показываются до определения владельца. При недоступной сети действуют обычные ограничения срока действия локального профиля.

Когда сервер отклоняет сессию во время редактирования, клиент закрывает приватный экран. Для личного листа, создания персонажа и редактора карты он предлагает войти заново. Адрес остаётся только в памяти до отмены, принятия нового перехода или входа. Недействительная ссылка и ещё не подтверждённый переход его не сбрасывают. Если пользователь выбрал другой закрытый раздел, окно входа остаётся открытым для нового адреса. При переходе на общедоступную страницу связанное с защищённым разделом окно входа закрывается. Тот же пользователь возвращается на прерванную вкладку, другой получает свой стартовый экран. Чужой лист в режиме мастера автоматически не открывается.

При истечении профиля или смене пользователя клиент удаляет рабочий кэш прежнего владельца. [Правила отбора](../../compose/data/src/commonMain/kotlin/ru/dndshare/data/DraftRetention.kt) сохраняют документы с неотправленными правками, очереди команд с исходными идентификаторами, неподтверждённые операции создания из снимка, мастера создания, личные формы справочника, заметки и описания личности владельца в локальном зашифрованном архиве. Списки, чистые документы, формы администратора и мира, временные правки чужого листа исключены. Обычный выход сохраняет прежние проверки очередей и удаляет данные без создания архива.

Совместимость отката на 52872ac28. [Личные поля](../../compose/data/src/commonMain/kotlin/ru/dndshare/data/FormDrafts.kt) используют ключ `form:item:personal:<персонаж>:<поле>` в разделе владельца. Старый клиент включает этот раздел в архив при истечении сеанса. В формах предметов на месте personal всегда числовая редакция, пересечения ключей нет. При явном открытии поля переносится предыдущая запись `form:personal:<персонаж>:<поле>` с проверкой обеих версий. Разные незавершённые правки доступны последовательно. Чтение пометки о наличии черновика не изменяет данные.

Архив привязан к числовому идентификатору аккаунта и версии формата. Android использует [Android Keystore](../../compose/androidApp/src/main/kotlin/ru/dndshare/preview/AndroidDraftVault.kt), браузер — [неэкспортируемый ключ Web Crypto](../../compose/shared/src/wasmJsMain/kotlin/ru/dndshare/preview/BrowserDraftVault.kt), iOS — [Keychain и CryptoKit](../../compose/ios/DndShare/DndApp.swift). Ключи остаются на устройстве. После очистки данных приложения или профиля браузера восстановить архив с сервера нельзя.

Только успешный ответ сервера для того же владельца запускает восстановление. Совпадающие записи пропускаются, конфликт с более новым черновиком останавливает импорт без перезаписи. Публикация профиля и удаление архива завершают восстановление. При утрате доступа к конкретному документу действуют его собственные проверки прав. При возврате в редактор смена страницы не отменяет отправку, уже начатую фоновой очередью этого аккаунта.

## Доступ к листу по ссылке

Обычное чтение чужого листа и предпросмотр печати используют [общую проверку](../../compose/shared/src/commonMain/kotlin/ru/dndshare/preview/characters/SharedSheetAccess.kt). На первом открытии права подтверждает сам запрос документа. При возврате приложения на экран и раз в 30 секунд во время просмотра клиент запрашивает [версию листа](../api/characters.md). Если версия прежняя, документ повторно не загружается. При изменении данных остаётся выбранная вкладка. Проверка не применяется к локальному предпросмотру мастера, собственным листам и редактированию через сессию мастера.

Отказ 401, 403 или 404 скрывает чужое содержимое, в том числе открытые диалоги и печать. При 401 для вошедшего читателя клиент проверяет текущий профиль. Если аккаунт по-прежнему действителен, отзыв ссылки не завершает вход. Гость может войти прямо с экрана отказа и вернуться к исходному адресу. Временная ошибка сети не считается отзывом прав. Проверка повторяется при следующем цикле, пока документ открыт. Без связи клиент не узнает о закрытии ссылки до успешной проверки. Локальная копия листа для другого пользователя не создаётся.

## Смена пароля в Compose

Игрок указывает текущий пароль и дважды вводит новый. Форма и клиентский API проверяют от 4 до 256 кодовых точек Unicode без обрезки введённого значения. При неверном текущем пароле вход остаётся действительным. После успешной смены сервер заменяет токен в этом клиенте и отзывает остальные сеансы.

При доступной сети открытый клиент проверяет авторизацию при возврате из фона и раз в минуту при активном окне. На панели администратора интервал составляет 15 секунд. Временная ошибка сети не считается отзывом входа. Устаревший ответ не должен отменять уже обновлённый сеанс. Самостоятельного сброса забытого пароля в пользовательском API нет. Сброс администратором остаётся отдельной операцией.

В Compose при отсутствии ответа сети и наличии локальных правок используется [расписание восстановления](../document-sync.md#восстановление-связи-в-compose). Событие восстановления сети и возврат из фона запускают проверку сразу. Очередь ждёт подтверждения личности.

## Формат паролей

Пароли сохраняют текущий формат `$31$` поверх `PBKDF2WithHmacSHA1`. Параметры
нельзя менять при рефакторинге: это нарушит чтение сохранённых хэшей. Проверка
использует независимый фиксированный вектор PBKDF2/SHA1, а не только round-trip.

## Связанные страницы

[Оглавление wiki](../README.md) · [API: авторизация и аккаунт](../api/account.md) · [БД: аккаунты, карты и инфраструктура](../database/platform.md)
