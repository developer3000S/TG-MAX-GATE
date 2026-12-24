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
            pattern = "ws-api.oneme.ru",
            port = "443/tcp",
            purpose = "WebSocket-канал официального клиента MAX Web",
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
            purpose = "FCM Push (приложение работает напрямую через WebView)",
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
            tgToMaxRule = "Веб-клиент / буфер → отправка изображения",
            maxToTgRule = "tmpfs → sendPhoto",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Документ",
            tgToMaxRule = "Пересылка файла (крупные файлы → ссылка)",
            maxToTgRule = "Через веб-клиент или системное меню Поделиться",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Видео",
            tgToMaxRule = "Пересылка видео через веб-клиент / приложение",
            maxToTgRule = "tmpfs → sendVideo",
            mode = "PROXY",
            isLossy = false
        ),
        FallbackPolicyEntity(
            messageType = "Аудио / Голосовые",
            tgToMaxRule = "OGG/OPUS → аудиофайл или голосовое",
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
            tgToMaxRule = "Старше 24 ч → пометка [исправление] / [удалено]",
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
        ChecklistItemEntity("web_1", "MAX", "Выполнен вход в официальную веб-сессию MAX Web (web.max.ru)", "Автомост"),
        ChecklistItemEntity("web_2", "MAX", "Чаты и группы MAX считаны в локальную базу связок (без тел сообщений)", "Автомост"),
        ChecklistItemEntity("web_3", "MAX", "Выполнен вход в официальную веб-сессию Telegram Web (web.telegram.org/a/)", "Автомост"),
        ChecklistItemEntity("sec_2", "SECURITY", "Лимит исходящих ≤ 20 rps для защиты от флуд-блокировок", "Локально"),
        ChecklistItemEntity("sec_5", "SECURITY", "Нет внешних VPS-серверов, Telegram Bot Token и MAX Bot API", "Локально"),
        ChecklistItemEntity("sec_6", "SECURITY", "Защита от эхо-петли (cid + SHA-256 префикс, TTL 90 с) активна", "Автомост"),
        ChecklistItemEntity("egr_1", "EGRESS", "Deny-by-default egress-фильтр активен для всех доменов", "Рев. 3.0 §3.3"),
        ChecklistItemEntity("egr_2", "EGRESS", "Домены телеметрии (vk-analytics, rustore, apptracer, fcm) заблокированы", "Рев. 3.0 §6.2"),
        ChecklistItemEntity("prv_1", "PRIVACY", "Тела сообщений не пишутся в базу — только хэш и длина в аудите", "Zero-History"),
        ChecklistItemEntity("prv_3", "PRIVACY", "Режим «Не выключать экран» включён при длительном дежурстве моста", "Настройки")
    )
}
