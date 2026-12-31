# Проверки мира сессии и таймеров

← [Матрица проверок](../testing.md)

## Таймеры сессии

В compose запустите `node scripts/smoke.mjs --dev --signed-in --timer-create` для [создания и проверки видимости](../../compose/scripts/timer-create.mjs) и отдельно `--timer-windows` для управления окнами. Для проверки на выделенном эмуляторе со smoke APK, тестовым APK и перенаправлением tcp:18645 выполните из корня `node compose/scripts/android-timer-create.mjs emulator-5580 build/timers`. [Сценарий PostgreSQL](../../internal/web/timer_visibility_integration_test.go) проверяет права, паузу, изменение времени, возобновление после истечения и удаление. Метки срока и последней правки сравниваются в системе времени базы. Проверяется точное равенство `remainingMs` и `max(0, endsAt - serverTime)` для идущих таймеров, включая публичный ответ и повторный запуск после истечения.

## Изображения мира и задания

В compose выполните `node scripts/smoke.mjs --dev --signed-in --world-reference` для [ссылки NPC](../../compose/scripts/world-reference.mjs). Добавьте `--reference-retry` для первого пустого ответа или `--reference-race` для перехода по расе. Для проверки на выделенном эмуляторе со smoke APK, тестовым APK и перенаправлением tcp:18645 из корня выполните `node compose/scripts/android-world-reference.mjs emulator-5580 build/world-check`. [Стенд](../../compose/scripts/android-world-reference.mjs) использует тот же тестовый справочник и проверяет отсутствие повторной загрузки мира.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --world-image`. [Проверка](../../compose/scripts/world-image.mjs) использует локальные данные и три цветные полосы для проверки кадрирования. Она сверяет отмену, повтор, сохранение чужих изменений и выбор задания на ширинах 390, 834 и 1440. Движок выбирается через `DND_TEST_ENGINE`. Для проверки прав, версий и удаления последней ссылки на файл используйте [TestDocumentMutationsPostgres/world_images](../../internal/web/session_world_images_integration_test.go) с временной БД. Хранилище объектов заменено локальным тестовым сервером.
