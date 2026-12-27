# Декодер Basis Universal для Wasm

Файлы `basis_transcoder.js` и `basis_transcoder.wasm` перенесены без изменения из [three 0.187.0](https://www.npmjs.com/package/three/v/0.187.0), путь `examples/jsm/libs/basis/`. Для клиента требуется только декодер KTX2. Рендерер написан на Kotlin.

При обновлении сверяйте версию и целостность исходного пакета, заменяйте оба файла вместе, проверяйте [лицензию three](three.txt) и [лицензию Basis Universal](../basis/LICENSE). Обновите [SHA-256](checksums.json) и проверьте загрузку BasisLZ и UASTC. Проверка архитектуры сверяет контрольные суммы, сборка включает обе лицензии.
