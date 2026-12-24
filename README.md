# TG-MAX Шлюз (Android)

Android-приложение для работы с **MAX Web** и **Telegram Web** из одного интерфейса и **автоматического дублирования сообщений прямо внутри телефона** — без VPS, без Telegram Bot Token и без MAX Bot API.

## Архитектура и основные возможности

### 1. Автоматический локальный мост MAX Web ↔ Telegram Web (`WebBridgeManager`)
- **Постоянные веб-сессии:** `MainActivity` владеет экземплярами WebView для официальных веб-клиентов **MAX** (`https://web.max.ru/`) и **Telegram Web A** (`https://web.telegram.org/a/`). Обе сессии сохраняются при переключении вкладок приложения.
- **MAX Web (`wss://ws-api.oneme.ru/websocket`, JSON `ver: 11`):**
  - Пассивное считывание метаданных чатов и контактов (`opcode: 19/53/48/32`) для быстрого создания связок без хранения переписки.
  - Приём входящих сообщений в реальном времени по `opcode: 128` (`cmd: 0`) в RAM-очередь только для активных связок.
  - Прямая отправка исходящих сообщений по `opcode: 64` через активный WebSocket с отслеживанием `seq` и `cid`.
- **Telegram Web A (`https://web.telegram.org/a/`):**
  - Опрос видимых последних сообщений открытого чата по `data-message-id` с первичным baseline при первом сканировании, чтобы не дублировать старую историю.
  - Отправка исходящих сообщений через переключение `location.hash`, вставку текста в `#editable-message-text` и отправку кнопкой/клавишей `Enter`.
- **Защита от эхо-петель (Anti-Echo):**
  - Кольцо отправленных `cid` в MAX Web и оперативная карта `SHA-256`-префиксов с **TTL 90 секунд** предотвращают циклическое дублирование сообщений.
- **Настройки работы моста (вкладка «Аудит» → «Настройки»):**
  - Переключатель **«Автоматический мост MAX ↔ TG»**.
  - Опция **«Не выключать экран»** (`WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`) для непрерывного дежурства.
  - Интервал проверки очереди: **2 / 3 / 5 / 10 сек.** (по умолчанию **3 сек.**).
  - **Ограничение Android/Play Policy:** автоматическое дублирование работает, пока приложение открыто на экране (фоновые разрешения `FOREGROUND_SERVICE_*` не запрашиваются).
- **Устойчивость WebView:**
  - Внедряемые JS-скрипты не используют `IndexedDB`, `document.body.textContent`, `innerText` и обход fiber-дерева; по умолчанию используется аппаратный рендер (`LAYER_TYPE_NONE`) и корректная обработка сбоев renderer-процесса.

### 2. Связки чатов, ручная пересылка и синхронизация истории
- **Связки (`chat_mappings`):** поиск, фильтры, выбор считанных чатов MAX и Telegram, включение/пауза автодублирования.
- **Мост ручной пересылки (`RelayBridgeSheet`):**
  - Поддержка системного меню **«Поделиться» → «TG-MAX Шлюз»** (`Intent.ACTION_SEND`, `text/plain`) и вставки из буфера обмена.
  - Прямая отправка через `WebBridgeManager`, либо передача в установленные приложения MAX (`ru.oneme.app`) и Telegram (`org.telegram.messenger`, `org.thunderdog.challegram`).
  - Конвертация разметки **Telegram ↔ MAX** и автоматическое разбиение длинных сообщений **4096 → 4000 символов** с суффиксом `(1/N)`.
- **Синхронизация старых сообщений (`HistorySyncSheet`):** пакетная отправка фрагментов истории напрямую через `WebBridgeManager` в выбранную связку.

### 3. Консоль контроля и Zero-History
- **Приватность Zero-History:** содержимое сообщений не сохраняется в Room (`maxtg_gateway_metadata.db`, v3) — в аудит и очередь ошибок **DLQ** попадают только метаданные (направление, длина, число частей, `SHA-256`-префикс).
- **Egress-фильтр (`deny-by-default`):** allowlist включает `web.max.ru`, `web.telegram.org`, `ws-api.oneme.ru`, `gu-st.ru`, `acme-v02.api.letsencrypt.org` (и опционально `*.max.ru`); домены телеметрии (`tracker-api.vk-analytics.ru`, `*.rustore.ru`, `sdk-api.apptracer.ru`, `*.firebaseio.com`, `fcm.googleapis.com`, `dns.google`) заблокированы.
- **Матрица конвертации и чек-лист:** 16 правил fallback/деградации типов сообщений, чек-лист готовности локального моста и экспорт журнала аудита.
- **Удалённые интеграции:** поддержка внешнего VPS, WireGuard, Telegram Bot Token, webhooks и MAX Bot API (`platform-api2.max.ru`) полностью удалена. При сохранении настроек и запуске базы устаревшие ключи, правила `api.telegram.org` / `platform-api2.max.ru`, старые пункты чек-листа и записи `BOT_API` автоматически очищаются.

