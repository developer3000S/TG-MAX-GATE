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
    val egressTestOutcome: EgressTestOutcome? = null,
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

    private val _egressTest = MutableStateFlow<EgressTestOutcome?>(null)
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
        repository.settings
    ) { checklist, settings ->
        checklist to settings
    }

    private val transientBundle = combine(
        _egressTest,
        _snackbar,
        repository.discoveredChats
    ) { egressTest, snackbar, persistedChats ->
        Triple(egressTest, snackbar, persistedChats)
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
        val (checklist, settings) = meta
        val (egressTest, snackbar, persistedChats) = trans
        val mergedMax = mergeAvailableChats(
            platform = MessengerTarget.MAX,
            persistedChats = persistedChats.filter { it.platform == MessengerTarget.MAX },
            mappings = data.mappings
        )
        val mergedTg = mergeAvailableChats(
            platform = MessengerTarget.TELEGRAM,
            persistedChats = persistedChats.filter { it.platform == MessengerTarget.TELEGRAM },
            mappings = data.mappings
        )
        GatewayUiState(
            mappings = data.mappings,
            dlqEntries = data.dlq,
            auditLogs = data.audit,
            egressRules = data.egress,
            fallbackPolicies = data.fallback,
            checklistItems = checklist,
            settings = settings,
            egressTestOutcome = egressTest,
            snackbarMessage = snackbar,
            availableMaxChats = mergedMax,
            availableTgChats = mergedTg,
            isDiscoveringMax = maxDisc.isLoading,
            isDiscoveringTg = tgDisc.isLoading,
            maxDiscoveryStatus = maxDisc.statusNote,
            maxDiscoveryError = maxDisc.errorNote,
            tgDiscoveryStatus = tgDisc.statusNote,
            tgDiscoveryError = tgDisc.errorNote,
            maxSessionLoggedIn = settings.maxWebLoggedIn || maxDisc.loggedIn || mergedMax.any { it.source == ChatSource.WEB_SESSION },
            tgSessionLoggedIn = settings.tgWebLoggedIn || tgDisc.loggedIn || mergedTg.any { it.source == ChatSource.WEB_SESSION }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GatewayUiState()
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
        if (loggedIn) {
            runCatching { CookieManager.getInstance().flush() }
        }
        val currentFlag = if (target == MessengerTarget.MAX) _maxLoggedIn.value else _tgLoggedIn.value
        val persistedFlag = if (target == MessengerTarget.MAX) uiState.value.settings.maxWebLoggedIn else uiState.value.settings.tgWebLoggedIn
        val nextFlag = com.example.domain.WebBridgeLogic.mergeLoggedInFlag(persistedFlag || currentFlag, loggedIn)
        if (target == MessengerTarget.MAX) _maxLoggedIn.value = nextFlag else _tgLoggedIn.value = nextFlag
        if (nextFlag != persistedFlag) {
            viewModelScope.launch { repository.setSessionLoggedIn(target, nextFlag) }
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

    fun clearSnackbar() { _snackbar.value = null }
    fun showMessage(msg: String) { _snackbar.value = msg }

    fun toggleAutoRelay() {
        val next = !uiState.value.settings.autoRelayEnabled
        viewModelScope.launch {
            repository.setAutoRelayEnabled(next)
            _snackbar.value = if (next) "Автомост MAX ↔ TG включён" else "Автомост поставлен на паузу"
        }
    }

    fun toggleKeepScreenOn() {
        val next = !uiState.value.settings.keepScreenOn
        viewModelScope.launch {
            repository.setKeepScreenOn(next)
        }
    }

    fun logAutoRelay(
        mappingTitle: String,
        direction: String,
        charCount: Int,
        ok: Boolean,
        detail: String,
        sourceChatId: String,
        sourceMessageId: String
    ) {
        viewModelScope.launch {
            repository.logAutoRelayEvent(
                mappingTitle = mappingTitle,
                direction = direction,
                charCount = charCount,
                ok = ok,
                detail = detail,
                sourceChatId = sourceChatId,
                sourceMessageId = sourceMessageId
            )
        }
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
                "TG-источник: ожидается повторное сообщение"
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
        viewModelScope.launch { repository.toggleEgressRule(rule) }
    }

    fun deleteEgressRule(rule: EgressRuleEntity) {
        viewModelScope.launch {
            repository.deleteEgressRule(rule)
            _snackbar.value = "Правило удалено"
        }
    }

    fun testEgressHost(host: String) {
        if (host.isBlank()) return
        viewModelScope.launch { _egressTest.value = repository.testHostAgainstEgress(host) }
    }

    fun cycleFallbackPolicy(policy: FallbackPolicyEntity) {
        viewModelScope.launch { repository.cycleFallbackPolicy(policy) }
    }

    fun toggleChecklistItem(item: ChecklistItemEntity) {
        viewModelScope.launch { repository.toggleChecklistItem(item) }
    }

    fun saveSettings(settings: GatewaySettings) {
        viewModelScope.launch {
            repository.saveSettings(settings)
            _snackbar.value = "Настройки автодублирования сохранены"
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
            viewModelScope.launch { repository.saveDiscoveredChats(discovered) }
        }
        if (isManual) {
            _snackbar.value = if (discovered.isNotEmpty()) {
                "Сохранено чатов ${target.title}: ${discovered.size} (без текстов сообщений)"
            } else if (target == MessengerTarget.MAX) {
                "Откройте нужный чат прямо в MAX Web — его ID и название сохранятся автоматически."
            } else {
                "Чаты ${target.title} пока не обнаружены. Откройте список чатов и прокрутите его вниз."
            }
        }
    }

    fun refreshAvailableMaxChats() {
        val count = uiState.value.availableMaxChats.size
        _maxDiscoveryError.value = null
        _maxDiscoveryStatus.value = if (count > 0) {
            "Список MAX загружен из веб-сессии и связок ($count)."
        } else {
            "Откройте MAX Web во вкладке «Сессии», войдите в аккаунт и нажмите «⋮ → Считать чаты в связки»."
        }
        _isDiscoveringMax.value = false
    }

    fun refreshAvailableTgChats() {
        val count = uiState.value.availableTgChats.size
        _tgDiscoveryError.value = null
        _tgDiscoveryStatus.value = if (count > 0) {
            "Список Telegram загружен из веб-сессии и связок ($count)."
        } else {
            "Откройте Telegram Web во вкладке «Сессии», войдите в аккаунт и нажмите «⋮ → Считать чаты в связки»."
        }
        _isDiscoveringTg.value = false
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

    fun logHistorySync(
        mappingTitle: String,
        direction: String,
        limit: Int,
        charCount: Int,
        parts: Int
    ) {
        viewModelScope.launch {
            repository.logHistorySyncEvent(mappingTitle, direction, limit, charCount, parts)
        }
    }

    fun buildAuditExportText(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("TG-MAX Автомост — Экспорт журнала аудита")
        sb.appendLine("Дата: ${fmt.format(Date())}")
        sb.appendLine("Примечание: тела сообщений в журнале отсутствуют.")
        sb.appendLine("---")
        uiState.value.auditLogs.forEach { log ->
            sb.appendLine("[${fmt.format(Date(log.timestamp))}] [${log.severity}] ${log.action} | ${log.target} | ${log.detail}")
        }
        return sb.toString()
    }
}
