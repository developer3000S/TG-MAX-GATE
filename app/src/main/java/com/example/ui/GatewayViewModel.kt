package com.example.ui

import android.app.Application
import android.webkit.CookieManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.EgressTestOutcome
import com.example.data.GatewayRepository
import com.example.data.local.AuditLogEntity
import com.example.data.local.ChatMappingEntity
import com.example.data.local.ChecklistItemEntity
import com.example.data.local.DlqEntryEntity
import com.example.data.local.EgressRuleEntity
import com.example.data.local.FallbackPolicyEntity
import com.example.data.local.GatewayDatabase
import com.example.data.network.EndpointCheckResult
import com.example.data.prefs.GatewaySettings
import com.example.data.prefs.GatewaySettingsStore
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.MessengerTarget
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GatewayUiState(
    val mappings: List<ChatMappingEntity> = emptyList(),
    val dlqEntries: List<DlqEntryEntity> = emptyList(),
    val auditLogs: List<AuditLogEntity> = emptyList(),
    val egressRules: List<EgressRuleEntity> = emptyList(),
    val fallbackPolicies: List<FallbackPolicyEntity> = emptyList(),
    val checklistItems: List<ChecklistItemEntity> = emptyList(),
    val settings: GatewaySettings = GatewaySettings(),
    val tgCheckResult: EndpointCheckResult? = null,
    val vpsCheckResult: EndpointCheckResult? = null,
    val egressTestOutcome: EgressTestOutcome? = null,
    val isCheckingNetwork: Boolean = false,
    val lastWatchdogTimestamp: Long? = null,
    val snackbarMessage: String? = null,
    val availableMaxChats: List<DiscoveredChat> = emptyList(),
    val availableTgChats: List<DiscoveredChat> = emptyList(),
    val isDiscoveringMax: Boolean = false,
    val isDiscoveringTg: Boolean = false,
    val maxDiscoveryStatus: String? = null,
    val maxDiscoveryError: String? = null,
    val tgDiscoveryStatus: String? = null,
    val tgDiscoveryError: String? = null,
    val maxSessionLoggedIn: Boolean = false,
    val tgSessionLoggedIn: Boolean = false
) {
    val activeMappingsCount: Int get() = mappings.count { it.direction != "DISABLED" }
    val pendingDlqCount: Int get() = dlqEntries.count { it.status != "RESOLVED" }
    val blockedEgressEvents: Int get() = egressRules.sumOf { it.blockedCount }
    val checklistDoneCount: Int get() = checklistItems.count { it.isChecked }
    val checklistProgress: Float
        get() = if (checklistItems.isEmpty()) 0f else checklistDoneCount.toFloat() / checklistItems.size
    val isConfigured: Boolean
        get() = settings.tgBotToken.isNotBlank() || settings.vpsBaseUrl.isNotBlank()
}

private data class DataBundle(
    val mappings: List<ChatMappingEntity>,
    val dlq: List<DlqEntryEntity>,
    val audit: List<AuditLogEntity>,
    val egress: List<EgressRuleEntity>,
    val fallback: List<FallbackPolicyEntity>
)

class GatewayViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GatewayRepository(
        db = GatewayDatabase.getInstance(application),
        settingsStore = GatewaySettingsStore(application)
    )

    private val _tgCheck = MutableStateFlow<EndpointCheckResult?>(null)
    private val _vpsCheck = MutableStateFlow<EndpointCheckResult?>(null)
    private val _egressTest = MutableStateFlow<EgressTestOutcome?>(null)
    private val _isChecking = MutableStateFlow(false)
    private val _lastWatchdog = MutableStateFlow<Long?>(null)
    private val _snackbar = MutableStateFlow<String?>(null)

    private val _isDiscoveringMax = MutableStateFlow(false)
    private val _isDiscoveringTg = MutableStateFlow(false)
    private val _maxDiscoveryStatus = MutableStateFlow<String?>(null)
    private val _maxDiscoveryError = MutableStateFlow<String?>(null)
    private val _tgDiscoveryStatus = MutableStateFlow<String?>(null)
    private val _tgDiscoveryError = MutableStateFlow<String?>(null)
    private val _maxLoggedIn = MutableStateFlow(checkMaxCookies())
    private val _tgLoggedIn = MutableStateFlow(checkTgCookies())

    private val dataBundle = combine(
        repository.mappings,
        repository.dlqEntries,
        repository.auditLogs,
        repository.egressRules,
        repository.fallbackPolicies
    ) { mappings, dlq, audit, egress, fallback ->
        DataBundle(mappings, dlq, audit, egress, fallback)
    }

    private val metaBundle = combine(
        repository.checklistItems,
        repository.settings,
        _tgCheck,
        _vpsCheck
    ) { checklist, settings, tgRes, vpsRes ->
        MetaBundle(checklist, settings, tgRes, vpsRes)
    }

    private val transientBundle = combine(
        _egressTest,
        _isChecking,
        _lastWatchdog,
        _snackbar,
        repository.discoveredChats
    ) { egressTest, checking, watchdogTs, snackbar, persistedChats ->
        TransientBundle(egressTest, checking, watchdogTs, snackbar, persistedChats)
    }

    private val maxDiscoveryBundle = combine(
        _maxLoggedIn,
        _isDiscoveringMax,
        _maxDiscoveryStatus,
        _maxDiscoveryError
    ) { loggedIn, loading, status, error ->
        PlatformDiscoveryState(loggedIn, loading, status, error)
    }

    private val tgDiscoveryBundle = combine(
        _tgLoggedIn,
        _isDiscoveringTg,
        _tgDiscoveryStatus,
        _tgDiscoveryError
    ) { loggedIn, loading, status, error ->
        PlatformDiscoveryState(loggedIn, loading, status, error)
    }

    val uiState: StateFlow<GatewayUiState> = combine(
        dataBundle,
        metaBundle,
        transientBundle,
        maxDiscoveryBundle,
        tgDiscoveryBundle
    ) { data, meta, trans, maxDisc, tgDisc ->
        val mergedMax = mergeAvailableChats(
            platform = MessengerTarget.MAX,
            persistedChats = trans.persistedChats.filter { it.platform == MessengerTarget.MAX },
            mappings = data.mappings
        )
        val mergedTg = mergeAvailableChats(
            platform = MessengerTarget.TELEGRAM,
            persistedChats = trans.persistedChats.filter { it.platform == MessengerTarget.TELEGRAM },
            mappings = data.mappings
        )
        GatewayUiState(
            mappings = data.mappings,
            dlqEntries = data.dlq,
            auditLogs = data.audit,
            egressRules = data.egress,
            fallbackPolicies = data.fallback,
            checklistItems = meta.checklist,
            settings = meta.settings,
            tgCheckResult = meta.tgRes,
            vpsCheckResult = meta.vpsRes,
            egressTestOutcome = trans.egressTest,
            isCheckingNetwork = trans.checking,
            lastWatchdogTimestamp = trans.watchdogTs,
            snackbarMessage = trans.snackbar,
            availableMaxChats = mergedMax,
            availableTgChats = mergedTg,
            isDiscoveringMax = maxDisc.isLoading,
            isDiscoveringTg = tgDisc.isLoading,
            maxDiscoveryStatus = maxDisc.statusNote,
            maxDiscoveryError = maxDisc.errorNote,
            tgDiscoveryStatus = tgDisc.statusNote,
            tgDiscoveryError = tgDisc.errorNote,
            maxSessionLoggedIn = meta.settings.maxWebLoggedIn || maxDisc.loggedIn || mergedMax.any { it.source == ChatSource.WEB_SESSION },
            tgSessionLoggedIn = meta.settings.tgWebLoggedIn || tgDisc.loggedIn || mergedTg.any { it.source == ChatSource.WEB_SESSION }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GatewayUiState()
    )

    private data class MetaBundle(
        val checklist: List<ChecklistItemEntity>,
        val settings: GatewaySettings,
        val tgRes: EndpointCheckResult?,
        val vpsRes: EndpointCheckResult?
    )

    private data class TransientBundle(
        val egressTest: EgressTestOutcome?,
        val checking: Boolean,
        val watchdogTs: Long?,
        val snackbar: String?,
        val persistedChats: List<DiscoveredChat>
    )

    private data class PlatformDiscoveryState(
        val loggedIn: Boolean,
        val isLoading: Boolean,
        val statusNote: String?,
        val errorNote: String?
    )

    private fun checkMaxCookies(): Boolean {
        return listOf("https://web.max.ru/", "https://max.ru/", "https://oneme.ru/").any { url ->
            runCatching { !CookieManager.getInstance().getCookie(url).isNullOrBlank() }.getOrDefault(false)
        }
    }

    private fun checkTgCookies(): Boolean {
        return listOf("https://web.telegram.org/a/", "https://web.telegram.org/", "https://telegram.org/").any { url ->
            runCatching { !CookieManager.getInstance().getCookie(url).isNullOrBlank() }.getOrDefault(false)
        }
    }

    fun refreshSessionLoginStatus() {
        _maxLoggedIn.value = checkMaxCookies()
        _tgLoggedIn.value = checkTgCookies()
    }

    fun onSessionAuthDetected(target: MessengerTarget, loggedIn: Boolean) {
        val currentFlag = if (target == MessengerTarget.MAX) _maxLoggedIn.value else _tgLoggedIn.value
        val persistedFlag = if (target == MessengerTarget.MAX) uiState.value.settings.maxWebLoggedIn else uiState.value.settings.tgWebLoggedIn
        if (target == MessengerTarget.MAX) {
            _maxLoggedIn.value = loggedIn
        } else {
            _tgLoggedIn.value = loggedIn
        }
        if (loggedIn != persistedFlag || loggedIn != currentFlag) {
            viewModelScope.launch {
                repository.setSessionLoggedIn(target, loggedIn)
            }
        }
    }

    fun onSessionCookiesCleared() {
        _maxLoggedIn.value = false
        _tgLoggedIn.value = false
        viewModelScope.launch {
            repository.setSessionLoggedIn(MessengerTarget.MAX, false)
            repository.setSessionLoggedIn(MessengerTarget.TELEGRAM, false)
        }
    }

    fun clearSnackbar() {
        _snackbar.value = null
    }

    fun showMessage(msg: String) {
        _snackbar.value = msg
    }

    fun saveMapping(mapping: ChatMappingEntity) {
        viewModelScope.launch {
            repository.saveMapping(mapping)
            _snackbar.value = if (mapping.id == 0L) "Связка сохранена" else "Связка обновлена"
        }
    }

    fun toggleMappingEnabled(mapping: ChatMappingEntity) {
        viewModelScope.launch {
            val next = if (mapping.direction == "DISABLED") "BIDIRECTIONAL" else "DISABLED"
            repository.saveMapping(mapping.copy(direction = next))
        }
    }

    fun deleteMapping(mapping: ChatMappingEntity) {
        viewModelScope.launch {
            repository.deleteMapping(mapping)
            _snackbar.value = "Связка удалена"
        }
    }

    fun recordDlqTestCase(
        direction: String,
        sourceChatId: String,
        sourceMessageId: String,
        httpStatus: Int,
        errorCode: String
    ) {
        viewModelScope.launch {
            repository.recordDlqMetadata(
                direction = direction,
                sourceChatId = sourceChatId,
                sourceMessageId = sourceMessageId,
                httpStatus = httpStatus,
                errorCode = errorCode,
                maxAttempts = uiState.value.settings.maxRetryAttempts
            )
            _snackbar.value = "Зафиксированы метаданные DLQ (без тела)"
        }
    }

    fun retryDlq(entry: DlqEntryEntity) {
        viewModelScope.launch {
            repository.retryDlqEntry(entry)
            _snackbar.value = if (entry.direction == "MAX_TO_TG") {
                "Помечено для повторной пересылки из MAX Web"
            } else {
                "TG-источник: повторное скачивание невозможно"
            }
        }
    }

    fun resolveDlq(entry: DlqEntryEntity) {
        viewModelScope.launch {
            repository.resolveDlqEntry(entry)
            _snackbar.value = "Запись DLQ закрыта"
        }
    }

    fun deleteDlq(entry: DlqEntryEntity) {
        viewModelScope.launch {
            repository.deleteDlqEntry(entry)
            _snackbar.value = "Запись DLQ удалена"
        }
    }

    fun runPurgeJob() {
        viewModelScope.launch {
            val summary = repository.runPurgeJob()
            _snackbar.value = "Purge выполнен: связки −${summary.mappingsRemoved}, DLQ −${summary.dlqRemoved}, аудит −${summary.auditRemoved}"
        }
    }

    fun addEgressRule(pattern: String, port: String, purpose: String, ruleType: String) {
        viewModelScope.launch {
            repository.addEgressRule(pattern, port, purpose, ruleType)
            _snackbar.value = "Правило egress добавлено"
        }
    }

    fun toggleEgressRule(rule: EgressRuleEntity) {
        viewModelScope.launch {
            repository.toggleEgressRule(rule)
        }
    }

    fun deleteEgressRule(rule: EgressRuleEntity) {
        viewModelScope.launch {
            repository.deleteEgressRule(rule)
            _snackbar.value = "Правило удалено"
        }
    }

    fun testEgressHost(host: String) {
        if (host.isBlank()) return
        viewModelScope.launch {
            _egressTest.value = repository.testHostAgainstEgress(host)
        }
    }

    fun cycleFallbackPolicy(policy: FallbackPolicyEntity) {
        viewModelScope.launch {
            repository.cycleFallbackPolicy(policy)
        }
    }

    fun toggleChecklistItem(item: ChecklistItemEntity) {
        viewModelScope.launch {
            repository.toggleChecklistItem(item)
        }
    }

    fun saveSettings(settings: GatewaySettings) {
        viewModelScope.launch {
            repository.saveSettings(settings)
            _snackbar.value = "Настройки сохранены локально"
        }
    }

    fun runWatchdogChecks() {
        val settings = uiState.value.settings
        viewModelScope.launch {
            _isChecking.value = true
            _lastWatchdog.value = System.currentTimeMillis()
            val tgRes = repository.checkTelegramWebhook(settings)
            _tgCheck.value = tgRes
            if (settings.vpsBaseUrl.isNotBlank()) {
                _vpsCheck.value = repository.checkVpsHealth(settings)
            }
            _isChecking.value = false
            _snackbar.value = "Проверка Watchdog завершена"
        }
    }

    fun logRelaySent(direction: String, charCount: Int, parts: Int) {
        viewModelScope.launch {
            repository.logRelayEvent(direction, charCount, parts)
            _snackbar.value = "Отправлено через мост ($charCount симв., тело не сохранено)"
        }
    }

    fun logSessionEvent(action: String, target: String, detail: String) {
        viewModelScope.launch {
            repository.logAudit(action, target, detail, "INFO")
        }
    }

    fun mergeWebSessionChats(target: MessengerTarget, discovered: List<DiscoveredChat>, isManual: Boolean) {
        refreshSessionLoginStatus()
        if (discovered.isNotEmpty()) {
            onSessionAuthDetected(target, true)
            viewModelScope.launch {
                repository.saveDiscoveredChats(discovered)
            }
        }
        if (isManual) {
            _snackbar.value = if (discovered.isNotEmpty()) {
                "Сохранено чатов ${target.title}: ${discovered.size} (без текстов сообщений)"
            } else if (target == MessengerTarget.MAX) {
                "Откройте нужный чат прямо в MAX Web — его ID и название сохранятся автоматически из адреса и заголовка (или введите ID вручную в «Связках»)."
            } else {
                "Чаты ${target.title} пока не обнаружены. Откройте список чатов и прокрутите его вниз."
            }
        }
    }

    fun refreshAvailableMaxChats() {
        val count = uiState.value.availableMaxChats.size
        _maxDiscoveryError.value = null
        _maxDiscoveryStatus.value = if (count > 0) {
            "Список MAX загружен из веб-сессии и сохранённых связок ($count)."
        } else {
            "Откройте MAX Web во вкладке «Сессии», войдите в аккаунт и при необходимости нажмите «⋮ → Считать чаты в связки»."
        }
        _isDiscoveringMax.value = false
    }

    fun refreshAvailableTgChats() {
        val settings = uiState.value.settings
        if (_isDiscoveringTg.value) return
        viewModelScope.launch {
            _isDiscoveringTg.value = true
            _tgDiscoveryError.value = null
            val res = repository.discoverTelegramChats(settings)
            _tgDiscoveryStatus.value = res.statusNote.ifBlank { null }
            _tgDiscoveryError.value = res.errorNote
            _isDiscoveringTg.value = false
        }
    }

    private fun mergeAvailableChats(
        platform: MessengerTarget,
        persistedChats: List<DiscoveredChat>,
        mappings: List<ChatMappingEntity>
    ): List<DiscoveredChat> {
        val map = LinkedHashMap<String, DiscoveredChat>()
        persistedChats.forEach { map[it.id] = it }
        mappings.forEach { entity ->
            val id = if (platform == MessengerTarget.MAX) entity.maxChatId.trim() else entity.tgChatId.trim()
            if (id.isNotBlank() && !map.containsKey(id)) {
                map[id] = DiscoveredChat(
                    id = id,
                    title = entity.title.ifBlank { id },
                    chatType = entity.chatType,
                    platform = platform,
                    source = ChatSource.EXISTING_MAPPING
                )
            }
        }
        return map.values.toList()
    }

    fun buildAuditExportText(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("TG-MAX Шлюз — Экспорт журнала аудита (Ревизия 3.0)")
        sb.appendLine("Дата: ${fmt.format(Date())}")
        sb.appendLine("Примечание: тела сообщений в журнале отсутствуют.")
        sb.appendLine("---")
        uiState.value.auditLogs.forEach { log ->
            sb.appendLine("[${fmt.format(Date(log.timestamp))}] [${log.severity}] ${log.action} | ${log.target} | ${log.detail}")
        }
        return sb.toString()
    }
}
