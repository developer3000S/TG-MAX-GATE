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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.MessengerTarget
import com.example.ui.components.BadgeTone
import com.example.ui.components.RelayBridgeSheet
import com.example.ui.components.StatusPill
import com.example.ui.screens.AuditSettingsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MappingsScreen
import com.example.ui.screens.SessionsScreen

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
    incomingSharedText: String? = null,
    onConsumeSharedText: () -> Unit = {},
    viewModel: GatewayViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by remember { mutableStateOf(GatewayTab.DASHBOARD) }
    var activeWebTarget by remember { mutableStateOf(MessengerTarget.MAX) }
    var pendingChatIdToOpen by remember { mutableStateOf<String?>(null) }
    var settingsInitialTab by remember { mutableIntStateOf(0) }
    var mappingEditorSignal by remember { mutableIntStateOf(0) }
    var relaySheetOpen by remember { mutableStateOf(false) }
    var relayInitialText by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }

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

    // Return to Dashboard on system Back from secondary tabs
    BackHandler(enabled = currentTab != GatewayTab.DASHBOARD) {
        currentTab = GatewayTab.DASHBOARD
    }

    val isUserWebMode = state.settings.connectionMode == "USER_WEB"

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
                                text = if (isUserWebMode) "ВЕБ-ВХОД" else "BOT API",
                                tone = if (isUserWebMode) BadgeTone.SUCCESS else BadgeTone.PRIMARY,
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

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        GatewayTab.DASHBOARD -> DashboardScreen(
                            state = state,
                            onRunWatchdog = viewModel::runWatchdogChecks,
                            onRunPurge = viewModel::runPurgeJob,
                            onOpenWebSession = { target ->
                                activeWebTarget = target
                                currentTab = GatewayTab.SESSIONS
                            },
                            onOpenRelay = {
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
                        GatewayTab.SESSIONS -> SessionsScreen(
                            activeTarget = activeWebTarget,
                            availableMaxChats = state.availableMaxChats,
                            availableTgChats = state.availableTgChats,
                            pendingChatIdToOpen = pendingChatIdToOpen,
                            onConsumePendingChatId = { pendingChatIdToOpen = null },
                            onSelectTarget = { activeWebTarget = it },
                            onOpenRelay = {
                                relayInitialText = ""
                                relaySheetOpen = true
                            },
                            onLogSessionEvent = viewModel::logSessionEvent,
                            onChatsDiscovered = viewModel::mergeWebSessionChats,
                            onSessionAuthDetected = viewModel::onSessionAuthDetected,
                            onCookiesCleared = viewModel::onSessionCookiesCleared
                        )
                        GatewayTab.MAPPINGS -> MappingsScreen(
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
                            openEditorSignal = mappingEditorSignal
                        )
                        GatewayTab.SETTINGS -> AuditSettingsScreen(
                            auditLogs = state.auditLogs,
                            dlqEntries = state.dlqEntries,
                            egressRules = state.egressRules,
                            egressTestOutcome = state.egressTestOutcome,
                            fallbackPolicies = state.fallbackPolicies,
                            checklistItems = state.checklistItems,
                            settings = state.settings,
                            initialTab = settingsInitialTab,
                            onSaveSettings = viewModel::saveSettings,
                            onRunWatchdog = viewModel::runWatchdogChecks,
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

    if (relaySheetOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { relaySheetOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            RelayBridgeSheet(
                initialText = relayInitialText,
                mappings = state.mappings,
                onRelaySent = { dir, chars, parts ->
                    viewModel.logRelaySent(dir, chars, parts)
                },
                onOpenTargetWeb = { target, chatId ->
                    activeWebTarget = target
                    pendingChatIdToOpen = chatId
                    currentTab = GatewayTab.SESSIONS
                },
                onClose = { relaySheetOpen = false }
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
