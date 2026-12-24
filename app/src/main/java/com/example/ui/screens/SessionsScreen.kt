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
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean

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
    onSessionAuthDetected: (MessengerTarget, Boolean) -> Unit = { _, _ -> },
    onCookiesCleared: () -> Unit = {},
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

    var maxCreated by remember { mutableStateOf(activeTarget == MessengerTarget.MAX) }
    var tgCreated by remember { mutableStateOf(activeTarget == MessengerTarget.TELEGRAM) }
    var maxAlive by remember { mutableStateOf(true) }
    var tgAlive by remember { mutableStateOf(true) }
    var maxRecreateKey by remember { mutableIntStateOf(0) }
    var tgRecreateKey by remember { mutableIntStateOf(0) }
    val isDisposed = remember { AtomicBoolean(false) }

    LaunchedEffect(activeTarget, splitMode) {
        if (activeTarget == MessengerTarget.MAX || splitMode) maxCreated = true
        if (activeTarget == MessengerTarget.TELEGRAM || splitMode) tgCreated = true
    }

    // Lazily create WebView instances only when needed so we don't double renderer RAM on open,
    // and replace the instance cleanly if Chromium kills the renderer process.
    val maxWebView: WebView? = if (maxCreated) {
        remember(maxRecreateKey) {
            createSecureMessengerWebView(
                context = context,
                desktopMode = maxDesktopMode,
                softwareLayer = useSoftwareLayer,
                onProgress = { maxProgress = it },
                onUrlChanged = { maxCurrentUrl = it },
                onCommitted = { maxCommitted = true },
                onError = { err ->
                    maxError = err
                    if (err != null) maxCommitted = true
                },
                onConsoleError = { msg -> lastConsoleError = msg },
                onRendererGone = { crashed ->
                    maxAlive = false
                    maxCommitted = true
                    maxError = SessionErrorState(
                        isSslError = false,
                        title = if (crashed) "Процесс WebView завершился" else "WebView остановлен системой",
                        detail = "Нажмите «Повторить», чтобы пересоздать сессию, или смените режим рендера."
                    )
                    onLogSessionEvent(
                        "WEB_RENDERER_GONE",
                        MessengerTarget.MAX.title,
                        if (crashed) "Chromium renderer завершился (crash), готов к пересозданию"
                        else "Chromium renderer остановлен системой"
                    )
                }
            )
        }
    } else {
        null
    }

    val tgWebView: WebView? = if (tgCreated) {
        remember(tgRecreateKey) {
            createSecureMessengerWebView(
                context = context,
                desktopMode = tgDesktopMode,
                softwareLayer = useSoftwareLayer,
                onProgress = { tgProgress = it },
                onUrlChanged = { tgCurrentUrl = it },
                onCommitted = { tgCommitted = true },
                onError = { err ->
                    tgError = err
                    if (err != null) tgCommitted = true
                },
                onConsoleError = { msg -> lastConsoleError = msg },
                onRendererGone = { crashed ->
                    tgAlive = false
                    tgCommitted = true
                    tgError = SessionErrorState(
                        isSslError = false,
                        title = if (crashed) "Процесс WebView завершился" else "WebView остановлен системой",
                        detail = "Нажмите «Повторить», чтобы пересоздать сессию, или смените режим рендера."
                    )
                    onLogSessionEvent(
                        "WEB_RENDERER_GONE",
                        MessengerTarget.TELEGRAM.title,
                        if (crashed) "Chromium renderer завершился (crash), готов к пересозданию"
                        else "Chromium renderer остановлен системой"
                    )
                }
            )
        }
    } else {
        null
    }

    // Properly destroy each WebView whenever it is recreated or removed
    DisposableEffect(maxWebView) {
        onDispose {
            maxWebView?.let { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
        }
    }
    DisposableEffect(tgWebView) {
        onDispose {
            tgWebView?.let { wv ->
                (wv.parent as? ViewGroup)?.removeView(wv)
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
        }
    }

    val currentWebView = if (activeTarget == MessengerTarget.MAX) maxWebView else tgWebView
    val currentAlive = if (activeTarget == MessengerTarget.MAX) maxAlive else tgAlive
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
    LaunchedEffect(activeTarget, pendingChatIdToOpen, currentWebView, currentAlive) {
        val requestedId = pendingChatIdToOpen?.trim().orEmpty()
        val wv = currentWebView
        if (requestedId.isNotEmpty() && wv != null && currentAlive) {
            val chatList = if (activeTarget == MessengerTarget.MAX) availableMaxChats else availableTgChats
            val hint = chatList.firstOrNull { it.id == requestedId }?.detail
            val url = RelayHelper.buildWebChatUrl(activeTarget, requestedId, hint)
            wv.post {
                if (!isDisposed.get()) {
                    val currentBase = wv.url.orEmpty().substringBefore("#")
                    val targetBase = url.substringBefore("#")
                    if (activeTarget == MessengerTarget.MAX) {
                        maxError = null
                        if (currentBase != targetBase) maxCommitted = false
                    } else {
                        tgError = null
                        if (currentBase != targetBase) tgCommitted = false
                    }
                    runCatching { wv.loadUrl(url) }
                }
            }
            onConsumePendingChatId()
        }
    }

    // Lightweight synchronous DOM-only login & chat metadata check (no IndexedDB, no fiber traversal).
    // Never reads message bodies or auth token values.
    LaunchedEffect(activeTarget, currentCommitted, currentUrl, currentWebView, currentAlive) {
        val wv = currentWebView
        if (currentCommitted && currentError == null && currentAlive && wv != null) {
            delay(2_500)
            if (!isDisposed.get() && currentAlive) {
                scanWebSessionState(
                    webView = wv,
                    target = activeTarget,
                    isManual = false,
                    isDisposed = isDisposed,
                    onAuthDetected = { loggedIn -> onSessionAuthDetected(activeTarget, loggedIn) },
                    onChats = { found, _ ->
                        if (found.isNotEmpty()) {
                            onSessionAuthDetected(activeTarget, true)
                            onChatsDiscovered(activeTarget, found, false)
                        }
                    }
                )
            }
            // At most two gentle follow-up checks only if no chats have been discovered yet
            val retryDelays = listOf(6_000L, 12_000L)
            for (waitMs in retryDelays) {
                val knownCount = if (activeTarget == MessengerTarget.MAX) availableMaxChats.size else availableTgChats.size
                if (knownCount > 0) break
                delay(waitMs)
                if (isDisposed.get() || !currentAlive) break
                val stillEmpty = (if (activeTarget == MessengerTarget.MAX) availableMaxChats.size else availableTgChats.size) == 0
                if (stillEmpty) {
                    scanWebSessionState(
                        webView = wv,
                        target = activeTarget,
                        isManual = false,
                        isDisposed = isDisposed,
                        onAuthDetected = { loggedIn -> onSessionAuthDetected(activeTarget, loggedIn) },
                        onChats = { found, _ ->
                            if (found.isNotEmpty()) {
                                onSessionAuthDetected(activeTarget, true)
                                onChatsDiscovered(activeTarget, found, false)
                            }
                        }
                    )
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner, maxWebView, tgWebView, maxAlive, tgAlive) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val m = maxWebView
                    val t = tgWebView
                    if (m != null && maxAlive) {
                        runCatching { m.onResume() }
                        runCatching { m.resumeTimers() }
                    }
                    if (t != null && tgAlive) {
                        runCatching { t.onResume() }
                        if (m == null || !maxAlive) runCatching { t.resumeTimers() }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    // Flush cookies and pause active WebViews only; never run JS scans during pause.
                    CookieManager.getInstance().flush()
                    if (maxWebView != null && maxAlive) runCatching { maxWebView.onPause() }
                    if (tgWebView != null && tgAlive) runCatching { tgWebView.onPause() }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed.set(true)
            CookieManager.getInstance().flush()
        }
    }

    fun applyLayerType(software: Boolean) {
        useSoftwareLayer = software
        val layer = if (software) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_HARDWARE
        if (maxAlive) {
            maxWebView?.setLayerType(layer, null)
            maxWebView?.invalidate()
        }
        if (tgAlive) {
            tgWebView?.setLayerType(layer, null)
            tgWebView?.invalidate()
        }
    }

    fun recreateTarget(target: MessengerTarget) {
        lastConsoleError = null
        showSlowHint = false
        if (target == MessengerTarget.MAX) {
            maxError = null
            maxCommitted = false
            maxAlive = true
            maxCreated = true
            maxRecreateKey++
        } else {
            tgError = null
            tgCommitted = false
            tgAlive = true
            tgCreated = true
            tgRecreateKey++
        }
    }

    fun toggleUserAgent() {
        if (activeTarget == MessengerTarget.MAX) {
            maxDesktopMode = !maxDesktopMode
            maxError = null
            maxCommitted = false
            if (!maxAlive || maxWebView == null) {
                recreateTarget(MessengerTarget.MAX)
            } else {
                maxWebView.settings.userAgentString = if (maxDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                maxWebView.loadUrl(MessengerTarget.MAX.webUrl)
            }
        } else {
            tgDesktopMode = !tgDesktopMode
            tgError = null
            tgCommitted = false
            if (!tgAlive || tgWebView == null) {
                recreateTarget(MessengerTarget.TELEGRAM)
            } else {
                tgWebView.settings.userAgentString = if (tgDesktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl)
            }
        }
    }

    fun reloadActive(resetToHome: Boolean = false) {
        lastConsoleError = null
        showSlowHint = false
        if (activeTarget == MessengerTarget.MAX) {
            if (!maxAlive || maxWebView == null) {
                recreateTarget(MessengerTarget.MAX)
                return
            }
            maxError = null
            maxCommitted = false
            if (resetToHome) maxWebView.loadUrl(MessengerTarget.MAX.webUrl) else maxWebView.reload()
        } else {
            if (!tgAlive || tgWebView == null) {
                recreateTarget(MessengerTarget.TELEGRAM)
                return
            }
            tgError = null
            tgCommitted = false
            if (resetToHome) tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl) else tgWebView.reload()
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
                                        val wv = currentWebView
                                        if (wv != null && currentAlive) {
                                            scanWebSessionState(
                                                webView = wv,
                                                target = activeTarget,
                                                isManual = true,
                                                isDisposed = isDisposed,
                                                onAuthDetected = { loggedIn -> onSessionAuthDetected(activeTarget, loggedIn) },
                                                onChats = { found, manual ->
                                                    onChatsDiscovered(activeTarget, found, manual)
                                                    if (manual) {
                                                        onLogSessionEvent(
                                                            "WEB_CHATS_SCAN",
                                                            activeTarget.title,
                                                            "Считано метаданных чатов из веб-сессии: ${found.size}"
                                                        )
                                                    }
                                                }
                                            )
                                        } else {
                                            onChatsDiscovered(activeTarget, emptyList(), true)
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
                        val mView = maxWebView
                        if (mView != null && maxAlive) {
                            key(maxRecreateKey) {
                                AndroidView(
                                    factory = {
                                        (mView.parent as? ViewGroup)?.removeView(mView)
                                        mView.visibility = View.VISIBLE
                                        mView.post {
                                            if (!isDisposed.get() && maxAlive && mView.url.isNullOrBlank()) {
                                                runCatching { mView.loadUrl(MessengerTarget.MAX.webUrl) }
                                            }
                                        }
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
                                    onClick = { recreateTarget(MessengerTarget.MAX) },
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
                        val tView = tgWebView
                        if (tView != null && tgAlive) {
                            key(tgRecreateKey) {
                                AndroidView(
                                    factory = {
                                        (tView.parent as? ViewGroup)?.removeView(tView)
                                        tView.visibility = View.VISIBLE
                                        tView.post {
                                            if (!isDisposed.get() && tgAlive && tView.url.isNullOrBlank()) {
                                                runCatching { tView.loadUrl(MessengerTarget.TELEGRAM.webUrl) }
                                            }
                                        }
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
                                    onClick = { recreateTarget(MessengerTarget.TELEGRAM) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Запустить Telegram")
                                }
                            }
                        }
                    }
                } else {
                    val activeKey = if (activeTarget == MessengerTarget.MAX) maxRecreateKey else tgRecreateKey
                    val targetView = currentWebView
                    if (targetView != null && currentAlive) {
                        key(activeTarget, activeKey) {
                            AndroidView(
                                factory = {
                                    (targetView.parent as? ViewGroup)?.removeView(targetView)
                                    targetView.visibility = View.VISIBLE
                                    runCatching { targetView.onResume() }
                                    targetView.post {
                                        if (!isDisposed.get() && currentAlive && targetView.url.isNullOrBlank()) {
                                            runCatching { targetView.loadUrl(activeTarget.webUrl) }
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
                        if (maxWebView != null && maxAlive) {
                            runCatching { maxWebView.clearCache(true) }
                            runCatching { maxWebView.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null) }
                            maxError = null
                            maxCommitted = false
                            runCatching { maxWebView.loadUrl(MessengerTarget.MAX.webUrl) }
                        }
                        if (tgWebView != null && tgAlive) {
                            runCatching { tgWebView.clearCache(true) }
                            runCatching { tgWebView.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null) }
                            tgError = null
                            tgCommitted = false
                            runCatching { tgWebView.loadUrl(MessengerTarget.TELEGRAM.webUrl) }
                        }
                        onCookiesCleared()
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
                    val wv = currentWebView
                    if (wv != null && currentAlive) {
                        scanWebSessionState(
                            webView = wv,
                            target = activeTarget,
                            isManual = true,
                            isDisposed = isDisposed,
                            onAuthDetected = { loggedIn -> onSessionAuthDetected(activeTarget, loggedIn) },
                            onChats = { found, manual ->
                                onChatsDiscovered(activeTarget, found, manual)
                            }
                        )
                    } else {
                        onChatsDiscovered(activeTarget, emptyList(), true)
                    }
                },
                onSelectChat = { chat ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, chat.id, chat.detail)
                    val wv = currentWebView
                    if (wv != null && currentAlive) {
                        val currentBase = wv.url.orEmpty().substringBefore("#")
                        val targetBase = url.substringBefore("#")
                        if (activeTarget == MessengerTarget.MAX) {
                            maxError = null
                            if (currentBase != targetBase) maxCommitted = false
                        } else {
                            tgError = null
                            if (currentBase != targetBase) tgCommitted = false
                        }
                        runCatching { wv.loadUrl(url) }
                    } else {
                        recreateTarget(activeTarget)
                    }
                },
                onApplyManualId = { id ->
                    showChatSwitcher = false
                    val url = RelayHelper.buildWebChatUrl(activeTarget, id)
                    val wv = currentWebView
                    if (wv != null && currentAlive) {
                        val currentBase = wv.url.orEmpty().substringBefore("#")
                        val targetBase = url.substringBefore("#")
                        if (activeTarget == MessengerTarget.MAX) {
                            maxError = null
                            if (currentBase != targetBase) maxCommitted = false
                        } else {
                            tgError = null
                            if (currentBase != targetBase) tgCommitted = false
                        }
                        runCatching { wv.loadUrl(url) }
                    } else {
                        recreateTarget(activeTarget)
                    }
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
    onConsoleError: (String?) -> Unit,
    onRendererGone: (Boolean) -> Unit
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true)
        }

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
                onRendererGone(crashed)
                return true
            }
        }
    }
}

/**
 * Strictly synchronous, lightweight DOM-only login detector & chat metadata scanner (id, title, chatType only).
 * Avoids IndexedDB dumps, React/Svelte fiber traversal, and delayed callbacks to prevent Chromium renderer crashes.
 * NEVER reads message bodies, auth token values, cookies, or passwords.
 */
private fun scanWebSessionState(
    webView: WebView,
    target: MessengerTarget,
    isManual: Boolean,
    isDisposed: AtomicBoolean,
    onAuthDetected: (Boolean) -> Unit,
    onChats: (List<DiscoveredChat>, Boolean) -> Unit
) {
    if (isDisposed.get() || webView.url.isNullOrBlank()) {
        if (isManual) onChats(emptyList(), true)
        return
    }
    val platformKey = if (target == MessengerTarget.MAX) "MAX" else "TELEGRAM"
    val jsScript = """
        (function() {
          try {
            var platform = '$platformKey';
            var out = [];
            var seen = {};
            var BAD_IDS = {
              settings:1, profile:1, contacts:1, calls:1, login:1, auth:1, web:1,
              chats:1, search:1, archive:1, saved:1, menu:1, home:1, app:1, all:1,
              channels:1, groups:1, help:1, support:1, faq:1, about:1, privacy:1
            };
            var BAD_TITLES = {
              'чаты':1, 'все':1, 'все чаты':1, 'контакты':1, 'звонки':1, 'настройки':1,
              'поиск':1, 'архив':1, 'избранное':1, 'профиль':1, 'меню':1, 'каналы':1,
              'группы':1, 'личные':1, 'непрочитанные':1, 'новое':1, 'создать':1,
              'all':1, 'chats':1, 'contacts':1, 'calls':1, 'settings':1, 'search':1
            };

            function cleanTitle(raw) {
              if (!raw) return '';
              var s = String(raw).replace(/\s+/g, ' ').trim();
              s = s.replace(/\s+\d{1,2}:\d{2}(\s*[APap][Mm])?$/,'').trim();
              s = s.replace(/\s+\d{1,4}$/,'').trim();
              if (s.length < 2 || s.length > 80) return '';
              if (/^\d{1,2}:\d{2}$/.test(s)) return '';
              if (/^\d+$/.test(s)) return '';
              if (BAD_TITLES[s.toLowerCase()]) return '';
              return s;
            }

            function guessType(id, hint) {
              var h = String(hint || '').toLowerCase();
              if (h.indexOf('channel') >= 0 || h.indexOf('broadcast') >= 0 || h.indexOf('канал') >= 0) return 'CHANNEL';
              if (h.indexOf('dialog') >= 0 || h.indexOf('private') >= 0 || h.indexOf('user') >= 0) return 'BOT_DIALOG';
              if (h.indexOf('group') >= 0 || h.indexOf('supergroup') >= 0 || h.indexOf('chat') >= 0 || h.indexOf('групп') >= 0) {
                if (platform === 'TELEGRAM' && id && id.charAt(0) !== '-' && id.charAt(0) !== '@') return 'BOT_DIALOG';
                return 'GROUP';
              }
              if (id && id.indexOf('-100') === 0) return 'GROUP';
              if (id && id.charAt(0) === '-') return 'GROUP';
              if (id && id.charAt(0) === '@') return 'CHANNEL';
              return 'GROUP';
            }

            function addChat(rawId, rawTitle, hint, detail) {
              if (rawId === null || rawId === undefined) return;
              var id = String(rawId).trim();
              if (!id || id.length < 3 || id.length > 64) return;
              if (id === '0' || id === 'null' || id === 'undefined' || id === 'NaN') return;
              if (BAD_IDS[id.toLowerCase()]) return;
              if (!/^(-?\d{4,22}|@[A-Za-z0-9_]{3,}|[A-Za-z0-9_-]{6,40})$/.test(id)) return;
              var title = cleanTitle(rawTitle);
              if (!title || seen[id]) return;
              var rec = { id: id, title: title, chatType: guessType(id, hint), detail: String(detail || '').slice(0, 120) };
              seen[id] = rec;
              out.push(rec);
            }

            function pickTitleFromEl(el) {
              if (!el) return '';
              var tEl = el.querySelector('.fullName, .peer-title, .user-title, [class*="title" i], [class*="name" i], h3, h4, strong');
              if (tEl && tEl.textContent) {
                var c = cleanTitle(tEl.textContent);
                if (c) return c;
              }
              var txt = el.textContent ? String(el.textContent).slice(0, 140) : '';
              return cleanTitle(txt);
            }

            function extractIdFromHref(href) {
              if (!href) return '';
              var m = href.match(/#(-?\d{4,22}|@[A-Za-z0-9_]{3,})/)
                || href.match(/\/(?:chat|chats|c|dialog|dialogs|channel|channels|group)\/(-?\d{4,22}|@[A-Za-z0-9_]{3,}|[A-Za-z0-9_-]{6,32})/i)
                || href.match(/[?&](?:chat|chatId|chat_id|peer|peerId|id)=(-?\d{4,22}|@[A-Za-z0-9_]{3,})/i)
                || href.match(/^\/(-?\d{5,22})(?:[/?#]|$)/)
                || href.match(/web\.max\.ru\/(-?\d{5,22})(?:[/?#]|$)/i);
              return m ? m[1] : '';
            }

            var hrefNow = String(location.href || '').toLowerCase();
            var bodySample = String((document.body && document.body.textContent) || '').toLowerCase().slice(0, 1200);
            var hasPhoneInput = !!document.querySelector('input[type="tel"], input[autocomplete="tel"]');
            var hasLoginDom = hasPhoneInput
              || hrefNow.indexOf('/login') >= 0
              || hrefNow.indexOf('/auth') >= 0
              || !!document.querySelector('#auth-pages, .auth-form, .input-field-phone');
            var hasLoginCopy = (
              bodySample.indexOf('отсканируйте qr') >= 0 ||
              bodySample.indexOf('войти по qr') >= 0 ||
              bodySample.indexOf('войти по номеру') >= 0 ||
              bodySample.indexOf('введите номер телефона') >= 0 ||
              bodySample.indexOf('log in by qr') >= 0 ||
              bodySample.indexOf('sign in to telegram') >= 0
            );

            // Inspect localStorage key NAMES only (never values) to detect SPA session state
            var lsKeys = 0;
            var hasTgAuthKey = false;
            var hasMaxStorageSession = false;
            try {
              lsKeys = Math.min(localStorage.length, 40);
              for (var li = 0; li < lsKeys; li++) {
                var kName = String(localStorage.key(li) || '').toLowerCase();
                if (kName === 'user_auth' || kName === 'dc' || /^account\d+$/.test(kName)) hasTgAuthKey = true;
                if (kName.indexOf('auth') >= 0 || kName.indexOf('token') >= 0 || kName.indexOf('session') >= 0 || kName.indexOf('user') >= 0 || kName.indexOf('device') >= 0 || kName.indexOf('oneme') >= 0 || kName.indexOf('chat') >= 0) {
                  hasMaxStorageSession = true;
                }
              }
            } catch (e) {}

            // Capped DOM-only chat metadata scan (max 120 nodes, max 80 emitted chats)
            var domNodes = document.querySelectorAll('[data-peer-id], [data-chat-id], [data-dialog-id], [data-cid], [data-id], a[href]');
            var maxNodes = Math.min(domNodes.length, 120);
            for (var i = 0; i < maxNodes && out.length < 80; i++) {
              var el = domNodes[i];
              var id = el.getAttribute('data-peer-id')
                || el.getAttribute('data-chat-id')
                || el.getAttribute('data-dialog-id')
                || el.getAttribute('data-cid')
                || '';
              var href = el.getAttribute('href') || '';
              if (!id) {
                var did = el.getAttribute('data-id') || '';
                if (/^-?\d{5,22}$/.test(did)) id = did;
              }
              if (!id && href) id = extractIdFromHref(href);
              if (!id) continue;
              var title = pickTitleFromEl(el);
              var hint = (typeof el.className === 'string' ? el.className : '') + ' ' + (el.getAttribute('data-peer-type') || '') + ' ' + href;
              var detail = (platform === 'MAX' && href.indexOf('max.ru') >= 0) ? href : '';
              addChat(id, title, hint, detail);
            }

            var hasWorkspaceDom = !!document.querySelector('.chatlist, #LeftColumn, aside, [class*="chatlist" i], [class*="dialogs" i], [role="list"]');
            var loggedIn = !(hasLoginDom || (hasLoginCopy && out.length === 0)) && (
              out.length > 0 ||
              hasWorkspaceDom ||
              (platform === 'TELEGRAM' && hasTgAuthKey) ||
              (platform === 'MAX' && (hasMaxStorageSession || (lsKeys > 1 && !hasLoginCopy)))
            );

            return JSON.stringify({ loggedIn: !!loggedIn, chats: out });
          } catch (e) {
            return JSON.stringify({ loggedIn: false, chats: [] });
          }
        })();
    """.trimIndent()

    fun parseAndEmit(raw: String?) {
        if (isDisposed.get()) return
        if (raw.isNullOrBlank() || raw == "null") {
            if (isManual) onChats(emptyList(), true)
            return
        }
        val jsonObj = runCatching {
            val decoded = JSONTokener(raw).nextValue()
            val str = if (decoded is String) decoded else raw
            JSONObject(str)
        }.getOrNull() ?: run {
            if (isManual) onChats(emptyList(), true)
            return
        }

        val loggedIn = jsonObj.optBoolean("loggedIn", false)
        onAuthDetected(loggedIn)

        val arr = jsonObj.optJSONArray("chats") ?: JSONArray()
        val parsed = buildList {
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
        onChats(parsed, isManual)
    }

    runCatching {
        webView.evaluateJavascript(jsScript) { syncRaw ->
            parseAndEmit(syncRaw)
        }
    }.onFailure {
        if (isManual) onChats(emptyList(), true)
    }
}

