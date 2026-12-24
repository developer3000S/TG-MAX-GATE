package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.ForwardToInbox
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper
import com.example.ui.components.BadgeTone
import com.example.ui.components.ChatPickerSheetContent
import com.example.ui.components.InfoBanner
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONTokener

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

// Matches web.max.ru dark #boot-loader surface so loading never shows a dead #000000 void
private const val WEBVIEW_BG_COLOR = 0xFF17181C.toInt()

private val ALLOWED_WEB_HOSTS = setOf(
    "max.ru",
    "web.max.ru",
    "oneme.ru",
    "vk.com",
    "vk.ru",
    "id.vk.com",
    "oauth.vk.com",
    "login.vk.com",
    "ok.ru",
    "mail.ru",
    "gosuslugi.ru",
    "telegram.org",
    "web.telegram.org",
    "t.me",
    "oauth.telegram.org"
)

private val APP_DEEPLINK_SCHEMES = setOf("intent", "market", "oneme", "max", "tg", "tel", "mailto")

private fun isAllowedSessionUrl(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val h = host.lowercase()
    return ALLOWED_WEB_HOSTS.any { allowed -> h == allowed || h.endsWith(".$allowed") }
}

private fun isLikelyEmulator(): Boolean {
    val fingerprint = Build.FINGERPRINT.lowercase()
    val model = Build.MODEL.lowercase()
    val hardware = Build.HARDWARE.lowercase()
    val product = Build.PRODUCT.lowercase()
    return fingerprint.contains("generic") ||
        fingerprint.contains("emulator") ||
        model.contains("sdk_gphone") ||
        model.contains("emulator") ||
        model.contains("android sdk") ||
        hardware.contains("goldfish") ||
        hardware.contains("ranchu") ||
        product.contains("sdk") ||
        product.contains("vbox")
}

