package com.example.data.local

/**
 * Exact specification reference data extracted from Rev 2.0 & Rev 3.0.
 * Zero fake chat histories or simulated user messages.
 */
object SpecSeedData {

    val egressRules: List<EgressRuleEntity> = listOf(
        // ALLOWLIST (Rev 3.0 §3.3)
        EgressRuleEntity(
            pattern = "web.max.ru",
            port = "443/tcp",
            purpose = "Официальная веб-авторизация MAX (номер / QR-код)",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "web.telegram.org",
            port = "443/tcp",
            purpose = "Официальная веб-авторизация Telegram (номер / QR-код)",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "platform-api2.max.ru",
            port = "443/tcp",
            purpose = "Официальный MAX Bot API (нужен CA Минцифры)",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "api.telegram.org",
            port = "443/tcp",
            purpose = "Официальный Telegram Bot API",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "acme-v02.api.letsencrypt.org",
            port = "443/tcp",
            purpose = "Выпуск и автообновление TLS-сертификатов",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "gu-st.ru",
            port = "443/tcp",
            purpose = "Цепочка доверия Russian Trusted CA (Минцифры)",
            ruleType = "ALLOW"
        ),
        EgressRuleEntity(
            pattern = "*.max.ru",
            port = "443/tcp",
            purpose = "Поддомены платформы MAX (проверка CDN upload на этапе 3.5)",
            ruleType = "ALLOW",
            isEnabled = false
        ),
        // EXPLICIT BLOCKLIST (Rev 3.0 §3.3)
        EgressRuleEntity(
            pattern = "tracker-api.vk-analytics.ru",
            port = "any",
            purpose = "Аналитика VK (запрещена для серверного шлюза)",
            ruleType = "BLOCK"
        ),
        EgressRuleEntity(
            pattern = "*.rustore.ru",
            port = "any",
            purpose = "Телеметрия RuStore SDK",
            ruleType = "BLOCK"
        ),
        EgressRuleEntity(
            pattern = "sdk-api.apptracer.ru",
            port = "any",
            purpose = "AppTracer SDK мониторинг клиента",
            ruleType = "BLOCK"
        ),
        EgressRuleEntity(
            pattern = "*.firebaseio.com",
            port = "any",
            purpose = "Мобильная инфраструктура Firebase",
            ruleType = "BLOCK"
        ),
        EgressRuleEntity(
            pattern = "fcm.googleapis.com",
            port = "any",
            purpose = "FCM Push (шлюз использует только webhook)",
            ruleType = "BLOCK"
        ),
        EgressRuleEntity(
            pattern = "dns.google",
            port = "443/tcp",
            purpose = "DoH в обход системного резолвера",
            ruleType = "BLOCK"
        )
    )

    val fallbackPolicies: List<FallbackPolicyEntity> = listOf(
        FallbackPolicyEntity(
            messageType = "Текст",
            tgToMaxRule = "TG 4096 → MAX 4000, разбиение с суффиксом (1/N)",
            maxToTgRule = "Прямой маппинг",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Форматирование",
            tgToMaxRule = "MarkdownV2/HTML → MAX (++подчёркнутый++, max://user/id); спойлер и цитаты → plain text",
            maxToTgRule = "Обратная конвертация; неизвестные сущности → plain text",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Фото",
            tgToMaxRule = "tmpfs → POST /uploads (type=image) → attachment",
            maxToTgRule = "tmpfs → sendPhoto",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Документ",
            tgToMaxRule = "uploads (type=file), до 4 ГБ; больше → dropped",
            maxToTgRule = "Cloud Bot API ≤ 50 МБ (локальный сервер до 2 ГБ)",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Видео",
            tgToMaxRule = "uploads (type=video); ретрай при attachment.not.ready / movie.not.owner",
            maxToTgRule = "tmpfs → sendVideo",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Аудио / Голосовые",
            tgToMaxRule = "OGG/OPUS → ffmpeg при необходимости → uploads (type=audio)",
            maxToTgRule = "sendVoice / sendAudio (не-OGG → ffmpeg)",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Видео-кружки",
            tgToMaxRule = "Конвертация в обычный видеофайл",
            maxToTgRule = "Отправка как обычное видео (кружок ботом не поддерживается)",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Стикеры",
            tgToMaxRule = "webp → PNG; tgs/webm → GIF или заглушка [стикер]",
            maxToTgRule = "В MAX стикеры отсутствуют",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Геолокация",
            tgToMaxRule = "Текст 📍 lat, lon + ссылка на карту",
            maxToTgRule = "Текст с координатами + ссылка",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Контакт",
            tgToMaxRule = "Текст + vCard-файл",
            maxToTgRule = "Текст + vCard-файл",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Опросы",
            tgToMaxRule = "Текст «Опрос: … / варианты 1..N» без переноса голосов",
            maxToTgRule = "В MAX опросы отсутствуют",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Реакции",
            tgToMaxRule = "По умолчанию отключены (опционально — служебный текст)",
            maxToTgRule = "В MAX реакции отсутствуют",
            mode = "BLOCK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Reply / цитата",
            tgToMaxRule = "Префикс-цитата первой строки (сквозного reply нет)",
            maxToTgRule = "Префикс-цитата первой строки",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Редактирование / удаление",
            tgToMaxRule = "PUT/DELETE /messages; старше 24 ч → [исправление] / [удалено]",
            maxToTgRule = "editMessageText / deleteMessage",
            mode = "FALLBACK",
            isLossy = true
        ),
        FallbackPolicyEntity(
            messageType = "Альбомы (media group)",
            tgToMaxRule = "Буфер 1–2 с → одно сообщение MAX с массивом attachments",
            maxToTgRule = "Разбор attachments → sendMediaGroup",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Неизвестное вложение / HLS",
            tgToMaxRule = "Попытка как file → заглушка [вложение типа X не перенесено] + метрика",
            maxToTgRule = "Потоковые HLS/RTMP не переносятся (ссылка, если публична)",
            mode = "FALLBACK",
            isLossy = true
        )
    )

