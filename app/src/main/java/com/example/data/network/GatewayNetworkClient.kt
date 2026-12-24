package com.example.data.network

import com.example.domain.ChatDiscoveryResult
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
 * Real HTTP client strictly aligned with active endpoints:
 * - Telegram Bot API: https://api.telegram.org/bot<token>/
 * - Self-hosted VPS Admin API (WireGuard)
 */
class GatewayNetworkClient(
    private val allowedHostsProvider: () -> Set<String>,
    private val blockedPatternsProvider: () -> Set<String>,
    private val onEgressBlocked: (String) -> Unit
) {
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
}
