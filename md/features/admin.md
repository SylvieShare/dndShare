# Admin panel

`/admin` доступен пользователям с подходящими ролями. Frontend находится в
`frontend/src/features/admin`, Go routes — в `internal/web/admin.go` и
`internal/web/jobs*.go`.

## Sections

- статистика;
- пользователи и роли;
- server logs;
- background jobs и история запусков;
- [ошибки страниц](error-reports.md): снимки, одобрение обработки, вопросы,
  результат, архив и повторное открытие.

Актуальные роли: `ADMIN`, `HANDBOOK_ADMIN`, `ERROR_REPORT_REVIEWER` и
`ERROR_REPORT_AUTO_APPROVE`. ADMIN также видит всплывающую очередь репортов;
роль reviewer даёт этот обзор без доступа ко всей админке. Роли управления
шаблонами нет: character settings находятся в frontend code registry.

`ViewAdmin` сохраняет выбранный раздел в query-параметре. На desktop разделы
находятся в отдельной вертикальной navigation surface; на viewport до 760px
она превращается в sticky горизонтальный tab rail с прокруткой, а содержимое
занимает всю ширину. Tablist поддерживает стрелки, Home/End и roving focus.

## Users and logs

`internal/web/admin.go` регистрирует endpoints управления ролями, сброса
пароля, просмотра/удаления logs и статистики. Опасные операции подтверждаются
через общий `ConfirmDialog`; browser confirm/alert не используется.

## Админ-джобы

Реестр `internal/web/jobs.go` получает jobs через `registerJob(code, name,
description, handler)`. Реализации разделены по `jobs_handlers.go` и
`job_*.go`; `job_run` хранит историю, progress, result/error и cooperative
cancellation.

В актуальном реестре:

- `recount` — пересчитывает counts справочника;
- `bestiary-import` — импортирует/обновляет бестиарий; изображение существа
  регистрируется как системная растровая иконка item, отдельно от rules JSON.

Одноразовых jobs по преобразованию форматов персонажа, bindings или spell
classes нет. Такие изменения выполняются через MCP или явно запускаемые
операции с данными. `internal/store/schema/*.sql` содержит только DDL.

Чтобы добавить регулярную job:

1. реализовать handler с `context.Context` и progress reporter;
2. зарегистрировать его в `init()` через `registerJob`;
3. не добавлять startup-преобразования данных; структурный DDL принадлежит migrator;
4. проверить cancellation и отображение result/error в `AdminJobs.vue`.

## Локальная диагностика Compose

Раздел администрирования и окно «О приложении» показывают кнопку ошибок, если у администратора в этом сеансе были сбои. В памяти хранятся счётчики не более чем 30 категорий. Клиент отмечает ответы HTTP 5xx и категории исключений при загрузке и действиях. В браузере учитываются также необработанные исключения, отклонённые Promise и ошибки ресурсов. Тексты ошибок, адреса, тела запросов и идентификаторы документов не записываются. Очистка ручная или при выходе из аккаунта. Счётчики не отправляются на сервер.

## Связанные страницы

[Оглавление wiki](../README.md)
