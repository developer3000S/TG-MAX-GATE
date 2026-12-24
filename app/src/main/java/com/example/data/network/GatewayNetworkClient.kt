package com.example.data.network

import com.example.domain.GatewayLogic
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
}
