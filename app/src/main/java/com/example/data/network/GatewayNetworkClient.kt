package com.example.data.network

import com.example.domain.ChatDiscoveryResult
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class EndpointCheckResult(
    val service: String,
    val host: String,
    val ok: Boolean,
    val httpStatus: Int?,
    val latencyMs: Long,
    val summary: String,
    val detail: String,
    val needsRussianCaHint: Boolean = false
)

/**
 * Real HTTP client strictly aligned with Rev 2.0/3.0 official contracts:
 * - MAX Bot API: https://platform-api2.max.ru/ (Authorization header, checks HTTP 200 success:false)
 * - Telegram Bot API: https://api.telegram.org/bot<token>/
 * - Self-hosted VPS Admin API (WireGuard)
 * Explicitly contains NO speculative endpoints (no POST /api/, no mtproto://, no max.ru/ws).
 */
class GatewayNetworkClient(
    private val allowedHostsProvider: () -> Set<String>,
    private val blockedPatternsProvider: () -> Set<String>,
    private val onEgressBlocked: (String) -> Unit
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .addInterceptor(
                EgressGuardInterceptor(
                    allowedHostsProvider = allowedHostsProvider,
                    blockedPatternsProvider = blockedPatternsProvider,
                    onHostBlocked = onEgressBlocked
                )
            )
            .build()
    }

    suspend fun checkMaxBotSubscription(
        token: String,
        expectedWebhookUrl: String
    ): EndpointCheckResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext EndpointCheckResult(
                service = "MAX Bot API",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = 0,
                summary = "Токен не задан",
                detail = "Укажите токен бота MAX в Настройках (передаётся в заголовке Authorization)"
            )
        }
        val url = "https://platform-api2.max.ru/subscriptions"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", cleanToken)
            .get()
            .build()
        val start = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (json != null && json.has("success") && !json.optBoolean("success", true)) {
                        val code = json.optString("code", "unknown")
                        val cls = GatewayLogic.classifyError(response.code, code)
                        return@withContext EndpointCheckResult(
                            service = "MAX Bot API",
                            host = "platform-api2.max.ru",
                            ok = false,
                            httpStatus = response.code,
                            latencyMs = latency,
                            summary = "HTTP 200 · success:false ($code)",
                            detail = "${cls.explanation}. ${cls.action}"
                        )
                    }
                    val subs = json?.optJSONArray("subscriptions")
                    val count = subs?.length() ?: 0
                    val hasTarget = expectedWebhookUrl.isBlank() || (0 until count).any { i ->
                        subs?.optJSONObject(i)?.optString("url") == expectedWebhookUrl.trim()
                    }
                    EndpointCheckResult(
                        service = "MAX Bot API",
                        host = "platform-api2.max.ru",
                        ok = hasTarget,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = if (hasTarget) "Подписок: $count (активно)" else "Целевой webhook не найден",
                        detail = if (hasTarget) {
                            "Связь с platform-api2.max.ru подтверждена"
                        } else {
                            "Подписок: $count, но $expectedWebhookUrl отсутствует — требуется POST /subscriptions"
                        }
                    )
                } else {
                    val code = runCatching { JSONObject(raw).optString("code") }.getOrNull()
                    val cls = GatewayLogic.classifyError(response.code, code)
                    EndpointCheckResult(
                        service = "MAX Bot API",
                        host = "platform-api2.max.ru",
                        ok = false,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = "HTTP ${response.code}${if (!code.isNullOrBlank()) " · $code" else ""}",
                        detail = cls.explanation
                    )
                }
            }
        } catch (e: SSLHandshakeException) {
            EndpointCheckResult(
                service = "MAX Bot API",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = System.currentTimeMillis() - start,
                summary = "Ошибка TLS / доверия CA",
                detail = "Добавьте корневой сертификат Минцифры (Russian Trusted CA) в доверенное хранилище для platform-api2.max.ru.",
                needsRussianCaHint = true
            )
        } catch (e: IOException) {
            EndpointCheckResult(
                service = "MAX Bot API",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = System.currentTimeMillis() - start,
                summary = if (e is EgressBlockedException) "Блокировка Egress" else "Нет соединения",
                detail = e.localizedMessage ?: "Ошибка сети"
            )
        }
    }

    suspend fun resubscribeMaxWebhook(
        token: String,
        webhookUrl: String,
        webhookSecret: String
    ): EndpointCheckResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        val cleanUrl = webhookUrl.trim()
        if (cleanToken.isEmpty() || !cleanUrl.startsWith("https://")) {
            return@withContext EndpointCheckResult(
                service = "MAX Webhook",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = 0,
                summary = "Требуется токен и HTTPS URL",
                detail = "С 25.05.2026 MAX принимает только HTTPS на порту 443 с доверенным сертификатом"
            )
        }
        val bodyJson = JSONObject().apply {
            put("url", cleanUrl)
            put(
                "update_types",
                org.json.JSONArray(
                    listOf(
                        "message_created",
                        "message_edited",
                        "message_removed",
                        "bot_started",
                        "message_callback"
                    )
                )
            )
            if (webhookSecret.isNotBlank()) {
                put("secret", webhookSecret.trim())
            }
        }
        val request = Request.Builder()
            .url("https://platform-api2.max.ru/subscriptions")
            .header("Authorization", cleanToken)
            .post(bodyJson.toString().toRequestBody(jsonMedia))
            .build()
        val start = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val successFlag = json?.optBoolean("success", response.isSuccessful) ?: response.isSuccessful
                if (response.isSuccessful && successFlag) {
                    EndpointCheckResult(
                        service = "MAX Webhook",
                        host = "platform-api2.max.ru",
                        ok = true,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = "Подписка восстановлена",
                        detail = "POST /subscriptions для $cleanUrl выполнен успешно"
                    )
                } else {
                    val code = json?.optString("code", "").orEmpty()
                    val cls = GatewayLogic.classifyError(response.code, code)
                    EndpointCheckResult(
                        service = "MAX Webhook",
                        host = "platform-api2.max.ru",
                        ok = false,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = "Отказ подписки${if (code.isNotBlank()) " · $code" else ""}",
                        detail = cls.explanation
                    )
                }
            }
        } catch (e: SSLHandshakeException) {
            EndpointCheckResult(
                service = "MAX Webhook",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = System.currentTimeMillis() - start,
                summary = "Ошибка TLS / CA Минцифры",
                detail = "Требуется доверие сертификату Russian Trusted CA",
                needsRussianCaHint = true
            )
        } catch (e: IOException) {
            EndpointCheckResult(
                service = "MAX Webhook",
                host = "platform-api2.max.ru",
                ok = false,
                httpStatus = null,
                latencyMs = System.currentTimeMillis() - start,
                summary = "Ошибка сети",
                detail = e.localizedMessage ?: "Не удалось выполнить запрос"
            )
        }
    }

    suspend fun checkTelegramWebhook(token: String): EndpointCheckResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext EndpointCheckResult(
                service = "Telegram Bot API",
                host = "api.telegram.org",
                ok = false,
                httpStatus = null,
                latencyMs = 0,
                summary = "Токен не задан",
                detail = "Укажите токен Telegram-бота (от @BotFather) в Настройках"
            )
        }
        val request = Request.Builder()
            .url("https://api.telegram.org/bot$cleanToken/getWebhookInfo")
            .get()
            .build()
        val start = System.currentTimeMillis()
        try {
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (response.isSuccessful && json?.optBoolean("ok", false) == true) {
                    val result = json.optJSONObject("result")
                    val hookUrl = result?.optString("url").orEmpty()
                    val pending = result?.optInt("pending_update_count", 0) ?: 0
                    val lastErr = result?.optString("last_error_message").orEmpty()
                    EndpointCheckResult(
                        service = "Telegram Bot API",
                        host = "api.telegram.org",
                        ok = hookUrl.isNotBlank() && lastErr.isBlank(),
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = if (hookUrl.isNotBlank()) "Webhook активен · очередь: $pending" else "Webhook не задан",
                        detail = if (lastErr.isNotBlank()) "Последняя ошибка: $lastErr" else hookUrl.ifBlank { "Используйте setWebhook для production" }
                    )
                } else {
                    val desc = json?.optString("description") ?: "HTTP ${response.code}"
                    EndpointCheckResult(
                        service = "Telegram Bot API",
                        host = "api.telegram.org",
                        ok = false,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = "Ошибка API (${response.code})",
                        detail = desc
                    )
                }
            }
        } catch (e: IOException) {
            EndpointCheckResult(
                service = "Telegram Bot API",
                host = "api.telegram.org",
                ok = false,
                httpStatus = null,
                latencyMs = System.currentTimeMillis() - start,
                summary = if (e is EgressBlockedException) "Блокировка Egress" else "Нет соединения",
                detail = e.localizedMessage ?: "Ошибка сети"
            )
        }
    }

    suspend fun checkVpsHealth(vpsBaseUrl: String, adminToken: String): EndpointCheckResult =
        withContext(Dispatchers.IO) {
            val cleanBase = vpsBaseUrl.trim().trimEnd('/')
            if (cleanBase.isEmpty()) {
                return@withContext EndpointCheckResult(
                    service = "VPS Admin API",
                    host = "10.8.0.1",
                    ok = false,
                    httpStatus = null,
                    latencyMs = 0,
                    summary = "Адрес VPS не указан",
                    detail = "Укажите адрес админки в сети WireGuard (например https://10.8.0.1:8081)"
                )
            }
            val host = GatewayLogic.normalizeHost(cleanBase)
            val reqBuilder = Request.Builder().url("$cleanBase/health").get()
            if (adminToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${adminToken.trim()}")
            }
            val start = System.currentTimeMillis()
            try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    val latency = System.currentTimeMillis() - start
                    EndpointCheckResult(
                        service = "VPS Admin API",
                        host = host,
                        ok = response.isSuccessful,
                        httpStatus = response.code,
                        latencyMs = latency,
                        summary = if (response.isSuccessful) "Онлайн ($latency мс)" else "HTTP ${response.code}",
                        detail = if (response.isSuccessful) "Шлюз отвечает через WireGuard" else "Проверьте токен и доступность :8081"
                    )
                }
            } catch (e: IOException) {
                EndpointCheckResult(
                    service = "VPS Admin API",
                    host = host,
                    ok = false,
                    httpStatus = null,
                    latencyMs = System.currentTimeMillis() - start,
                    summary = if (e is EgressBlockedException) "Добавьте хост в allowlist" else "VPS недоступен",
                    detail = e.localizedMessage ?: "Убедитесь, что WireGuard-туннель активен"
                )
            }
        }

    /**
     * Discovers available MAX chats strictly via official Bot API metadata:
     * 1. GET /chats (may be disabled/restricted in newer MAX Bot API revisions)
     * 2. Fallback: GET /updates?limit=100 (extracts unique chat IDs/titles only, never message text)
     */
    suspend fun discoverMaxChats(token: String): ChatDiscoveryResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext ChatDiscoveryResult(
                ok = false,
                requiresToken = true,
                statusNote = "Токен MAX-бота не задан. Войдите в MAX во вкладке «Сессии», чтобы подтянуть список чатов, или введите ID вручную."
            )
        }

        val collected = LinkedHashMap<String, DiscoveredChat>()
        var chatsEndpointNote = ""

        try {
            val chatsReq = Request.Builder()
                .url("https://platform-api2.max.ru/chats")
                .header("Authorization", cleanToken)
                .get()
                .build()

            client.newCall(chatsReq).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (response.isSuccessful && json?.optBoolean("success", true) != false) {
                    val arr = json?.optJSONArray("chats")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = optAnyId(obj, "chat_id", "id")
                            if (id.isBlank()) continue
                            val title = obj.optString("title").ifBlank {
                                obj.optString("name").ifBlank { "Чат MAX $id" }
                            }
                            val rawType = obj.optString("type").lowercase()
                            val mappedType = mapMaxChatType(rawType)
                            val link = obj.optString("link").orEmpty()
                            collected[id] = DiscoveredChat(
                                id = id,
                                title = title.trim(),
                                chatType = mappedType,
                                platform = MessengerTarget.MAX,
                                source = ChatSource.BOT_API,
                                detail = link
                            )
                        }
                    }
                    if (collected.isNotEmpty()) {
                        return@withContext ChatDiscoveryResult(
                            chats = collected.values.toList(),
                            ok = true,
                            statusNote = "Загружено из MAX Bot API (/chats): ${collected.size}"
                        )
                    }
                    chatsEndpointNote = "/chats вернул пустой список"
                } else {
                    val code = json?.optString("code").orEmpty()
                    chatsEndpointNote = if (code.isNotBlank()) {
                        "/chats: HTTP ${response.code} ($code)"
                    } else {
                        "/chats: HTTP ${response.code}"
                    }
                }
            }

            // Fallback: inspect metadata from recent bot updates (never reading message body text)
            val updatesReq = Request.Builder()
                .url("https://platform-api2.max.ru/updates?limit=100")
                .header("Authorization", cleanToken)
                .get()
                .build()

            client.newCall(updatesReq).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (response.isSuccessful && json?.optBoolean("success", true) != false) {
                    val updates = json?.optJSONArray("updates")
                    if (updates != null) {
                        for (i in 0 until updates.length()) {
                            val upd = updates.optJSONObject(i) ?: continue
                            val msg = upd.optJSONObject("message")
                            val recipient = msg?.optJSONObject("recipient")
                            val chatObj = upd.optJSONObject("chat")
                            val id = optAnyId(upd, "chat_id")
                                .ifBlank { optAnyId(recipient, "chat_id") }
                                .ifBlank { optAnyId(chatObj, "chat_id", "id") }
                            if (id.isBlank()) continue
                            val rawType = (recipient?.optString("chat_type").orEmpty())
                                .ifBlank { chatObj?.optString("type").orEmpty() }
                                .lowercase()
                            val title = (chatObj?.optString("title").orEmpty())
                                .ifBlank { upd.optJSONObject("user")?.optString("name").orEmpty() }
                                .ifBlank { "Чат MAX $id" }
                            if (!collected.containsKey(id)) {
                                collected[id] = DiscoveredChat(
                                    id = id,
                                    title = title.trim(),
                                    chatType = mapMaxChatType(rawType),
                                    platform = MessengerTarget.MAX,
                                    source = ChatSource.BOT_API,
                                    detail = "Из /updates"
                                )
                            }
                        }
                    }
                    return@withContext if (collected.isNotEmpty()) {
                        ChatDiscoveryResult(
                            chats = collected.values.toList(),
                            ok = true,
                            statusNote = "Найдено в MAX Bot API (/updates): ${collected.size}"
                        )
                    } else {
                        ChatDiscoveryResult(
                            chats = emptyList(),
                            ok = true,
                            statusNote = "$chatsEndpointNote. В /updates нет новых чатов. Напишите боту в нужном чате или войдите в MAX во вкладке «Сессии»."
                        )
                    }
                } else {
                    val code = json?.optString("code").orEmpty()
                    val cls = GatewayLogic.classifyError(response.code, code)
                    return@withContext ChatDiscoveryResult(
                        chats = emptyList(),
                        ok = false,
                        errorNote = "MAX Bot API: $chatsEndpointNote; /updates → HTTP ${response.code}${if (code.isNotBlank()) " ($code)" else ""}. ${cls.explanation}"
                    )
                }
            }
        } catch (e: SSLHandshakeException) {
            ChatDiscoveryResult(
                ok = false,
                errorNote = "Ошибка TLS для platform-api2.max.ru. Установите сертификат Минцифры (Russian Trusted CA) или используйте вкладку «Сессии».",
                needsRussianCaHint = true
            )
        } catch (e: IOException) {
            ChatDiscoveryResult(
                ok = false,
                errorNote = if (e is EgressBlockedException) {
                    "Блокировка Egress: проверьте allowlist для platform-api2.max.ru"
                } else {
                    "Нет связи с MAX Bot API: ${e.localizedMessage ?: "ошибка сети"}"
                }
            )
        }
    }

    /**
     * Discovers available Telegram chats strictly via official Bot API getUpdates metadata
     * (never reads message text). Handles HTTP 409 when a webhook is active.
     */
    suspend fun discoverTelegramChats(token: String): ChatDiscoveryResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext ChatDiscoveryResult(
                ok = false,
                requiresToken = true,
                statusNote = "Токен Telegram-бота не задан. Войдите в Telegram во вкладке «Сессии», чтобы подтянуть список чатов, или введите ID вручную."
            )
        }
        val req = Request.Builder()
            .url("https://api.telegram.org/bot$cleanToken/getUpdates?limit=100")
            .get()
            .build()
        try {
            client.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (response.code == 409) {
                    return@withContext ChatDiscoveryResult(
                        ok = false,
                        errorNote = "У Telegram-бота активен webhook (HTTP 409): getUpdates недоступен. Используйте чаты из вкладки «Сессии» или введите chat_id вручную."
                    )
                }
                if (response.isSuccessful && json?.optBoolean("ok", false) == true) {
                    val results = json.optJSONArray("result")
                    val collected = LinkedHashMap<String, DiscoveredChat>()
                    if (results != null) {
                        for (i in 0 until results.length()) {
                            val upd = results.optJSONObject(i) ?: continue
                            val chat = upd.optJSONObject("message")?.optJSONObject("chat")
                                ?: upd.optJSONObject("edited_message")?.optJSONObject("chat")
                                ?: upd.optJSONObject("channel_post")?.optJSONObject("chat")
                                ?: upd.optJSONObject("edited_channel_post")?.optJSONObject("chat")
                                ?: upd.optJSONObject("my_chat_member")?.optJSONObject("chat")
                                ?: upd.optJSONObject("chat_member")?.optJSONObject("chat")
                                ?: continue
                            val id = optAnyId(chat, "id")
                            if (id.isBlank()) continue
                            val rawType = chat.optString("type").lowercase()
                            val mappedType = when (rawType) {
                                "channel" -> "CHANNEL"
                                "group", "supergroup" -> "GROUP"
                                else -> "BOT_DIALOG"
                            }
                            val firstName = chat.optString("first_name").trim()
                            val lastName = chat.optString("last_name").trim()
                            val username = chat.optString("username").trim()
                            val title = chat.optString("title").trim()
                                .ifBlank { listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ") }
                                .ifBlank { if (username.isNotBlank()) "@$username" else "Чат TG $id" }
                            val detail = if (username.isNotBlank()) "@$username" else rawType
                            collected[id] = DiscoveredChat(
                                id = id,
                                title = title,
                                chatType = mappedType,
                                platform = MessengerTarget.TELEGRAM,
                                source = ChatSource.BOT_API,
                                detail = detail
                            )
                        }
                    }
                    return@withContext if (collected.isNotEmpty()) {
                        ChatDiscoveryResult(
                            chats = collected.values.toList(),
                            ok = true,
                            statusNote = "Загружено из Telegram Bot API: ${collected.size}"
                        )
                    } else {
                        ChatDiscoveryResult(
                            chats = emptyList(),
                            ok = true,
                            statusNote = "getUpdates пуст. Отправьте сообщение в группу с ботом или войдите в Telegram во вкладке «Сессии»."
                        )
                    }
                } else {
                    val desc = json?.optString("description").orEmpty().ifBlank { "HTTP ${response.code}" }
                    return@withContext ChatDiscoveryResult(
                        ok = false,
                        errorNote = "Telegram Bot API: $desc"
                    )
                }
            }
        } catch (e: IOException) {
            ChatDiscoveryResult(
                ok = false,
                errorNote = if (e is EgressBlockedException) {
                    "Блокировка Egress: проверьте allowlist для api.telegram.org"
                } else {
                    "Нет связи с Telegram Bot API: ${e.localizedMessage ?: "ошибка сети"}"
                }
            )
        }
    }

    private fun optAnyId(obj: JSONObject?, vararg keys: String): String {
        if (obj == null) return ""
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val str = obj.optString(key).trim()
            if (str.isNotBlank() && str != "null") return str
        }
        return ""
    }

    private fun mapMaxChatType(rawType: String): String = when {
        rawType.contains("channel") -> "CHANNEL"
        rawType.contains("dialog") || rawType.contains("private") -> "BOT_DIALOG"
        else -> "GROUP"
    }
}
