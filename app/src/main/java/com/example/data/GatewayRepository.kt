package com.example.data

import com.example.data.local.AuditLogEntity
import com.example.data.local.ChatMappingEntity
import com.example.data.local.ChecklistItemEntity
import com.example.data.local.DiscoveredChatEntity
import com.example.data.local.DlqEntryEntity
import com.example.data.local.EgressRuleEntity
import com.example.data.local.FallbackPolicyEntity
import com.example.data.local.GatewayDatabase
import com.example.data.network.EndpointCheckResult
import com.example.data.network.GatewayNetworkClient
import com.example.data.prefs.GatewaySettings
import com.example.data.prefs.GatewaySettingsStore
import com.example.domain.ChatDiscoveryResult
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class PurgeSummary(
    val mappingsRemoved: Int,
    val dlqRemoved: Int,
    val auditRemoved: Int
)

data class EgressTestOutcome(
    val host: String,
    val allowed: Boolean,
    val matchedRule: String?,
    val reason: String
)

class GatewayRepository(
    private val db: GatewayDatabase,
    private val settingsStore: GatewaySettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedAllowedHosts: Set<String> = setOf("platform-api2.max.ru", "api.telegram.org")
    @Volatile
    private var cachedBlockedPatterns: Set<String> = setOf(
        "tracker-api.vk-analytics.ru",
        "*.rustore.ru",
        "sdk-api.apptracer.ru",
        "*.firebaseio.com",
        "fcm.googleapis.com",
        "dns.google"
    )

    val mappings: Flow<List<ChatMappingEntity>> = db.chatMappingDao().observeAll()
    val dlqEntries: Flow<List<DlqEntryEntity>> = db.dlqDao().observeAll()
    val auditLogs: Flow<List<AuditLogEntity>> = db.auditLogDao().observeAll()
    val egressRules: Flow<List<EgressRuleEntity>> = db.egressRuleDao().observeAll()
    val fallbackPolicies: Flow<List<FallbackPolicyEntity>> = db.fallbackPolicyDao().observeAll()
    val checklistItems: Flow<List<ChecklistItemEntity>> = db.checklistDao().observeAll()
    val discoveredChats: Flow<List<DiscoveredChat>> = db.discoveredChatDao().observeAll().map { entities ->
        entities.mapNotNull { entity ->
            val target = runCatching { MessengerTarget.valueOf(entity.platform) }.getOrNull() ?: return@mapNotNull null
            val source = runCatching { ChatSource.valueOf(entity.source) }.getOrDefault(ChatSource.WEB_SESSION)
            DiscoveredChat(
                id = entity.chatId,
                title = entity.title,
                chatType = entity.chatType,
                platform = target,
                source = source,
                detail = entity.detail
            )
        }
    }
    val settings: Flow<GatewaySettings> = settingsStore.settingsFlow

    private val networkClient = GatewayNetworkClient(
        allowedHostsProvider = { cachedAllowedHosts },
        blockedPatternsProvider = { cachedBlockedPatterns },
        onEgressBlocked = { host ->
            scope.launch {
                logAudit(
                    action = "EGRESS_BLOCKED",
                    target = host,
                    detail = "Сработал deny-by-default egress-контроль при сетевом вызове",
                    severity = "SECURITY"
                )
            }
        }
    )

    init {
        scope.launch {
            db.egressRuleDao().observeAll().collect { rules ->
                val activeAllow = rules.filter { it.ruleType == "ALLOW" && it.isEnabled }
                    .map { it.pattern.lowercase() }
                    .toSet()
                val activeBlock = rules.filter { it.ruleType == "BLOCK" && it.isEnabled }
                    .map { it.pattern.lowercase() }
                    .toSet()
                val vpsHost = GatewayLogic.normalizeHost(settingsStore.settingsFlow.first().vpsBaseUrl)
                cachedAllowedHosts = if (vpsHost.isNotBlank()) activeAllow + vpsHost else activeAllow
                cachedBlockedPatterns = activeBlock
            }
        }
    }

    suspend fun refreshAllowedVpsHost(vpsBaseUrl: String) {
        val rules = db.egressRuleDao().observeAll().first()
        val activeAllow = rules.filter { it.ruleType == "ALLOW" && it.isEnabled }
            .map { it.pattern.lowercase() }
            .toSet()
        val vpsHost = GatewayLogic.normalizeHost(vpsBaseUrl)
        cachedAllowedHosts = if (vpsHost.isNotBlank()) activeAllow + vpsHost else activeAllow
    }

    suspend fun saveMapping(mapping: ChatMappingEntity) {
        val isNew = mapping.id == 0L
        db.chatMappingDao().insert(mapping)
        logAudit(
            action = if (isNew) "MAPPING_CREATE" else "MAPPING_UPDATE",
            target = "${mapping.maxChatId} ↔ ${mapping.tgChatId}",
            detail = "Связка «${mapping.title}», режим ${mapping.direction}, тип ${mapping.chatType}",
            severity = "INFO"
        )
    }

    suspend fun deleteMapping(mapping: ChatMappingEntity) {
        db.chatMappingDao().delete(mapping)
        logAudit(
            action = "MAPPING_DELETE",
            target = "${mapping.maxChatId} ↔ ${mapping.tgChatId}",
            detail = "Удалена связка «${mapping.title}»",
            severity = "WARN"
        )
    }

    suspend fun recordDlqMetadata(
        direction: String,
        sourceChatId: String,
        sourceMessageId: String,
        httpStatus: Int,
        errorCode: String,
        maxAttempts: Int
    ) {
        val classification = GatewayLogic.classifyError(httpStatus, errorCode)
        val rawKey = GatewayLogic.buildIdempotencyKey(
            platform = if (direction == "MAX_TO_TG") "max" else "tg",
            chatId = sourceChatId,
            messageId = sourceMessageId
        )
        val hash = sha256Prefix("$rawKey:$httpStatus:$errorCode")
        val entry = DlqEntryEntity(
            idempotencyKey = rawKey,
            direction = direction,
            sourceChatId = sourceChatId,
            sourceMessageId = sourceMessageId,
            payloadHash = hash,
            httpStatus = httpStatus,
            errorCode = errorCode,
            errorClass = classification.errorClass.name,
            attempts = if (classification.errorClass.name == "RETRYABLE") 3 else 1,
            maxAttempts = maxAttempts
        )
        db.dlqDao().insert(entry)
        logAudit(
            action = "DLQ_RECORDED",
            target = rawKey,
            detail = "Метаданные ошибки HTTP $httpStatus / $errorCode (${classification.errorClass.label}). Тело не сохранено.",
            severity = "WARN"
        )
    }

    suspend fun retryDlqEntry(entry: DlqEntryEntity) {
        val updated = entry.copy(
            attempts = (entry.attempts + 1).coerceAtMost(entry.maxAttempts),
            status = if (entry.direction == "MAX_TO_TG") "RETRIED" else "PENDING"
        )
        db.dlqDao().update(updated)
        val detail = if (entry.direction == "MAX_TO_TG") {
            "Помечено к повторному скачиванию через GET /messages/${entry.sourceMessageId} (без хранения тела)"
        } else {
            "Для источника Telegram повторное скачивание недоступно — ожидается повтор от отправителя"
        }
        logAudit(
            action = "DLQ_RETRY",
            target = entry.idempotencyKey,
            detail = detail,
            severity = "INFO"
        )
    }

    suspend fun resolveDlqEntry(entry: DlqEntryEntity) {
        db.dlqDao().update(entry.copy(status = "RESOLVED"))
        logAudit(
            action = "DLQ_RESOLVE",
            target = entry.idempotencyKey,
            detail = "Запись закрыта администратором",
            severity = "INFO"
        )
    }

    suspend fun deleteDlqEntry(entry: DlqEntryEntity) {
        db.dlqDao().delete(entry)
        logAudit(
            action = "DLQ_DELETE",
            target = entry.idempotencyKey,
            detail = "Метаданные DLQ удалены вручную",
            severity = "WARN"
        )
    }

    suspend fun runPurgeJob(): PurgeSummary {
        val now = System.currentTimeMillis()
        val yearAgo = now - 365L * 24 * 60 * 60 * 1000
        val ninetyDaysAgo = now - 90L * 24 * 60 * 60 * 1000
        val mappingsRemoved = db.chatMappingDao().purgeExpired(now)
        val dlqRemoved = db.dlqDao().purgeExpired(now)
        val auditRemoved = db.auditLogDao().purgeOlderThan(yearAgo)
        db.discoveredChatDao().purgeOlderThan(ninetyDaysAgo)
        logAudit(
            action = "PURGE_JOB",
            target = "Очистка метаданных (TTL)",
            detail = "Удалено связок: $mappingsRemoved, DLQ: $dlqRemoved, аудит (>1 г): $auditRemoved",
            severity = "INFO"
        )
        return PurgeSummary(mappingsRemoved, dlqRemoved, auditRemoved)
    }

    suspend fun saveDiscoveredChats(chats: List<DiscoveredChat>) {
        if (chats.isEmpty()) return
        val now = System.currentTimeMillis()
        val entities = chats
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .map { chat ->
                DiscoveredChatEntity(
                    uniqueKey = "${chat.platform.name}_${chat.id.trim()}",
                    platform = chat.platform.name,
                    chatId = chat.id.trim(),
                    title = chat.title.trim(),
                    chatType = chat.chatType,
                    source = chat.source.name,
                    detail = chat.detail,
                    updatedAt = now
                )
            }
        if (entities.isNotEmpty()) {
            db.discoveredChatDao().upsertAll(entities)
        }
    }

    suspend fun addEgressRule(pattern: String, port: String, purpose: String, ruleType: String) {
        val clean = GatewayLogic.normalizeHost(pattern).ifBlank { pattern.trim().lowercase() }
        db.egressRuleDao().insert(
            EgressRuleEntity(
                pattern = clean,
                port = port.ifBlank { "443/tcp" },
                purpose = purpose.ifBlank { "Пользовательское правило" },
                ruleType = ruleType,
                isEnabled = true,
                isSystemDefault = false
            )
        )
        logAudit(
            action = "EGRESS_RULE_ADD",
            target = clean,
            detail = "Добавлено правило $ruleType ($port): $purpose",
            severity = "SECURITY"
        )
    }

    suspend fun toggleEgressRule(rule: EgressRuleEntity) {
        val next = !rule.isEnabled
        db.egressRuleDao().update(rule.copy(isEnabled = next))
        logAudit(
            action = "EGRESS_RULE_TOGGLE",
            target = rule.pattern,
            detail = "${rule.ruleType} правило ${if (next) "включено" else "выключено"}",
            severity = "SECURITY"
        )
    }

    suspend fun deleteEgressRule(rule: EgressRuleEntity) {
        if (rule.isSystemDefault) return
        db.egressRuleDao().delete(rule)
        logAudit(
            action = "EGRESS_RULE_DELETE",
            target = rule.pattern,
            detail = "Удалено пользовательское правило egress",
            severity = "SECURITY"
        )
    }

    suspend fun testHostAgainstEgress(rawInput: String): EgressTestOutcome {
        val host = GatewayLogic.normalizeHost(rawInput)
        val rules = db.egressRuleDao().observeAll().first()
        val blockedRule = rules.firstOrNull {
            it.ruleType == "BLOCK" && it.isEnabled && GatewayLogic.matchesDomainPattern(host, it.pattern)
        }
        if (blockedRule != null) {
            db.egressRuleDao().incrementBlocked(blockedRule.id)
            logAudit(
                action = "EGRESS_BLOCKED",
                target = host,
                detail = "Заблокирован по правилу ${blockedRule.pattern} (${blockedRule.purpose})",
                severity = "SECURITY"
            )
            return EgressTestOutcome(
                host = host,
                allowed = false,
                matchedRule = blockedRule.pattern,
                reason = "Явно запрещён (телеметрия/опасный хост): ${blockedRule.purpose}"
            )
        }

        val allowedRule = rules.firstOrNull {
            it.ruleType == "ALLOW" && it.isEnabled && GatewayLogic.matchesDomainPattern(host, it.pattern)
        }
        return if (allowedRule != null) {
            logAudit(
                action = "EGRESS_CHECK_OK",
                target = host,
                detail = "Разрешён по правилу ${allowedRule.pattern}",
                severity = "INFO"
            )
            EgressTestOutcome(
                host = host,
                allowed = true,
                matchedRule = allowedRule.pattern,
                reason = "Разрешён: ${allowedRule.purpose}"
            )
        } else {
            logAudit(
                action = "EGRESS_BLOCKED",
                target = host,
                detail = "Deny-by-default: хост отсутствует в allowlist",
                severity = "SECURITY"
            )
            EgressTestOutcome(
                host = host,
                allowed = false,
                matchedRule = null,
                reason = "Заблокирован политикой deny-by-default — внесите точечно в allowlist после проверки"
            )
        }
    }

    suspend fun cycleFallbackPolicy(policy: FallbackPolicyEntity) {
        val nextMode = when (policy.mode) {
            "PROXY" -> "FALLBACK"
            "FALLBACK" -> "BLOCK"
            else -> "PROXY"
        }
        db.fallbackPolicyDao().update(policy.copy(mode = nextMode))
        logAudit(
            action = "FALLBACK_POLICY",
            target = policy.messageType,
            detail = "Режим конвертации изменён: ${policy.mode} → $nextMode",
            severity = "INFO"
        )
    }

    suspend fun toggleChecklistItem(item: ChecklistItemEntity) {
        val next = !item.isChecked
        db.checklistDao().setChecked(item.id, next)
        logAudit(
            action = "CHECKLIST_UPDATE",
            target = item.specRef,
            detail = "${if (next) "Выполнено" else "Снято"}: ${item.title}",
            severity = "INFO"
        )
    }

    suspend fun saveSettings(settings: GatewaySettings) {
        settingsStore.save(settings)
        refreshAllowedVpsHost(settings.vpsBaseUrl)
        logAudit(
            action = "SETTINGS_SAVE",
            target = "Режим ${settings.connectionMode}",
            detail = "Лимит ${settings.maxRpsLimit} rps, tmpfs ${settings.tmpfsQuotaMb} МБ, TTL ${settings.metadataTtlDays} дн, попыток ${settings.maxRetryAttempts}",
            severity = "INFO"
        )
    }

    suspend fun checkMaxSubscription(settings: GatewaySettings): EndpointCheckResult {
        val res = networkClient.checkMaxBotSubscription(settings.maxBotToken, settings.maxWebhookUrl)
        logAudit(
            action = "CHECK_MAX_SUB",
            target = res.host,
            detail = "${res.summary} (${res.latencyMs} мс)",
            severity = if (res.ok) "INFO" else "WARN"
        )
        return res
    }

    suspend fun resubscribeMax(settings: GatewaySettings): EndpointCheckResult {
        val res = networkClient.resubscribeMaxWebhook(
            token = settings.maxBotToken,
            webhookUrl = settings.maxWebhookUrl,
            webhookSecret = settings.maxWebhookSecret
        )
        logAudit(
            action = "MAX_RESUBSCRIBE",
            target = settings.maxWebhookUrl.ifBlank { res.host },
            detail = res.summary,
            severity = if (res.ok) "INFO" else "WARN"
        )
        return res
    }

    suspend fun checkTelegramWebhook(settings: GatewaySettings): EndpointCheckResult {
        val res = networkClient.checkTelegramWebhook(settings.tgBotToken)
        logAudit(
            action = "CHECK_TG_HOOK",
            target = res.host,
            detail = "${res.summary} (${res.latencyMs} мс)",
            severity = if (res.ok) "INFO" else "WARN"
        )
        return res
    }

    suspend fun checkVpsHealth(settings: GatewaySettings): EndpointCheckResult {
        refreshAllowedVpsHost(settings.vpsBaseUrl)
        val res = networkClient.checkVpsHealth(settings.vpsBaseUrl, settings.vpsAdminToken)
        logAudit(
            action = "CHECK_VPS_HEALTH",
            target = res.host,
            detail = "${res.summary} (${res.latencyMs} мс)",
            severity = if (res.ok) "INFO" else "WARN"
        )
        return res
    }

    suspend fun discoverMaxChats(settings: GatewaySettings): ChatDiscoveryResult {
        val res = networkClient.discoverMaxChats(settings.maxBotToken)
        if (res.chats.isNotEmpty()) {
            saveDiscoveredChats(res.chats)
            logAudit(
                action = "DISCOVER_MAX_CHATS",
                target = "platform-api2.max.ru",
                detail = "Обнаружено метаданных чатов MAX: ${res.chats.size}",
                severity = "INFO"
            )
        }
        return res
    }

    suspend fun discoverTelegramChats(settings: GatewaySettings): ChatDiscoveryResult {
        val res = networkClient.discoverTelegramChats(settings.tgBotToken)
        if (res.chats.isNotEmpty()) {
            saveDiscoveredChats(res.chats)
            logAudit(
                action = "DISCOVER_TG_CHATS",
                target = "api.telegram.org",
                detail = "Обнаружено метаданных чатов Telegram: ${res.chats.size}",
                severity = "INFO"
            )
        }
        return res
    }

    suspend fun logRelayEvent(direction: String, charCount: Int, parts: Int) {
        val hash = sha256Prefix("$direction:$charCount:${System.currentTimeMillis()}")
        logAudit(
            action = "USER_RELAY_SENT",
            target = if (direction == "TG_TO_MAX") "Telegram → MAX" else "MAX → Telegram",
            detail = "Передано $charCount симв. (частей: $parts), хэш #$hash. Тело не сохранено.",
            severity = "INFO"
        )
    }

    suspend fun logAudit(action: String, target: String, detail: String, severity: String) {
        db.auditLogDao().insert(
            AuditLogEntity(
                actor = "Администратор",
                action = action,
                target = target,
                detail = detail,
                severity = severity
            )
        )
    }

    private fun sha256Prefix(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
