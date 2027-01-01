# Проверки редактора листа

← [Матрица проверок](../testing.md)

## Броски из описаний

Для RED и V20 запустите в compose `node scripts/smoke.mjs --dev --signed-in --note-red` и `node scripts/smoke.mjs --dev --signed-in --note-v20`. Они проверяют восстановление текста после прерывания, сохранение встроенных кубиков и единственную запись по нужному пути. На Android используйте `node scripts/android-sheet-party.mjs <эмулятор> <результаты> --notes` с установленными smoke APK и перенаправленным портом 18645. В `compose-db` группа `Formula` проверяет три системы на отдельных базах.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rolls`. [Проверка уведомлений](../../compose/scripts/roll-smoke.mjs) измеряет цветную полосу таймера под курсором, после ухода курсора и при закрытии. Проверяет два локальных броска подряд, отмену короткого свайпа, закрытие одного результата и смахивание второго без повторной отправки. Движок выбирается переменной `DND_TEST_ENGINE` со значением `chromium`, `firefox` или `webkit`.

[Проверки портрета и форматирования](../features/character-editor/personality.md#проверка-редактора) охватывают смену ширины, прерванную загрузку и сохранение выделения на трёх движках.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rich-roll`. [Сценарий](../../compose/scripts/rich-roll-smoke.mjs) использует локального участника veiled и составную формулу в действии. Проверяет предпросмотр над панелью, броски из цитаты без сети и из таблицы, отсутствие изменений листа, повтор того же пакета после потери подтверждения и единственную запись в хронике. Для [Android](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/DescriptionRollTest.kt) запустите тот же сервер с `--serve`, перенаправьте порт 18645 и выполните DescriptionRollTest с `-e fixture rich-roll` в сборке smoke. Сервер должен быть новым для каждого прогона.

## Верхняя панель D&D

Для визуального сравнения откройте сцены `sheet-health,sheet-armor,sheet-speed,sheet-initiative,sheet-proficiency,sheet-dice,sheet-states,sheet-roll` в visual-review на phone, tablet и desktop. Проверьте содержимое окна, включая название навыка и источники КД. Изменение изображения само по себе этого не гарантирует.

Сценарий `--metrics` проверяет, что бросок мастерства персонажа четвёртого уровня отправляет +2 и не сохраняет лист. Android EquipmentSourceTest проверяет тяжёлый доспех без щита. Для него запустите `node compose/scripts/android-armor.mjs SERIAL OUT` на эмуляторе со smoke и androidTest, с пробросом порта 18645.

Для проверки выбора состояний используйте тот же стенд с `node compose/scripts/android-conditions.mjs SERIAL OUT`. Выберите «След», отфильтруйте по «Книге игрока» и отметьте «Покров». После сброса должны остаться две отметки. На Android проверьте отмену без записи, в браузере через `--metrics` сохранение обоих идентификаторов одним изменением.

Запускайте сетевой поиск через `node scripts/smoke.mjs --dev --handbook-results` из compose в гостевом режиме. Синтетическая выдача на 86 записей существует только на маршруте поиска. Для проверки локальной копии используйте `node scripts/smoke.mjs --dev --signed-in --offline-handbook`. У авторизованного пользователя поиск может обслуживаться из локального снимка.

## Редактор описаний и экранная клавиатура

Проверка пересоздания экрана во время отправки выполняется из корня проекта через `node compose/scripts/android-sheet-delivery.mjs emulator-5580 build/ack`. Нужны чистая установка smoke с тестовым APK и перенаправление tcp:18645 на выделенном эмуляторе. [Стенд](../../compose/scripts/android-sheet-delivery.mjs) сам обслуживает локальный API. Он задерживает ответ на PATCH до нового checkAuth и проверяет одну отправку. [Тест Android](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/RichKeyboardTest.kt) сверяет HTML и одну запись в истории. [Проверки очереди](../../compose/data/src/jvmTest/kotlin/ru/dndshare/data/QueueRaceTest.kt) моделируют обрыв связи, отмену ожидающей задачи и независимость ключей.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rich-keyboard --serve`. Для [RichKeyboardTest](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/RichKeyboardTest.kt) используйте чистое приложение smoke на выделенном эмуляторе API 30 или новее с перенаправлением tcp:18645 и аргументом `-e fixture rich-keyboard`. Для каждого запуска нужен новый процесс тестового сервера. Включите экранную клавиатуру при подключённой аппаратной, по окончании верните настройку эмулятора.

Тест проверяет видимость IME, отменяет длинный текст, сохраняет строку с эмодзи и сравнивает версию и HTML после пересоздания экрана. Отдельно удаляет абзац рядом с защищённой ссылкой и сверяет исходную разметку. Кнопки нажимаются касанием. Строки передаются через Compose Test, автозамена клавиатуры не проверяется. Снимки long, edited, inline и original доступны в каталоге файлов smoke на устройстве.

Для двух одноимённых ссылок используйте тот же стенд с флагом `--rich-insertions` вместо `--rich-keyboard` и аргументом `-e fixture rich-insertions`. На экране 390 × 915 mdpi метод editOnlyTheSelectedReference проверяет меню по нажатию, удаление первой ссылки, отмену, выбор второй и сохранение с повторным открытием. В браузере `--rich-sheet` дополнительно проверяет протягивание по тексту, Escape и повторный тап в том же месте.

## Переход между боем и памяткой

В compose запустите `node scripts/smoke.mjs --dev --signed-in --combat-routes`.
Проверьте старую ссылку, переключение в обоих направлениях, перезагрузку,
переход к бою из дневника и единственное создание личного дневника владельца.
На чистом эмуляторе API 37 со smoke APK, тестовым APK и перенаправлением
18645 выполните из корня проекта `node compose/scripts/android-combat-routes.mjs emulator-5580 build/combat`.
Пересоздание экрана проверяется отдельно в каждом режиме. Простое открытие
боя не должно создавать дневник.

## Перенос между секциями инвентаря

Из compose запустите `node scripts/smoke.mjs --dev --signed-in --inventory-grid`.
На 834 перенесите мел в девятую ячейку футляра. На 390 поменяйте мел с верёвкой.
Во время следующего переноса смените ширину на 500. После возврата на 834
должны сохраниться идентификаторы, количества и номера ячеек. На чистом
эмуляторе API 37 со smoke APK, тестовым APK и перенаправлением порта 18645
выполните из корня `node compose/scripts/android-inventory-grid.mjs emulator-5580 build/bags`.

Перед переносом эталона запустите из корня `node frontend/scripts/character-rules-fixtures.mjs --check`.
При изменении правил проверьте различия сгенерированного файла в
`native/fixtures`, затем синхронизируйте `compose/fixtures/reference/character-rules.json`.
Сверка `node compose/parity/check.mjs --compare-vue` проверяет обе копии и
вычисление исходных примеров Vue. Для автономной сборки Compose исходники Vue
по-прежнему не нужны.