## Технологический стек

- **Язык:** Kotlin
- **UI:** Jetpack Compose, Material Design 3, локальные шрифты `Inter` и `JetBrains Mono`
- **Архитектура:** MVVM (`ViewModel` + `StateFlow`), Repository, `WebBridgeManager` (Activity-scoped)
- **Локальное хранение (только метаданные и настройки):** Room (v3) + DataStore Preferences
- **Сеть:** OkHttp с `EgressGuardInterceptor` (для проверок и соблюдения egress-политики)
- **Минимальная версия Android:** API 24 (Android 7.0)
- **Целевая версия SDK:** API 37

## Ключевые модули

- `app/src/main/java/com/example/MainActivity.kt` — владеет `WebBridgeManager`, управляет `FLAG_KEEP_SCREEN_ON`, освобождает WebView в `onDestroy()`.
- `app/src/main/java/com/example/ui/bridge/WebBridgeManager.kt` — постоянные WebView MAX/Telegram, WS-хуки `opcode 128/64`, опрос/отправка Telegram Web A, anti-echo и `tickRelay()`.
- `app/src/main/java/com/example/ui/GatewayApp.kt` — синхронизация связок и настроек с `WebBridgeManager`, цикл `LaunchedEffect` с интервалом `relayIntervalSec`.
- `app/src/main/java/com/example/ui/screens/` — `DashboardScreen`, `SessionsScreen`, `MappingsScreen`, `DlqScreen`, `SecurityScreen`, `AuditSettingsScreen`.
- `app/src/main/java/com/example/ui/components/` — `RelayBridgeSheet`, `HistorySyncSheet`, `ChatPickerSheet` и общие UI-компоненты.
- `app/src/main/java/com/example/data/` — Room (`GatewayDatabase`, `SpecSeedData`), `GatewaySettingsStore` (DataStore), `GatewayRepository`, `EgressGuardInterceptor`.

## Разрешения и соответствие политикам

Приложение использует минимальный набор разрешений:
- `INTERNET` и `ACCESS_NETWORK_STATE` — работа с официальными веб-клиентами MAX Web и Telegram Web.
- Точечные `<queries>` для пакетов `ru.oneme.app`, `org.telegram.messenger`, `org.thunderdog.challegram` и `ACTION_SEND` (`text/plain`) без `QUERY_ALL_PACKAGES`.

Опасные и запрещённые разрешения (`FOREGROUND_SERVICE_*`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `BIND_ACCESSIBILITY_SERVICE`, `READ_SMS`, `RECEIVE_SMS`, `REQUEST_INSTALL_PACKAGES`) **не используются**.

## Сборка APK

### Быстрая сборка через `build.sh`

```bash
chmod +x build.sh
./build.sh
```

Доступные режимы:

```bash
./build.sh all       # Debug и Release APK (по умолчанию)
./build.sh debug     # Только Debug APK
./build.sh release   # Только Release APK
```

### Подпись Release APK

Конфигурация `release` в `app/build.gradle.kts` ожидает upload-ключ из переменных окружения:

```bash
export KEYSTORE_PATH=/путь/к/my-upload-key.jks   # по умолчанию ./my-upload-key.jks
export STORE_PASSWORD=пароль_хранилища
export KEY_PASSWORD=пароль_ключа
./build.sh release
```

> Никогда не добавляйте `.jks`-ключи и пароли в систему контроля версий.

### Пути готовых файлов

- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk`
- **Release APK:** `app/build/outputs/apk/release/app-release.apk`

### Сборка вручную через Gradle

```bash
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

## Примечания по безопасности

- В приложении не используются сторонние серверы-посредники, бот-токены или неофициальные REST API; обмен идёт напрямую через официальные веб-сессии пользователя.
- WebView работает с `allowFileAccess = false`, `allowContentAccess = false`, `MIXED_CONTENT_NEVER_ALLOW` и строгим allowlist доменов авторизации MAX и Telegram (`max.ru`, `web.max.ru`, `oneme.ru`, `vk.com`, `vk.ru`, `gosuslugi.ru`, `telegram.org`, `web.telegram.org`, `t.me` и др.).
- Проверка TLS никогда не отключается: для `web.max.ru` на некоторых устройствах может потребоваться установка корневого сертификата Минцифры (Russian Trusted CA). При SSL-ошибке предлагается открыть сайт в системном браузере или официальном приложении.
