package com.example.ui

import android.app.Application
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val maxCheckResult: EndpointCheckResult? = null,
    val tgCheckResult: EndpointCheckResult? = null,
    val vpsCheckResult: EndpointCheckResult? = null,
    val egressTestOutcome: EgressTestOutcome? = null,
    val isCheckingNetwork: Boolean = false,
    val lastWatchdogTimestamp: Long? = null,
    val snackbarMessage: String? = null
) {
    val activeMappingsCount: Int get() = mappings.count { it.direction != "DISABLED" }
    val pendingDlqCount: Int get() = dlqEntries.count { it.status != "RESOLVED" }
    val blockedEgressEvents: Int get() = egressRules.sumOf { it.blockedCount }
    val checklistDoneCount: Int get() = checklistItems.count { it.isChecked }
    val checklistProgress: Float
        get() = if (checklistItems.isEmpty()) 0f else checklistDoneCount.toFloat() / checklistItems.size
    val isConfigured: Boolean
        get() = settings.maxBotToken.isNotBlank() || settings.tgBotToken.isNotBlank() || settings.vpsBaseUrl.isNotBlank()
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

    private val _maxCheck = MutableStateFlow<EndpointCheckResult?>(null)
    private val _tgCheck = MutableStateFlow<EndpointCheckResult?>(null)
    private val _vpsCheck = MutableStateFlow<EndpointCheckResult?>(null)
    private val _egressTest = MutableStateFlow<EgressTestOutcome?>(null)
    private val _isChecking = MutableStateFlow(false)
    private val _lastWatchdog = MutableStateFlow<Long?>(null)
    private val _snackbar = MutableStateFlow<String?>(null)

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
        _maxCheck,
        _tgCheck,
        _vpsCheck
    ) { checklist, settings, maxRes, tgRes, vpsRes ->
        MetaBundle(checklist, settings, maxRes, tgRes, vpsRes)
    }

    private val transientBundle = combine(
        _egressTest,
        _isChecking,
        _lastWatchdog,
        _snackbar
    ) { egressTest, checking, watchdogTs, snackbar ->
        TransientBundle(egressTest, checking, watchdogTs, snackbar)
    }

    val uiState: StateFlow<GatewayUiState> = combine(
        dataBundle,
        metaBundle,
        transientBundle
    ) { data, meta, trans ->
        GatewayUiState(
            mappings = data.mappings,
            dlqEntries = data.dlq,
            auditLogs = data.audit,
            egressRules = data.egress,
            fallbackPolicies = data.fallback,
            checklistItems = meta.checklist,
            settings = meta.settings,
            maxCheckResult = meta.maxRes,
            tgCheckResult = meta.tgRes,
            vpsCheckResult = meta.vpsRes,
            egressTestOutcome = trans.egressTest,
            isCheckingNetwork = trans.checking,
            lastWatchdogTimestamp = trans.watchdogTs,
            snackbarMessage = trans.snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GatewayUiState()
    )

    private data class MetaBundle(
        val checklist: List<ChecklistItemEntity>,
        val settings: GatewaySettings,
        val maxRes: EndpointCheckResult?,
        val tgRes: EndpointCheckResult?,
        val vpsRes: EndpointCheckResult?
    )

    private data class TransientBundle(
        val egressTest: EgressTestOutcome?,
        val checking: Boolean,
        val watchdogTs: Long?,
        val snackbar: String?
    )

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
                "Запрошена переотправка через GET /messages"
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
            val maxRes = repository.checkMaxSubscription(settings)
            val tgRes = repository.checkTelegramWebhook(settings)
            _maxCheck.value = maxRes
            _tgCheck.value = tgRes
            if (settings.vpsBaseUrl.isNotBlank()) {
                _vpsCheck.value = repository.checkVpsHealth(settings)
            }
            _isChecking.value = false
            _snackbar.value = "Проверка Watchdog завершена"
        }
    }

    fun resubscribeMax() {
        val settings = uiState.value.settings
        viewModelScope.launch {
            _isChecking.value = true
            val res = repository.resubscribeMax(settings)
            _maxCheck.value = res
            _isChecking.value = false
            _snackbar.value = res.summary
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
