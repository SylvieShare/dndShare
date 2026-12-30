# Проверки редактора листа

← [Матрица проверок](../testing.md)

## Броски из описаний

Для RED и V20 запустите в compose `node scripts/smoke.mjs --dev --signed-in --note-red` и `node scripts/smoke.mjs --dev --signed-in --note-v20`. Они проверяют восстановление текста после прерывания, сохранение встроенных кубиков и единственную запись по нужному пути. На Android используйте `node scripts/android-sheet-party.mjs <эмулятор> <результаты> --notes` с установленными smoke APK и перенаправленным портом 18645. В `compose-db` группа `Formula` проверяет три системы на отдельных базах.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rolls`. [Проверка уведомлений](../../compose/scripts/roll-smoke.mjs) измеряет цветную полосу таймера под курсором, после ухода курсора и при закрытии. Проверяет два локальных броска подряд, отмену короткого свайпа, закрытие одного результата и смахивание второго без повторной отправки. Движок выбирается переменной `DND_TEST_ENGINE` со значением `chromium`, `firefox` или `webkit`.

[Проверки портрета и форматирования](../features/character-editor/personality.md#проверка-редактора) охватывают смену ширины, прерванную загрузку и сохранение выделения на трёх движках.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rich-roll`. [Сценарий](../../compose/scripts/rich-roll-smoke.mjs) использует локального участника veiled и составную формулу в действии. Проверяет предпросмотр над панелью, броски из цитаты без сети и из таблицы, отсутствие изменений листа, повтор того же пакета после потери подтверждения и единственную запись в хронике. Для [Android](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/DescriptionRollTest.kt) запустите тот же сервер с `--serve`, перенаправьте порт 18645 и выполните DescriptionRollTest с `-e fixture rich-roll` в сборке smoke. Сервер должен быть новым для каждого прогона.

## Редактор описаний и экранная клавиатура

Проверка пересоздания экрана во время отправки выполняется из корня проекта через `node compose/scripts/android-sheet-delivery.mjs emulator-5580 build/ack`. Нужны чистая установка smoke с тестовым APK и перенаправление tcp:18645 на выделенном эмуляторе. [Стенд](../../compose/scripts/android-sheet-delivery.mjs) сам обслуживает локальный API. Он задерживает ответ на PATCH до нового checkAuth и проверяет одну отправку. [Тест Android](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/RichKeyboardTest.kt) сверяет HTML и одну запись в истории. [Проверки очереди](../../compose/data/src/jvmTest/kotlin/ru/dndshare/data/QueueRaceTest.kt) моделируют обрыв связи, отмену ожидающей задачи и независимость ключей.

В compose запустите `node scripts/smoke.mjs --dev --signed-in --rich-keyboard --serve`. Для [RichKeyboardTest](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/RichKeyboardTest.kt) используйте чистое приложение smoke на выделенном эмуляторе API 30 или новее с перенаправлением tcp:18645 и аргументом `-e fixture rich-keyboard`. Для каждого запуска нужен новый процесс тестового сервера. Включите экранную клавиатуру при подключённой аппаратной, по окончании верните настройку эмулятора.

Тест проверяет видимость IME, отменяет длинный текст, сохраняет строку с эмодзи и сравнивает версию и HTML после пересоздания экрана. Отдельно удаляет абзац рядом с защищённой ссылкой и сверяет исходную разметку. Кнопки нажимаются касанием. Строки передаются через Compose Test, автозамена клавиатуры не проверяется. Снимки long, edited, inline и original доступны в каталоге файлов smoke на устройстве.

Для двух одноимённых ссылок используйте тот же стенд с флагом `--rich-insertions` вместо `--rich-keyboard` и аргументом `-e fixture rich-insertions`. На экране 390 × 915 mdpi метод editOnlyTheSelectedReference проверяет меню по нажатию, удаление первой ссылки, отмену, выбор второй и сохранение с повторным открытием. В браузере `--rich-sheet` дополнительно проверяет протягивание по тексту, Escape и повторный тап в том же месте.
