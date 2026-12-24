# TG-MAX Шлюз (Android)

Android-приложение для работы с **MAX** и **Telegram** из одного интерфейса, безопасной пересылки сообщений без хранения истории и опционального администрирования Bot API-шлюза (Ревизия 3.0).

## Основные возможности

- **Веб-сессии (обычная авторизация без создания бота):**
  - Встроенные изолированные WebView-вкладки для официальных веб-клиентов **MAX** (`https://web.max.ru/`) и **Telegram** (`https://web.telegram.org/a/`) с входом по номеру телефона или QR-коду.
  - Сессии сохраняются между переключениями; на широких экранах (планшеты/складные устройства) доступен режим двух панелей.
  - Строгая политика TLS: при ошибках сертификата (например, отсутствие корневого сертификата Минцифры для `web.max.ru`) проверка никогда не отключается — предлагается открыть сайт в системном браузере или официальном приложении.
- **Мост пересылки сообщений (Zero-History):**
  - Поддержка системного меню **«Поделиться» → «TG-MAX Шлюз»** (`Intent.ACTION_SEND`, `text/plain`) и вставки из буфера обмена.
  - Автоматическая конвертация разметки **Telegram → MAX** (подчёркивание, деградация спойлеров/цитат/кастомных эмодзи) и разбиение длинных сообщений **4096 → 4000 символов** с суффиксом `(1/N)`.
  - Прямая передача в установленные приложения MAX (`ru.oneme.app`) и Telegram (`org.telegram.messenger`, `org.thunderdog.challegram`) либо через системный выбор приложений.
  - Содержимое переписки не сохраняется в базе данных — в аудит попадают только направление, длина, число частей и SHA-256-префикс.
- **Опциональная консоль Bot API / VPS (Ревизия 3.0):**
  - Связки чатов (`chat_mappings`) с поиском, фильтрами и генератором link-кодов для диалогов `user↔бот`.
  - Проверка подписок Watchdog для `https://platform-api2.max.ru/` (`GET/POST /subscriptions`, заголовок `Authorization`, учёт `HTTP 200 + success:false`) и `https://api.telegram.org/` (`getWebhookInfo`), а также `/health` на VPS через WireGuard.
  - Очередь метаданных **DLQ** и классификатор ошибок (`attachment.not.ready`, `movie.not.owner`, `chat.denied`, `429`, `proto.payload`) без хранения тел сообщений.
  - **Egress-фильтр** `deny-by-default` с allowlist (включая `web.max.ru`, `web.telegram.org`, `platform-api2.max.ru`, `api.telegram.org`) и явной блокировкой телеметрии (`tracker-api.vk-analytics.ru`, `*.rustore.ru`, `sdk-api.apptracer.ru`, `*.firebaseio.com`, `fcm.googleapis.com`, `dns.google`).
  - Интерактивная матрица fallback (16 типов сообщений), чек-лист готовности к production и экспорт журнала аудита (`admin_audit_log`).

## Технологический стек

- **Язык:** Kotlin
- **UI:** Jetpack Compose, Material Design 3, локальные шрифты `Inter` и `JetBrains Mono`
- **Архитектура:** MVVM (`ViewModel` + `StateFlow`), Repository
- **Локальное хранение (только метаданные и настройки):** Room + DataStore Preferences
- **Сеть:** OkHttp с собственным `EgressGuardInterceptor`
- **Минимальная версия Android:** API 24 (Android 7.0)
- **Целевая версия SDK:** API 37

## Разрешения и соответствие политикам

Приложение использует минимальный набор разрешений:
- `INTERNET` и `ACCESS_NETWORK_STATE` — работа с официальными веб-клиентами и Bot API.
- Точечные `<queries>` для пакетов `ru.oneme.app`, `org.telegram.messenger`, `org.thunderdog.challegram` (без `QUERY_ALL_PACKAGES`).

Запрещённые разрешения (`BIND_NOTIFICATION_LISTENER_SERVICE`, `BIND_ACCESSIBILITY_SERVICE`, `READ_SMS`, `RECEIVE_SMS`, `REQUEST_INSTALL_PACKAGES`) **не используются**.

## Сборка APK

### Быстрая сборка через `build.sh`

Сделайте скрипт исполняемым (однократно) и запустите:

```bash
chmod +x build.sh
./build.sh
```

Скрипт поддерживает режимы:

```bash
./build.sh all       # Debug и Release APK (по умолчанию)
./build.sh debug     # Только Debug APK
./build.sh release   # Только Release APK
```

### Подпись Release APK

Конфигурация `release` в `app/build.gradle.kts` ожидает upload-ключ со следующими переменными окружения:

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

- В проекте отсутствуют спекулятивные или неофициальные endpoint'ы (`POST /api/`, `mtproto://`, `max.ru/ws`).
- WebView работает с отключённым доступом к файлам (`allowFileAccess = false`, `allowContentAccess = false`), запрещённым смешанным контентом (`MIXED_CONTENT_NEVER_ALLOW`) и строгим allowlist доменов авторизации MAX/Telegram.
- Проверка TLS никогда не обходится; для работы с `platform-api2.max.ru` и `web.max.ru` на некоторых устройствах может потребоваться установка корневого сертификата Минцифры (Russian Trusted CA).
