package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ForwardToInbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper
import com.example.ui.components.BadgeTone
import com.example.ui.components.InfoBanner

private val ALLOWED_WEB_HOSTS = setOf(
    "max.ru",
    "web.max.ru",
    "oneme.ru",
    "id.vk.com",
    "oauth.vk.com",
    "login.vk.com",
    "telegram.org",
    "web.telegram.org",
    "t.me",
    "oauth.telegram.org"
)

private fun isAllowedSessionUrl(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val h = host.lowercase()
    return ALLOWED_WEB_HOSTS.any { allowed -> h == allowed || h.endsWith(".$allowed") }
}

@Composable
fun SessionsScreen(
    activeTarget: MessengerTarget,
    onSelectTarget: (MessengerTarget) -> Unit,
    onOpenRelay: () -> Unit,
    onLogSessionEvent: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var splitMode by remember { mutableStateOf(false) }
    var maxProgress by remember { mutableIntStateOf(0) }
    var tgProgress by remember { mutableIntStateOf(0) }
    var maxSslError by remember { mutableStateOf(false) }
    var tgSslError by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val maxWebView = remember {
        createSecureMessengerWebView(
            context = context,
            initialUrl = MessengerTarget.MAX.webUrl,
            onProgress = { maxProgress = it },
            onSslIssue = { maxSslError = it }
        )
    }
    val tgWebView = remember {
        createSecureMessengerWebView(
            context = context,
            initialUrl = MessengerTarget.TELEGRAM.webUrl,
            onProgress = { tgProgress = it },
            onSslIssue = { tgSslError = it }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            maxWebView.destroy()
            tgWebView.destroy()
        }
    }

    val currentWebView = if (activeTarget == MessengerTarget.MAX) maxWebView else tgWebView
    val currentProgress = if (activeTarget == MessengerTarget.MAX) maxProgress else tgProgress
    val currentSslError = if (activeTarget == MessengerTarget.MAX) maxSslError else tgSslError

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
            // Compact session switcher & actions toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Switcher pills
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
                                            modifier = Modifier.padding(horizontal = 8.dp)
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

                        if (canSplit) {
                            IconButton(
                                onClick = { splitMode = !splitMode },
                                modifier = Modifier.testTag("session_split_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ViewColumn,
                                    contentDescription = "Режим двух панелей",
                                    tint = if (splitMode) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        IconButton(
                            onClick = onOpenRelay,
                            modifier = Modifier.testTag("session_relay_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ForwardToInbox,
                                contentDescription = "Переслать сообщение между MAX и Telegram",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }

                        IconButton(
                            onClick = {
                                if (activeTarget == MessengerTarget.MAX) {
                                    maxSslError = false
                                    maxWebView.reload()
                                } else {
                                    tgSslError = false
                                    tgWebView.reload()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Обновить веб-сессию",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = { RelayHelper.openExternalBrowser(context, activeTarget.webUrl) }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Открыть в браузере",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(onClick = { showClearDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Очистить куки веб-сессий",
                                tint = MaterialTheme.colorScheme.error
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

            AnimatedVisibility(visible = currentSslError) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        InfoBanner(
                            icon = Icons.Outlined.VerifiedUser,
                            title = if (activeTarget == MessengerTarget.MAX) {
                                "Ошибка сертификата на web.max.ru"
                            } else {
                                "Ошибка TLS при открытии ${activeTarget.title}"
                            },
                            body = if (activeTarget == MessengerTarget.MAX) {
                                "Мы не отключаем проверку TLS. Установите сертификат Минцифры (Russian Trusted CA) или откройте MAX в браузере/официальном приложении."
                            } else {
                                "Проверьте соединение или откройте веб-версию в системном браузере."
                            },
                            tone = BadgeTone.WARNING
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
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
                                Text("В приложении")
                            }
                        }
                    }
                }
            }

            // Persistent WebView container (preserves both logins while switching)
            if (canSplit && splitMode) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = { maxWebView },
                        modifier = Modifier.weight(1f).fillMaxSize()
                    )
                    Spacer(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    AndroidView(
                        factory = { tgWebView },
                        modifier = Modifier.weight(1f).fillMaxSize()
                    )
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = { maxWebView },
                        modifier = Modifier.fillMaxSize(),
                        update = { view ->
                            view.visibility = if (activeTarget == MessengerTarget.MAX) {
                                android.view.View.VISIBLE
                            } else {
                                android.view.View.INVISIBLE
                            }
                        }
                    )
                    AndroidView(
                        factory = { tgWebView },
                        modifier = Modifier.fillMaxSize(),
                        update = { view ->
                            view.visibility = if (activeTarget == MessengerTarget.TELEGRAM) {
                                android.view.View.VISIBLE
                            } else {
                                android.view.View.INVISIBLE
                            }
                        }
                    )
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
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSecureMessengerWebView(
    context: android.content.Context,
    initialUrl: String,
    onProgress: (Int) -> Unit,
    onSslIssue: (Boolean) -> Unit
): WebView {
    return WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            // Official Telegram/MAX web clients work cleanly in standard mobile Chrome WebView
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return true
                if (uri.scheme != "https") {
                    RelayHelper.openExternalBrowser(context, uri.toString())
                    return true
                }
                return if (isAllowedSessionUrl(uri.host)) {
                    false
                } else {
                    RelayHelper.openExternalBrowser(context, uri.toString())
                    true
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                // Never bypass TLS verification — notify user safely
                handler?.cancel()
                onSslIssue(true)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url?.startsWith("https://") == true) {
                    onSslIssue(false)
                }
            }
        }

        loadUrl(initialUrl)
    }
}
