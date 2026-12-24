package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.ChatMappingEntity
import com.example.domain.MessengerTarget
import com.example.ui.bridge.PersistentWebViewHost
import com.example.ui.bridge.WebBridgeManager
import com.example.ui.components.BadgeTone
import com.example.ui.components.HistorySyncSheet
import com.example.ui.components.RelayBridgeSheet
import com.example.ui.components.StatusPill
import com.example.ui.screens.AuditSettingsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MappingsScreen
import com.example.ui.screens.SessionsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class GatewayTab(
    val title: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    DASHBOARD("TG-MAX Шлюз", "Обзор", Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    SESSIONS("Веб-сессии", "Сессии", Icons.Filled.Forum, Icons.Outlined.Forum, "nav_sessions"),
    MAPPINGS("Связки чатов", "Связки", Icons.AutoMirrored.Filled.AltRoute, Icons.AutoMirrored.Outlined.AltRoute, "nav_mappings"),
    SETTINGS("Настройки", "Настройки", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GatewayApp(
    bridgeManager: WebBridgeManager,
    incomingSharedText: String? = null,
    onConsumeSharedText: () -> Unit = {},
    onKeepScreenOnChanged: (Boolean) -> Unit = {},
    viewModel: GatewayViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bridgeState by bridgeManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentTab by remember { mutableStateOf(GatewayTab.DASHBOARD) }
    var activeWebTarget by remember { mutableStateOf(MessengerTarget.MAX) }
    var pendingChatIdToOpen by remember { mutableStateOf<String?>(null) }
    var settingsInitialTab by remember { mutableIntStateOf(0) }
    var mappingEditorSignal by remember { mutableIntStateOf(0) }
    var relaySheetOpen by remember { mutableStateOf(false) }
    var relayInitialText by remember { mutableStateOf("") }
    var relayInitialMappingId by remember { mutableStateOf<Long?>(null) }
    var syncSheetMapping by remember { mutableStateOf<ChatMappingEntity?>(null) }
    var syncSheetDirection by remember { mutableStateOf("TG_TO_MAX") }
    var syncSheetLimit by remember { mutableIntStateOf(50) }
    var syncSheetInitialText by remember { mutableStateOf("") }
    var syncSheetCaptureHint by remember { mutableStateOf<String?>(null) }
    var activeSyncBarMapping by remember { mutableStateOf<ChatMappingEntity?>(null) }
    var sessionsSplitMode by remember { mutableStateOf(false) }
    var sessionsHeaderHeightPx by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Keep screen awake when dedicated auto-relay bridge mode is active
    LaunchedEffect(state.settings.autoRelayEnabled, state.settings.keepScreenOn) {
        onKeepScreenOnChanged(state.settings.autoRelayEnabled && state.settings.keepScreenOn)
    }

    // Keep bridge config synced with mappings and toggle
    LaunchedEffect(state.mappings, state.settings.autoRelayEnabled) {
        bridgeManager.syncConfig(state.mappings, state.settings.autoRelayEnabled)
        if (state.settings.autoRelayEnabled) {
            bridgeManager.ensureBothCreatedForAutoRelay()
        }
    }

    // Automatic on-device relay tick loop (works across all tabs while app is open)
    LaunchedEffect(state.settings.autoRelayEnabled, state.settings.relayIntervalSec) {
        if (!state.settings.autoRelayEnabled) return@LaunchedEffect
        val intervalMs = (state.settings.relayIntervalSec.coerceIn(2, 10)) * 1000L
        delay(2_000)
        while (isActive) {
            bridgeManager.tickRelay()
            delay(intervalMs)
        }
    }

    DisposableEffect(lifecycleOwner, state.settings.autoRelayEnabled, activeWebTarget) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> bridgeManager.onHostResume(
                    keepAlive = state.settings.autoRelayEnabled,
                    showMax = activeWebTarget == MessengerTarget.MAX,
                    showTg = activeWebTarget == MessengerTarget.TELEGRAM
                )
                Lifecycle.Event.ON_PAUSE -> bridgeManager.onHostPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(incomingSharedText) {
        if (!incomingSharedText.isNullOrBlank()) {
            relayInitialText = incomingSharedText
            relaySheetOpen = true
            onConsumeSharedText()
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    BackHandler(enabled = currentTab != GatewayTab.DASHBOARD) {
        currentTab = GatewayTab.DASHBOARD
    }

    val autoOn = state.settings.autoRelayEnabled

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = currentTab.title,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        Box(modifier = Modifier.padding(end = 12.dp)) {
                            StatusPill(
                                text = when {
                                    autoOn && bridgeState.maxWsConnected -> "АВТОМОСТ: OK"
                                    autoOn -> "АВТОМОСТ"
                                    else -> "ПАУЗА"
                                },
                                tone = when {
                                    autoOn && bridgeState.maxWsConnected -> BadgeTone.SUCCESS
                                    autoOn -> BadgeTone.PRIMARY
                                    else -> BadgeTone.WARNING
                                },
                                dot = true
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            floatingActionButton = {
                if (currentTab == GatewayTab.MAPPINGS) {
                    FloatingActionButton(
                        onClick = { mappingEditorSignal++ },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_add_mapping")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Добавить связку чатов"
                        )
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        GatewayTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (tab == GatewayTab.SETTINGS) settingsInitialTab = 0
                                    if (tab == GatewayTab.DASHBOARD) viewModel.refreshSessionLoginStatus()
                                    currentTab = tab
                                },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        dlqCount = state.pendingDlqCount
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        GatewayTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab == GatewayTab.SETTINGS) settingsInitialTab = 0
                                    if (tab == GatewayTab.DASHBOARD) viewModel.refreshSessionLoginStatus()
                                    currentTab = tab
                                },
                                modifier = Modifier.testTag(tab.tag),
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        dlqCount = state.pendingDlqCount
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) }
                            )
                        }
                    }
                }

                val dividerArgb = MaterialTheme.colorScheme.outlineVariant.toArgb()
                Box(modifier = Modifier.weight(1f)) {
                    // Always-attached WebView host: never detached on tab switches or MAX<->TG toggles
                    PersistentWebViewHost(
                        bridgeManager = bridgeManager,
                        bridgeState = bridgeState,
                        isSessionsTabVisible = currentTab == GatewayTab.SESSIONS,
                        activeTarget = activeWebTarget,
                        splitMode = sessionsSplitMode,
                        topOffsetPx = sessionsHeaderHeightPx,
                        dividerColorArgb = dividerArgb,
                        modifier = Modifier.fillMaxSize()
                    )

                    when (currentTab) {
                        GatewayTab.DASHBOARD -> Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            DashboardScreen(
                                state = state,
                                bridgeState = bridgeState,
                                onToggleAutoRelay = viewModel::toggleAutoRelay,
                                onRunPurge = viewModel::runPurgeJob,
                                onOpenWebSession = { target ->
                                    activeWebTarget = target
                                    currentTab = GatewayTab.SESSIONS
                                },
                                onOpenRelay = {
                                    bridgeManager.clearDirectSendStatus()
                                    relayInitialText = ""
                                    relaySheetOpen = true
                                },
                                onOpenSettings = {
                                    settingsInitialTab = 0
                                    currentTab = GatewayTab.SETTINGS
                                },
                                onOpenMappings = { currentTab = GatewayTab.MAPPINGS },
                                onOpenSecurity = {
                                    settingsInitialTab = 1
                                    currentTab = GatewayTab.SETTINGS
                                },
                                onOpenDlq = {
                                    settingsInitialTab = 3
                                    currentTab = GatewayTab.SETTINGS
                                }
                            )
                        }
                        GatewayTab.SESSIONS -> SessionsScreen(
                            bridgeManager = bridgeManager,
                            autoRelayEnabled = state.settings.autoRelayEnabled,
                            activeTarget = activeWebTarget,
                            availableMaxChats = state.availableMaxChats,
                            availableTgChats = state.availableTgChats,
                            pendingChatIdToOpen = pendingChatIdToOpen,
                            onConsumePendingChatId = { pendingChatIdToOpen = null },
                            onSelectTarget = { activeWebTarget = it },
                            onOpenRelay = {
                                bridgeManager.clearDirectSendStatus()
                                relayInitialText = ""
                                relaySheetOpen = true
                            },
                            onLogSessionEvent = viewModel::logSessionEvent,
                            onChatsDiscovered = viewModel::mergeWebSessionChats,
                            onCookiesCleared = viewModel::onSessionCookiesCleared,
                            syncBarTitle = activeSyncBarMapping?.title,
                            syncBarChatId = activeSyncBarMapping?.let { m ->
                                if (syncSheetDirection == "MAX_TO_TG") m.maxChatId else m.tgChatId
                            }.orEmpty(),
                            syncBarLimit = syncSheetLimit,
                            splitMode = sessionsSplitMode,
                            onSplitModeChanged = { sessionsSplitMode = it },
                            onHeaderHeightPxChanged = { sessionsHeaderHeightPx = it },
                            onSyncMessagesCaptured = { result ->
                                val targetMapping = activeSyncBarMapping
                                if (targetMapping != null) {
                                    syncSheetInitialText = result.text
                                    syncSheetCaptureHint = result.hint
                                    syncSheetMapping = targetMapping
                                    viewModel.showMessage(result.hint)
                                }
                            },
                            onDismissSyncBar = { activeSyncBarMapping = null }
                        )
                        GatewayTab.MAPPINGS -> Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            MappingsScreen(
                                mappings = state.mappings,
                                availableMaxChats = state.availableMaxChats,
                                availableTgChats = state.availableTgChats,
                                isDiscoveringMax = state.isDiscoveringMax,
                                isDiscoveringTg = state.isDiscoveringTg,
                                maxDiscoveryStatus = state.maxDiscoveryStatus,
                                maxDiscoveryError = state.maxDiscoveryError,
                                tgDiscoveryStatus = state.tgDiscoveryStatus,
                                tgDiscoveryError = state.tgDiscoveryError,
                                onRefreshMaxChats = viewModel::refreshAvailableMaxChats,
                                onRefreshTgChats = viewModel::refreshAvailableTgChats,
                                onOpenWebSession = { target ->
                                    activeWebTarget = target
                                    currentTab = GatewayTab.SESSIONS
                                },
                                onSaveMapping = viewModel::saveMapping,
                                onToggleEnabled = viewModel::toggleMappingEnabled,
                                onDeleteMapping = viewModel::deleteMapping,
                                onSyncMapping = { mapping ->
                                    bridgeManager.clearDirectSendStatus()
                                    syncSheetDirection = if (mapping.direction == "MAX_TO_TG") "MAX_TO_TG" else "TG_TO_MAX"
                                    syncSheetLimit = 50
                                    syncSheetInitialText = ""
                                    syncSheetCaptureHint = null
                                    syncSheetMapping = mapping
                                },
                                onRelayMapping = { mapping ->
                                    bridgeManager.clearDirectSendStatus()
                                    relayInitialText = ""
                                    relayInitialMappingId = mapping.id
                                    relaySheetOpen = true
                                },
                                autoRelayEnabled = state.settings.autoRelayEnabled,
                                maxWsConnected = bridgeState.maxWsConnected,
                                onToggleAutoRelay = viewModel::toggleAutoRelay,
                                openEditorSignal = mappingEditorSignal
                            )
                        }
                        GatewayTab.SETTINGS -> Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            AuditSettingsScreen(
                                auditLogs = state.auditLogs,
                                dlqEntries = state.dlqEntries,
                                egressRules = state.egressRules,
                                egressTestOutcome = state.egressTestOutcome,
                                fallbackPolicies = state.fallbackPolicies,
                                checklistItems = state.checklistItems,
                                settings = state.settings,
                                initialTab = settingsInitialTab,
                                onSaveSettings = viewModel::saveSettings,
                                onRunPurge = viewModel::runPurgeJob,
                                onTestHost = viewModel::testEgressHost,
                                onAddRule = viewModel::addEgressRule,
                                onToggleRule = viewModel::toggleEgressRule,
                                onDeleteRule = viewModel::deleteEgressRule,
                                onCycleFallback = viewModel::cycleFallbackPolicy,
                                onToggleChecklist = viewModel::toggleChecklistItem,
                                onRetryDlq = viewModel::retryDlq,
                                onResolveDlq = viewModel::resolveDlq,
                                onDeleteDlq = viewModel::deleteDlq,
                                onRecordDlqTest = viewModel::recordDlqTestCase,
                                onBuildExport = viewModel::buildAuditExportText
                            )
                        }
                    }
                }
            }
        }
    }

    if (relaySheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                relaySheetOpen = false
                relayInitialMappingId = null
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RelayBridgeSheet(
                initialText = relayInitialText,
                mappings = state.mappings,
                initialMappingId = relayInitialMappingId,
                isSendingDirect = bridgeState.isSendingDirect,
                directSendStatus = bridgeState.directSendStatus,
                onSendDirect = { target, chatId, msgText, title, dir ->
                    scope.launch {
                        val res = bridgeManager.sendDirect(target, chatId, msgText, title, dir)
                        viewModel.showMessage(res.summary)
                    }
                },
                onRelaySent = { dir, chars, parts ->
                    viewModel.logRelaySent(dir, chars, parts)
                },
                onOpenTargetWeb = { target, chatId ->
                    activeWebTarget = target
                    pendingChatIdToOpen = chatId
                    currentTab = GatewayTab.SESSIONS
                },
                onClose = {
                    relaySheetOpen = false
                    relayInitialMappingId = null
                }
            )
        }
    }

    syncSheetMapping?.let { mapping ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                syncSheetMapping = null
                syncSheetInitialText = ""
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            HistorySyncSheet(
                mapping = mapping,
                initialDirection = syncSheetDirection,
                initialLimit = syncSheetLimit,
                initialText = syncSheetInitialText,
                initialCaptureHint = syncSheetCaptureHint,
                sourceReady = if (syncSheetDirection == "MAX_TO_TG") bridgeState.maxWsConnected else bridgeState.tgCommitted && bridgeState.tgAlive,
                isSendingDirect = bridgeState.isSendingDirect,
                directSendStatus = bridgeState.directSendStatus,
                onCaptureNow = { target, chatId, lim, onResult ->
                    bridgeManager.ensureTargetCreated(target, loadIfBlank = true)
                    bridgeManager.captureVisibleMessages(target, lim, chatId) { result ->
                        syncSheetCaptureHint = result.hint
                        if (result.ok) {
                            syncSheetInitialText = result.text
                        }
                        viewModel.showMessage(result.hint)
                        onResult(result.text, result.hint)
                    }
                },
                onOpenSourceChat = { target, chatId, dir, lim ->
                    syncSheetDirection = dir
                    syncSheetLimit = lim
                    activeSyncBarMapping = mapping
                    syncSheetMapping = null
                    activeWebTarget = target
                    pendingChatIdToOpen = chatId
                    currentTab = GatewayTab.SESSIONS
                },
                onOpenDestinationChat = { target, chatId ->
                    syncSheetMapping = null
                    syncSheetInitialText = ""
                    syncSheetCaptureHint = null
                    activeSyncBarMapping = null
                    activeWebTarget = target
                    pendingChatIdToOpen = chatId
                    currentTab = GatewayTab.SESSIONS
                },
                onSendDirectPart = { target, chatId, text, dir, lim, totalParts, onDone ->
                    scope.launch {
                        val res = bridgeManager.sendDirect(target, chatId, text, mapping.title, dir)
                        if (res.ok) {
                            viewModel.logHistorySync(mapping.title, dir, lim, text.length, totalParts)
                        }
                        viewModel.showMessage(res.summary)
                        onDone(res.ok)
                    }
                },
                onBatchSynced = { dir, lim, chars, parts ->
                    viewModel.logHistorySync(mapping.title, dir, lim, chars, parts)
                },
                onClose = {
                    syncSheetMapping = null
                    syncSheetInitialText = ""
                    syncSheetCaptureHint = null
                }
            )
        }
    }
}

@Composable
private fun TabIconWithBadge(
    tab: GatewayTab,
    selected: Boolean,
    dlqCount: Int
) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    if (tab == GatewayTab.SETTINGS && dlqCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = MaterialTheme.colorScheme.error) {
                    Text(dlqCount.coerceAtMost(99).toString())
                }
            }
        ) {
            Icon(icon, contentDescription = tab.label)
        }
    } else {
        Icon(icon, contentDescription = tab.label)
    }
}