private data class SessionErrorState(
    val isSslError: Boolean = false,
    val title: String = "",
    val detail: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(
    activeTarget: MessengerTarget,
    availableMaxChats: List<DiscoveredChat>,
    availableTgChats: List<DiscoveredChat>,
    pendingChatIdToOpen: String?,
    onConsumePendingChatId: () -> Unit,
    onSelectTarget: (MessengerTarget) -> Unit,
    onOpenRelay: () -> Unit,
    onLogSessionEvent: (String, String, String) -> Unit,
    onChatsDiscovered: (MessengerTarget, List<DiscoveredChat>, Boolean) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var splitMode by remember { mutableStateOf(false) }
    var maxDesktopMode by remember { mutableStateOf(true) }
    var tgDesktopMode by remember { mutableStateOf(false) }
    // Software layer avoids pure #000000 EGL/compositor textures inside Compose on cloud emulators
    var useSoftwareLayer by remember { mutableStateOf(isLikelyEmulator()) }

    var maxProgress by remember { mutableIntStateOf(0) }
    var tgProgress by remember { mutableIntStateOf(0) }
    var maxCommitted by remember { mutableStateOf(false) }
    var tgCommitted by remember { mutableStateOf(false) }
    var maxCurrentUrl by remember { mutableStateOf(MessengerTarget.MAX.webUrl) }
    var tgCurrentUrl by remember { mutableStateOf(MessengerTarget.TELEGRAM.webUrl) }
    var maxError by remember { mutableStateOf<SessionErrorState?>(null) }
    var tgError by remember { mutableStateOf<SessionErrorState?>(null) }
    var lastConsoleError by remember { mutableStateOf<String?>(null) }
    var showSlowHint by remember { mutableStateOf(false) }

    var showClearDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showChatSwitcher by remember { mutableStateOf(false) }

    // Lazily keep WebView instances so sessions persist across tab switches,
    // WITHOUT mounting two overlapping GL surfaces simultaneously in single-pane mode.
    val maxWebView = remember {
        createSecureMessengerWebView(
            context = context,
            desktopMode = true,
            softwareLayer = useSoftwareLayer,
            onProgress = { maxProgress = it },
            onUrlChanged = { maxCurrentUrl = it },
            onCommitted = { maxCommitted = true },
            onError = { err ->
                maxError = err
                if (err != null) maxCommitted = true
            },
            onConsoleError = { msg -> lastConsoleError = msg }
        )
    }
    val tgWebView = remember {
        createSecureMessengerWebView(
            context = context,
            desktopMode = false,
            softwareLayer = useSoftwareLayer,
            onProgress = { tgProgress = it },
            onUrlChanged = { tgCurrentUrl = it },
            onCommitted = { tgCommitted = true },
            onError = { err ->
                tgError = err
                if (err != null) tgCommitted = true
            },
            onConsoleError = { msg -> lastConsoleError = msg }
        )
    }

    val currentWebView = if (activeTarget == MessengerTarget.MAX) maxWebView else tgWebView
    val currentProgress = if (activeTarget == MessengerTarget.MAX) maxProgress else tgProgress
    val currentCommitted = if (activeTarget == MessengerTarget.MAX) maxCommitted else tgCommitted
    val currentUrl = if (activeTarget == MessengerTarget.MAX) maxCurrentUrl else tgCurrentUrl
    val currentError = if (activeTarget == MessengerTarget.MAX) maxError else tgError
    val isDesktopMode = if (activeTarget == MessengerTarget.MAX) maxDesktopMode else tgDesktopMode

    // Show slow-load fallback actions if page hasn't committed after 10 seconds
    LaunchedEffect(activeTarget, currentCommitted, currentError) {
        showSlowHint = false
        if (!currentCommitted && currentError == null) {
            delay(10_000)
            if (!currentCommitted && currentError == null) {
                showSlowHint = true
            }
        }
    }

    // Navigate directly to a requested chat when jumping from RelayBridgeSheet or mappings
    LaunchedEffect(activeTarget, pendingChatIdToOpen) {
        val requestedId = pendingChatIdToOpen?.trim().orEmpty()
        if (requestedId.isNotEmpty()) {
            val chatList = if (activeTarget == MessengerTarget.MAX) availableMaxChats else availableTgChats
            val hint = chatList.firstOrNull { it.id == requestedId }?.detail
            val url = RelayHelper.buildWebChatUrl(activeTarget, requestedId, hint)
            currentWebView.post {
                if (activeTarget == MessengerTarget.MAX) {
                    maxError = null
                    maxCommitted = false
                } else {
                    tgError = null
                    tgCommitted = false
                }
                currentWebView.loadUrl(url)
            }
            onConsumePendingChatId()
        }
    }

    // Periodically read visible chat list metadata (id, title, type only) once SPA commits
    LaunchedEffect(activeTarget, currentCommitted, currentUrl) {
        if (currentCommitted && currentError == null) {
            delay(2_800)
            extractChatsFromWebView(currentWebView, activeTarget) { found ->
                onChatsDiscovered(activeTarget, found, false)
            }
            delay(5_000)
            extractChatsFromWebView(currentWebView, activeTarget) { found ->
                onChatsDiscovered(activeTarget, found, false)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    maxWebView.onResume()
                    tgWebView.onResume()
                    maxWebView.resumeTimers()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    extractChatsFromWebView(maxWebView, MessengerTarget.MAX) { found ->
                        if (found.isNotEmpty()) onChatsDiscovered(MessengerTarget.MAX, found, false)
                    }
                    extractChatsFromWebView(tgWebView, MessengerTarget.TELEGRAM) { found ->
                        if (found.isNotEmpty()) onChatsDiscovered(MessengerTarget.TELEGRAM, found, false)
                    }
                    maxWebView.onPause()
                    tgWebView.onPause()
                    CookieManager.getInstance().flush()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            CookieManager.getInstance().flush()
            (maxWebView.parent as? ViewGroup)?.removeView(maxWebView)
            (tgWebView.parent as? ViewGroup)?.removeView(tgWebView)
            maxWebView.destroy()
            tgWebView.destroy()
        }
    }

    fun applyLayerType(software: Boolean) {
        useSoftwareLayer = software
        val layer = if (software) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_HARDWARE
        maxWebView.setLayerType(layer, null)
        tgWebView.setLayerType(layer, null)
        maxWebView.invalidate()
        tgWebView.invalidate()
    }

    fun toggleUserAgent() {
        if (activeTarget == MessengerTarget.MAX) {
            maxDesktopMode = !maxDesktopMode
            maxError = null
            maxCommitted = false
            maxWebView.settings.userAgentString = if (maxDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
            maxWebView.loadUrl(MessengerTarget.MAX.webUrl)
        } else {
            tgDesktopMode = !tgDesktopMode
            tgError = null
            tgCommitted = false
            tgWebView.settings.userAgentString = if (tgDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
            tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl)
        }
    }

    fun reloadActive(resetToHome: Boolean = false) {
        lastConsoleError = null
        showSlowHint = false
        if (activeTarget == MessengerTarget.MAX) {
            maxError = null
            maxCommitted = false
            if (resetToHome) maxWebView.loadUrl(MessengerTarget.MAX.webUrl) else maxWebView.reload()
        } else {
            tgError = null
            tgCommitted = false
            if (resetToHome) tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl) else tgWebView.reload()
        }
    }

    BackHandler(enabled = currentWebView.canGoBack()) {
        currentWebView.goBack()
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
                                        extractChatsFromWebView(currentWebView, activeTarget) { found ->
                                            onChatsDiscovered(activeTarget, found, true)
                                            onLogSessionEvent(
                                                "WEB_CHATS_SCAN",
                                                activeTarget.title,
                                                "Считано метаданных чатов из веб-сессии: ${found.size}"
                                            )
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Обновить страницу") },
                                    leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        reloadActive(resetToHome = true)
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
                                        toggleUserAgent()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (useSoftwareLayer) "Аппаратный рендер WebView"
                                            else "Программный рендер (фикс чёрного экрана)"
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Outlined.Layers, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        applyLayerType(!useSoftwareLayer)
                                        reloadActive(resetToHome = false)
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
                                    onClick = { reloadActive(resetToHome = true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("Повторить")
                                }
                                OutlinedButton(
                                    onClick = { RelayHelper.openExternalBrowser(context, activeTarget.webUrl) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("В браузере")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!RelayHelper.openMessengerApp(context, activeTarget)) {
                                            RelayHelper.openExternalBrowser(context, activeTarget.webUrl)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Text("В прилож.")
                                }
                            }
                        }
                    }
                }
            }

            // Main WebView viewport: strictly mount ONE WebView in single-pane mode
            // to eliminate overlapping Chromium GL surface black-screen bugs.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (canSplit && splitMode) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = {
                                (maxWebView.parent as? ViewGroup)?.removeView(maxWebView)
                                maxWebView.visibility = View.VISIBLE
                                maxWebView.post {
                                    if (maxWebView.url.isNullOrBlank()) {
                                        maxWebView.loadUrl(MessengerTarget.MAX.webUrl)
                                    }
                                }
                                maxWebView
                            },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                        Spacer(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        AndroidView(
                            factory = {
                                (tgWebView.parent as? ViewGroup)?.removeView(tgWebView)
                                tgWebView.visibility = View.VISIBLE
                                tgWebView.post {
                                    if (tgWebView.url.isNullOrBlank()) {
                                        tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl)
                                    }
                                }
                                tgWebView
                            },
                            modifier = Modifier.weight(1f).fillMaxSize()
                        )
                    }
                } else {
                    key(activeTarget) {
                        val targetView = if (activeTarget == MessengerTarget.MAX) maxWebView else tgWebView
                        AndroidView(
                            factory = {
                                (targetView.parent as? ViewGroup)?.removeView(targetView)
                                targetView.visibility = View.VISIBLE
                                targetView.onResume()
                                targetView.post {
                                    if (targetView.url.isNullOrBlank()) {
                                        targetView.loadUrl(activeTarget.webUrl)
                                    }
                                }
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

                // Visible loading state until the first frame commits (never a silent black void)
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
                            if (!lastConsoleError.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = lastConsoleError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (showSlowHint) {
                                Spacer(modifier = Modifier.height(18.dp))
                                Text(
                                    text = "Страница долго отвечает. Можно переключить тип рендера в меню ⋮ или открыть официальную веб-версию в браузере.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            applyLayerType(!useSoftwareLayer)
                                            reloadActive(resetToHome = true)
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
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        maxWebView.clearCache(true)
                        tgWebView.clearCache(true)
                        maxError = null
                        tgError = null
                        maxCommitted = false
                        tgCommitted = false
                        maxWebView.loadUrl(MessengerTarget.MAX.webUrl)
                        tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl)
                        onLogSessionEvent(
                            "WEB_SESSION_CLEAR",
                            "web.max.ru · web.telegram.org",
                            "Куки и кэш обеих веб-сессий очищены пользователем"
                        )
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
                    extractChatsFromWebView(currentWebView, activeTarget) { found ->
                        onChatsDiscovered(activeTarget, found, true)
                    }
                },
                onSelectChat = { chat ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, chat.id, chat.detail)
                    if (activeTarget == MessengerTarget.MAX) {
                        maxError = null
                        maxCommitted = false
                    } else {
                        tgError = null
                        tgCommitted = false
                    }
                    currentWebView.loadUrl(url)
                },
                onApplyManualId = { id ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, id)
                    currentWebView.loadUrl(url)
                },
                onOpenWebSession = { showChatSwitcher = false },
                onDismiss = { showChatSwitcher = false }
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSecureMessengerWebView(
    context: android.content.Context,
    desktopMode: Boolean,
    softwareLayer: Boolean,
    onProgress: (Int) -> Unit,
    onUrlChanged: (String) -> Unit,
    onCommitted: () -> Unit,
    onError: (SessionErrorState?) -> Unit,
    onConsoleError: (String?) -> Unit
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(WEBVIEW_BG_COLOR)
        setLayerType(
            if (softwareLayer) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_HARDWARE,
            null
        )

        settings.apply {
            javaScriptEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = if (desktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
                if (newProgress >= 95) {
                    onCommitted()
                }
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    val msg = consoleMessage.message().orEmpty()
                    if (msg.isNotBlank() && !msg.contains("csp", ignoreCase = true)) {
                        onConsoleError(msg.take(140))
                    }
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                val scheme = uri.scheme?.lowercase().orEmpty()

                if (scheme == "blob" || scheme == "data" || scheme == "about") {
                    return false
                }
                if (scheme in APP_DEEPLINK_SCHEMES) {
                    return true
                }
                if (scheme != "https") {
                    return true
                }
                return if (isAllowedSessionUrl(uri.host)) {
                    false
                } else {
                    RelayHelper.openExternalBrowser(context, uri.toString())
                    true
                }
            }

            override fun onPageStarted(
                view: WebView?,
                url: String?,
                favicon: android.graphics.Bitmap?
            ) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank()) {
                    onUrlChanged(url)
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                onCommitted()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    onUrlChanged(url)
                }
                onCommitted()
                CookieManager.getInstance().flush()
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request?.isForMainFrame == true) {
                    val status = errorResponse?.statusCode ?: 0
                    if (status >= 400) {
                        onError(
                            SessionErrorState(
                                isSslError = false,
                                title = "Сервер вернул HTTP $status",
                                detail = "Адрес ${request.url} ответил кодом $status. Попробуйте «Повторить» или откройте в браузере."
                            )
                        )
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val code = error?.errorCode ?: -1
                    val desc = error?.description?.toString().orEmpty()
                    onError(
                        SessionErrorState(
                            isSslError = false,
                            title = "Не удалось открыть ${request.url.host ?: "сайт"}",
                            detail = "Ошибка загрузки ($code): ${desc.ifBlank { "проверьте сеть или доступность домена" }}. Попробуйте режим ПК/Моб. или браузер."
                        )
                    )
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                val sslCode = when (error?.primaryError) {
                    SslError.SSL_UNTRUSTED -> "SSL_UNTRUSTED (недоверенный УЦ)"
                    SslError.SSL_EXPIRED -> "SSL_EXPIRED (истёк)"
                    SslError.SSL_IDMISMATCH -> "SSL_IDMISMATCH (несовпадение домена)"
                    SslError.SSL_NOTYETVALID -> "SSL_NOTYETVALID (ещё не действителен)"
                    else -> "Ошибка TLS"
                }
                onError(
                    SessionErrorState(
                        isSslError = true,
                        title = "Ошибка сертификата TLS",
                        detail = "$sslCode на ${error?.url ?: "сайте"}. Установите сертификат Минцифры в Android (пользовательские CA разрешены) или откройте в браузере."
                    )
                )
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    detail?.didCrash() == true
                } else {
                    true
                }
                onError(
                    SessionErrorState(
                        isSslError = false,
                        title = if (crashed) "Процесс WebView завершился" else "WebView остановлен системой",
                        detail = "Попробуйте программный рендер (меню ⋮) или откройте веб-версию в браузере."
                    )
                )
                return true
            }
        }
    }
}

