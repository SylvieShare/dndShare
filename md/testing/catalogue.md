# Проверки справочника и локальных форм

← [Матрица проверок](../testing.md)

## Выбор книг

Проверка предпочтений из compose — `node scripts/smoke.mjs --dev --prior-preferences`. Она проверяет первый запрос по прямой ссылке, переход в карточку, явную книгу, список книг, ручной сброс и перезапуск. Из корня проекта на чистом эмуляторе со smoke APK, тестовым APK и перенаправлением порта 18645 запустите `node compose/scripts/android-saved-books.mjs emulator-5580 build/books`.

## Незавершённые правки

Проверка черновиков из compose — `node scripts/smoke.mjs --dev --signed-in --catalogue-record --restore-form --interrupt-draft --restore-conflict`. Тест прерывает транзакцию IndexedDB после последней буквы, перезагружает страницу и проверяет единственное подтверждение создания. Затем проверяет сравнение с изменённой записью. Из корня проекта на выделенном чистом эмуляторе со smoke APK, тестовым APK и перенаправлением порта 18645 запустите `node compose/scripts/android-catalogue-draft.mjs emulator-5580 build/forms` для ввода, восстановления и отмены через интерфейс в трёх процессах.

Для [проверки черновиков справочника и мира](../../compose/androidApp/src/androidTest/kotlin/ru/dndshare/preview/FormRestartTest.kt) запустите AndroidJUnitRunner с `-e class ru.dndshare.preview.FormRestartTest` по очереди с `-e phase hold`, `-e phase resume` и `-e phase verify`. Между этапами остановите только тестовое приложение `ru.dndshare.preview.smoke`, сохранив данные. Сверьте идентификаторы процессов в `am_proc_start`. Тест использует настоящую SQLite и синтетический транспорт, который разрешает только чтение. Он проверяет сравнение изменившегося документа, повторное открытие, отзыв роли и изоляцию другой сессии.

## Локальная копия

В каталоге compose запустите `node scripts/smoke.mjs --dev --signed-in --offline-handbook`.
Проверяются восстановление удалённого блока, одновременная публикация в двух вкладках,
прерванная транзакция и открытие словаря без сети. На эмуляторе проверьте
[повторное открытие после остановки сервера](../../compose/scripts/android-handbook-offline.mjs).
