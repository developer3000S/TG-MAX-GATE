package com.example.ui.bridge

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import com.example.data.local.ChatMappingEntity
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper
import com.example.domain.WebBridgeLogic
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

data class SessionErrorState(
    val isSslError: Boolean = false,
    val title: String = "",
    val detail: String = ""
)

data class WebBridgeState(
    val maxCreated: Boolean = false,
    val tgCreated: Boolean = false,
    val maxAlive: Boolean = true,
    val tgAlive: Boolean = true,
    val maxRecreateKey: Int = 0,
    val tgRecreateKey: Int = 0,
    val maxProgress: Int = 0,
    val tgProgress: Int = 0,
    val maxCommitted: Boolean = false,
    val tgCommitted: Boolean = false,
    val maxCurrentUrl: String = MessengerTarget.MAX.webUrl,
    val tgCurrentUrl: String = MessengerTarget.TELEGRAM.webUrl,
    val maxError: SessionErrorState? = null,
    val tgError: SessionErrorState? = null,
    val maxConsoleError: String? = null,
    val tgConsoleError: String? = null,
    val maxDesktopMode: Boolean = true,
    val tgDesktopMode: Boolean = false,
    val useSoftwareLayer: Boolean = false,
    val maxWsConnected: Boolean = false,
    val maxWsAuthed: Boolean = false,
    val maxWsHooked: Boolean = false,
    val maxHistoryChatsCount: Int = 0,
    val tgOpenChatId: String = "",
    val relayedCount: Int = 0,
    val errorCount: Int = 0,
    val lastRelayAt: Long? = null,
    val lastRelayStatus: String = "Ожидание сообщений…",
    val isSendingDirect: Boolean = false,
    val directSendStatus: String? = null
)

data class DirectSendResult(
    val ok: Boolean,
    val summary: String,
    val detail: String
)

data class HistoryCaptureResult(
    val ok: Boolean,
    val text: String,
    val count: Int,
    val source: String,
    val hint: String
)

private data class IncomingMessage(
    val chatId: String,
    val msgId: String,
    val text: String,
    val cid: String
)

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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

/**
 * Persistent on-device bridge owning the MAX Web and Telegram Web WebViews across all tabs.
 * Never persists message bodies to disk; keeps only short-lived anti-echo hashes in memory.
 */
