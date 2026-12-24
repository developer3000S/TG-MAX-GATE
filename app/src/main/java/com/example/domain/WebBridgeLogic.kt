package com.example.domain

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Pure, testable helpers for the on-device MAX Web <-> Telegram Web bridge.
 * Keeps anti-echo matching, ID normalization, text cleanup, and sync diagnostics
 * deterministic and free of Android framework dependencies.
 */
object WebBridgeLogic {
    const val ANTI_ECHO_TTL_MS = 180_000L
    const val MAX_ANTI_ECHO_ENTRIES = 320

    private val ZERO_WIDTH_REGEX = Regex("""[\u200B-\u200D\uFEFF\u00AD]""")
    private val TRAILING_EDITED_REGEX = Regex("""\s*(?:изменено|edited|ред\.)\s*$""", RegexOption.IGNORE_CASE)
    private val TRAILING_TIME_REGEX = Regex("""\s*\d{1,2}:\d{2}(\s*[APap][Mm])?\s*$""")
    private val TRAILING_CHECKMARK_REGEX = Regex("""[\s✓✔☑]+$""")
    private val MARKDOWN_MARKER_REGEX = Regex("""(\*\*|__|~~|\+\+|`)""")
    private val MULTI_WS_REGEX = Regex("""[\s\u00A0]+""")
    private val COMPACT_STRIP_REGEX = Regex("""[\s\u00A0\p{Punct}│>]+""")

    fun normalizeChatId(raw: String?): String =
        raw.orEmpty().trim().removePrefix("#").lowercase()

    fun canonicalId(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .removePrefix("#")
            .removePrefix("@")
            .removePrefix("https://web.max.ru/chat/")
            .removePrefix("http://web.max.ru/chat/")
            .removePrefix("https://web.max.ru/")
            .removePrefix("http://web.max.ru/")
            .removePrefix("https://max.ru/")
            .removePrefix("http://max.ru/")
            .removePrefix("https://t.me/")
            .removePrefix("http://t.me/")
            .removePrefix("t.me/")
            .trim('/')
            .lowercase()
    }

    fun idsMatch(a: String?, b: String?): Boolean {
        val na = normalizeChatId(a)
        val nb = normalizeChatId(b)
        if (na.isNotEmpty() && na == nb) return true
        val ca = canonicalId(a)
        val cb = canonicalId(b)
        if (ca.isNotEmpty() && ca == cb) return true
        val numA = ca.removePrefix("-100").removePrefix("-")
        val numB = cb.removePrefix("-100").removePrefix("-")
        if (numA.isNotEmpty() && numA == numB && numA.all { it.isDigit() }) {
            return true
        }
        return false
    }

    /**
     * Normalizes visible DOM message text by stripping invisible chars, trailing checkmarks,
     * timestamps, and "edited" markers while collapsing whitespace.
     */
    fun normalizeMessageText(raw: String?): String {
        var s = raw.orEmpty()
            .replace(ZERO_WIDTH_REGEX, "")
            .replace(MULTI_WS_REGEX, " ")
            .trim()
        repeat(2) {
            s = s.replace(TRAILING_CHECKMARK_REGEX, "").trim()
            s = s.replace(TRAILING_EDITED_REGEX, "").trim()
            s = s.replace(TRAILING_TIME_REGEX, "").trim()
            s = s.replace(TRAILING_CHECKMARK_REGEX, "").trim()
        }
        return s
    }

