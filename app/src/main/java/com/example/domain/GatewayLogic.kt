package com.example.domain

import java.security.SecureRandom

enum class MessageErrorClass(val label: String) {
    RETRYABLE("Повторяемая"),
    PERMANENT("Постоянная"),
    FALLBACK("Деградация")
}

data class SplitResult(
    val parts: List<String>,
    val totalChars: Int,
    val wasSplit: Boolean
)

data class FormattingConversionResult(
    val converted: String,
    val fallbacks: List<String>
)

data class ErrorClassification(
    val errorClass: MessageErrorClass,
    val explanation: String,
    val action: String
)

object GatewayLogic {
    const val MAX_TEXT_LIMIT = 4000
    const val TG_TEXT_LIMIT = 4096
    const val MAX_SAFE_RPS = 20
    const val MAX_API_CEILING_RPS = 30
    const val EDIT_DELETE_TTL_HOURS = 24
    const val WEBHOOK_AUTO_UNSUB_HOURS = 8

    private val linkCodeChars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    /**
     * Splits Telegram text (up to 4096+ chars) into MAX-compliant chunks <= 4000 chars
     * with suffix " (i/N)" when split, matching Rev 2.0 §4 and §11.
     */
    fun splitForMax(text: String, limit: Int = MAX_TEXT_LIMIT): SplitResult {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return SplitResult(emptyList(), 0, false)
        }
        if (cleaned.length <= limit) {
            return SplitResult(listOf(cleaned), cleaned.length, false)
        }

        // Reserve room for " (12/12)" suffix safely
        val reservedSuffix = 10
        val chunkLimit = (limit - reservedSuffix).coerceAtLeast(100)
        val rawChunks = mutableListOf<String>()
        var remaining = cleaned

        while (remaining.isNotEmpty()) {
            if (remaining.length <= chunkLimit) {
                rawChunks.add(remaining)
                break
            }
            var cut = remaining.lastIndexOf('\n', chunkLimit)
            if (cut < chunkLimit / 2) {
                cut = remaining.lastIndexOf(' ', chunkLimit)
            }
            if (cut < chunkLimit / 2) {
                cut = chunkLimit
            }
            rawChunks.add(remaining.substring(0, cut).trimEnd())
            remaining = remaining.substring(cut).trimStart()
        }

