# Архитектура DnD Share

Основной веб-интерфейс использует Vue 3. Сервер Go обслуживает Compose Multiplatform на new.dndshare.ru. В production frontend
встраивается в один статический Go-бинарь; PostgreSQL хранит состояние,
S3-compatible storage — изображения, аудио и файлы 3D-моделей карт. Стек и обязательные правила
изменений задаёт [README репозитория](../README.md).

[DnD Share Preview](../compose/README.md) — самостоятельная сборка Compose
Multiplatform с Android-, браузерной и iOS-оболочками. Общие экраны используют
подмодуль android-share-ui. Браузер запускает движок правил Go в Web Worker.
Для сравнения с Vue используется [локальный стенд](../compose/UI.md).
Каталог компонентов собирается отдельным приложением.

## Карта для переноса

[Краткая сводка](../compose/parity/brief.mjs) использует тот же
[реестр](../compose/parity/registry.mjs), что и проверка покрытия.
Вызов без параметров из корня показывает локальную ветку, HEAD, файлы в работе,
режим из `deploy/web-client` и текущий абзац плана. Это локальное состояние.
Для проверки опубликованной версии используйте [процедуру выпуска](deploy.md).
Аргумент `sheet` перечисляет сценарии листа. Аргумент `sheet.hp` сужает
поиск до состояния здоровья, источников правил и связанных тестов.

| Где искать | Ответственность |
| --- | --- |
| `compose/shared` и `compose/vendor/android-share-ui` | Композиция экранов и общие примитивы |
| `compose/rules` и `internal/sheetrules` | Правила клиента и общее вычислительное ядро |
| `compose/data` | Команды, локальное состояние и синхронизация |
| `internal/web` и `internal/store` | HTTP, права, транзакции и PostgreSQL |
| `frontend/src` | Эталон поведения прежнего клиента с учётом согласованных изменений листа |
| `compose/scripts` и `compose/parity` | Сценарии, снимки, реестр и критерии приёмки |

## Runtime и зависимости

`native/androidApp` содержит оболочку Capacitor/WebView и плагины SQLite,
файлов и системной интеграции. Vue/share-ui, игровые правила, Three.js и
синхронизация общие с браузером. Один frontend dist встраивается в Go и APK.
В браузере локальная база — IndexedDB, на Android — SQLite; API един.
Описание границ — [Android-клиент](features/native-client.md).

```mermaid
flowchart LR
    Browser[new.dndshare.ru · Compose Wasm] -->|HTTP API и SSE| Go[Go: net/http]
    Vue[dndshare.ru · Vue] -->|HTTP API и SSE| Go
    Browser -->|HTML, JS, Wasm| Assets[Frontend assets]
    Vue --> Assets
    Preview[Android Preview · Compose] -->|HTTP API и SSE| Go
    Preview --> Shared[Общие экраны Kotlin]
    Browser --> Shared
    Shared --> UI[android-share-ui]
    Catalog[SylvieShare UI · каталог] --> UI
    Assets --- Go
    Client[MCP-клиент] -->|JSON-RPC /mcp| Go
    Native[Android: Capacitor + общий Vue] -->|HTTP API и handbook sync| Go
    Native --> LocalDB[(Локальная SQLite)]
    Go -->|pgx| DB[(PostgreSQL)]
    Go -->|ObjectStorageService| S3[(S3-compatible storage)]
```

Frontend использует общий пакет share-ui по фиксированному Git release tag.
Локальные компоненты отвечают за доменную модель, router, состояние и API;
общие поверхности, поля и взаимодействия принадлежат пакету.

Go использует stdlib ServeMux. Файлы фич регистрируют маршруты через
registerRoutes в init(); middleware разрешает сессию, обрабатывает CORS и
паники. Неизвестные пути API и MCP возвращают 404, остальные клиентские пути
обрабатывает SPA.

## Запуск и завершение

main.go загружает конфигурацию и открывает Store. До HTTP-запуска применяется
актуальная схема: versioned runner выполняет ещё не отмеченные SQL-файлы под
PostgreSQL advisory lock. Применённые checksum защищают историю миграций.
Миграции содержат только DDL; каталоги и преобразования данных выполняются
отдельно. Существующая БД принимает структурную базу без повторного SQL, новая
получает пустую структуру.

Затем очищаются просроченные пользовательские сессии и прерываются jobs,
оставшиеся RUNNING после рестарта. Создаётся storage service и запускается
HTTP-сервер. SIGINT и SIGTERM запускают graceful shutdown с ограниченным временем.

## Путь изменения данных

| Уровень | Ответственность | Где смотреть |
| --- | --- | --- |
| UI фичи | Действие пользователя, черновик, загрузка и ошибка | frontend/src/features/ |
| Общий UI | Поверхности, поля, меню, базовые взаимодействия | share-ui и frontend/src/shared/ui/ |
| API-клиент | HTTP-запрос и обработка non-2xx | frontend/src/shared/api/ и клиенты фич |
| HTTP handler | Сессия, роль, валидация и DTO | internal/web/ |
| Store | Запросы, транзакции и проверки версий | internal/store/ |
| Хранение | Текущая схема и JSON-контракт | internal/store/schema/ и страницы БД |
| Object storage | Upload, presign, удаление объектов | internal/storage/ |

Мутирующие операции проверяют права на сервере. Для документов с технической
версией или revision контракт описывает конфликт и сохранение локального
черновика. Общий [протокол патчей](document-sync.md) обслуживает листы, карты и
состояние боя; SSE сессии передаёт разрешённые изменения состава и хроники.
Каналы показа и карт используют собственные проекции.

Игровая система и редакция аккаунта, персонажа и сессии имеют разные назначения.
Глобальный выбор задаёт поиск и навигацию; открытый лист использует собственную
редакцию. [Контракт редакций](features/rules-editions.md) описывает эти границы.

## Разработка и выпуск

Локально Vite работает на 5173 и проксирует API/MCP на Go-сервис 8080.
Production build помещает frontend в frontend/target/dist; deploy копирует его
в internal/assets/dist перед сборкой бинаря. Readiness подтверждает состояние
БД и точный commit выпущенного изменения.

Рабочие команды: [локальная разработка](../README.md#локальная-разработка),
[проверки](../README.md#проверки), [деплой и окружение](deploy.md).

## Связанные страницы

[Оглавление wiki](README.md) · [Frontend](frontend.md) · [HTTP API](api.md) · [БД](database.md) · [MCP](features/mcp.md)