    fun textHash(text: String): String {
        val norm = normalizeMessageText(text)
            .replace(MARKDOWN_MARKER_REGEX, "")
            .replace(MULTI_WS_REGEX, " ")
            .trim()
            .lowercase()
            .take(240)
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * Whitespace- and punctuation-insensitive hash so DOM extractions that collapse
     * line breaks or strip formatting markers still match the sent payload.
     */
    fun compactTextHash(text: String): String {
        val norm = normalizeMessageText(text)
            .replace(MARKDOWN_MARKER_REGEX, "")
            .replace(COMPACT_STRIP_REGEX, "")
            .lowercase()
            .take(240)
        val digest = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray())
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun antiEchoKey(direction: String, chatId: String, text: String): String {
        val can = canonicalId(chatId)
        val num = can.removePrefix("-100").removePrefix("-")
        val keyId = if (num.isNotEmpty() && num.all { it.isDigit() }) num else can
        return "$direction:$keyId:${textHash(text)}"
    }

    fun antiEchoCompactKey(direction: String, chatId: String, text: String): String {
        val can = canonicalId(chatId)
        val num = can.removePrefix("-100").removePrefix("-")
        val keyId = if (num.isNotEmpty() && num.all { it.isDigit() }) num else can
        return "$direction:$keyId:c:${compactTextHash(text)}"
    }

    fun isEcho(
        antiEchoMap: Map<String, Long>,
        direction: String,
        chatId: String,
        text: String,
        nowMs: Long
    ): Boolean {
        val key = antiEchoKey(direction, chatId, text)
        val ts = antiEchoMap[key]
        if (ts != null && (nowMs - ts) in 0..ANTI_ECHO_TTL_MS) return true
        val cKey = antiEchoCompactKey(direction, chatId, text)
        val cTs = antiEchoMap[cKey]
        return cTs != null && (nowMs - cTs) in 0..ANTI_ECHO_TTL_MS
    }

    fun pruneAntiEcho(antiEchoMap: MutableMap<String, Long>, nowMs: Long) {
        val cutoff = nowMs - ANTI_ECHO_TTL_MS
        val it = antiEchoMap.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value < cutoff) it.remove()
        }
        while (antiEchoMap.size > MAX_ANTI_ECHO_ENTRIES) {
            val oldest = antiEchoMap.entries.firstOrNull()?.key ?: break
            antiEchoMap.remove(oldest)
        }
    }

    /**
     * Determines whether a WebView main-frame error should replace the active screen.
     * Transient cancellations (-999 / ERR_ABORTED) or duplicate errors on already-loaded
     * SPAs should not blow away the user's open session.
     */
    fun isFatalMainFrameError(errorCode: Int, description: String): Boolean {
        val d = description.lowercase()
        if (errorCode == -999 || d.contains("err_aborted") || d.contains("cancelled")) return false
        if (d.contains("unsupported_scheme") || d.contains("unknown_url_scheme")) return false
        return true
    }

    /**
     * Returns true when auth detection should keep the persisted logged-in state
     * (never auto-logout due to a transient SPA boot scan; only explicit reset logs out).
     */
    fun mergeLoggedInFlag(persisted: Boolean, detected: Boolean): Boolean = persisted || detected

    /**
     * Builds a user-readable bridge readiness summary for MAX->TG / TG->MAX directions.
     */
    fun computeBridgeHint(
        autoRelayEnabled: Boolean,
        maxWsConnected: Boolean,
        tgReady: Boolean,
        tgOpenChatId: String,
        activeMappingsCount: Int
    ): String = when {
        !autoRelayEnabled -> "Автомост на паузе. Включите переключатель для автоматического дублирования."
        activeMappingsCount == 0 -> "Нет активных связок. Создайте связку во вкладке «Связки»."
        !maxWsConnected -> "MAX WebSocket не подключён. Откройте MAX во вкладке «Сессии» и войдите в аккаунт."
        !tgReady -> "Telegram Web ещё не готов. Откройте Telegram во вкладке «Сессии» и войдите в аккаунт."
        tgOpenChatId.isBlank() -> "MAX → TG работает. Для TG → MAX откройте нужный чат в Telegram Web."
        else -> "Мост готов: MAX → TG (WebSocket) и TG → MAX (чат $tgOpenChatId)."
    }

    fun decodeJsonObject(raw: String?): JSONObject? = runCatching {
        if (raw.isNullOrBlank() || raw == "null") return null
        val trimmed = raw.trim()
        val decoded = runCatching { JSONTokener(trimmed).nextValue() }.getOrNull()
        when (decoded) {
            is JSONObject -> decoded
            is String -> JSONObject(decoded)
            else -> JSONObject(trimmed)
        }
    }.getOrNull()

    fun decodeJsonArray(raw: String?): JSONArray? = runCatching {
        if (raw.isNullOrBlank() || raw == "null") return null
        val trimmed = raw.trim()
        val decoded = runCatching { JSONTokener(trimmed).nextValue() }.getOrNull()
        when (decoded) {
            is JSONArray -> decoded
            is String -> JSONArray(decoded)
            else -> JSONArray(trimmed)
        }
    }.getOrNull()
}