        val total = rawChunks.size
        val formatted = rawChunks.mapIndexed { index, part ->
            "$part (${index + 1}/$total)"
        }
        return SplitResult(formatted, cleaned.length, true)
    }

    /**
     * Converts Telegram MarkdownV2/HTML constructs into MAX markup, degrading
     * unsupported elements (spoilers, block quotes, custom emoji) to plain text.
     */
    fun convertTelegramToMaxFormatting(input: String): FormattingConversionResult {
        var out = input
        val fallbacks = mutableListOf<String>()

        // HTML underline <u>...</u> or MarkdownV2 __...__ -> MAX ++...++
        if (out.contains(Regex("<u>(.*?)</u>", RegexOption.DOT_MATCHES_ALL))) {
            out = out.replace(Regex("<u>(.*?)</u>", RegexOption.DOT_MATCHES_ALL), "++$1++")
        }
        if (out.contains(Regex("__(.*?)__", RegexOption.DOT_MATCHES_ALL))) {
            out = out.replace(Regex("__(.*?)__", RegexOption.DOT_MATCHES_ALL), "++$1++")
        }

        // Spoilers ||...|| or <tg-spoiler> -> plain text fallback
        if (out.contains(Regex("\\|\\|(.*?)\\|\\|", RegexOption.DOT_MATCHES_ALL))) {
            out = out.replace(Regex("\\|\\|(.*?)\\|\\|", RegexOption.DOT_MATCHES_ALL), "$1")
            fallbacks.add("spoiler → plain text")
        }
        if (out.contains(Regex("<tg-spoiler>(.*?)</tg-spoiler>", RegexOption.DOT_MATCHES_ALL))) {
            out = out.replace(Regex("<tg-spoiler>(.*?)</tg-spoiler>", RegexOption.DOT_MATCHES_ALL), "$1")
            fallbacks.add("tg-spoiler → plain text")
        }

        // Blockquotes -> quote prefix
        if (out.contains(Regex("^>\\s?", RegexOption.MULTILINE))) {
            out = out.replace(Regex("^>\\s?", RegexOption.MULTILINE), "│ ")
            fallbacks.add("blockquote → текстовый префикс")
        }

        // Custom emoji HTML tags -> plain text fallback
        if (out.contains(Regex("<tg-emoji[^>]*>(.*?)</tg-emoji>"))) {
            out = out.replace(Regex("<tg-emoji[^>]*>(.*?)</tg-emoji>"), "$1")
            fallbacks.add("custom emoji → обычный символ")
        }

        // Telegram user mention link -> max:// hint
        if (out.contains("tg://user?id=")) {
            out = out.replace("tg://user?id=", "max://user/")
        }

        return FormattingConversionResult(out, fallbacks.distinct())
    }

    /**
     * Classifies MAX/Telegram API errors by both HTTP status and MAX error code
     * (handles HTTP 200 + success:false quirk from Rev 2.0 §2 & §11).
     */
    fun classifyError(httpStatus: Int, code: String?): ErrorClassification {
        val normalizedCode = code?.trim()?.lowercase().orEmpty()
        return when {
            httpStatus == 429 -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "Превышен лимит запросов (Rate limit)",
                "Пауза строго по заголовку Retry-After"
            )
            httpStatus >= 500 -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "Серверная ошибка внешнего API (HTTP $httpStatus)",
                "Экспоненциальный backoff (2 с → 15 мин)"
            )
            normalizedCode == "attachment.not.ready" -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "Медиафайл ещё обрабатывается на стороне MAX",
                "Повторить POST /messages после паузы"
            )
            normalizedCode == "errors.process.attachment.movie.not.owner" -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "Известный дефект обработки видео в MAX",
                "Повторная загрузка через POST /uploads"
            )
            normalizedCode in setOf("chat.denied", "not.found", "dialog.not.found", "forbidden") ->
                ErrorClassification(
                    MessageErrorClass.PERMANENT,
                    "Нет прав или чат недоступен ($normalizedCode)",
                    "Перенос в DLQ без автоповтора; проверить права бота"
                )
            normalizedCode == "proto.payload" || httpStatus == 400 -> ErrorClassification(
                MessageErrorClass.PERMANENT,
                "Некорректный формат запроса ($normalizedCode)",
                "Проверить схему конвертации и матрицу fallback"
            )
            normalizedCode.startsWith("unknown.attachment") -> ErrorClassification(
                MessageErrorClass.FALLBACK,
                "Неподдерживаемый тип вложения",
                "Отправить заглушку [вложение не перенесено]"
            )
            httpStatus == 200 && normalizedCode.isNotEmpty() -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "MAX вернул HTTP 200 с success:false ($normalizedCode)",
                "Классифицировано по полю code (не по HTTP-статусу)"
            )
            else -> ErrorClassification(
                MessageErrorClass.RETRYABLE,
                "Временная ошибка доставки",
                "Повторить в пределах 12 попыток"
            )
        }
    }

    fun generateLinkCode(length: Int = 8): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(linkCodeChars[secureRandom.nextInt(linkCodeChars.length)])
        }
        return "MX-${sb.substring(0, 4)}-${sb.substring(4)}"
    }

    fun buildIdempotencyKey(platform: String, chatId: String, messageId: String): String {
        return "${platform.lowercase()}:$chatId:$messageId"
    }

    /**
     * Checks host against a list of allowlist patterns (supports leading wildcard "*.")
     * and explicit blocked patterns. Deny-by-default per Rev 3.0 §3.3.
     */
    fun matchesDomainPattern(host: String, pattern: String): Boolean {
        val cleanHost = host.trim().lowercase().substringBefore(":").removePrefix("https://").removePrefix("http://").substringBefore("/")
        val cleanPattern = pattern.trim().lowercase().substringBefore(":")
        if (cleanHost.isEmpty() || cleanPattern.isEmpty()) return false
        return if (cleanPattern.startsWith("*.")) {
            val suffix = cleanPattern.removePrefix("*.")
            cleanHost == suffix || cleanHost.endsWith(".$suffix")
        } else {
            cleanHost == cleanPattern
        }
    }

    fun normalizeHost(input: String): String {
        return input.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore(":")
    }
}