/**
 * Strictly read-only DOM metadata scan (chat ID, display title, inferred type).
 * NEVER reads message text, history, cookies, or tokens.
 */
private fun extractChatsFromWebView(
    webView: WebView,
    target: MessengerTarget,
    onResult: (List<DiscoveredChat>) -> Unit
) {
    val script = when (target) {
        MessengerTarget.TELEGRAM -> """
            (function() {
              try {
                var out = [];
                var seen = {};
                function add(id, title, cls) {
                  if (!id) return;
                  id = String(id).trim();
                  if (!/^(-?\d{5,16}|@[A-Za-z0-9_]{3,})$/.test(id)) return;
                  if (seen[id]) return;
                  title = (title || '').replace(/\s+/g, ' ').trim();
                  if (title.length > 80) title = title.slice(0, 80);
                  if (!title) return;
                  var t = 'GROUP';
                  var low = (cls || '').toLowerCase();
                  if (low.indexOf('channel') >= 0 || low.indexOf('broadcast') >= 0) t = 'CHANNEL';
                  else if (id.indexOf('-100') === 0) t = 'GROUP';
                  else if (id.charAt(0) !== '-' && id.charAt(0) !== '@') t = 'BOT_DIALOG';
                  seen[id] = true;
                  out.push({ id: id, title: title, chatType: t, detail: '' });
                }
                var nodes = document.querySelectorAll('[data-peer-id], a[href*="#"]');
                for (var i = 0; i < nodes.length && out.length < 150; i++) {
                  var el = nodes[i];
                  var pid = el.getAttribute('data-peer-id');
                  if (!pid) {
                    var href = el.getAttribute('href') || '';
                    var m = href.match(/#(-?\d{5,16}|@[A-Za-z0-9_]{3,})/);
                    if (m) pid = m[1];
                  }
                  if (!pid) continue;
                  var titleEl = el.querySelector('.fullName, .peer-title, .user-title, .title, h3, h4');
                  var title = titleEl ? titleEl.textContent : '';
                  if (!title) {
                    var firstLine = (el.innerText || '').split('\n')[0] || '';
                    title = firstLine;
                  }
                  add(pid, title, (el.className || '') + ' ' + (el.getAttribute('data-peer-type') || ''));
                }
                return JSON.stringify(out);
              } catch (e) {
                return '[]';
              }
            })();
        """.trimIndent()

        MessengerTarget.MAX -> """
            (function() {
              try {
                var out = [];
                var seen = {};
                function add(id, title, hint) {
                  if (!id) return;
                  id = String(id).trim();
                  if (!/^(-?\d{4,20}|@[A-Za-z0-9_]{3,}|[A-Za-z0-9_-]{6,32})$/.test(id)) return;
                  var bad = ['settings','profile','contacts','calls','login','auth','web','chats','search','archive','saved','menu','home','app'];
                  if (bad.indexOf(id.toLowerCase()) >= 0) return;
                  if (seen[id]) return;
                  title = (title || '').replace(/\s+/g, ' ').trim();
                  if (title.length > 80) title = title.slice(0, 80);
                  if (!title) return;
                  var low = (hint || '').toLowerCase();
                  var t = 'GROUP';
                  if (low.indexOf('channel') >= 0 || low.indexOf('канал') >= 0) t = 'CHANNEL';
                  else if (low.indexOf('dialog') >= 0 || low.indexOf('user') >= 0 || (id.charAt(0) !== '-' && /^\d+$/.test(id))) t = 'BOT_DIALOG';
                  seen[id] = true;
                  out.push({ id: id, title: title, chatType: t, detail: '' });
                }
                var nodes = document.querySelectorAll('[data-chat-id], [data-peer-id], a[href]');
                for (var i = 0; i < nodes.length && out.length < 150; i++) {
                  var el = nodes[i];
                  var cid = el.getAttribute('data-chat-id') || el.getAttribute('data-peer-id');
                  var href = el.getAttribute('href') || '';
                  if (!cid && href) {
                    var m = href.match(/\/(?:chat|chats|c|dialog|channel)\/(-?\d{4,20}|@[A-Za-z0-9_]{3,})/)
                      || href.match(/^\/(-?\d{5,20})$/)
                      || href.match(/#(-?\d{5,20})$/);
                    if (m) cid = m[1];
                  }
                  if (!cid) continue;
                  var titleEl = el.querySelector('h1, h2, h3, h4, [class*="title"], [class*="name"], strong');
                  var title = titleEl ? titleEl.textContent : '';
                  if (!title) {
                    var lines = (el.innerText || '').split('\n').map(function(s){ return s.trim(); }).filter(Boolean);
                    title = lines.length ? lines[0] : '';
                  }
                  add(cid, title, (el.className || '') + ' ' + href);
                }
                return JSON.stringify(out);
              } catch (e) {
                return '[]';
              }
            })();
        """.trimIndent()
    }

    runCatching {
        webView.evaluateJavascript(script) { raw ->
            if (raw.isNullOrBlank() || raw == "null") {
                onResult(emptyList())
                return@evaluateJavascript
            }
            val parsedList = runCatching {
                val decoded = JSONTokener(raw).nextValue()
                val jsonString = when (decoded) {
                    is String -> decoded
                    else -> raw
                }
                val arr = JSONArray(jsonString)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").trim()
                        val title = obj.optString("title").trim()
                        val type = obj.optString("chatType", "GROUP").trim()
                        val detail = obj.optString("detail").trim()
                        if (id.isNotBlank() && title.isNotBlank()) {
                            add(
                                DiscoveredChat(
                                    id = id,
                                    title = title,
                                    chatType = if (type in setOf("GROUP", "CHANNEL", "BOT_DIALOG")) type else "GROUP",
                                    platform = target,
                                    source = ChatSource.WEB_SESSION,
                                    detail = detail
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            onResult(parsedList)
        }
    }.onFailure {
        onResult(emptyList())
    }
}

