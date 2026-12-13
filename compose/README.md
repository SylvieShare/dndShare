# DnD Share Preview

Отдельное приложение на Compose Multiplatform. Android, Wasm и iOS запускают одну функцию `DndApp` из `shared/src/commonMain`. Android-пакет `ru.dndshare.preview` устанавливается рядом с действующим клиентом, не читает его cookies, базу или очередь изменений. Действующий APK и сайт продолжают использовать Vue.

## Что работает

Главная страница, адаптивное меню, карточки разделов и окно сведений. На Android из окна сведений доступна работа с APK. Кнопки разделов открывают соответствующие страницы на dndshare.ru в системном браузере. Вход, справочник, редакторы, синхронизация, музыка и 3D ещё не перенесены в Compose.

Визуальный образец — текущие [главная страница](../frontend/src/views/PageMain.vue) и [компоненты домашнего экрана](../frontend/src/features/home/components/). Сборка берёт цвета, отступы, размеры навигации и радиусы из [токенов](../design/tokens.json). Изображения, Cormorant Garamond, векторные иконки и лицензии используются из исходных каталогов проекта. Превью внутри карточек упрощены, навигация содержит только доступные переходы. Для сверки нужны одинаковые данные, ширина окна и масштаб текста. Исторический Android-клиент полезен для проверки механик. За оформление отвечает актуальный веб.

Базовые компоненты, адаптивная боковая панель и роли оформления приходят из приватной [android-share-ui](https://github.com/SylvieShare/android-share-ui). Её ревизию фиксирует Git. Новый общий примитив добавляется в библиотеку, после проверок приложение обновляет ссылку на коммит. Доменная логика остаётся в приложении.

## Сборка

Нужны JDK 25 и Android SDK 37. Из корня репозитория выполните `git submodule update --init --recursive -- compose/vendor/android-share-ui`, затем перейдите в каталог `compose`. Для доступа к подмодулю нужны права чтения на GitHub. Команды для Windows:

~~~powershell
.\gradlew.bat :androidApp:assembleDebug :androidApp:testDebugUnitTest :androidApp:lintDebug
.\gradlew.bat :shared:testAndroidHostTest :shared:wasmJsBrowserDistribution
.\gradlew.bat :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64
~~~

APK находится в `androidApp/build/outputs/apk/debug/`. Каталог `shared/build/dist/wasmJs/productionExecutable/` отдавайте по HTTP с MIME `application/wasm`. На Mac откройте `ios/DndShare.xcodeproj`, выберите симулятор Apple Silicon или настройте подпись для iPhone. Скрипт Xcode собирает и подключает DndKit. Компиляция Kotlin на Windows проверяет исходники, для линковки, проверки Swift и запуска потребуется Xcode.

## Обновление Android

Новая оболочка не принимает OTA-пакеты веб-интерфейса. В меню «О приложении» можно выбрать локальный APK. Код проверяет имя пакета, подпись и рост versionCode. Установку подтверждает пользователь через системный установщик Android. Если нужна настройка источника, после возврата нажмите кнопку установки ещё раз.

По умолчанию сетевой канал выключен. Для сборки с каналом задайте Gradle-свойство `-PpreviewUpdateFeed=https://example.org/preview/android.json`, заменив пример на адрес канала. При открытии окна сведений приложение проверит версию. Файл описания содержит строки `applicationId`, `versionName`, `apk`, `sha256` и целое число `versionCode`. APK с указанным именем лежит в том же каталоге по HTTPS. Для скачанного файла дополнительно сверяются SHA-256 в нижнем регистре и версия из описания. Редиректы не допускаются. Сначала загружайте подписанный APK, затем меняйте описание. Сборка Preview не публикует файлы и не переключает действующий канал обновлений.

Варианты для редактора карт описаны в [плане проверки 3D](../plans/compose-map-renderer.md).