    val checklistItems: List<ChecklistItemEntity> = listOf(
        ChecklistItemEntity("max_1", "MAX", "Бот MAX прошёл модерацию, токен получен, права read_all_messages + write выданы", "Рев. 2.0 §14"),
        ChecklistItemEntity("max_2", "MAX", "Подписка POST /subscriptions активна, заголовок X-Max-Bot-Api-Secret проверяется", "Рев. 2.0 §6.2"),
        ChecklistItemEntity("max_3", "MAX", "Watchdog переподписки (8 ч автоотписки) проверен, интервал 15 мин", "Рев. 2.0 §7.4"),
        ChecklistItemEntity("max_4", "MAX", "Ошибки MAX классифицируются по code при HTTP 200 success:false", "Рев. 2.0 §11"),
        ChecklistItemEntity("max_5", "MAX", "Определены фактические CDN-хосты POST /uploads для egress-allowlist", "Рев. 3.0 §6.4"),
        ChecklistItemEntity("sec_1", "SECURITY", "Оба webhook на HTTPS:443 (TLS 1.3), CA Минцифры в trust store", "Рев. 3.0 §3.4"),
        ChecklistItemEntity("sec_2", "SECURITY", "Лимит исходящих в MAX ≤ 20 rps, Redis maxmemory-policy noeviction", "Рев. 2.0 §7.2"),
        ChecklistItemEntity("sec_3", "SECURITY", "VPS: LUKS, firewall (443 + WireGuard), non-root read_only контейнеры", "Рев. 2.0 §6.1"),
        ChecklistItemEntity("sec_4", "SECURITY", "Админ-панель слушает только WireGuard (10.8.0.0/24), пароль + TOTP", "Рев. 2.0 §8"),
        ChecklistItemEntity("sec_5", "SECURITY", "В репозитории нет спекулятивных endpoint'ов (POST /api/, mtproto://, max.ru/ws)", "Рев. 3.0 §6.3"),
        ChecklistItemEntity("egr_1", "EGRESS", "Deny-by-default egress-фильтр активен на всех контейнерах", "Рев. 3.0 §3.3"),
        ChecklistItemEntity("egr_2", "EGRESS", "Домены телеметрии (vk-analytics, rustore, apptracer, fcm) заблокированы", "Рев. 3.0 §6.2"),
        ChecklistItemEntity("prv_1", "PRIVACY", "Тела сообщений не персистентны; purge-job (5 мин) и tmpfs проверены", "Рев. 2.0 §5.3"),
        ChecklistItemEntity("prv_2", "PRIVACY", "Шифрованные бэкапы маппингов (age/restic) вынесены за пределы VPS", "Рев. 2.0 §5.1"),
        ChecklistItemEntity("prv_3", "PRIVACY", "Правовая оценка трансграничной передачи ПДн (ст. 12 152-ФЗ) выполнена", "Рев. 2.0 §6.3")
    )
}
