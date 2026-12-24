package com.example.ui.screens

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.ForwardToInbox
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlaylistAddCheck
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.DiscoveredChat
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper
import com.example.ui.bridge.WebBridgeManager
import com.example.ui.components.BadgeTone
import com.example.ui.components.ChatPickerSheetContent
import com.example.ui.components.InfoBanner
import com.example.ui.components.StatusPill
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    bridgeManager: WebBridgeManager,
    autoRelayEnabled: Boolean,
    activeTarget: MessengerTarget,
    availableMaxChats: List<DiscoveredChat>,
    availableTgChats: List<DiscoveredChat>,
    pendingChatIdToOpen: String?,
    onConsumePendingChatId: () -> Unit,
    onSelectTarget: (MessengerTarget) -> Unit,
    onOpenRelay: () -> Unit,
    onLogSessionEvent: (String, String, String) -> Unit,
    onChatsDiscovered: (MessengerTarget, List<DiscoveredChat>, Boolean) -> Unit = { _, _, _ -> },
    onCookiesCleared: () -> Unit = {},
    syncBarTitle: String? = null,
    syncBarLimit: Int = 50,
    onSyncMessagesCaptured: (String) -> Unit = {},
    onDismissSyncBar: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bridgeState by bridgeManager.state.collectAsStateWithLifecycle()

    var splitMode by remember { mutableStateOf(false) }
    var showSlowHint by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showChatSwitcher by remember { mutableStateOf(false) }

    // Ensure the requested WebView(s) exist without destroying the hidden one on tab switch
    LaunchedEffect(activeTarget, splitMode, autoRelayEnabled) {
        if (autoRelayEnabled || splitMode) {
            bridgeManager.ensureBothCreatedForAutoRelay()
        } else {
            bridgeManager.ensureTargetCreated(activeTarget, loadIfBlank = true)
        }
    }

    LaunchedEffect(activeTarget, splitMode, bridgeState.maxRecreateKey, bridgeState.tgRecreateKey, autoRelayEnabled) {
        val showMax = splitMode || activeTarget == MessengerTarget.MAX
        val showTg = splitMode || activeTarget == MessengerTarget.TELEGRAM
        bridgeManager.applyVisibilityPolicy(
            showMax = showMax,
            showTg = showTg,
            keepBackgroundAlive = autoRelayEnabled
        )
    }

    val currentWebView = if (activeTarget == MessengerTarget.MAX) {
        bridgeManager.getMaxWebView()
    } else {
        bridgeManager.getTgWebView()
    }
    val currentAlive = if (activeTarget == MessengerTarget.MAX) bridgeState.maxAlive else bridgeState.tgAlive
    val currentProgress = if (activeTarget == MessengerTarget.MAX) bridgeState.maxProgress else bridgeState.tgProgress
    val currentCommitted = if (activeTarget == MessengerTarget.MAX) bridgeState.maxCommitted else bridgeState.tgCommitted
    val currentUrl = if (activeTarget == MessengerTarget.MAX) bridgeState.maxCurrentUrl else bridgeState.tgCurrentUrl
    val currentError = if (activeTarget == MessengerTarget.MAX) bridgeState.maxError else bridgeState.tgError
    val currentConsoleError = if (activeTarget == MessengerTarget.MAX) bridgeState.maxConsoleError else bridgeState.tgConsoleError
    val isDesktopMode = if (activeTarget == MessengerTarget.MAX) bridgeState.maxDesktopMode else bridgeState.tgDesktopMode

    LaunchedEffect(activeTarget, currentCommitted, currentError) {
        showSlowHint = false
        if (!currentCommitted && currentError == null) {
            delay(10_000)
            if (!currentCommitted && currentError == null) {
                showSlowHint = true
            }
        }
    }

    // Navigate directly to a requested chat when jumping from RelayBridgeSheet, HistorySyncSheet, or Mappings
    LaunchedEffect(activeTarget, pendingChatIdToOpen, currentAlive) {
        val requestedId = pendingChatIdToOpen?.trim().orEmpty()
        if (requestedId.isNotEmpty()) {
            val chatList = if (activeTarget == MessengerTarget.MAX) availableMaxChats else availableTgChats
            val hint = chatList.firstOrNull { it.id == requestedId }?.detail
            val url = RelayHelper.buildWebChatUrl(activeTarget, requestedId, hint)
            bridgeManager.loadUrlInTarget(activeTarget, url)
            onConsumePendingChatId()
        }
    }

    // Auto-scan chat metadata once per settled URL with one gentle follow-up for MAX WS frames
    LaunchedEffect(activeTarget, currentCommitted, currentUrl, currentAlive) {
        if (currentCommitted && currentError == null && currentAlive) {
            delay(3_000)
            val ran = bridgeManager.maybeAutoScanAfterLoad(activeTarget)
            if (ran && activeTarget == MessengerTarget.MAX) {
                delay(4_500)
                bridgeManager.scanChats(MessengerTarget.MAX, isManual = false)
            }
        }
    }

    BackHandler(enabled = currentAlive && currentWebView?.canGoBack() == true) {
        currentWebView?.goBack()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("sessions_screen")
    ) {
        val canSplit = maxWidth >= 600.dp

        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                MessengerTarget.entries.forEach { target ->
                                    val selected = !splitMode && activeTarget == target
                                    Surface(
                                        onClick = {
                                            splitMode = false
                                            onSelectTarget(target)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            Color.Transparent
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .testTag("session_tab_${target.name.lowercase()}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp)
                                        ) {
                                            Text(
                                                text = target.title,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                ),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = { showChatSwitcher = true },
                            modifier = Modifier.testTag("session_chat_switcher_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Forum,
                                contentDescription = "Быстро переключиться на чат ${activeTarget.title}",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        IconButton(
                            onClick = onOpenRelay,
                            modifier = Modifier.testTag("session_relay_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ForwardToInbox,
                                contentDescription = "Переслать сообщение между Telegram и MAX",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.testTag("session_more_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = "Дополнительные действия веб-сессии",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Считать чаты в связки") },
                                    leadingIcon = { Icon(Icons.Outlined.PlaylistAddCheck, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        bridgeManager.scanChats(activeTarget, isManual = true)
                                        onLogSessionEvent(
                                            "WEB_CHATS_SCAN",
                                            activeTarget.title,
                                            "Запущено ручное считывание метаданных чатов"
                                        )
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Обновить страницу") },
                                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        bridgeManager.reloadTarget(activeTarget, resetToHome = true)
                                    }
                                )
                                if (canSplit) {
                                    DropdownMenuItem(
                                        text = { Text(if (splitMode) "Одна панель" else "Две панели") },
                                        leadingIcon = { Icon(Icons.Outlined.ViewColumn, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            splitMode = !splitMode
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(if (isDesktopMode) "Мобильная версия" else "Версия для ПК") },
                                    leadingIcon = {
                                        Icon(
                                            if (isDesktopMode) Icons.Outlined.Smartphone else Icons.Outlined.Computer,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        bridgeManager.toggleUserAgent(activeTarget)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (bridgeState.useSoftwareLayer) "Аппаратный рендер WebView"
                                            else "Программный рендер (фикс чёрного экрана)"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Layers, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        bridgeManager.applyLayerType(!bridgeState.useSoftwareLayer)
                                        bridgeManager.reloadTarget(activeTarget, resetToHome = false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Открыть в браузере") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        RelayHelper.openExternalBrowser(context, activeTarget.webUrl)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Очистить куки сессий") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Outlined.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        showClearDialog = true
                                    }
                                )
                            }
                        }
                    }

                    // Compact live bridge status strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (bridgeState.maxWsConnected) "MAX WS: OK" else "MAX WS: ожид.",
                            tone = if (bridgeState.maxWsConnected) BadgeTone.SUCCESS else BadgeTone.WARNING,
                            dot = true
                        )
                        StatusPill(
                            text = if (bridgeState.tgOpenChatId.isNotBlank()) "TG: ${bridgeState.tgOpenChatId}" else "TG: откройте чат",
                            tone = if (bridgeState.tgOpenChatId.isNotBlank()) BadgeTone.INFO else BadgeTone.NEUTRAL
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        if (autoRelayEnabled) {
                            StatusPill(
                                text = "МОСТ: ${bridgeState.relayedCount}",
                                tone = BadgeTone.PRIMARY,
                                dot = true
                            )
                        }
                    }

                    if (currentProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { currentProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.Transparent
                        )
                    }
                }
            }

            AnimatedVisibility(visible = !syncBarTitle.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Синхр.: ${syncBarTitle.orEmpty()}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                bridgeManager.captureVisibleMessages(activeTarget, syncBarLimit) { text ->
                                    onSyncMessagesCaptured(text)
                                }
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("session_capture_sync_button")
                        ) {
                            Text("Забрать ($syncBarLimit)", maxLines = 1)
                        }
                        IconButton(
                            onClick = onDismissSyncBar,
                            modifier = Modifier.testTag("session_dismiss_sync_bar")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Закрыть панель синхронизации",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = currentError != null) {
                currentError?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            InfoBanner(
                                icon = if (err.isSslError) Icons.Outlined.VerifiedUser else Icons.Outlined.ErrorOutline,
                                title = err.title,
                                body = err.detail,
                                tone = if (err.isSslError) BadgeTone.WARNING else BadgeTone.ERROR
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { bridgeManager.reloadTarget(activeTarget, resetToHome = true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("Повторить")
                                }
                                OutlinedButton(
                                    onClick = {
                                        bridgeManager.applyLayerType(!bridgeState.useSoftwareLayer)
                                        bridgeManager.recreateTarget(activeTarget)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text(if (bridgeState.useSoftwareLayer) "Аппар." else "Прогр.")
                                }
                                OutlinedButton(
                                    onClick = { RelayHelper.openExternalBrowser(context, activeTarget.webUrl) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("Браузер")
                                }
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (canSplit && splitMode) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        val mView = bridgeManager.getMaxWebView()
                        if (mView != null && bridgeState.maxAlive) {
                            key(bridgeState.maxRecreateKey) {
                                AndroidView(
                                    factory = {
                                        (mView.parent as? ViewGroup)?.removeView(mView)
                                        mView.visibility = View.VISIBLE
                                        mView
                                    },
                                    modifier = Modifier.weight(1f).fillMaxSize()
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Button(
                                    onClick = { bridgeManager.recreateTarget(MessengerTarget.MAX) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Запустить MAX")
                                }
                            }
                        }
                        Spacer(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        val tView = bridgeManager.getTgWebView()
                        if (tView != null && bridgeState.tgAlive) {
                            key(bridgeState.tgRecreateKey) {
                                AndroidView(
                                    factory = {
                                        (tView.parent as? ViewGroup)?.removeView(tView)
                                        tView.visibility = View.VISIBLE
                                        tView
                                    },
                                    modifier = Modifier.weight(1f).fillMaxSize()
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Button(
                                    onClick = { bridgeManager.recreateTarget(MessengerTarget.TELEGRAM) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Запустить Telegram")
                                }
                            }
                        }
                    }
                } else {
                    val activeKey = if (activeTarget == MessengerTarget.MAX) {
                        bridgeState.maxRecreateKey
                    } else {
                        bridgeState.tgRecreateKey
                    }
                    val targetView = currentWebView
                    if (targetView != null && currentAlive) {
                        key(activeTarget, activeKey) {
                            AndroidView(
                                factory = {
                                    (targetView.parent as? ViewGroup)?.removeView(targetView)
                                    targetView.visibility = View.VISIBLE
                                    runCatching { targetView.onResume() }
                                    targetView
                                },
                                modifier = Modifier.fillMaxSize(),
                                update = { view ->
                                    if (view.visibility != View.VISIBLE) {
                                        view.visibility = View.VISIBLE
                                    }
                                }
                            )
                        }
                    }
                }

                if (!splitMode && !currentCommitted && currentError == null) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "Загрузка ${activeTarget.title}…",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "$currentUrl · ${currentProgress.coerceIn(0, 100)}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (!currentConsoleError.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = currentConsoleError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (showSlowHint) {
                                Spacer(modifier = Modifier.height(18.dp))
                                Text(
                                    text = "Страница долго отвечает. Можно переключить тип рендера в меню ⋮ или открыть в браузере.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            bridgeManager.applyLayerType(!bridgeState.useSoftwareLayer)
                                            bridgeManager.reloadTarget(activeTarget, resetToHome = true)
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("Сменить рендер")
                                    }
                                    Button(
                                        onClick = { RelayHelper.openExternalBrowser(context, activeTarget.webUrl) },
                                        modifier = Modifier.height(48.dp)
                                    ) {
                                        Text("В браузере")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Сбросить веб-сессии?") },
            text = {
                Text("Будут удалены cookies и локальные данные MAX Web и Telegram Web. Потребуется повторный вход по номеру или QR-коду.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        bridgeManager.clearAllSessions()
                        onCookiesCleared()
                        showClearDialog = false
                    }
                ) {
                    Text("Сбросить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showChatSwitcher) {
        val activeChats = if (activeTarget == MessengerTarget.MAX) availableMaxChats else availableTgChats
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showChatSwitcher = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ChatPickerSheetContent(
                platform = activeTarget,
                chats = activeChats,
                selectedId = "",
                isLoading = false,
                statusNote = if (activeChats.isNotEmpty()) {
                    "Нажмите на чат, чтобы открыть его прямо в веб-сессии ${activeTarget.title}."
                } else {
                    "Войдите в ${activeTarget.title} и нажмите «Обновить» — список чатов сохранится локально."
                },
                errorNote = null,
                onRefresh = {
                    bridgeManager.scanChats(activeTarget, isManual = true)
                },
                onSelectChat = { chat ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, chat.id, chat.detail)
                    bridgeManager.loadUrlInTarget(activeTarget, url)
                },
                onApplyManualId = { id ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, id)
                    bridgeManager.loadUrlInTarget(activeTarget, url)
                },
                onOpenWebSession = { showChatSwitcher = false },
                onDismiss = { showChatSwitcher = false }
            )
        }
    }
}
