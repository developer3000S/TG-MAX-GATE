package com.example

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import com.example.ui.GatewayApp
import com.example.ui.GatewayViewModel
import com.example.ui.bridge.WebBridgeManager
import com.example.ui.theme.MaxTgGatewayTheme

class MainActivity : ComponentActivity() {
    private val viewModel: GatewayViewModel by viewModels()
    private val incomingSharedText = mutableStateOf<String?>(null)

    private val bridgeManager: WebBridgeManager by lazy {
        WebBridgeManager(
            activityContext = this,
            onLogSessionEvent = { action, target, detail ->
                viewModel.logSessionEvent(action, target, detail)
            },
            onLogAutoRelay = { title, dir, chars, ok, detail, srcChatId, srcMsgId ->
                viewModel.logAutoRelay(title, dir, chars, ok, detail, srcChatId, srcMsgId)
            },
            onAuthDetected = { target, loggedIn ->
                viewModel.onSessionAuthDetected(target, loggedIn)
            },
            onChatsDiscovered = { target, chats, manual ->
                viewModel.mergeWebSessionChats(target, chats, manual)
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            val appWebviewDir = java.io.File(applicationInfo.dataDir, "app_webview")
            val seedFile = java.io.File(appWebviewDir, "variations_seed")
            if (seedFile.exists() && seedFile.length() == 0L) {
                seedFile.delete()
            }
            val seedNewFile = java.io.File(appWebviewDir, "variations_seed_new")
            if (seedNewFile.exists() && seedNewFile.length() == 0L) {
                seedNewFile.delete()
            }
            val httpCacheDir = java.io.File(cacheDir, "WebView/Default/HTTP Cache")
            val cacheDirs = listOf(
                java.io.File(httpCacheDir, "Cache_Data"),
                java.io.File(httpCacheDir, "Code Cache/js"),
                java.io.File(httpCacheDir, "Code Cache/wasm")
            )
            for (dir in cacheDirs) {
                var cur: java.io.File? = dir
                while (cur != null && cur != cacheDir.parentFile) {
                    if (cur.exists() && !cur.isDirectory) {
                        cur.delete()
                    }
                    cur = cur.parentFile
                }
                if (!dir.exists()) {
                    dir.mkdirs()
                }
                if (dir.isDirectory && (!dir.canWrite() || !dir.canRead())) {
                    dir.setReadable(true, true)
                    dir.setWritable(true, true)
                    dir.setExecutable(true, true)
                }
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleShareIntent(intent)
        setContent {
            MaxTgGatewayTheme {
                GatewayApp(
                    bridgeManager = bridgeManager,
                    incomingSharedText = incomingSharedText.value,
                    onConsumeSharedText = { incomingSharedText.value = null },
                    onKeepScreenOnChanged = { keepOn ->
                        if (keepOn) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                    },
                    viewModel = viewModel
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onDestroy() {
        bridgeManager.disposeAll()
        super.onDestroy()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!shared.isNullOrBlank()) {
                incomingSharedText.value = shared
            }
        }
    }
}