class WebBridgeManager(
    private val activityContext: Context,
    private val onLogSessionEvent: (action: String, target: String, detail: String) -> Unit,
    private val onLogAutoRelay: (
        mappingTitle: String,
        direction: String,
        charCount: Int,
        ok: Boolean,
        detail: String,
        sourceChatId: String,
        sourceMessageId: String
    ) -> Unit,
    private val onAuthDetected: (MessengerTarget, Boolean) -> Unit,
    private val onChatsDiscovered: (MessengerTarget, List<DiscoveredChat>, Boolean) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val disposed = AtomicBoolean(false)
    private val tickMutex = Mutex()
    private val sendMutex = Mutex()

    private val _state = MutableStateFlow(WebBridgeState())
    val state: StateFlow<WebBridgeState> = _state.asStateFlow()

    @Volatile
    private var maxWebViewInstance: WebView? = null
    @Volatile
    private var tgWebViewInstance: WebView? = null

    @Volatile
    private var currentMappings: List<ChatMappingEntity> = emptyList()
    @Volatile
    private var autoRelayEnabled: Boolean = true

    // In-memory anti-echo map: "DIRECTION:CHAT_ID:SHA256_PREFIX" -> timestampMs
    private val antiEchoMap = LinkedHashMap<String, Long>(256)
    // Target-level echo shield (ignores ID/username differences between mapping and DOM hash)
    private val targetEchoMap = LinkedHashMap<String, Long>(256)
    // Short-term dedup map so WS + DOM dual capture never relays the same message twice
    private val relayDedupMap = LinkedHashMap<String, Long>(256)
    // In-memory Telegram DOM baseline per chatId so first poll never replays old history
    private val tgSeenMessageIds = LinkedHashMap<String, LinkedHashSet<String>>()
    // In-memory MAX DOM baseline per chatId so first poll / remount never replays old history
    private val maxDomSeenMessageIds = LinkedHashMap<String, LinkedHashSet<String>>()
    // In-memory MAX DOM recent text hashes per chatId so Svelte node replacements never re-emit
    private val maxDomRecentTextHashes = LinkedHashMap<String, LinkedHashSet<String>>()
    // Track last MAX cid sent via JS to correlate WS echoes
    private var maxCidCounter = System.currentTimeMillis()
    private var lastMaxScannedUrl = ""
    private var lastTgScannedUrl = ""
    private var pendingMaxScanAfterReload = false

    fun getMaxWebView(): WebView? = maxWebViewInstance
    fun getTgWebView(): WebView? = tgWebViewInstance

    fun ensureTargetCreated(target: MessengerTarget, loadIfBlank: Boolean = true) {
        if (disposed.get()) return
        runOnMain {
            if (target == MessengerTarget.MAX) {
                if (maxWebViewInstance == null || !_state.value.maxAlive) {
                    createOrReplace(MessengerTarget.MAX, loadIfBlank)
                } else if (loadIfBlank && maxWebViewInstance?.url.isNullOrBlank()) {
                    runCatching { maxWebViewInstance?.loadUrl(MessengerTarget.MAX.webUrl) }
                }
            } else {
                if (tgWebViewInstance == null || !_state.value.tgAlive) {
                    createOrReplace(MessengerTarget.TELEGRAM, loadIfBlank)
                } else if (loadIfBlank && tgWebViewInstance?.url.isNullOrBlank()) {
                    runCatching { tgWebViewInstance?.loadUrl(MessengerTarget.TELEGRAM.webUrl) }
                }
            }
        }
    }

    fun ensureBothCreatedForAutoRelay() {
        if (disposed.get()) return
        ensureTargetCreated(MessengerTarget.MAX, loadIfBlank = true)
        mainHandler.postDelayed({
            if (!disposed.get()) {
                ensureTargetCreated(MessengerTarget.TELEGRAM, loadIfBlank = true)
            }
        }, 250L)
    }

    fun recreateTarget(target: MessengerTarget) {
        if (disposed.get()) return
        runOnMain {
            createOrReplace(target, loadHome = true)
        }
    }

    fun syncConfig(mappings: List<ChatMappingEntity>, enabled: Boolean) {
        currentMappings = mappings
        autoRelayEnabled = enabled
        val maxWatched = mappings
            .filter { it.direction == "BIDIRECTIONAL" || it.direction == "MAX_TO_TG" }
            .map { it.maxChatId.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val allHistoryIds = mappings
            .map { it.maxChatId.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val arrJson = JSONArray(maxWatched).toString()
        val histJson = JSONArray(allHistoryIds).toString()
        val wv = maxWebViewInstance
        if (wv != null && _state.value.maxAlive && !disposed.get()) {
            runOnMain {
                val js = """
                    try {
                      if (!window.__maxWsHooked) { ${MAX_WS_META_HOOK_JS} }
                      window.__maxAutoBridgeEnabled = ${if (enabled) "true" else "false"};
                      function addKey(target, raw) {
                        if (!raw) return;
                        var s = String(raw).trim();
                        if (!s) return;
                        target[s] = 1;
                        var strippedUrl = s
                          .replace(/^https?:\/\/web\.max\.ru\/chat\//i, '')
                          .replace(/^https?:\/\/web\.max\.ru\//i, '')
                          .replace(/^https?:\/\/max\.ru\//i, '');
                        if (strippedUrl) target[strippedUrl] = 1;
                        var clean = strippedUrl.replace(/^[#@/-]+/, '');
                        if (clean) {
                          target[clean] = 1;
                          target['-' + clean] = 1;
                          var no100 = clean.replace(/^100/, '');
                          if (no100 && no100 !== clean) {
                            target[no100] = 1;
                            target['-' + no100] = 1;
                          }
                        }
                      }
                      var map = {};
                      var arr = $arrJson;
                      for (var i = 0; i < arr.length; i++) addKey(map, arr[i]);
                      window.__maxWatchedChatIds = map;
                      var hmap = {};
                      var harr = $histJson;
                      for (var j = 0; j < harr.length; j++) addKey(hmap, harr[j]);
                      window.__maxHistoryWatchIds = hmap;
                    } catch (e) {}
                """.trimIndent()
                runCatching { wv.evaluateJavascript(js, null) }
            }
        }
    }

    fun applyVisibilityPolicy(
        showMax: Boolean,
        showTg: Boolean,
        keepBackgroundAlive: Boolean
    ) {
        runOnMain {
            val m = maxWebViewInstance
            if (m != null && _state.value.maxAlive) {
                val keepMax = showMax || keepBackgroundAlive
                if (keepMax) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { m.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true) }
                    }
                    runCatching { m.onResume() }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { m.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true) }
                    }
                    runCatching { m.onPause() }
                }
            }
            val t = tgWebViewInstance
            if (t != null && _state.value.tgAlive) {
                val keepTg = showTg || keepBackgroundAlive
                if (keepTg) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { t.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true) }
                    }
                    runCatching { t.onResume() }
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { t.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true) }
                    }
                    runCatching { t.onPause() }
                }
            }
        }
    }

    fun onHostResume(keepAlive: Boolean, showMax: Boolean, showTg: Boolean) {
        runOnMain {
            val m = maxWebViewInstance
            val t = tgWebViewInstance
            if (m != null && _state.value.maxAlive && (showMax || keepAlive)) {
                runCatching { m.onResume() }
                runCatching { m.resumeTimers() }
            }
            if (t != null && _state.value.tgAlive && (showTg || keepAlive)) {
                runCatching { t.onResume() }
                runCatching { t.resumeTimers() }
            }
        }
    }

    fun onHostPause() {
        CookieManager.getInstance().flush()
        if (!autoRelayEnabled) {
            runOnMain {
                maxWebViewInstance?.let { if (_state.value.maxAlive) runCatching { it.onPause() } }
                tgWebViewInstance?.let { if (_state.value.tgAlive) runCatching { it.onPause() } }
            }
        }
    }

    fun applyLayerType(software: Boolean) {
        _state.update { it.copy(useSoftwareLayer = software) }
        val layer = if (software) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_NONE
        runOnMain {
            maxWebViewInstance?.let {
                if (_state.value.maxAlive) {
                    it.setLayerType(layer, null)
                    it.invalidate()
                }
            }
            tgWebViewInstance?.let {
                if (_state.value.tgAlive) {
                    it.setLayerType(layer, null)
                    it.invalidate()
                }
            }
        }
    }

    fun toggleUserAgent(target: MessengerTarget) {
        runOnMain {
            if (target == MessengerTarget.MAX) {
                val nextDesktop = !_state.value.maxDesktopMode
                _state.update { it.copy(maxDesktopMode = nextDesktop, maxError = null, maxCommitted = false) }
                val wv = maxWebViewInstance
                if (wv == null || !_state.value.maxAlive) {
                    createOrReplace(MessengerTarget.MAX, loadHome = true)
                } else {
                    wv.settings.userAgentString = if (nextDesktop) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                    wv.loadUrl(MessengerTarget.MAX.webUrl)
                }
            } else {
                val nextDesktop = !_state.value.tgDesktopMode
                _state.update { it.copy(tgDesktopMode = nextDesktop, tgError = null, tgCommitted = false) }
                val wv = tgWebViewInstance
                if (wv == null || !_state.value.tgAlive) {
                    createOrReplace(MessengerTarget.TELEGRAM, loadHome = true)
                } else {
                    wv.settings.userAgentString = if (nextDesktop) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
                    wv.loadUrl(MessengerTarget.TELEGRAM.webUrl)
                }
            }
        }
    }

    fun reloadTarget(target: MessengerTarget, resetToHome: Boolean = false) {
        runOnMain {
            if (target == MessengerTarget.MAX) {
                val wv = maxWebViewInstance
                if (wv == null || !_state.value.maxAlive) {
                    createOrReplace(MessengerTarget.MAX, loadHome = true)
                    return@runOnMain
                }
                _state.update { it.copy(maxError = null, maxCommitted = false, maxConsoleError = null) }
                if (resetToHome) wv.loadUrl(MessengerTarget.MAX.webUrl) else wv.reload()
            } else {
                val wv = tgWebViewInstance
                if (wv == null || !_state.value.tgAlive) {
                    createOrReplace(MessengerTarget.TELEGRAM, loadHome = true)
                    return@runOnMain
                }
                _state.update { it.copy(tgError = null, tgCommitted = false, tgConsoleError = null) }
                if (resetToHome) wv.loadUrl(MessengerTarget.TELEGRAM.webUrl) else wv.reload()
            }
        }
    }

    fun loadUrlInTarget(target: MessengerTarget, url: String) {
        runOnMain {
            ensureTargetCreated(target, loadIfBlank = false)
            val wv = if (target == MessengerTarget.MAX) maxWebViewInstance else tgWebViewInstance
            if (wv == null) return@runOnMain
            val existingUrl = wv.url.orEmpty()
            val currentBase = existingUrl.substringBefore("#")
            val targetBase = url.substringBefore("#")
            val targetHash = url.substringAfter("#", "")

            // Never trigger a full reload on Telegram Web A when switching chats inside the SPA
            if (target == MessengerTarget.TELEGRAM && existingUrl.contains("web.telegram.org", ignoreCase = true) && targetHash.isNotBlank()) {
                val quotedHash = JSONObject.quote("#$targetHash")
                val quotedId = JSONObject.quote(targetHash)
                val switchJs = """
                    (function(){
                      try {
                        var id = $quotedId;
                        var el = document.querySelector('[data-peer-id="' + id + '"], a[href="#' + id + '"]');
                        if (el) { el.click(); return 'CLICKED'; }
                        location.hash = $quotedHash;
                        try { window.dispatchEvent(new HashChangeEvent('hashchange')); } catch(e) {}
                        return 'HASH';
                      } catch(e) { return 'ERR'; }
                    })();
                """.trimIndent()
                _state.update { it.copy(tgError = null, tgCurrentUrl = url, tgOpenChatId = targetHash) }
                runCatching { wv.evaluateJavascript(switchJs, null) }
                return@runOnMain
            }

            // Skip redundant reloads if already viewing the exact same MAX URL
            if (existingUrl.trimEnd('/') == url.trimEnd('/')) {
                if (target == MessengerTarget.MAX) _state.update { it.copy(maxError = null) }
                else _state.update { it.copy(tgError = null) }
                return@runOnMain
            }

            if (target == MessengerTarget.MAX) {
                val sameHost = existingUrl.contains("max.ru", ignoreCase = true)
                _state.update { it.copy(maxError = null, maxCommitted = if (sameHost) it.maxCommitted else (currentBase == targetBase && it.maxCommitted)) }
            } else {
                _state.update { it.copy(tgError = null, tgCommitted = if (currentBase != targetBase) false else it.tgCommitted) }
            }
            runCatching { wv.loadUrl(url) }
        }
    }

    fun clearAllSessions() {
        runOnMain {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            tgSeenMessageIds.clear()
            maxDomSeenMessageIds.clear()
            maxDomRecentTextHashes.clear()
            antiEchoMap.clear()
            targetEchoMap.clear()
            relayDedupMap.clear()
            lastMaxScannedUrl = ""
            lastTgScannedUrl = ""
            var clearedDiskCache = false
            maxWebViewInstance?.let { wv ->
                if (_state.value.maxAlive) {
                    runCatching { wv.clearCache(true) }
                    clearedDiskCache = true
                    runCatching { wv.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null) }
                    _state.update { it.copy(maxError = null, maxCommitted = false, maxWsConnected = false, maxWsAuthed = false) }
                    mainHandler.postDelayed({
                        if (!disposed.get() && _state.value.maxAlive) {
                            runCatching { wv.loadUrl(MessengerTarget.MAX.webUrl) }
                        }
                    }, 180L)
                }
            }
            tgWebViewInstance?.let { wv ->
                if (_state.value.tgAlive) {
                    if (!clearedDiskCache) {
                        runCatching { wv.clearCache(true) }
                    }
                    runCatching { wv.evaluateJavascript("try{localStorage.clear();sessionStorage.clear();}catch(e){}", null) }
                    _state.update { it.copy(tgError = null, tgCommitted = false, tgOpenChatId = "") }
                    mainHandler.postDelayed({
                        if (!disposed.get() && _state.value.tgAlive) {
                            runCatching { wv.loadUrl(MessengerTarget.TELEGRAM.webUrl) }
                        }
                    }, 220L)
                }
            }
            onLogSessionEvent(
                "WEB_SESSION_CLEAR",
                "web.max.ru · web.telegram.org",
                "Куки и кэш обеих веб-сессий очищены пользователем"
            )
        }
    }

    fun clearDirectSendStatus() {
        _state.update { it.copy(directSendStatus = null) }
    }

    fun scanChats(target: MessengerTarget, isManual: Boolean) {
        val wv = if (target == MessengerTarget.MAX) maxWebViewInstance else tgWebViewInstance
        val alive = if (target == MessengerTarget.MAX) _state.value.maxAlive else _state.value.tgAlive
        if (wv == null || !alive || disposed.get()) {
            if (isManual) onChatsDiscovered(target, emptyList(), true)
            return
        }
        scanWebSessionState(
            webView = wv,
            target = target,
            isManual = isManual,
            onNeedsHookReload = {
                if (target == MessengerTarget.MAX && !pendingMaxScanAfterReload) {
                    pendingMaxScanAfterReload = true
                    lastMaxScannedUrl = ""
                    _state.update { it.copy(maxError = null, maxCommitted = false) }
                    runCatching { wv.evaluateJavascript(MAX_WS_META_HOOK_JS, null) }
                    runCatching { wv.reload() }
                    onLogSessionEvent(
                        "WEB_CHATS_HOOK_RELOAD",
                        MessengerTarget.MAX.title,
                        "Перезагрузка web.max.ru для захвата WebSocket-сессии"
                    )
                }
            }
        )
    }

    fun maybeAutoScanAfterLoad(target: MessengerTarget, forceAfterReload: Boolean = false): Boolean {
        val st = _state.value
        val url = if (target == MessengerTarget.MAX) st.maxCurrentUrl else st.tgCurrentUrl
        val last = if (target == MessengerTarget.MAX) lastMaxScannedUrl else lastTgScannedUrl
        val shouldForce = target == MessengerTarget.MAX && (forceAfterReload || pendingMaxScanAfterReload)
        if (url != last || shouldForce) {
            if (shouldForce) pendingMaxScanAfterReload = false
            if (target == MessengerTarget.MAX) lastMaxScannedUrl = url else lastTgScannedUrl = url
            scanChats(target, isManual = shouldForce)
            return true
        }
        return false
    }

    fun captureVisibleMessages(
        target: MessengerTarget,
        limit: Int,
        chatIdHint: String = "",
        onCaptured: (HistoryCaptureResult) -> Unit
    ) {
        val wv = if (target == MessengerTarget.MAX) maxWebViewInstance else tgWebViewInstance
        val alive = if (target == MessengerTarget.MAX) _state.value.maxAlive else _state.value.tgAlive
        if (wv == null || !alive || disposed.get() || wv.url.isNullOrBlank()) {
            onCaptured(
                HistoryCaptureResult(
                    ok = false,
                    text = "",
                    count = 0,
                    source = "NONE",
                    hint = "Веб-сессия ${target.title} не запущена. Откройте вкладку «Сессии» и войдите."
                )
            )
            return
        }
        val safeLimit = limit.coerceIn(1, 100)
        val quotedHint = JSONObject.quote(chatIdHint.trim())
        val isMax = target == MessengerTarget.MAX
        val jsScript = """
            (function() {
              try {
                var maxCount = $safeLimit;
                var hintId = $quotedHint;
                var isMax = ${if (isMax) "true" else "false"};

                // 1) For MAX Web, prefer clean RAM history captured from WS opcode 49 / 128
                if (isMax && window.__maxHistoryByChat) {
                  var key = hintId;
                  if (!key || !window.__maxHistoryByChat[key]) {
                    var pm = String(location.pathname || '').match(/\/(-?\d{2,22})/);
                    if (pm && window.__maxHistoryByChat[pm[1]]) key = pm[1];
                  }
                  if (key && Array.isArray(window.__maxHistoryByChat[key]) && window.__maxHistoryByChat[key].length > 0) {
                    var hItems = window.__maxHistoryByChat[key];
                    var startH = Math.max(0, hItems.length - maxCount);
                    var hLines = [];
                    for (var hi = startH; hi < hItems.length; hi++) {
                      var ht = String(hItems[hi].text || '').trim();
                      if (ht) hLines.push(ht);
                    }
                    if (hLines.length > 0) {
                      return JSON.stringify({ source: 'WS_HISTORY', lines: hLines });
                    }
                  }
                }

                // 2) Clean DOM extraction scoped to the active message list
                function extractCleanText(el) {
                  if (!el) return '';
                  var clone = el.cloneNode(true);
                  var noise = clone.querySelectorAll('.MessageMeta, .Reactions, .message-time, .time, .Edited, .comment-button, .reply-markup, [class*="meta" i], [class*="time" i], [class*="status" i], [class*="reaction" i], svg, button');
                  for (var n = 0; n < noise.length; n++) {
                    if (noise[n].parentNode) noise[n].parentNode.removeChild(noise[n]);
                  }
                  var s = String(clone.textContent || '').replace(/\s+/g, ' ').trim();
                  s = s.replace(/\s+\d{1,2}:\d{2}(\s*[APap][Mm])?$/, '').trim();
                  return s;
                }

                var root = isMax
                  ? (document.querySelector('main, [class*="messages" i], [class*="chat-content" i], [role="log"]') || document)
                  : (document.querySelector('#MiddleColumn .MessageList, .MessageList, .messages-container, #MiddleColumn') || document);

                var selectors = isMax
                  ? [
                      '[data-testid*="message" i]',
                      '[class*="message-text" i]',
                      '[class*="messageText" i]',
                      '[class*="bubble" i] p',
                      '[class*="bubble" i] span'
                    ]
                  : [
                      '.Message .text-content',
                      '.Message .translatable-message',
                      '.message-list-item .text-content',
                      '.text-content'
                    ];

                var rawNodes = [];
                for (var s = 0; s < selectors.length && rawNodes.length < maxCount * 3; s++) {
                  var found = root.querySelectorAll(selectors[s]);
                  for (var k = 0; k < found.length && k < 200; k++) {
                    rawNodes.push(found[k]);
                  }
                  if (found.length >= 2) break;
                }
                var lines = [];
                var seen = {};
                var totalLen = 0;
                var startIdx = Math.max(0, rawNodes.length - maxCount * 2);
                for (var i = startIdx; i < rawNodes.length && lines.length < maxCount; i++) {
                  var el = rawNodes[i];
                  if (!el || el.childElementCount > 8) continue;
                  var t = extractCleanText(el);
                  if (t.length < 2 || t.length > 1000) continue;
                  if (/^\d{1,2}:\d{2}(\s*[APap][Mm])?$/.test(t)) continue;
                  if (seen[t]) continue;
                  seen[t] = 1;
                  if (totalLen + t.length > 16000) break;
                  lines.push(t);
                  totalLen += t.length;
                }
                return JSON.stringify({ source: lines.length > 0 ? 'DOM' : 'EMPTY', lines: lines });
              } catch (e) {
                return JSON.stringify({ source: 'ERR', lines: [] });
              }
            })();
        """.trimIndent()
        runCatching {
            wv.evaluateJavascript(jsScript) { raw ->
                if (disposed.get()) return@evaluateJavascript
                val obj = WebBridgeLogic.decodeJsonObject(raw)
                val source = obj?.optString("source", "EMPTY").orEmpty()
                val arr = obj?.optJSONArray("lines") ?: JSONArray()
                val lines = buildList {
                    for (i in 0 until arr.length()) {
                        val line = arr.optString(i).trim()
                        if (line.isNotEmpty()) add(line)
                    }
                }
                val text = lines.joinToString("\n\n")
                val hint = when {
                    lines.isNotEmpty() && source == "WS_HISTORY" ->
                        "Получено ${lines.size} сообщений напрямую из MAX WebSocket."
                    lines.isNotEmpty() ->
                        "Считано ${lines.size} видимых сообщений из ${target.title}."
                    isMax ->
                        "Откройте нужный чат в MAX Web и слегка прокрутите его вверх, чтобы загрузилась история."
                    else ->
                        "Откройте нужный чат в Telegram Web, дождитесь сообщений и повторите захват."
                }
                onCaptured(
                    HistoryCaptureResult(
                        ok = lines.isNotEmpty(),
                        text = text,
                        count = lines.size,
                        source = source,
                        hint = hint
                    )
                )
            }
        }.onFailure {
            onCaptured(
                HistoryCaptureResult(
                    ok = false,
                    text = "",
                    count = 0,
                    source = "ERR",
                    hint = "Ошибка чтения DOM ${target.title}. Попробуйте обновить вкладку."
                )
            )
        }
    }

    /**
     * Periodic relay tick executed while autoRelayEnabled is true.
     * Drains real-time MAX WS incoming messages (opcode 128) -> Telegram Web,
     * and polls visible Telegram Web A open-chat messages -> MAX WS (opcode 64).
     */
    suspend fun tickRelay() {
        if (disposed.get() || !autoRelayEnabled) return
        if (!tickMutex.tryLock()) return
        try {
            pruneAntiEcho()
            val activeMappings = currentMappings.filter { it.direction != "DISABLED" }
            refreshMaxWsStatus()
            if (activeMappings.isEmpty()) return

            // 1) Keep MAX hook config fresh on every tick
            syncConfig(currentMappings, autoRelayEnabled)

            // 2) MAX -> TG via real-time WS (opcode 128 / 64 ack) + active DOM polling
            val maxToTgMappings = activeMappings.filter {
                it.direction == "BIDIRECTIONAL" || it.direction == "MAX_TO_TG"
            }
            if (maxToTgMappings.isNotEmpty() && _state.value.maxAlive && _state.value.maxCommitted) {
                val maxWsIncoming = drainMaxIncomingQueue()
                val maxDomIncoming = pollMaxDomIncoming(maxToTgMappings)
                val combinedMaxIncoming = maxWsIncoming + maxDomIncoming
                for (msg in combinedMaxIncoming) {
                    if (isEcho("MAX_TO_TG", msg.chatId, msg.text)) continue
                    if (isTargetEcho(MessengerTarget.MAX, msg.text)) continue
                    if (isRecentlyDeduped("MAX_TO_TG", msg.chatId, msg.text)) continue
                    val targets = maxToTgMappings.filter { idsMatch(it.maxChatId, msg.chatId) }
                    if (targets.isEmpty()) continue
                    recordDedup("MAX_TO_TG", msg.chatId, msg.text)
                    for (mapping in targets) {
                        sendAndRecord(
                            target = MessengerTarget.TELEGRAM,
                            destChatId = mapping.tgChatId,
                            text = msg.text,
                            mappingTitle = mapping.title,
                            direction = "MAX_TO_TG",
                            sourceChatId = msg.chatId,
                            sourceMessageId = msg.msgId,
                            isAuto = true
                        )
                        delay(300)
                    }
                }
            }

            // 3) TG -> MAX via Telegram Web A DOM polling of the active chat
            val tgToMaxMappings = activeMappings.filter {
                it.direction == "BIDIRECTIONAL" || it.direction == "TG_TO_MAX"
            }
            if (tgToMaxMappings.isNotEmpty() && _state.value.tgAlive && _state.value.tgCommitted) {
                val tgIncoming = pollTelegramIncoming(tgToMaxMappings.map { it.tgChatId })
                for (msg in tgIncoming) {
                    if (isEcho("TG_TO_MAX", msg.chatId, msg.text)) continue
                    if (isTargetEcho(MessengerTarget.TELEGRAM, msg.text)) continue
                    if (isRecentlyDeduped("TG_TO_MAX", msg.chatId, msg.text)) continue
                    val targets = tgToMaxMappings.filter { idsMatch(it.tgChatId, msg.chatId) }
                    if (targets.isEmpty()) continue
                    recordDedup("TG_TO_MAX", msg.chatId, msg.text)
                    for (mapping in targets) {
                        sendAndRecord(
                            target = MessengerTarget.MAX,
                            destChatId = mapping.maxChatId,
                            text = msg.text,
                            mappingTitle = mapping.title,
                            direction = "TG_TO_MAX",
                            sourceChatId = msg.chatId,
                            sourceMessageId = msg.msgId,
                            isAuto = true
                        )
                        delay(300)
                    }
                }
            }
        } finally {
            tickMutex.unlock()
        }
    }

    /**
     * Direct user-triggered send through the live on-device WebView bridge
     * (used by RelayBridgeSheet and HistorySyncSheet).
     */
    suspend fun sendDirect(
        target: MessengerTarget,
        chatId: String,
        text: String,
        mappingTitle: String,
        direction: String
    ): DirectSendResult {
        if (chatId.isBlank() || text.isBlank()) {
            return DirectSendResult(false, "Не задан чат или текст", "Выберите связку и введите сообщение")
        }
        _state.update { it.copy(isSendingDirect = true, directSendStatus = null) }
        ensureTargetCreated(target, loadIfBlank = true)
        val result = sendAndRecord(
            target = target,
            destChatId = chatId,
            text = text,
            mappingTitle = mappingTitle,
            direction = direction,
            sourceChatId = "",
            sourceMessageId = "",
            isAuto = false
        )
        _state.update {
            it.copy(
                isSendingDirect = false,
                directSendStatus = "${result.summary}: ${result.detail}"
            )
        }
        return result
    }

    fun disposeAll() {
        if (!disposed.compareAndSet(false, true)) return
        CookieManager.getInstance().flush()
        runOnMain {
            maxWebViewInstance?.let { disposeWebView(it) }
            maxWebViewInstance = null
            tgWebViewInstance?.let { disposeWebView(it) }
            tgWebViewInstance = null
        }
    }

    private suspend fun sendAndRecord(
        target: MessengerTarget,
        destChatId: String,
        text: String,
        mappingTitle: String,
        direction: String,
        sourceChatId: String,
        sourceMessageId: String,
        isAuto: Boolean
    ): DirectSendResult = sendMutex.withLock {
        val converted = if (direction == "TG_TO_MAX") {
            GatewayLogic.convertTelegramToMaxFormatting(text).converted
        } else {
            text
        }
        val limit = if (target == MessengerTarget.MAX) GatewayLogic.MAX_TEXT_LIMIT else GatewayLogic.TG_TEXT_LIMIT
        val parts = GatewayLogic.splitForMax(converted, limit).parts
        if (parts.isEmpty()) {
            return@withLock DirectSendResult(false, "Пустое сообщение", "Нет текста для отправки")
        }

        val reverseDir = if (direction == "TG_TO_MAX") "MAX_TO_TG" else "TG_TO_MAX"
        // Register anti-echo hashes for original, converted, and split text BEFORE injecting
        recordAntiEcho(reverseDir, destChatId, text)
        recordAntiEcho(reverseDir, destChatId, converted)
        recordTargetEcho(target, text)
        recordTargetEcho(target, converted)
        var lastResult = DirectSendResult(true, "Отправлено", "")
        for (part in parts) {
            recordAntiEcho(reverseDir, destChatId, part)
            recordTargetEcho(target, part)
            lastResult = if (target == MessengerTarget.MAX) {
                sendMaxText(destChatId, part)
            } else {
                sendTelegramDomText(destChatId, part)
            }
            if (!lastResult.ok) break
            if (parts.size > 1) delay(350)
        }

        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                relayedCount = if (lastResult.ok) it.relayedCount + 1 else it.relayedCount,
                errorCount = if (!lastResult.ok) it.errorCount + 1 else it.errorCount,
                lastRelayAt = now,
                lastRelayStatus = if (lastResult.ok) {
                    "${if (isAuto) "Авто" else "Вручную"}: ${mappingTitle.ifBlank { destChatId }} (${text.length} симв.)"
                } else {
                    "Ошибка: ${lastResult.summary}"
                }
            )
        }
        onLogAutoRelay(
            mappingTitle,
            direction,
            text.length,
            lastResult.ok,
            "${if (isAuto) "Авто" else "Прямая отправка"}: ${lastResult.summary}",
            sourceChatId,
            sourceMessageId
        )
        return@withLock lastResult
    }

    private suspend fun refreshMaxWsStatus() {
        val wv = maxWebViewInstance ?: return
        if (!_state.value.maxAlive || disposed.get()) return
        val raw = evaluateJs(
            wv,
            "try{typeof window.__maxBridgeDiag==='function'?JSON.stringify(window.__maxBridgeDiag()):JSON.stringify({hooked:!!window.__maxWsHooked,open:!!(window.__maxActiveWs&&window.__maxActiveWs.readyState===1),authed:!!window.__maxWsAuthed,historyChats:window.__maxHistoryByChat?Object.keys(window.__maxHistoryByChat).length:0});}catch(e){'{}';}"
        ) ?: return
        val obj = WebBridgeLogic.decodeJsonObject(raw) ?: return
        val isOpen = obj.optBoolean("open", false)
        val isAuthed = obj.optBoolean("authed", false)
        val isHooked = obj.optBoolean("hooked", false)
        val histCount = obj.optInt("historyChats", 0)
        _state.update {
            if (it.maxWsConnected == isOpen && it.maxWsAuthed == isAuthed && it.maxWsHooked == isHooked && it.maxHistoryChatsCount == histCount) it
            else it.copy(maxWsConnected = isOpen, maxWsAuthed = isAuthed, maxWsHooked = isHooked, maxHistoryChatsCount = histCount)
        }
    }

    private suspend fun drainMaxIncomingQueue(): List<IncomingMessage> {
        val wv = maxWebViewInstance ?: return emptyList()
        val raw = evaluateJs(
            wv,
            """
            (function(){
              try{
                if(!window.__maxIncomingQueue||window.__maxIncomingQueue.length===0)return '[]';
                var items=window.__maxIncomingQueue.splice(0,20);
                return JSON.stringify(items);
              }catch(e){return '[]';}
            })();
            """.trimIndent()
        ) ?: return emptyList()
        val arr = decodeJsonArray(raw) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val chatId = obj.optString("chatId").trim()
                val text = obj.optString("text").trim()
                if (chatId.isNotBlank() && text.isNotBlank()) {
                    add(
                        IncomingMessage(
                            chatId = chatId,
                            msgId = obj.optString("msgId").trim(),
                            text = text,
                            cid = obj.optString("cid").trim()
                        )
                    )
                }
            }
        }
    }

    private suspend fun pollMaxDomIncoming(mappings: List<ChatMappingEntity>): List<IncomingMessage> {
        val wv = maxWebViewInstance ?: return emptyList()
        val raw = evaluateJs(
            wv,
            """
            (function(){
              try{
                if(!window.__maxDomSeqCounter) window.__maxDomSeqCounter = 1;
                function extractDomText(node) {
                  var clone = node.cloneNode(true);
                  var noise = clone.querySelectorAll('.MessageMeta, .Reactions, .message-time, .time, .Edited, [class*="author" i], [class*="sender" i], [class*="name" i], [class*="meta" i], [class*="time" i], [class*="date" i], [class*="status" i], [class*="check" i], [class*="tick" i], [class*="reaction" i], [class*="reply" i], [class*="quote" i], [class*="forward" i], [class*="edit" i], svg, button');
                  for (var n = 0; n < noise.length; n++) {
                    if (noise[n].parentNode) noise[n].parentNode.removeChild(noise[n]);
                  }
                  var imgs = clone.querySelectorAll('img[alt]');
                  for (var g = 0; g < imgs.length; g++) {
                    var alt = imgs[g].getAttribute('alt') || '';
                    if (imgs[g].parentNode) imgs[g].parentNode.replaceChild(document.createTextNode(alt), imgs[g]);
                  }
                  var brs = clone.querySelectorAll('br');
                  for (var b = 0; b < brs.length; b++) {
                    if (brs[b].parentNode) brs[b].parentNode.replaceChild(document.createTextNode(' '), brs[b]);
                  }
                  var blocks = clone.querySelectorAll('div, p, li, blockquote, section');
                  for (var bl = 0; bl < blocks.length; bl++) {
                    blocks[bl].appendChild(document.createTextNode(' '));
                  }
                  var txt = String(clone.textContent || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/\s+/g, ' ').trim();
                  txt = txt.replace(/[\s✓✔☑]+$/, '').replace(/\s*(?:изменено|edited|ред\.)\s*$/i, '').replace(/\s+\d{1,2}:\d{2}(\s*[APap][Mm])?$/, '').replace(/[\s✓✔☑]+$/, '').trim();
                  return txt;
                }
                var hrefPart = String(location.pathname || '') + String(location.search || '') + String(location.hash || '');
                var m = hrefPart.match(/\/(?:chat\/|c\/|dialog\/)?(-?\d{2,22}|id\d+_bot|@[A-Za-z0-9_]{3,})(?:[/?#]|$)/i);
                var chatId = m ? m[1] : '';
                if (!chatId) {
                  var activeLink = document.querySelector('a[aria-current="page"][href], a.active[href], [class*="active" i] a[href], [class*="selected" i] a[href]');
                  if (activeLink) {
                    var am = String(activeLink.getAttribute('href') || '').match(/\/(?:chat\/|c\/|dialog\/)?(-?\d{2,22}|id\d+_bot|@[A-Za-z0-9_]{3,})(?:[/?#]|$)/i);
                    if (am) chatId = am[1];
                  }
                }
                if (!chatId) {
                  var activeEl = document.querySelector('[data-chat-id][class*="active" i], [data-chat-id][class*="selected" i], [data-peer-id][class*="active" i]');
                  if (activeEl) chatId = String(activeEl.getAttribute('data-chat-id') || activeEl.getAttribute('data-peer-id') || '').trim();
                }
                var headerEl = document.querySelector('main header, [class*="chat-header" i], [class*="ChatHeader" i], [class*="topbar" i], header');
                var openTitle = headerEl ? String(headerEl.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 72) : '';

                var rootCandidates = document.querySelectorAll('[class*="messages" i], [class*="chat-content" i], [class*="history" i], [role="log"]');
                var root = null;
                var bestHeight = 0;
                for (var rc = 0; rc < rootCandidates.length; rc++) {
                  var rCand = rootCandidates[rc];
                  if (rCand.closest && rCand.closest('aside, nav, [role="navigation"]')) continue;
                  var rect = rCand.getBoundingClientRect ? rCand.getBoundingClientRect() : null;
                  var h = rect ? rect.height : 0;
                  if (h > bestHeight) {
                    bestHeight = h;
                    root = rCand;
                  }
                }
                if (!root) root = document.querySelector('main') || document;

                var selectors = [
                  '[data-message-id]',
                  '[data-mid]',
                  '[data-testid*="message-item" i]',
                  '[class*="bubble" i]',
                  '[class*="message-text" i]',
                  '[class*="messageText" i]',
                  '[data-testid*="message-text" i]',
                  '[class*="text-content" i]'
                ];
                var nodes = [];
                for (var s = 0; s < selectors.length; s++) {
                  var rawFound = root.querySelectorAll(selectors[s]);
                  var filtered = [];
                  for (var f = 0; f < rawFound.length; f++) {
                    var cand = rawFound[f];
                    if (cand.closest && cand.closest('aside, nav, header, footer, [contenteditable="true"], textarea, input, [role="navigation"]')) continue;
                    var p = cand.parentElement;
                    if (p && p.closest && p.closest('[class*="reply" i], [class*="quote" i], [class*="forward" i]')) continue;
                    filtered.push(cand);
                  }
                  if (filtered.length > 0) {
                    var leafNodes = [];
                    for (var lf = 0; lf < filtered.length; lf++) {
                      var outer = filtered[lf];
                      var hasInnerMatch = false;
                      for (var lf2 = 0; lf2 < filtered.length; lf2++) {
                        if (lf !== lf2 && outer.contains(filtered[lf2])) {
                          hasInnerMatch = true;
                          break;
                        }
                      }
                      if (!hasInnerMatch) leafNodes.push(outer);
                    }
                    nodes = leafNodes;
                    break;
                  }
                }
                if (!nodes.length) return JSON.stringify({chatId:chatId, title:openTitle, items:[]});

                var start = Math.max(0, nodes.length - 12);
                var items = [];
                var seenMid = {};
                for (var i = start; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (!el || el.childElementCount > 16 || el.__maxBridgeDomSent) continue;
                  var cls = (typeof el.className === 'string' ? el.className : '').toLowerCase();
                  if (cls.indexOf('sending') >= 0 || cls.indexOf('pending') >= 0) continue;

                  var attrId = String(
                    el.getAttribute('data-message-id') ||
                    el.getAttribute('data-mid') ||
                    el.getAttribute('data-id') || ''
                  ).trim();
                  var cidAttr = String(el.getAttribute('data-cid') || '').trim();
                  if (!el.__maxBridgeDomId) {
                    el.__maxBridgeDomId = attrId ? ('attr_' + attrId) : (cidAttr ? ('cid_' + cidAttr) : ('dom_' + (++window.__maxDomSeqCounter)));
                  }
                  var mid = attrId || cidAttr || el.__maxBridgeDomId;
                  if (!mid || seenMid[mid]) continue;

                  var textSource = el.querySelector('[class*="message-text" i], [class*="messageText" i], [data-testid*="message-text" i], [class*="text-content" i]') || el;
                  var txt = extractDomText(textSource);
                  if (!txt || txt.length > 4096 || /^\d{1,2}:\d{2}(\s*[APap][Mm])?$/.test(txt)) continue;
                  if (typeof window.__maxBridgeIsSent === 'function' && window.__maxBridgeIsSent(txt)) {
                    el.__maxBridgeDomSent = true;
                    continue;
                  }

                  seenMid[mid] = 1;
                  items.push({msgId: mid, cid: cidAttr, text: txt});
                }
                return JSON.stringify({chatId: chatId, title: openTitle, items: items});
              }catch(e){
                return JSON.stringify({chatId:'', title:'', items:[]});
              }
            })();
            """.trimIndent()
        ) ?: return emptyList()

        val obj = WebBridgeLogic.decodeJsonObject(raw) ?: return emptyList()
        var openChatId = obj.optString("chatId").trim()
        val openTitle = obj.optString("title").trim()

        if (openChatId.isBlank() || mappings.none { idsMatch(it.maxChatId, openChatId) }) {
            val titleMatch = if (openTitle.isNotBlank()) {
                mappings.filter { it.title.isNotBlank() && openTitle.contains(it.title, ignoreCase = true) }
            } else emptyList()
            if (titleMatch.size == 1) {
                openChatId = titleMatch.first().maxChatId
            } else if (openChatId.isBlank()) {
                return emptyList()
            }
        }
        if (mappings.none { idsMatch(it.maxChatId, openChatId) }) return emptyList()

        val arr = obj.optJSONArray("items") ?: return emptyList()
        val key = WebBridgeLogic.canonicalId(openChatId).ifBlank { openChatId }
        val seen = maxDomSeenMessageIds[key]
        val recentHashes = maxDomRecentTextHashes.getOrPut(key) { LinkedHashSet() }
        if (seen == null) {
            val baseline = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val mid = item.optString("msgId").trim()
                val cidAttr = item.optString("cid").trim()
                val text = WebBridgeLogic.normalizeMessageText(item.optString("text"))
                if (mid.isNotBlank()) baseline.add(mid)
                if (cidAttr.isNotBlank()) baseline.add(cidAttr)
                if (text.isNotBlank()) {
                    recentHashes.add(WebBridgeLogic.textHash(text))
                    recentHashes.add(WebBridgeLogic.compactTextHash(text))
                }
            }
            while (baseline.size > 160) {
                val first = baseline.firstOrNull() ?: break
                baseline.remove(first)
            }
            while (recentHashes.size > 48) {
                val first = recentHashes.firstOrNull() ?: break
                recentHashes.remove(first)
            }
            maxDomSeenMessageIds[key] = baseline
            return emptyList()
        }

        val fresh = mutableListOf<IncomingMessage>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val mid = item.optString("msgId").trim()
            val cidAttr = item.optString("cid").trim()
            val text = WebBridgeLogic.normalizeMessageText(item.optString("text"))
            if (mid.isBlank() || text.isBlank() || seen.contains(mid) || (cidAttr.isNotBlank() && seen.contains(cidAttr))) continue
            val tHash = WebBridgeLogic.textHash(text)
            val cHash = WebBridgeLogic.compactTextHash(text)
            seen.add(mid)
            if (cidAttr.isNotBlank()) seen.add(cidAttr)
            while (seen.size > 160) {
                val first = seen.firstOrNull() ?: break
                seen.remove(first)
            }
            // If DOM node had a synthetic dom_ or cid_ ID and its text hash already appeared recently,
            // it is a Svelte DOM replacement (status checkmark / ID swap) — do not re-emit.
            val isSyntheticOrCidSwap = mid.startsWith("dom_") || mid.startsWith("cid_") || cidAttr.isNotBlank()
            if (isSyntheticOrCidSwap && (recentHashes.contains(tHash) || recentHashes.contains(cHash))) continue
            recentHashes.add(tHash)
            recentHashes.add(cHash)
            while (recentHashes.size > 48) {
                val first = recentHashes.firstOrNull() ?: break
                recentHashes.remove(first)
            }
            fresh.add(IncomingMessage(chatId = openChatId, msgId = mid, text = text, cid = cidAttr))
        }
        return fresh
    }

    private suspend fun pollTelegramIncoming(watchedIds: List<String>): List<IncomingMessage> {
        val wv = tgWebViewInstance ?: return emptyList()
        val raw = evaluateJs(
            wv,
            """
            (function(){
              try{
                function normSent(s){
                  return String(s||'').replace(/[\u200B-\u200D\uFEFF]/g,'').replace(/[\s\u00A0]+/g,' ').trim().toLowerCase();
                }
                function normCompact(s){
                  return normSent(s).replace(/[\s\p{P}\p{S}]/gu,'');
                }
                window.__tgBridgeIsSent = window.__tgBridgeIsSent || function(s){
                  try{
                    if(!window.__tgBridgeSentTexts)return false;
                    var now=Date.now();
                    var n=normSent(s);
                    var c=normCompact(s);
                    for(var k in window.__tgBridgeSentTexts){
                      if(now-window.__tgBridgeSentTexts[k].ts>25000){delete window.__tgBridgeSentTexts[k];continue;}
                      var entry=window.__tgBridgeSentTexts[k];
                      if((n&&entry.n===n)||(c&&entry.c===c))return true;
                    }
                  }catch(e){}
                  return false;
                };
                var h=String(location.hash||'');
                var m=h.match(/#(-?\d{4,22}|@[A-Za-z0-9_]{3,})/);
                var chatId=m?m[1]:'';
                if(!chatId){
                  var activeEl=document.querySelector('#MiddleColumn [data-peer-id], .MessageList[data-peer-id], .chat-item.active[data-peer-id], .ListItem.active[data-peer-id], .chat-item.is-selected[data-peer-id]');
                  if(activeEl) chatId=String(activeEl.getAttribute('data-peer-id')||'').trim();
                }
                if(!chatId)return JSON.stringify({chatId:'',items:[]});
                var root=document.querySelector('#MiddleColumn .MessageList, .MessageList, .messages-container')||document;
                var nodes=root.querySelectorAll('.Message[data-message-id], .message-list-item[data-message-id]');
                if(!nodes.length) nodes=root.querySelectorAll('[data-message-id]');
                var start=Math.max(0,nodes.length-10);
                var items=[];
                var seenMid={};
                for(var i=start;i<nodes.length;i++){
                  var el=nodes[i];
                  var mid=String(el.getAttribute('data-message-id')||'').trim();
                  if(!mid||seenMid[mid]||el.__tgBridgeDomSent)continue;
                  // Skip pending/optimistic Telegram messages until confirmed with a positive integer ID
                  if(mid.indexOf('.')>=0||mid.indexOf('local')>=0||mid.charAt(0)==='-'||el.classList.contains('is-sending')||el.classList.contains('Message--sending'))continue;
                  var tEl=el.querySelector('.text-content, .translatable-message')||el.querySelector('.message-content');
                  if(!tEl)continue;
                  var clone=tEl.cloneNode(true);
                  var noise=clone.querySelectorAll('.MessageMeta, .Reactions, .message-time, .time, .Edited, .edited-mark, .message-views, .comment-button, .reply-markup, .message-title, .sender-title, .EmbeddedMessage, .WebPage, [class*="Meta" i], [class*="Reply" i], [class*="Forward" i], [class*="Sender" i], svg, button');
                  for(var n=0;n<noise.length;n++){
                    if(noise[n].parentNode)noise[n].parentNode.removeChild(noise[n]);
                  }
                  var imgs=clone.querySelectorAll('img[alt]');
                  for(var g=0;g<imgs.length;g++){
                    var alt=imgs[g].getAttribute('alt')||'';
                    if(imgs[g].parentNode)imgs[g].parentNode.replaceChild(document.createTextNode(alt),imgs[g]);
                  }
                  var brs=clone.querySelectorAll('br');
                  for(var b=0;b<brs.length;b++){
                    if(brs[b].parentNode)brs[b].parentNode.replaceChild(document.createTextNode(' '),brs[b]);
                  }
                  var blocks=clone.querySelectorAll('div, p, li, blockquote, section');
                  for(var bl=0;bl<blocks.length;bl++){
                    blocks[bl].appendChild(document.createTextNode(' '));
                  }
                  var txt=String(clone.textContent||'').replace(/[\u200B-\u200D\uFEFF]/g,'').replace(/\s+/g,' ').trim();
                  txt=txt.replace(/[\s✓✔☑]+$/,'').replace(/\s*(?:изменено|edited|ред\.)\s*$/i,'').replace(/\s+\d{1,2}:\d{2}(\s*[APap][Mm])?$/,'').replace(/[\s✓✔☑]+$/,'').trim();
                  if(!txt||txt.length>4096)continue;
                  if(window.__tgBridgeIsSent(txt)){
                    el.__tgBridgeDomSent=true;
                    seenMid[mid]=1;
                    items.push({msgId:mid,text:txt,sentByBridge:true});
                    continue;
                  }
                  seenMid[mid]=1;
                  items.push({msgId:mid,text:txt,sentByBridge:false});
                }
                return JSON.stringify({chatId:chatId,items:items});
              }catch(e){return JSON.stringify({chatId:'',items:[]});}
            })();
            """.trimIndent()
        ) ?: return emptyList()
        val obj = WebBridgeLogic.decodeJsonObject(raw) ?: return emptyList()
        val openChatId = obj.optString("chatId").trim()
        _state.update { if (it.tgOpenChatId == openChatId) it else it.copy(tgOpenChatId = openChatId) }
        if (openChatId.isBlank()) return emptyList()
        if (watchedIds.none { idsMatch(it, openChatId) }) return emptyList()

        val arr = obj.optJSONArray("items") ?: return emptyList()
        val can = WebBridgeLogic.canonicalId(openChatId)
        val num = can.removePrefix("-100").removePrefix("-")
        val key = if (num.isNotEmpty() && num.all { it.isDigit() }) num else WebBridgeLogic.normalizeChatId(openChatId)
        val seen = tgSeenMessageIds[key]
        if (seen == null) {
            // Seed baseline on first observation so historical messages are never spammed
            val baseline = LinkedHashSet<String>()
            for (i in 0 until arr.length()) {
                val mid = arr.optJSONObject(i)?.optString("msgId").orEmpty()
                if (mid.isNotBlank()) baseline.add(mid)
            }
            tgSeenMessageIds[key] = baseline
            return emptyList()
        }

        val fresh = mutableListOf<IncomingMessage>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val mid = item.optString("msgId").trim()
            val text = WebBridgeLogic.normalizeMessageText(item.optString("text"))
            val sentByBridge = item.optBoolean("sentByBridge", false)
            if (mid.isBlank() || seen.contains(mid)) continue
            seen.add(mid)
            while (seen.size > 160) {
                val first = seen.firstOrNull() ?: break
                seen.remove(first)
            }
            if (sentByBridge || text.isBlank()) continue
            fresh.add(IncomingMessage(chatId = openChatId, msgId = mid, text = text, cid = ""))
        }
        return fresh
    }

    private suspend fun sendMaxText(chatId: String, text: String): DirectSendResult {
        val wv = maxWebViewInstance
        if (wv == null || !_state.value.maxAlive || disposed.get()) {
            return DirectSendResult(false, "MAX Web не запущен", "Откройте вкладку «Сессии» и войдите в MAX")
        }

        val cleanId = chatId.trim()
        if (cleanId.isBlank()) {
            return DirectSendResult(false, "Не указан ID чата MAX", "Заполните ID чата в связке")
        }

        val quotedText = JSONObject.quote(text)
        evaluateJs(
            wv,
            "try{if(typeof window.__maxBridgeMarkSent==='function')window.__maxBridgeMarkSent($quotedText);}catch(e){}"
        )

        // 1. Primary Strategy: Try DOM insertion and send (matches Telegram Web's proven reliable approach)
        val domResult = sendMaxDomText(cleanId, text)
        if (domResult != null && domResult.ok) {
            return domResult
        }

        // 2. Secondary Strategy: Fall back to WebSocket opcode 64 injection if DOM was not accessible
        val wsResult = sendMaxWsText(cleanId, text)
        if (wsResult.ok) {
            return wsResult
        }

        // Both failed: return the most descriptive message
        return if (domResult != null && !domResult.detail.contains("не загружен", ignoreCase = true)) {
            DirectSendResult(
                false,
                "Не удалось отправить в MAX",
                "${domResult.detail}; WS: ${wsResult.detail}"
            )
        } else {
            wsResult
        }
    }

    private suspend fun markNewlyAddedMaxDomBubblesSent(wv: WebView, text: String) {
        val quotedText = JSONObject.quote(text)
        evaluateJs(
            wv,
            """
            (function(){
              try{
                var target = String($quotedText || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase();
                if (!target) return;
                var nodes = document.querySelectorAll('[data-message-id], [data-mid], [data-testid*="message-item" i], [class*="bubble" i], [class*="message-text" i], [class*="messageText" i]');
                var start = Math.max(0, nodes.length - 16);
                for (var i = start; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (el.__maxBridgePreSend) continue;
                  var t = String(el.textContent || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase();
                  if (t && (t === target || t.indexOf(target) >= 0)) {
                    el.__maxBridgeDomSent = true;
                  }
                }
              }catch(e){}
            })();
            """.trimIndent()
        )
    }

    private suspend fun sendMaxDomText(chatId: String, text: String): DirectSendResult? {
        val wv = maxWebViewInstance ?: return null
        val cleanId = chatId.trim()
        val canonicalId = WebBridgeLogic.canonicalId(cleanId)
        val pureNumeric = canonicalId.removePrefix("-100").removePrefix("-")
        val quotedClean = JSONObject.quote(cleanId)
        val quotedCanonical = JSONObject.quote(canonicalId)
        val quotedNumeric = JSONObject.quote(pureNumeric)

        val urlCheckRaw = evaluateJs(
            wv,
            "try{JSON.stringify({url:String(location.href||''),path:String(location.pathname||'')});}catch(e){'{}';}"
        )
        val urlObj = urlCheckRaw?.let(::decodeJsonObject)
        val currentUrl = urlObj?.optString("url").orEmpty()
        val currentPath = urlObj?.optString("path").orEmpty()
        if (!currentUrl.contains("max.ru", ignoreCase = true)) {
            return DirectSendResult(false, "MAX Web не загружен", "Войдите в MAX Web во вкладке «Сессии»")
        }

        val alreadyOnChat = (pureNumeric.isNotBlank() && currentPath.contains(pureNumeric)) ||
            (canonicalId.isNotBlank() && currentPath.contains(canonicalId))
        if (!alreadyOnChat && pureNumeric.isNotBlank()) {
            evaluateJs(
                wv,
                """
                (function(){
                  try {
                    var cid = $quotedClean;
                    var can = $quotedCanonical;
                    var num = $quotedNumeric;
                    var selector = 'a[href*="/' + num + '"], a[href*="/' + can + '"], [data-chat-id*="' + num + '"], [data-id*="' + num + '"]';
                    var link = document.querySelector(selector);
                    if (link) { link.click(); return 'CLICKED'; }
                    if (location.pathname.indexOf(num) < 0) {
                      try {
                        history.pushState({}, '', '/' + num);
                        window.dispatchEvent(new PopStateEvent('popstate'));
                        return 'PUSH';
                      } catch(e) {}
                    }
                    return 'NOOP';
                  } catch(e) { return 'ERR'; }
                })();
                """.trimIndent()
            )
            delay(650)
        }

        val quotedText = JSONObject.quote(text)
        evaluateJs(
            wv,
            """
            (function(){
              try{
                if(typeof window.__maxBridgeMarkSent==='function')window.__maxBridgeMarkSent($quotedText);
                var existing = document.querySelectorAll('[data-message-id], [data-mid], [data-testid*="message-item" i], [class*="bubble" i], [class*="message-text" i], [class*="messageText" i]');
                for (var i = 0; i < existing.length; i++) { existing[i].__maxBridgePreSend = true; }
              }catch(e){}
            })();
            """.trimIndent()
        )
        var inputFound = false
        var isField = false
        for (attempt in 0 until 5) {
            val findRaw = evaluateJs(
                wv,
                """
                (function(){
                  try {
                    var selectors = [
                      '#editable-message-text',
                      '[contenteditable="true"]:not([placeholder*="Поиск" i]):not([placeholder*="Search" i]):not([aria-label*="Поиск" i]):not([aria-label*="Search" i])',
                      'textarea:not([placeholder*="Поиск" i]):not([placeholder*="Search" i]):not([aria-label*="Поиск" i])',
                      '[role="textbox"]:not([placeholder*="Поиск" i]):not([placeholder*="Search" i])',
                      'div[data-placeholder*="Сообщение" i]',
                      'div[placeholder*="Сообщение" i]',
                      'div[data-placeholder*="Message" i]',
                      '.input-message-input',
                      '.DraftEditor-editorContainer [contenteditable="true"]',
                      '.chat-input [contenteditable="true"]',
                      '.chat-input textarea',
                      'footer [contenteditable="true"]',
                      'footer textarea'
                    ];
                    var input = null;
                    for (var s = 0; s < selectors.length; s++) {
                      var candidate = document.querySelector(selectors[s]);
                      if (candidate && candidate.offsetParent !== null) {
                        input = candidate;
                        break;
                      }
                    }
                    if (!input) {
                      var all = document.querySelectorAll('[contenteditable="true"], textarea');
                      for (var i = 0; i < all.length; i++) {
                        var el = all[i];
                        var ph = (el.getAttribute('placeholder') || el.getAttribute('data-placeholder') || el.getAttribute('aria-label') || '').toLowerCase();
                        if (ph.indexOf('поиск') < 0 && ph.indexOf('search') < 0 && el.offsetParent !== null) {
                          input = el;
                          break;
                        }
                      }
                    }
                    if (!input) return JSON.stringify({ ok: false });
                    window.__maxLastInputEl = input;
                    var field = (input.tagName === 'TEXTAREA' || input.tagName === 'INPUT');
                    input.focus();
                    if (field) {
                      var proto = input.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                      var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                      if (desc && desc.set) desc.set.call(input, ''); else input.value = '';
                      input.dispatchEvent(new Event('input', { bubbles: true }));
                    } else {
                      try {
                        var r = document.createRange();
                        r.selectNodeContents(input);
                        var sel = window.getSelection();
                        sel.removeAllRanges();
                        sel.addRange(r);
                        document.execCommand('delete', false, null);
                      } catch(e) {}
                      if (input.textContent) {
                        input.textContent = '';
                        input.dispatchEvent(new Event('input', { bubbles: true }));
                      }
                    }
                    return JSON.stringify({ ok: true, isField: field });
                  } catch(e) {
                    return JSON.stringify({ ok: false });
                  }
                })();
                """.trimIndent()
            )
            val findObj = findRaw?.let(::decodeJsonObject)
            if (findObj?.optBoolean("ok", false) == true) {
                inputFound = true
                isField = findObj.optBoolean("isField", false)
                break
            }
            delay(450)
        }

        if (!inputFound) {
            return null // Allow WebSocket fallback
        }

        var inserted = false
        if (isField) {
            val fieldRaw = evaluateJs(
                wv,
                """
                (function(){
                  try {
                    var input = window.__maxLastInputEl;
                    if (!input) return JSON.stringify({ ok: false });
                    var proto = input.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                    if (desc && desc.set) desc.set.call(input, $quotedText); else input.value = $quotedText;
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                    input.dispatchEvent(new Event('change', { bubbles: true }));
                    return JSON.stringify({ ok: String(input.value || '').trim().length > 0 });
                  } catch(e) { return JSON.stringify({ ok: false }); }
                })();
                """.trimIndent()
            )
            inserted = fieldRaw?.let(::decodeJsonObject)?.optBoolean("ok", false) == true
        } else {
            // Stage 1..3 separated by async delay so framework microtasks/rAF flush before checking
            for (stage in 0 until 3) {
                evaluateJs(
                    wv,
                    """
                    (function(){
                      try {
                        var input = window.__maxLastInputEl;
                        if (!input) return 'NO_INPUT';
                        var txt = $quotedText;
                        if (String(input.textContent || '').trim().length > 0) return 'ALREADY_HAS_TEXT';
                        input.focus();
                        if ($stage === 0) {
                          try { document.execCommand('insertText', false, txt); } catch(e) {}
                        } else if ($stage === 1) {
                          try {
                            var dt = new DataTransfer();
                            dt.setData('text/plain', txt);
                            input.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
                          } catch(e) {}
                        } else {
                          input.textContent = txt;
                          input.dispatchEvent(new Event('input', { bubbles: true }));
                          try { input.dispatchEvent(new Event('change', { bubbles: true })); } catch(e) {}
                        }
                        return 'DISPATCHED';
                      } catch(e) { return 'ERR'; }
                    })();
                    """.trimIndent()
                )
                delay(180)
                val checkRaw = evaluateJs(
                    wv,
                    """
                    (function(){
                      try {
                        var input = window.__maxLastInputEl;
                        if (!input) return JSON.stringify({ ok: false });
                        var cur = String(input.textContent || '').trim();
                        return JSON.stringify({ ok: cur.length > 0 });
                      } catch(e) { return JSON.stringify({ ok: false }); }
                    })();
                    """.trimIndent()
                )
                if (checkRaw?.let(::decodeJsonObject)?.optBoolean("ok", false) == true) {
                    inserted = true
                    break
                }
            }
        }

        if (!inserted) {
            return null // Allow WebSocket fallback
        }

        delay(180)
        val clickRaw = evaluateJs(
            wv,
            """
            (function(){
              try {
                function isNonSendBtn(b) {
                  var lbl = ((b.getAttribute('aria-label') || '') + ' ' + (b.getAttribute('title') || '') + ' ' + (typeof b.className === 'string' ? b.className : '')).toLowerCase();
                  return /voice|mic|record|emoji|attach|sticker|gif|голос|микрофон|запис|эмодзи|прикреп|файл|стикер/.test(lbl);
                }
                var explicitSendSelectors = [
                  'button[aria-label*="Отправить" i]',
                  'button[aria-label*="Send" i]',
                  'button[title*="Отправить" i]',
                  'button[title*="Send" i]',
                  'button.send',
                  'button.btn-send',
                  'button.chat-input__send',
                  'button.send-button',
                  'button[type="submit"]'
                ];
                var genericSendSelectors = [
                  '.chat-input button:last-of-type',
                  'footer button:last-of-type'
                ];
                var btn = null;
                var via = 'CLICK';
                for (var b = 0; b < explicitSendSelectors.length; b++) {
                  var candidate = document.querySelector(explicitSendSelectors[b]);
                  if (candidate && !candidate.disabled && candidate.offsetParent !== null && !isNonSendBtn(candidate)) {
                    btn = candidate;
                    break;
                  }
                }
                if (!btn) {
                  for (var gb = 0; gb < genericSendSelectors.length; gb++) {
                    var gCand = document.querySelector(genericSendSelectors[gb]);
                    if (gCand && !gCand.disabled && gCand.offsetParent !== null && !isNonSendBtn(gCand)) {
                      btn = gCand;
                      via = 'GENERIC_CLICK';
                      break;
                    }
                  }
                }
                if (btn) {
                  btn.click();
                  return JSON.stringify({ ok: true, via: via });
                }

                var input = window.__maxLastInputEl || document.querySelector('#editable-message-text, [contenteditable="true"]:not([placeholder*="Поиск" i]), textarea:not([placeholder*="Поиск" i]), [role="textbox"]:not([placeholder*="Поиск" i])');
                if (input) {
                  input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                  input.dispatchEvent(new KeyboardEvent('keypress', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                  input.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                  return JSON.stringify({ ok: true, via: 'ENTER' });
                }
                return JSON.stringify({ ok: false, reason: 'NO_SEND_BTN' });
              } catch(e) {
                return JSON.stringify({ ok: false, reason: String(e || 'ERR') });
              }
            })();
            """.trimIndent()
        )
        val clickObj = clickRaw?.let(::decodeJsonObject)
        val ok = clickObj?.optBoolean("ok", false) == true
        if (clickObj == null || !ok) return null
        val via = clickObj.optString("via")
        delay(320)
        // Verify on the exact input element (or newly rendered bubble) before deciding to fall back to WS
        val verifyRaw = evaluateJs(
            wv,
            """
            (function(){
              try {
                var target = String($quotedText || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase();
                var input = window.__maxLastInputEl || document.querySelector('#editable-message-text, [contenteditable="true"]:not([placeholder*="Поиск" i]):not([placeholder*="Search" i]), textarea:not([placeholder*="Поиск" i])');
                var isField = input && (input.tagName === 'TEXTAREA' || input.tagName === 'INPUT');
                var left = input ? String(isField ? input.value : (input.textContent || '')).replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase() : '';
                if (!left || left !== target) return 'CLEARED';
                var nodes = document.querySelectorAll('[data-message-id], [data-mid], [data-testid*="message-item" i], [class*="bubble" i], [class*="message-text" i], [class*="messageText" i]');
                var start = Math.max(0, nodes.length - 12);
                for (var i = start; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (el.__maxBridgePreSend) continue;
                  var t = String(el.textContent || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase();
                  if (t && target && (t === target || t.indexOf(target) >= 0)) return 'BUBBLE_ADDED';
                }
                // Clear stale draft before falling back so the next send never appends to it
                if (input) {
                  if (isField) {
                    var proto = input.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                    if (desc && desc.set) desc.set.call(input, ''); else input.value = '';
                  } else {
                    input.textContent = '';
                  }
                  input.dispatchEvent(new Event('input', { bubbles: true }));
                }
                return 'NOT_CLEARED';
              } catch(e) { return 'CLEARED'; }
            })();
            """.trimIndent()
        )
        if (verifyRaw?.contains("NOT_CLEARED") == true && via != "CLICK") {
            return null // Fallback to WebSocket only when Enter/generic click failed to deliver
        }
        markNewlyAddedMaxDomBubblesSent(wv, text)
        return DirectSendResult(true, "Отправлено в MAX Web", "chat_id $cleanId (${text.length} симв.)")
    }

    private suspend fun sendMaxWsText(chatId: String, text: String): DirectSendResult {
        val wv = maxWebViewInstance
        if (wv == null || !_state.value.maxAlive || disposed.get()) {
            return DirectSendResult(false, "MAX Web не запущен", "Откройте вкладку «Сессии» и войдите в MAX")
        }
        val cid = ++maxCidCounter
        val quotedId = JSONObject.quote(chatId.trim())
        val quotedText = JSONObject.quote(text)
        evaluateJs(
            wv,
            """
            (function(){
              try{
                if(typeof window.__maxBridgeMarkSent==='function')window.__maxBridgeMarkSent($quotedText);
                var existing = document.querySelectorAll('[data-message-id], [data-mid], [data-testid*="message-item" i], [class*="bubble" i], [class*="message-text" i], [class*="messageText" i]');
                for (var i = 0; i < existing.length; i++) { existing[i].__maxBridgePreSend = true; }
              }catch(e){}
            })();
            """.trimIndent()
        )
        val raw = evaluateJs(
            wv,
            """
            (function(){
              try{
                if(typeof window.__maxSendText!=='function'){
                  return JSON.stringify({ok:false,reason:'NO_HOOK'});
                }
                return JSON.stringify(window.__maxSendText($quotedId,$quotedText,$cid));
              }catch(e){
                return JSON.stringify({ok:false,reason:String(e||'JS_ERR')});
              }
            })();
            """.trimIndent()
        )
        val obj = raw?.let(::decodeJsonObject)
        val ok = obj?.optBoolean("ok", false) == true
        val reason = obj?.optString("reason").orEmpty()
        return if (ok) {
            delay(300)
            markNewlyAddedMaxDomBubblesSent(wv, text)
            DirectSendResult(true, "Отправлено в MAX Web", "chat_id $chatId (${text.length} симв.)")
        } else {
            val human = when (reason) {
                "NO_SOCKET" -> "WebSocket MAX ещё не подключён — откройте MAX Web во вкладке «Сессии»"
                "BAD_CHAT_ID" -> "Некорректный ID чата MAX ($chatId)"
                "NO_HOOK" -> "Перезагрузите MAX Web во вкладке «Сессии»"
                else -> reason.ifBlank { "Ошибка отправки" }
            }
            DirectSendResult(false, "Не удалось отправить в MAX", human)
        }
    }

    private suspend fun sendTelegramDomText(chatId: String, text: String): DirectSendResult {
        val wv = tgWebViewInstance
        if (wv == null || !_state.value.tgAlive || disposed.get()) {
            return DirectSendResult(false, "Telegram Web не запущен", "Откройте вкладку «Сессии» и войдите в Telegram")
        }
        val cleanId = chatId.trim()
        val canonicalId = WebBridgeLogic.canonicalId(cleanId)
        val pureId = canonicalId.removePrefix("-100").removePrefix("-")
        val quotedId = JSONObject.quote(cleanId)
        val quotedCanonical = JSONObject.quote(canonicalId)
        val quotedPure = JSONObject.quote(pureId)
        val checkHashRaw = evaluateJs(
            wv,
            "try{JSON.stringify({url:String(location.href||''),hash:String(location.hash||'')});}catch(e){'{}';}"
        )
        val hashObj = checkHashRaw?.let(::decodeJsonObject)
        val currentUrl = hashObj?.optString("url").orEmpty()
        val currentHash = hashObj?.optString("hash").orEmpty()
        if (!currentUrl.contains("web.telegram.org", ignoreCase = true)) {
            return DirectSendResult(false, "Telegram Web не загружен", "Войдите в Telegram Web во вкладке «Сессии»")
        }
        if (!idsMatch(currentHash.removePrefix("#"), cleanId)) {
            evaluateJs(
                wv,
                """
                (function(){
                  try{
                    var id=$quotedId;
                    var can=$quotedCanonical;
                    var pure=$quotedPure;
                    var el=document.querySelector('[data-peer-id="'+id+'"], [data-peer-id="'+can+'"], [data-peer-id="'+pure+'"], a[href="#'+id+'"], a[href="#'+can+'"], a[href="#'+pure+'"]');
                    if(el){el.click();return 'CLICKED';}
                    location.hash='#'+id;
                    try{window.dispatchEvent(new HashChangeEvent('hashchange'));}catch(e){}
                    return 'HASH';
                  }catch(e){return 'ERR';}
                })();
                """.trimIndent()
            )
            delay(850)
        }

        val quotedText = JSONObject.quote(text)
        evaluateJs(
            wv,
            """
            (function(){
              try{
                window.__tgBridgeSentTexts = window.__tgBridgeSentTexts || {};
                var raw = String($quotedText || '');
                var n = raw.replace(/[\u200B-\u200D\uFEFF]/g,'').replace(/[\s\u00A0]+/g,' ').trim().toLowerCase();
                var c = n.replace(/[\s\p{P}\p{S}]/gu,'');
                var key = n || c;
                if(key) window.__tgBridgeSentTexts[key] = {n:n, c:c, ts:Date.now()};
              }catch(e){}
            })();
            """.trimIndent()
        )
        var inputFound = false
        for (attempt in 0 until 6) {
            val findRaw = evaluateJs(
                wv,
                """
                (function(){
                  try{
                    var input=document.querySelector('#editable-message-text, .input-message-input[contenteditable="true"], [contenteditable="true"][aria-label*="Message" i], [contenteditable="true"][aria-label*="Сообщение" i]');
                    if(!input)return JSON.stringify({ok:false});
                    window.__tgLastInputEl=input;
                    input.focus();
                    try{
                      var r=document.createRange();
                      r.selectNodeContents(input);
                      var s=window.getSelection();
                      s.removeAllRanges();
                      s.addRange(r);
                      document.execCommand('delete',false,null);
                    }catch(e){}
                    if(input.textContent){
                      input.textContent='';
                      input.dispatchEvent(new Event('input',{bubbles:true}));
                    }
                    return JSON.stringify({ok:true});
                  }catch(e){
                    return JSON.stringify({ok:false});
                  }
                })();
                """.trimIndent()
            )
            if (findRaw?.let(::decodeJsonObject)?.optBoolean("ok", false) == true) {
                inputFound = true
                break
            }
            delay(650)
        }
        if (!inputFound) {
            return DirectSendResult(false, "Поле ввода TG не найдено", "Убедитесь, что выполнен вход и чат $cleanId открыт")
        }

        var inserted = false
        for (stage in 0 until 3) {
            evaluateJs(
                wv,
                """
                (function(){
                  try{
                    var input=window.__tgLastInputEl || document.querySelector('#editable-message-text, .input-message-input[contenteditable="true"], [contenteditable="true"][aria-label*="Message" i], [contenteditable="true"][aria-label*="Сообщение" i]');
                    if(!input) return 'NO_INPUT';
                    if(String(input.textContent||'').trim().length > 0) return 'ALREADY_HAS_TEXT';
                    input.focus();
                    if($stage === 0){
                      try{ document.execCommand('insertText',false,$quotedText); }catch(e){}
                    }else if($stage === 1){
                      try{
                        var dt = new DataTransfer();
                        dt.setData('text/plain', $quotedText);
                        input.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
                      }catch(e){}
                    }else{
                      input.textContent=$quotedText;
                      input.dispatchEvent(new Event('input',{bubbles:true}));
                      try{ input.dispatchEvent(new Event('change',{bubbles:true})); }catch(e){}
                    }
                    return 'DISPATCHED';
                  }catch(e){ return 'ERR'; }
                })();
                """.trimIndent()
            )
            delay(180)
            val checkRaw = evaluateJs(
                wv,
                """
                (function(){
                  try{
                    var input=window.__tgLastInputEl || document.querySelector('#editable-message-text, .input-message-input[contenteditable="true"], [contenteditable="true"][aria-label*="Message" i], [contenteditable="true"][aria-label*="Сообщение" i]');
                    return JSON.stringify({ok: !!(input && String(input.textContent||'').trim().length > 0)});
                  }catch(e){ return JSON.stringify({ok:false}); }
                })();
                """.trimIndent()
            )
            if (checkRaw?.let(::decodeJsonObject)?.optBoolean("ok", false) == true) {
                inserted = true
                break
            }
        }
        if (!inserted) {
            return DirectSendResult(false, "Поле ввода TG не найдено", "Убедитесь, что выполнен вход и чат $cleanId открыт")
        }

        delay(220)
        val clickRaw = evaluateJs(
            wv,
            """
            (function(){
              try{
                function isNonSendBtn(b){
                  var lbl=((b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(typeof b.className==='string'?b.className:'')).toLowerCase();
                  return /record|voice|mic|emoji|attach|sticker|gif|голос|микрофон/.test(lbl);
                }
                var sendSelectors=[
                  'button.send',
                  'button.btn-send',
                  '.Composer button.send',
                  '.btn-send-container button',
                  'button[aria-label*="Send" i]',
                  'button[aria-label*="Отправить" i]',
                  'button[title*="Send" i]',
                  '[data-testid="send-button"]'
                ];
                var btn=null;
                for(var s=0;s<sendSelectors.length;s++){
                  var cand=document.querySelector(sendSelectors[s]);
                  if(cand && !cand.disabled && !isNonSendBtn(cand)){btn=cand;break;}
                }
                if(btn){
                  btn.click();
                  return JSON.stringify({ok:true,via:'CLICK'});
                }
                var input=document.querySelector('#editable-message-text, .input-message-input[contenteditable="true"], [contenteditable="true"][aria-label*="Message" i], [contenteditable="true"][aria-label*="Сообщение" i]');
                if(input){
                  input.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));
                  input.dispatchEvent(new KeyboardEvent('keypress',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));
                  input.dispatchEvent(new KeyboardEvent('keyup',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));
                  return JSON.stringify({ok:true,via:'ENTER'});
                }
                return JSON.stringify({ok:false,reason:'NO_SEND_BTN'});
              }catch(e){
                return JSON.stringify({ok:false,reason:String(e||'ERR')});
              }
            })();
            """.trimIndent()
        )
        val clickObj = clickRaw?.let(::decodeJsonObject)
        var ok = clickObj?.optBoolean("ok", false) == true
        val via = clickObj?.optString("via").orEmpty()
        if (ok && via == "ENTER") {
            delay(220)
            val retryRaw = evaluateJs(
                wv,
                """
                (function(){
                  try{
                    var input=document.querySelector('#editable-message-text, .input-message-input[contenteditable="true"], [contenteditable="true"][aria-label*="Message" i], [contenteditable="true"][aria-label*="Сообщение" i]');
                    if(!input || !input.textContent || !input.textContent.trim()) return JSON.stringify({ok:true,cleared:true});
                    input.focus();
                    input.dispatchEvent(new Event('input',{bubbles:true}));
                    var btn=document.querySelector('button.send, button.btn-send, .Composer button.send, .btn-send-container button, button[aria-label*="Send" i], button[aria-label*="Отправить" i], button[title*="Send" i], [data-testid="send-button"]');
                    if(btn && !btn.disabled){ btn.click(); return JSON.stringify({ok:true,cleared:false,retried:'CLICK'}); }
                    return JSON.stringify({ok:false,cleared:false,reason:'TG_NOT_CLEARED'});
                  }catch(e){ return JSON.stringify({ok:false,reason:String(e||'ERR')}); }
                })();
                """.trimIndent()
            )
            ok = retryRaw?.let(::decodeJsonObject)?.optBoolean("ok", false) == true
        }
        return if (ok) {
            DirectSendResult(true, "Отправлено в Telegram Web", "chat_id $cleanId (${text.length} симв.)")
        } else {
            DirectSendResult(false, "Не удалось нажать Отправить", "Откройте чат $cleanId в Telegram Web")
        }
    }

    private fun recordDedup(direction: String, chatId: String, text: String) {
        val key = WebBridgeLogic.antiEchoKey(direction, chatId, text)
        val cKey = WebBridgeLogic.antiEchoCompactKey(direction, chatId, text)
        val now = System.currentTimeMillis()
        synchronized(relayDedupMap) {
            relayDedupMap[key] = now
            relayDedupMap[cKey] = now
            val cutoff = now - 15_000L
            val it = relayDedupMap.entries.iterator()
            while (it.hasNext()) {
                if (it.next().value < cutoff) it.remove()
            }
            while (relayDedupMap.size > 200) {
                val first = relayDedupMap.entries.firstOrNull()?.key ?: break
                relayDedupMap.remove(first)
            }
        }
    }

    private fun isRecentlyDeduped(direction: String, chatId: String, text: String): Boolean {
        val key = WebBridgeLogic.antiEchoKey(direction, chatId, text)
        val cKey = WebBridgeLogic.antiEchoCompactKey(direction, chatId, text)
        val now = System.currentTimeMillis()
        synchronized(relayDedupMap) {
            val ts = relayDedupMap[key]
            if (ts != null && (now - ts) in 0..15_000L) return true
            val cTs = relayDedupMap[cKey]
            return cTs != null && (now - cTs) in 0..15_000L
        }
    }

    private fun recordTargetEcho(target: MessengerTarget, text: String) {
        val key = "${target.name}:${WebBridgeLogic.textHash(text)}"
        val cKey = "${target.name}:c:${WebBridgeLogic.compactTextHash(text)}"
        val now = System.currentTimeMillis()
        synchronized(targetEchoMap) {
            targetEchoMap[key] = now
            targetEchoMap[cKey] = now
            val cutoff = now - WebBridgeLogic.ANTI_ECHO_TTL_MS
            val it = targetEchoMap.entries.iterator()
            while (it.hasNext()) {
                if (it.next().value < cutoff) it.remove()
            }
            while (targetEchoMap.size > 360) {
                val first = targetEchoMap.entries.firstOrNull()?.key ?: break
                targetEchoMap.remove(first)
            }
        }
    }

    private fun isTargetEcho(target: MessengerTarget, text: String): Boolean {
        val key = "${target.name}:${WebBridgeLogic.textHash(text)}"
        val cKey = "${target.name}:c:${WebBridgeLogic.compactTextHash(text)}"
        val now = System.currentTimeMillis()
        synchronized(targetEchoMap) {
            val ts = targetEchoMap[key]
            if (ts != null && (now - ts) in 0..WebBridgeLogic.ANTI_ECHO_TTL_MS) return true
            val cTs = targetEchoMap[cKey]
            return cTs != null && (now - cTs) in 0..WebBridgeLogic.ANTI_ECHO_TTL_MS
        }
    }

    private fun recordAntiEcho(direction: String, chatId: String, text: String) {
        val key = WebBridgeLogic.antiEchoKey(direction, chatId, text)
        val cKey = WebBridgeLogic.antiEchoCompactKey(direction, chatId, text)
        val now = System.currentTimeMillis()
        synchronized(antiEchoMap) {
            antiEchoMap[key] = now
            antiEchoMap[cKey] = now
            WebBridgeLogic.pruneAntiEcho(antiEchoMap, now)
        }
    }

    private fun isEcho(direction: String, chatId: String, text: String): Boolean {
        synchronized(antiEchoMap) {
            return WebBridgeLogic.isEcho(antiEchoMap, direction, chatId, text, System.currentTimeMillis())
        }
    }

    private fun pruneAntiEcho() {
        synchronized(antiEchoMap) {
            WebBridgeLogic.pruneAntiEcho(antiEchoMap, System.currentTimeMillis())
        }
    }

    private fun idsMatch(a: String, b: String): Boolean = WebBridgeLogic.idsMatch(a, b)

    private fun createOrReplace(target: MessengerTarget, loadHome: Boolean) {
        val st = _state.value
        if (target == MessengerTarget.MAX) {
            maxWebViewInstance?.let { disposeWebView(it) }
            val wv = buildSecureWebView(target, st.maxDesktopMode, st.useSoftwareLayer)
            maxWebViewInstance = wv
            lastMaxScannedUrl = ""
            _state.update {
                it.copy(
                    maxCreated = true,
                    maxAlive = true,
                    maxRecreateKey = it.maxRecreateKey + 1,
                    maxError = null,
                    maxCommitted = false,
                    maxProgress = 0,
                    maxConsoleError = null,
                    maxWsConnected = false,
                    maxWsAuthed = false
                )
            }
            if (loadHome) runCatching { wv.loadUrl(MessengerTarget.MAX.webUrl) }
        } else {
            tgWebViewInstance?.let { disposeWebView(it) }
            val wv = buildSecureWebView(target, st.tgDesktopMode, st.useSoftwareLayer)
            tgWebViewInstance = wv
            lastTgScannedUrl = ""
            _state.update {
                it.copy(
                    tgCreated = true,
                    tgAlive = true,
                    tgRecreateKey = it.tgRecreateKey + 1,
                    tgError = null,
                    tgCommitted = false,
                    tgProgress = 0,
                    tgConsoleError = null,
                    tgOpenChatId = ""
                )
            }
            if (loadHome) runCatching { wv.loadUrl(MessengerTarget.TELEGRAM.webUrl) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildSecureWebView(
        target: MessengerTarget,
        desktopMode: Boolean,
        softwareLayer: Boolean
    ): WebView {
        return WebView(activityContext).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(WEBVIEW_BG_COLOR)
            setLayerType(if (softwareLayer) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_NONE, null)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            }
            settings.apply {
                javaScriptEnabled = true
                javaScriptCanOpenWindowsAutomatically = false
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setSupportMultipleWindows(false)
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                cacheMode = WebSettings.LOAD_DEFAULT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = false
                }
                userAgentString = if (desktopMode) DESKTOP_USER_AGENT else MOBILE_USER_AGENT
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    _state.update { st ->
                        if (target == MessengerTarget.MAX) {
                            if (newProgress == 0 || newProgress == 100 || kotlin.math.abs(newProgress - st.maxProgress) >= 5) {
                                st.copy(maxProgress = newProgress, maxCommitted = st.maxCommitted || newProgress >= 95)
                            } else st
                        } else {
                            if (newProgress == 0 || newProgress == 100 || kotlin.math.abs(newProgress - st.tgProgress) >= 5) {
                                st.copy(tgProgress = newProgress, tgCommitted = st.tgCommitted || newProgress >= 95)
                            } else st
                        }
                    }
                }

                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        val msg = consoleMessage.message().orEmpty()
                        if (msg.isNotBlank() && !msg.contains("csp", ignoreCase = true)) {
                            _state.update { st ->
                                if (target == MessengerTarget.MAX && !st.maxCommitted && st.maxError == null) {
                                    st.copy(maxConsoleError = msg.take(140))
                                } else if (target == MessengerTarget.TELEGRAM && !st.tgCommitted && st.tgError == null) {
                                    st.copy(tgConsoleError = msg.take(140))
                                } else st
                            }
                        }
                    }
                    return super.onConsoleMessage(consoleMessage)
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    val scheme = uri.scheme?.lowercase().orEmpty()
                    if (scheme == "blob" || scheme == "data" || scheme == "about") return false
                    if (scheme in APP_DEEPLINK_SCHEMES) return true
                    if (scheme != "https") return true
                    return if (isAllowedSessionUrl(uri.host)) false else {
                        RelayHelper.openExternalBrowser(activityContext, uri.toString())
                        true
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (!url.isNullOrBlank()) {
                        _state.update { st ->
                            if (target == MessengerTarget.MAX) st.copy(maxCurrentUrl = url) else st.copy(tgCurrentUrl = url)
                        }
                        runCatching { view?.evaluateJavascript(SILENCE_WEB_AUDIO_JS, null) }
                        if (target == MessengerTarget.MAX && url.contains("max.ru", ignoreCase = true)) {
                            runCatching { view?.evaluateJavascript(MAX_WS_META_HOOK_JS, null) }
                        }
                    }
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    runCatching { view?.evaluateJavascript(SILENCE_WEB_AUDIO_JS, null) }
                    if (target == MessengerTarget.MAX && !url.isNullOrBlank() && url.contains("max.ru", ignoreCase = true)) {
                        runCatching { view?.evaluateJavascript(MAX_WS_META_HOOK_JS, null) }
                    }
                    _state.update { st ->
                        if (target == MessengerTarget.MAX) st.copy(maxCommitted = true) else st.copy(tgCommitted = true)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    runCatching { view?.evaluateJavascript(SILENCE_WEB_AUDIO_JS, null) }
                    _state.update { st ->
                        if (target == MessengerTarget.MAX) {
                            st.copy(maxCurrentUrl = url ?: st.maxCurrentUrl, maxCommitted = true)
                        } else {
                            st.copy(tgCurrentUrl = url ?: st.tgCurrentUrl, tgCommitted = true)
                        }
                    }
                    if (target == MessengerTarget.MAX) {
                        syncConfig(currentMappings, autoRelayEnabled)
                    }
                    CookieManager.getInstance().flush()
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank()) {
                        _state.update { st ->
                            if (target == MessengerTarget.MAX) st.copy(maxCurrentUrl = url) else st.copy(tgCurrentUrl = url)
                        }
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    if (request?.isForMainFrame == true) {
                        val status = errorResponse?.statusCode ?: 0
                        val alreadyCommitted = if (target == MessengerTarget.MAX) _state.value.maxCommitted else _state.value.tgCommitted
                        if (status >= 400 && !(alreadyCommitted && status == 404)) {
                            val err = SessionErrorState(
                                isSslError = false,
                                title = "Сервер вернул HTTP $status",
                                detail = "Адрес ${request.url} ответил кодом $status. Нажмите «Повторить» или откройте в браузере."
                            )
                            _state.update { st ->
                                if (target == MessengerTarget.MAX) st.copy(maxError = err, maxCommitted = true)
                                else st.copy(tgError = err, tgCommitted = true)
                            }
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
                        if (!WebBridgeLogic.isFatalMainFrameError(code, desc)) return
                        val err = SessionErrorState(
                            isSslError = false,
                            title = "Не удалось открыть ${request.url.host ?: "сайт"}",
                            detail = "Ошибка загрузки ($code): ${desc.ifBlank { "проверьте сеть" }}."
                        )
                        _state.update { st ->
                            if (target == MessengerTarget.MAX) st.copy(maxError = err, maxCommitted = true)
                            else st.copy(tgError = err, tgCommitted = true)
                        }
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
                    val err = SessionErrorState(
                        isSslError = true,
                        title = "Ошибка сертификата TLS",
                        detail = "$sslCode на ${error?.url ?: "сайте"}. Проверьте сертификат Минцифры."
                    )
                    _state.update { st ->
                        if (target == MessengerTarget.MAX) st.copy(maxError = err, maxCommitted = true)
                        else st.copy(tgError = err, tgCommitted = true)
                    }
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) detail?.didCrash() == true else true
                    val err = SessionErrorState(
                        isSslError = false,
                        title = if (crashed) "Процесс WebView завершился" else "WebView остановлен системой",
                        detail = "Нажмите «Повторить», чтобы пересоздать сессию."
                    )
                    _state.update { st ->
                        if (target == MessengerTarget.MAX) {
                            st.copy(maxAlive = false, maxCommitted = true, maxError = err, maxWsConnected = false)
                        } else {
                            st.copy(tgAlive = false, tgCommitted = true, tgError = err)
                        }
                    }
                    onLogSessionEvent(
                        "WEB_RENDERER_GONE",
                        target.title,
                        if (crashed) "Chromium renderer завершился, готов к пересозданию" else "Renderer остановлен системой"
                    )
                    return true
                }
            }
        }
    }

    private fun disposeWebView(wv: WebView) {
        (wv.parent as? ViewGroup)?.removeView(wv)
        runCatching { wv.webChromeClient = null }
        runCatching { wv.stopLoading() }
        runCatching { wv.onPause() }
        runCatching { wv.removeAllViews() }
        runCatching { wv.destroy() }
    }

    private suspend fun evaluateJs(webView: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            if (disposed.get()) {
                cont.resume(null)
                return@suspendCancellableCoroutine
            }
            mainHandler.post {
                if (disposed.get()) {
                    if (cont.isActive) cont.resume(null)
                    return@post
                }
                runCatching {
                    webView.evaluateJavascript(script) { value ->
                        if (cont.isActive) cont.resume(value)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    private fun decodeJsonObject(raw: String): JSONObject? = WebBridgeLogic.decodeJsonObject(raw)

    private fun decodeJsonArray(raw: String): JSONArray? = WebBridgeLogic.decodeJsonArray(raw)

    private fun scanWebSessionState(
        webView: WebView,
        target: MessengerTarget,
        isManual: Boolean,
        onNeedsHookReload: (() -> Unit)?
    ) {
        if (disposed.get() || webView.url.isNullOrBlank()) {
            if (isManual) onChatsDiscovered(target, emptyList(), true)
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
                  channels:1, groups:1, help:1, support:1, faq:1, about:1, privacy:1,
                  folders:1, folder:1, new:1, create:1, join:1, invite:1, qr:1
                };
                var BAD_TITLES = {
                  'чаты':1, 'все':1, 'все чаты':1, 'контакты':1, 'звонки':1, 'настройки':1,
                  'поиск':1, 'архив':1, 'избранное':1, 'профиль':1, 'меню':1, 'каналы':1,
                  'группы':1, 'личные':1, 'непрочитанные':1, 'новое':1, 'создать':1, 'max':1,
                  'all':1, 'chats':1, 'contacts':1, 'calls':1, 'settings':1, 'search':1, 'telegram':1
                };

                function cleanTitle(raw) {
                  if (!raw) return '';
                  var s = String(raw).replace(/\s+/g, ' ').trim();
                  s = s.replace(/\s+\d{1,2}:\d{2}(\s*[APap][Mm])?$/,'').trim();
                  s = s.replace(/\s+(?:вчера|сегодня|пн|вт|ср|чт|пт|сб|вс)$/i, '').trim();
                  if (s.length < 2 || s.length > 72) return '';
                  if (/^\d{1,2}:\d{2}$/.test(s)) return '';
                  if (/^\d+$/.test(s)) return '';
                  if (BAD_TITLES[s.toLowerCase()]) return '';
                  return s;
                }

                function guessType(id, hint) {
                  var h = String(hint || '').toLowerCase();
                  if (h === 'channel' || h === 'group' || h === 'bot_dialog') return h.toUpperCase();
                  if (h.indexOf('channel') >= 0 || h.indexOf('broadcast') >= 0 || h.indexOf('канал') >= 0) return 'CHANNEL';
                  if (h.indexOf('dialog') >= 0 || h.indexOf('private') >= 0 || h.indexOf('user') >= 0 || h.indexOf('contact') >= 0) return 'BOT_DIALOG';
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
                  if (!id || id.length < 2 || id.length > 64) return;
                  if (id === '0' || id === 'null' || id === 'undefined' || id === 'NaN') return;
                  if (BAD_IDS[id.toLowerCase()]) return;
                  if (!/^(-?\d{2,22}|@[A-Za-z0-9_]{3,}|[A-Za-z0-9_-]{6,40})$/.test(id)) return;
                  var title = cleanTitle(rawTitle);
                  if (!title || seen[id]) return;
                  var rec = { id: id, title: title, chatType: guessType(id, hint), detail: String(detail || '').slice(0, 140) };
                  seen[id] = rec;
                  out.push(rec);
                }

                var wsSawFrame = !!window.__maxWsSawFrame;
                var wsAuthed = !!window.__maxWsAuthed;

                if (platform === 'MAX' && window.__maxMetaChats) {
                  var mKeys = Object.keys(window.__maxMetaChats);
                  for (var mi = 0; mi < mKeys.length && out.length < 180; mi++) {
                    var mc = window.__maxMetaChats[mKeys[mi]];
                    if (mc && mc.id && mc.title) {
                      addChat(mc.id, mc.title, mc.chatType || 'group', mc.detail || ('https://web.max.ru/' + mc.id));
                    }
                  }
                }

                function pickTitleFromEl(el) {
                  if (!el) return '';
                  var aria = el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title') || '');
                  var aClean = cleanTitle(aria);
                  if (aClean) return aClean;

                  var tEl = el.querySelector('h1, h2, h3, h4, strong, b, .fullName, .peer-title, .user-title, [class*="title" i], [class*="name" i]');
                  if (tEl && tEl.childElementCount <= 2) {
                    var tc = tEl.textContent || '';
                    if (tc.length <= 120) {
                      var c = cleanTitle(tc);
                      if (c) return c;
                    }
                  }

                  var kids = el.querySelectorAll('span, div, p');
                  var limit = Math.min(kids.length, 8);
                  for (var k = 0; k < limit; k++) {
                    var node = kids[k];
                    if (node.childElementCount > 1) continue;
                    var cls = (typeof node.className === 'string' ? node.className : '').toLowerCase();
                    if (/badge|unread|time|date|count|avatar|initial|preview|message|subtitle|status|last|icon/.test(cls)) continue;
                    var raw = node.textContent || '';
                    if (raw.length > 100) continue;
                    var txt = cleanTitle(raw);
                    if (txt) return txt;
                  }

                  if (el.childElementCount <= 4) {
                    var own = el.textContent || '';
                    if (own.length <= 120) return cleanTitle(own.split('\n')[0]);
                  }
                  return '';
                }

                function extractIdFromHref(href) {
                  if (!href) return '';
                  var m = href.match(/#(-?\d{2,22}|@[A-Za-z0-9_]{3,})/)
                    || href.match(/\/(?:chat|chats|c|dialog|dialogs|channel|channels|group)\/(-?\d{2,22}|@[A-Za-z0-9_]{3,}|[A-Za-z0-9_-]{6,32})/i)
                    || href.match(/[?&](?:chat|chatId|chat_id|peer|peerId|id)=(-?\d{2,22}|@[A-Za-z0-9_]{3,})/i)
                    || href.match(/(?:^|max\.ru)\/(-?\d{2,22}|id\d+_bot)(?:[/?#]|$)/i)
                    || href.match(/^\/(@[A-Za-z0-9_]{3,})(?:[/?#]|$)/);
                  return m ? m[1] : '';
                }

                var hrefNow = String(location.href || '');
                var hrefLow = hrefNow.toLowerCase();
                var hasPhoneInput = !!document.querySelector('input[type="tel"], input[autocomplete="tel"]');
                var hasLoginDom = hasPhoneInput
                  || hrefLow.indexOf('/login') >= 0
                  || hrefLow.indexOf('/auth') >= 0
                  || !!document.querySelector('#auth-pages, .auth-form, .input-field-phone');

                var sampleParts = [String(document.title || '').slice(0, 120)];
                var authNodes = document.querySelectorAll('#auth-pages h1, #auth-pages h2, #auth-pages p, .auth-form h1, .auth-form h2, main h1, main h2, button');
                var authLimit = Math.min(authNodes.length, 16);
                for (var ai = 0; ai < authLimit; ai++) {
                  var an = authNodes[ai];
                  if (an.childElementCount <= 2) {
                    var at = String(an.textContent || '');
                    if (at.length <= 140) sampleParts.push(at);
                  }
                }
                var bodySample = sampleParts.join(' ').toLowerCase();
                var hasLoginCopy = (
                  bodySample.indexOf('отсканируйте qr') >= 0 ||
                  bodySample.indexOf('войти по qr') >= 0 ||
                  bodySample.indexOf('войти по номеру') >= 0 ||
                  bodySample.indexOf('введите номер телефона') >= 0 ||
                  bodySample.indexOf('log in by qr') >= 0 ||
                  bodySample.indexOf('sign in to telegram') >= 0
                );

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

                var openId = extractIdFromHref(location.pathname + location.search + location.hash);
                if (openId) {
                  var headerEl = document.querySelector('main header, [class*="chat-header" i], [class*="ChatHeader" i], [class*="topbar" i], header');
                  var openTitle = pickTitleFromEl(headerEl) || cleanTitle(String(document.title || '').replace(/^\(\d+\)\s*/, '').replace(/\s*[-|·]\s*(MAX|Telegram).*$/i, ''));
                  if (openTitle) {
                    addChat(openId, openTitle, 'chat', hrefNow.indexOf('max.ru') >= 0 ? hrefNow : '');
                  }
                }

                var dataNodes = document.querySelectorAll('[data-peer-id], [data-chat-id], [data-dialog-id], [data-cid], [data-chatid], [data-dialog], [data-peer], [data-testid*="chat" i]');
                var maxData = Math.min(dataNodes.length, 100);
                for (var i = 0; i < maxData && out.length < 180; i++) {
                  var el = dataNodes[i];
                  var id = el.getAttribute('data-peer-id')
                    || el.getAttribute('data-chat-id')
                    || el.getAttribute('data-chatid')
                    || el.getAttribute('data-dialog-id')
                    || el.getAttribute('data-dialog')
                    || el.getAttribute('data-peer')
                    || el.getAttribute('data-cid')
                    || '';
                  if (!id) {
                    var tid = el.getAttribute('data-testid') || '';
                    var tm = tid.match(/(-?\d{5,22})/);
                    if (tm) id = tm[1];
                  }
                  if (!id) continue;
                  var title = pickTitleFromEl(el);
                  var hint = (typeof el.className === 'string' ? el.className : '') + ' ' + (el.getAttribute('data-peer-type') || '') + ' ' + (el.getAttribute('data-type') || '');
                  var linkChild = el.tagName === 'A' ? el : (el.querySelector && el.querySelector('a[href]'));
                  var linkHref = linkChild ? (linkChild.getAttribute('href') || '') : '';
                  var detail = (platform === 'MAX' && linkHref.indexOf('max.ru') >= 0) ? linkHref : '';
                  addChat(id, title, hint, detail);
                }

                var linkNodes = document.querySelectorAll('a[href]');
                var maxLinks = Math.min(linkNodes.length, 120);
                for (var j = 0; j < maxLinks && out.length < 180; j++) {
                  var a = linkNodes[j];
                  var href = a.getAttribute('href') || '';
                  if (!href || href === '/' || href === '#') continue;
                  var lid = extractIdFromHref(href);
                  if (!lid) continue;
                  var lTitle = pickTitleFromEl(a);
                  var lHint = (typeof a.className === 'string' ? a.className : '') + ' ' + href;
                  var lDetail = (platform === 'MAX' && href.indexOf('max.ru') >= 0) ? href : '';
                  addChat(lid, lTitle, lHint, lDetail);
                }

                var hasWorkspaceDom = !!document.querySelector('.chatlist, #LeftColumn, aside, [class*="chatlist" i], [class*="chat-list" i], [class*="dialogs" i], [role="list"]');
                var loggedIn = !(hasLoginDom || (hasLoginCopy && out.length === 0)) && (
                  out.length > 0 ||
                  wsAuthed ||
                  hasWorkspaceDom ||
                  (platform === 'TELEGRAM' && hasTgAuthKey) ||
                  (platform === 'MAX' && (hasMaxStorageSession || (lsKeys > 1 && !hasLoginCopy)))
                );

                return JSON.stringify({
                  loggedIn: !!loggedIn,
                  wsSawFrame: wsSawFrame,
                  chats: out
                });
              } catch (e) {
                return JSON.stringify({ loggedIn: false, wsSawFrame: false, chats: [] });
              }
            })();
        """.trimIndent()

        runCatching {
            webView.evaluateJavascript(jsScript) { syncRaw ->
                if (disposed.get()) return@evaluateJavascript
                val jsonObj = syncRaw?.let(::decodeJsonObject) ?: run {
                    if (isManual) onChatsDiscovered(target, emptyList(), true)
                    return@evaluateJavascript
                }
                val loggedIn = jsonObj.optBoolean("loggedIn", false)
                val wsSawFrame = jsonObj.optBoolean("wsSawFrame", false)
                val arr = jsonObj.optJSONArray("chats") ?: JSONArray()
                onAuthDetected(target, loggedIn || arr.length() > 0)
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
                if (isManual && target == MessengerTarget.MAX && parsed.isEmpty() && loggedIn && !wsSawFrame && onNeedsHookReload != null) {
                    onNeedsHookReload()
                    return@evaluateJavascript
                }
                onChatsDiscovered(target, parsed, isManual)
            }
        }.onFailure {
            if (isManual) onChatsDiscovered(target, emptyList(), true)
        }
    }

    companion object {
        /**
         * Silences background web notification chimes and WebAudio streams so WebView
         * does not spin up failing/underrunning AudioTrack instances in the relay host.
         */
        val SILENCE_WEB_AUDIO_JS: String = """
            (function() {
              try {
                if (window.__bridgeAudioHooked) return;
                window.__bridgeAudioHooked = true;
                window.__bridgeAllowAudio = false;
                if (window.HTMLMediaElement && HTMLMediaElement.prototype.play && !HTMLMediaElement.prototype.play.__bridgeMuted) {
                  var origPlay = HTMLMediaElement.prototype.play;
                  var mutedPlay = function() {
                    try {
                      if (!window.__bridgeAllowAudio) {
                        this.muted = true;
                        this.volume = 0;
                        try { this.pause(); } catch (pe) {}
                        return Promise.resolve();
                      }
                    } catch (e) {}
                    return origPlay.apply(this, arguments);
                  };
                  mutedPlay.__bridgeMuted = true;
                  HTMLMediaElement.prototype.play = mutedPlay;
                }
                var OrigAC = window.AudioContext || window.webkitAudioContext;
                if (OrigAC && !OrigAC.__bridgeWrapped) {
                  var origResume = OrigAC.prototype.resume;
                  if (origResume) {
                    OrigAC.prototype.resume = function() {
                      if (!window.__bridgeAllowAudio) return Promise.resolve();
                      return origResume.apply(this, arguments);
                    };
                  }
                  var WrappedAC = function(opts) {
                    var ctx = opts !== undefined ? new OrigAC(opts) : new OrigAC();
                    if (!window.__bridgeAllowAudio) {
                      try { if (ctx.state === 'running' && ctx.suspend) ctx.suspend(); } catch (e) {}
                    }
                    return ctx;
                  };
                  WrappedAC.prototype = OrigAC.prototype;
                  WrappedAC.__bridgeWrapped = true;
                  if (window.AudioContext) window.AudioContext = WrappedAC;
                  if (window.webkitAudioContext) window.webkitAudioContext = WrappedAC;
                }
                var mediaNodes = document.querySelectorAll('audio, video');
                for (var i = 0; i < mediaNodes.length; i++) {
                  mediaNodes[i].muted = true;
                  mediaNodes[i].volume = 0;
                  try { mediaNodes[i].pause(); } catch (e) {}
                }
              } catch (e) {}
            })();
        """.trimIndent()

        /**
         * WebSocket hook for web.max.ru (wss://ws-api.oneme.ru/websocket, JSON ver:11).
         * - Passively captures chat/contact metadata (opcodes 19/53/48/32).
         * - Buffers real-time incoming messages (opcode 128) for watched mappings ONLY in RAM.
         * - Sends outgoing text frames (opcode 64) over window.__maxActiveWs with anti-echo cid tracking.
         * Never accesses IndexedDB, cookies, tokens, or persists message text.
         */
        val MAX_WS_META_HOOK_JS: String = """
            (function() {
              try {
                if (window.__maxWsHooked) return;
                window.__maxWsHooked = true;
                window.__maxMetaChats = window.__maxMetaChats || {};
                window.__maxContactNames = window.__maxContactNames || {};
                window.__maxContactCount = window.__maxContactCount || 0;
                window.__maxMetaCount = window.__maxMetaCount || 0;
                window.__maxWsSawFrame = false;
                window.__maxWsSawMessage = false;
                window.__maxWsAuthed = false;
                window.__maxActiveWs = null;
                window.__maxSockets = window.__maxSockets || [];
                window.__maxSelfId = null;
                window.__maxSeq = 1;
                window.__maxVer = 11;
                window.__maxAutoBridgeEnabled = true;
                window.__maxWatchedChatIds = window.__maxWatchedChatIds || {};
                window.__maxHistoryWatchIds = window.__maxHistoryWatchIds || {};
                window.__maxHistoryByChat = window.__maxHistoryByChat || {};
                window.__maxHistoryChatOrder = window.__maxHistoryChatOrder || [];
                window.__maxIncomingQueue = window.__maxIncomingQueue || [];
                window.__maxSeenMsgIds = window.__maxSeenMsgIds || {};
                window.__maxSeenMsgOrder = window.__maxSeenMsgOrder || [];
                window.__maxSeenCids = window.__maxSeenCids || {};
                window.__maxSeenCidOrder = window.__maxSeenCidOrder || [];
                window.__maxSentCids = window.__maxSentCids || {};
                window.__maxSentCidOrder = window.__maxSentCidOrder || [];
                window.__maxSeqChatMap = window.__maxSeqChatMap || {};
                window.__maxBridgeSentTexts = window.__maxBridgeSentTexts || {};

                function normBridgeText(s) {
                  return String(s || '').replace(/[\u200B-\u200D\uFEFF]/g, '').replace(/[\s\u00A0]+/g, ' ').trim().toLowerCase();
                }
                function normBridgeCompact(s) {
                  return normBridgeText(s).replace(/[\s\p{P}\p{S}]/gu, '');
                }
                window.__maxBridgeMarkSent = function(s) {
                  try {
                    var n = normBridgeText(s);
                    var c = normBridgeCompact(s);
                    var key = n || c;
                    if (key) window.__maxBridgeSentTexts[key] = { n: n, c: c, ts: Date.now() };
                  } catch (e) {}
                };
                window.__maxBridgeIsSent = function(s) {
                  try {
                    var now = Date.now();
                    var n = normBridgeText(s);
                    var c = normBridgeCompact(s);
                    for (var k in window.__maxBridgeSentTexts) {
                      var entry = window.__maxBridgeSentTexts[k];
                      if (!entry || now - entry.ts > 25000) { delete window.__maxBridgeSentTexts[k]; continue; }
                      if ((n && entry.n === n) || (c && entry.c === c)) return true;
                      if (entry.n && entry.n.length >= 2 && n && (n.endsWith(' ' + entry.n) || n.startsWith(entry.n + ' '))) return true;
                      if (entry.n && entry.n.length >= 4 && n && (n.endsWith(entry.n) || n.indexOf(entry.n) >= 0)) return true;
                      if (entry.c && entry.c.length >= 4 && c && (c.endsWith(entry.c) || c.indexOf(entry.c) >= 0)) return true;
                    }
                  } catch (e) {}
                  return false;
                };

                function getActiveWs() {
                  if (window.__maxActiveWs && window.__maxActiveWs.readyState === 1) return window.__maxActiveWs;
                  if (window.__maxSockets) {
                    for (var i = window.__maxSockets.length - 1; i >= 0; i--) {
                      var s = window.__maxSockets[i];
                      if (s && s.readyState === 1) {
                        window.__maxActiveWs = s;
                        return s;
                      }
                    }
                  }
                  return null;
                }

                window.__maxBridgeDiag = function() {
                  var ws = getActiveWs();
                  return {
                    hooked: !!window.__maxWsHooked,
                    open: !!(ws && ws.readyState === 1),
                    authed: !!window.__maxWsAuthed,
                    sawFrame: !!window.__maxWsSawFrame,
                    sawMessage: !!window.__maxWsSawMessage,
                    queueLen: window.__maxIncomingQueue ? window.__maxIncomingQueue.length : 0,
                    historyChats: window.__maxHistoryByChat ? Object.keys(window.__maxHistoryByChat).length : 0
                  };
                };

                var OrigWS = window.WebSocket;
                if (!OrigWS) return;

                function recordSentCid(cid) {
                  var k = String(cid);
                  window.__maxSentCids[k] = 1;
                  window.__maxSentCidOrder.push(k);
                  while (window.__maxSentCidOrder.length > 80) {
                    delete window.__maxSentCids[window.__maxSentCidOrder.shift()];
                  }
                }

                window.__maxSendText = function(chatIdStr, text, cid) {
                  try {
                    var ws = getActiveWs();
                    if (!ws || ws.readyState !== 1) return { ok: false, reason: 'NO_SOCKET' };
                    var cleanStr = String(chatIdStr || '').trim().replace(/^#/, '');
                    var numChatId = Number(cleanStr);
                    var targetChatId = isFinite(numChatId) ? Math.floor(numChatId) : cleanStr;

                    window.__maxSeq = (window.__maxSeq || 0) + 1;
                    var seq = window.__maxSeq;
                    var finalCid = Number(cid) || Date.now();
                    recordSentCid(finalCid);
                    var ver = window.__maxVer || 11;
                    var frame = JSON.stringify({
                      ver: ver,
                      cmd: 0,
                      seq: seq,
                      opcode: 64,
                      payload: {
                        chatId: targetChatId,
                        message: {
                          text: String(text || ''),
                          cid: finalCid,
                          elements: [],
                          attaches: []
                        },
                        notify: true
                      }
                    });
                    ws.send(frame);
                    return { ok: true, seq: seq };
                  } catch (e) {
                    return { ok: false, reason: String(e || 'SEND_ERR') };
                  }
                };

                function safeName(c) {
                  if (!c) return '';
                  if (c.names && c.names.length > 0) {
                    var n = c.names[0];
                    if (n) {
                      var full = ((n.firstName || '') + ' ' + (n.lastName || '')).replace(/\s+/g, ' ').trim();
                      if (full) return full.slice(0, 72);
                      if (n.name) return String(n.name).replace(/\s+/g, ' ').trim().slice(0, 72);
                    }
                  }
                  if (c.name) return String(c.name).replace(/\s+/g, ' ').trim().slice(0, 72);
                  return '';
                }

                function recordContact(c) {
                  if (!c || c.id === undefined || c.id === null) return;
                  var nm = safeName(c);
                  if (!nm) return;
                  var cid = String(c.id);
                  var existed = !!window.__maxContactNames[cid];
                  if (!existed && window.__maxContactCount >= 400) return;
                  window.__maxContactNames[cid] = nm;
                  if (!existed) window.__maxContactCount++;
                }

                function mapMaxType(rawType, id) {
                  var t = String(rawType || '').toUpperCase();
                  if (t === 'CHANNEL' || t === 'BROADCAST') return 'CHANNEL';
                  if (t === 'DIALOG' || t === 'PRIVATE') return 'BOT_DIALOG';
                  if (t === 'CHAT' || t === 'GROUP' || t === 'SUPERGROUP') return 'GROUP';
                  return (String(id).charAt(0) === '-') ? 'GROUP' : 'BOT_DIALOG';
                }

                function recordChat(ch, selfId) {
                  if (!ch || ch.id === undefined || ch.id === null) return;
                  var id = String(ch.id).trim();
                  if (!id || id === '0' || id === 'null' || id === 'undefined') return;
                  var title = String(ch.title || ch.name || '').replace(/\s+/g, ' ').trim().slice(0, 72);
                  if (!title && ch.participants && typeof ch.participants === 'object') {
                    var pids = Object.keys(ch.participants);
                    for (var p = 0; p < pids.length && p < 6; p++) {
                      var pid = String(pids[p]);
                      if (selfId && pid === String(selfId)) continue;
                      if (window.__maxContactNames[pid]) {
                        title = window.__maxContactNames[pid];
                        break;
                      }
                    }
                  }
                  if (!title && ch.owner !== undefined && ch.owner !== null) {
                    var own = String(ch.owner);
                    if (window.__maxContactNames[own]) title = window.__maxContactNames[own];
                  }
                  if (!title) return;
                  var detail = '';
                  if (typeof ch.link === 'string' && (ch.link.indexOf('https://max.ru/') === 0 || ch.link.indexOf('https://web.max.ru/') === 0)) {
                    detail = ch.link.slice(0, 140);
                  } else {
                    detail = 'https://web.max.ru/' + id;
                  }
                  var existed = !!window.__maxMetaChats[id];
                  if (!existed && window.__maxMetaCount >= 200) return;
                  window.__maxMetaChats[id] = {
                    id: id,
                    title: title,
                    chatType: mapMaxType(ch.type, id),
                    detail: detail
                  };
                  if (!existed) window.__maxMetaCount++;
                }

                function bufferHistoryMsg(chatId, m) {
                  if (!chatId || !m || typeof m !== 'object') return;
                  var txt = (typeof m.text === 'string') ? m.text.trim() : '';
                  if (!txt || txt.length > 4096) return;
                  var mid = (m.id !== undefined && m.id !== null) ? String(m.id) : String(m.cid || '');
                  var arr = window.__maxHistoryByChat[chatId];
                  if (!arr) {
                    arr = [];
                    window.__maxHistoryByChat[chatId] = arr;
                    window.__maxHistoryChatOrder.push(chatId);
                    while (window.__maxHistoryChatOrder.length > 10) {
                      delete window.__maxHistoryByChat[window.__maxHistoryChatOrder.shift()];
                    }
                  }
                  if (mid) {
                    for (var hi = 0; hi < arr.length; hi++) {
                      if (arr[hi].id === mid) return;
                    }
                  }
                  arr.push({ id: mid, time: Number(m.time) || 0, text: txt });
                  arr.sort(function(a, b) { return a.time - b.time; });
                  while (arr.length > 100) arr.shift();
                }

                function inspectIncoming(data) {
                  if (typeof data !== 'string' || data.length === 0 || data.length > 1500000) return;
                  var hasHistory = (data.indexOf('"opcode":49') >= 0 || data.indexOf('"opcode": 49') >= 0);
                  var hasNotif = (data.indexOf('"opcode":128') >= 0 || data.indexOf('"opcode": 128') >= 0);
                  var hasSendAck = (data.indexOf('"opcode":64') >= 0 || data.indexOf('"opcode": 64') >= 0);
                  var hasMeta = hasHistory || hasNotif || hasSendAck
                    || data.indexOf('"chats"') >= 0
                    || data.indexOf('"chat"') >= 0
                    || data.indexOf('"contacts"') >= 0
                    || data.indexOf('"message"') >= 0
                    || data.indexOf('"opcode":19') >= 0
                    || data.indexOf('"opcode": 19') >= 0;
                  if (!hasMeta) return;
                  var msg = null;
                  try { msg = JSON.parse(data); } catch (e) { return; }
                  if (!msg || typeof msg !== 'object') return;
                  if (msg.cmd !== 1 && msg.cmd !== 0) return;
                  window.__maxWsSawFrame = true;
                  var op = msg.opcode;
                  var p = msg.payload;
                  if (!p || typeof p !== 'object' || p.error) return;

                  if (op === 49 && Array.isArray(p.messages)) {
                    var pmChatId = p.chatId !== undefined ? String(p.chatId).trim() : '';
                    if (!pmChatId) {
                      var pathM = String(location.pathname || '').match(/\/(-?\d{2,22})/);
                      if (pathM) pmChatId = pathM[1];
                    }
                    if (pmChatId) {
                      var mLen = Math.min(p.messages.length, 100);
                      for (var mi = 0; mi < mLen; mi++) {
                        bufferHistoryMsg(pmChatId, p.messages[mi]);
                      }
                    }
                    return;
                  }

                  if ((op === 128 && msg.cmd === 0) || (op === 64 && msg.cmd === 1)) {
                    window.__maxWsSawMessage = true;
                    var msgList = [];
                    if (p.message && typeof p.message === 'object') msgList.push(p.message);
                    if (Array.isArray(p.messages)) {
                      for (var pmIdx = 0; pmIdx < p.messages.length && pmIdx < 20; pmIdx++) {
                        if (p.messages[pmIdx] && typeof p.messages[pmIdx] === 'object') msgList.push(p.messages[pmIdx]);
                      }
                    }
                    var baseChatId = '';
                    if (p.chatId !== undefined && p.chatId !== null) baseChatId = String(p.chatId).trim();
                    else if (p.chat && p.chat.id !== undefined && p.chat.id !== null) baseChatId = String(p.chat.id).trim();
                    else if (msg.seq !== undefined && window.__maxSeqChatMap && window.__maxSeqChatMap[msg.seq]) {
                      baseChatId = window.__maxSeqChatMap[msg.seq];
                      delete window.__maxSeqChatMap[msg.seq];
                    }
                    if (!baseChatId && op === 64) {
                      var urlMatch = String(location.pathname || '').match(/\/(?:chat\/)?(-?\d{2,22})/);
                      if (urlMatch) baseChatId = urlMatch[1];
                    }
                    for (var ml = 0; ml < msgList.length; ml++) {
                      var m = msgList[ml];
                      var chatId = baseChatId;
                      if (!chatId && m.chatId !== undefined && m.chatId !== null) chatId = String(m.chatId).trim();
                      if (!chatId) continue;
                      bufferHistoryMsg(chatId, m);
                      var cleanCid = chatId.replace(/^[#@/-]+/, '');
                      var cleanNo100 = cleanCid.replace(/^100/, '');
                      var isWatched = !!(
                        window.__maxWatchedChatIds && (
                          window.__maxWatchedChatIds[chatId] ||
                          window.__maxWatchedChatIds[cleanCid] ||
                          window.__maxWatchedChatIds['-' + cleanCid] ||
                          window.__maxWatchedChatIds[cleanNo100] ||
                          window.__maxWatchedChatIds['-' + cleanNo100]
                        )
                      );
                      if (window.__maxAutoBridgeEnabled && isWatched) {
                        var mcid = (m.cid !== undefined && m.cid !== null) ? String(m.cid) : '';
                        if (mcid && window.__maxSentCids[mcid]) continue;
                        if (mcid && window.__maxSeenCids[mcid]) continue;
                        var mid = (m.id !== undefined && m.id !== null) ? String(m.id) : mcid;
                        var txt = (typeof m.text === 'string') ? m.text.trim() : '';
                        if (!txt && typeof m.caption === 'string') txt = m.caption.trim();
                        if (!txt || txt.length > 4096) continue;
                        if (window.__maxBridgeIsSent(txt)) {
                          if (mcid) recordSentCid(mcid);
                          continue;
                        }
                        var seenKey = chatId + ':' + mid;
                        if (mid && window.__maxSeenMsgIds[seenKey]) continue;
                        if (mid) {
                          window.__maxSeenMsgIds[seenKey] = 1;
                          window.__maxSeenMsgOrder.push(seenKey);
                          while (window.__maxSeenMsgOrder.length > 150) {
                            delete window.__maxSeenMsgIds[window.__maxSeenMsgOrder.shift()];
                          }
                        }
                        if (mcid) {
                          window.__maxSeenCids[mcid] = 1;
                          window.__maxSeenCidOrder.push(mcid);
                          while (window.__maxSeenCidOrder.length > 150) {
                            delete window.__maxSeenCids[window.__maxSeenCidOrder.shift()];
                          }
                        }
                        window.__maxIncomingQueue.push({
                          chatId: chatId,
                          msgId: mid,
                          text: txt,
                          cid: mcid
                        });
                        while (window.__maxIncomingQueue.length > 40) {
                          window.__maxIncomingQueue.shift();
                        }
                      }
                    }
                    return;
                  }

                  if (op === 19 || op === 53 || op === 48 || op === 32 || Array.isArray(p.chats)) {
                    if (op === 19 || Array.isArray(p.chats)) {
                      window.__maxWsAuthed = true;
                    }
                    if (Array.isArray(p.contacts)) {
                      var cl = Math.min(p.contacts.length, 300);
                      for (var ci = 0; ci < cl; ci++) recordContact(p.contacts[ci]);
                    }
                    var selfId = (p.profile && p.profile.contact && p.profile.contact.id !== undefined)
                      ? p.profile.contact.id
                      : ((p.profile && p.profile.id !== undefined) ? p.profile.id : null);
                    if (selfId !== null) window.__maxSelfId = String(selfId);
                    if (Array.isArray(p.chats)) {
                      var len = Math.min(p.chats.length, 200);
                      for (var i = 0; i < len; i++) recordChat(p.chats[i], selfId);
                    }
                    if (p.chat && typeof p.chat === 'object' && p.chat.id !== undefined) {
                      recordChat(p.chat, selfId);
                    }
                  }
                }

                function bindSocket(ws, urlHint) {
                  if (!ws) return;
                  if (!window.__maxSockets) window.__maxSockets = [];
                  if (window.__maxSockets.indexOf(ws) < 0) {
                    window.__maxSockets.push(ws);
                  }
                  if (ws.__maxBridgeBound) return;
                  var u = String(urlHint || ws.url || '').toLowerCase();
                  if (u && u.indexOf('oneme.ru') < 0 && u.indexOf('max.ru') < 0) return;
                  ws.__maxBridgeBound = true;
                  if (ws.readyState === 1) {
                    window.__maxActiveWs = ws;
                  }
                  ws.addEventListener('open', function() {
                    window.__maxActiveWs = ws;
                  });
                  ws.addEventListener('message', function(ev) {
                    try { inspectIncoming(ev && ev.data); } catch (e) {}
                  });
                }

                // Patch WebSocket.prototype.send so even sockets opened BEFORE this hook are captured
                var origProtoSend = OrigWS.prototype.send;
                if (origProtoSend && !origProtoSend.__maxPatched) {
                  var patchedSend = function(data) {
                    try {
                      bindSocket(this, this.url);
                      window.__maxActiveWs = this;
                      if (typeof data === 'string' && data.length < 8192) {
                        var vm = data.match(/"ver"\s*:\s*(\d+)/);
                        if (vm) window.__maxVer = parseInt(vm[1], 10);
                        var sm = data.match(/"seq"\s*:\s*(\d+)/);
                        if (sm) {
                          var nseq = parseInt(sm[1], 10);
                          if (nseq > (window.__maxSeq || 0)) window.__maxSeq = nseq;
                          if (data.indexOf('"opcode":64') >= 0 || data.indexOf('"opcode": 64') >= 0) {
                            try {
                              var outObj = JSON.parse(data);
                              if (outObj && outObj.opcode === 64 && outObj.payload) {
                                if (outObj.payload.chatId !== undefined && outObj.payload.chatId !== null) {
                                  window.__maxSeqChatMap[nseq] = String(outObj.payload.chatId);
                                }
                                var outMsg = outObj.payload.message;
                                if (outMsg && outMsg.cid !== undefined && outMsg.cid !== null) {
                                  var outText = String(outMsg.text || outMsg.caption || '');
                                  if (window.__maxBridgeIsSent(outText)) {
                                    recordSentCid(outMsg.cid);
                                  }
                                }
                              }
                            } catch (pe) {
                              var cm = data.match(/"chatId"\s*:\s*"?(-?\d+)"?/);
                              if (cm) window.__maxSeqChatMap[nseq] = cm[1];
                            }
                          }
                        }
                      }
                    } catch (e) {}
                    return origProtoSend.apply(this, arguments);
                  };
                  patchedSend.__maxPatched = true;
                  OrigWS.prototype.send = patchedSend;
                }

                function WrappedWebSocket(url, protocols) {
                  var ws = protocols !== undefined ? new OrigWS(url, protocols) : new OrigWS(url);
                  try { bindSocket(ws, url); } catch (e) {}
                  return ws;
                }
                WrappedWebSocket.prototype = OrigWS.prototype;
                WrappedWebSocket.CONNECTING = OrigWS.CONNECTING;
                WrappedWebSocket.OPEN = OrigWS.OPEN;
                WrappedWebSocket.CLOSING = OrigWS.CLOSING;
                WrappedWebSocket.CLOSED = OrigWS.CLOSED;
                window.WebSocket = WrappedWebSocket;
              } catch (e) {}
            })();
        """.trimIndent()
    }
}
