# Проверки мира сессии и таймеров

← [Матрица проверок](../testing.md)

## Перенос позиции ведущего

Из compose запустите `node scripts/smoke.mjs --dev --signed-in --prior-session`.
Проверьте вкладку, историю связей без старых заголовков, раскрытые локации и камеру.
В отдельном запуске добавьте `--prior-combat` для возврата к графу глав без запроса
сцен. С `--prior-deleted` тест удаляет сцену между чтением главы и запросом блоков.
После повторного входа запрос блоков не повторяется. Во всех трёх случаях
запрещена отправка изменений графа.

На чистом эмуляторе API 37 со smoke APK, тестовым APK и перенаправлением порта
18645 выполните из корня `node compose/scripts/android-story-recovery.mjs emulator-5580 build/story`.
В двух процессах проверяются закладка SQLite и переход к родительской главе.

## Подгонка графа

В compose выполните `node scripts/smoke.mjs --dev --signed-in --prior-session --prior-fit`.
После переноса из Vue сценарий включает «Вписать» при ширине 390, разворачивает
окно до 1440, возвращает прежний размер и перезагружает страницу. При ручном
приближении автоматический режим отключается. В логе должны быть три значения
масштаба. В штатной фикстуре ожидаются 44,5%, 100% и 51,2%.

На отдельном чистом эмуляторе со smoke APK, тестовым APK и перенаправлением
18645 запустите из корня `node compose/scripts/android-story-fit.mjs emulator-5580 build/fit`.
Проверьте два последовательных запуска и отсутствие записи графа на сервер.

## Таймеры сессии

В compose запустите `node scripts/smoke.mjs --dev --signed-in --timer-create` для [создания и проверки видимости](../../compose/scripts/timer-create.mjs) и отдельно `--timer-windows` для управления окнами. Для проверки на выделенном эмуляторе со smoke APK, тестовым APK и перенаправлением tcp:18645 выполните из корня `node compose/scripts/android-timer-create.mjs emulator-5580 build/timers`. [Сценарий PostgreSQL](../../internal/web/timer_visibility_integration_test.go) проверяет права, паузу, изменение времени, возобновление после истечения и удаление. Метки срока и последней правки сравниваются в системе времени базы. Проверяется точное равенство `remainingMs` и `max(0, endsAt - serverTime)` для идущих таймеров, включая публичный ответ и повторный запуск после истечения.

В `--timer-windows` события скрытия и возврата идут в одной задаче браузера. До очередного опроса клиент должен прочитать истёкший таймер и отобразить результат красным без отправки команд. В `--display-privacy` задержите ответ о показе после возврата и проверьте, что старое письмо исчезло. Аналог на Android — [переход Activity через CREATED и RESUMED](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/DisplayPrivacyTest.kt). Эти проверки не моделируют глубокий сон телефона.

## Изображения мира и задания

В compose выполните `node scripts/smoke.mjs --dev --signed-in --world-reference` для [ссылки NPC](../../compose/scripts/world-reference.mjs). Добавьте `--reference-retry` для первого пустого ответа или `--reference-race` для перехода по расе. Для проверки на выделенном эмуляторе со smoke APK, тестовым APK и перенаправлением tcp:18645 из корня выполните `node compose/scripts/android-world-reference.mjs emulator-5580 build/world-check`. [Стенд](../../compose/scripts/android-world-reference.mjs) использует тот же тестовый справочник и проверяет отсутствие повторной загрузки мира.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --world-image`. [Проверка](../../compose/scripts/world-image.mjs) использует локальные данные и три цветные полосы для проверки кадрирования. Она сверяет отмену, повтор, сохранение чужих изменений и выбор задания на ширинах 390, 834 и 1440. Движок выбирается через `DND_TEST_ENGINE`. Для проверки прав, версий и удаления последней ссылки на файл используйте [TestDocumentMutationsPostgres/world_images](../../internal/web/session_world_images_integration_test.go) с временной БД. Хранилище объектов заменено локальным тестовым сервером.
