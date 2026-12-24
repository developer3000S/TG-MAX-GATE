package com.example.domain

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

enum class MessengerTarget(
    val title: String,
    val webUrl: String,
    val packageCandidates: List<String>
) {
    MAX(
        title = "MAX",
        webUrl = "https://web.max.ru/",
        packageCandidates = listOf("ru.oneme.app")
    ),
    TELEGRAM(
        title = "Telegram",
        webUrl = "https://web.telegram.org/a/",
        packageCandidates = listOf("org.telegram.messenger", "org.thunderdog.challegram")
    )
}

object RelayHelper {

    fun isAppInstalled(context: Context, target: MessengerTarget): Boolean {
        return findInstalledPackage(context, target) != null
    }

    fun findInstalledPackage(context: Context, target: MessengerTarget): String? {
        val pm = context.packageManager
        return target.packageCandidates.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
    }

    /**
     * Zero-permission targeted share Intent to MAX (ru.oneme.app) or Telegram
     * (org.telegram.messenger / Telegram X), falling back to the system share sheet.
     */
    fun shareTextToTarget(context: Context, text: String, target: MessengerTarget): Boolean {
        val installedPkg = findInstalledPackage(context, target)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (installedPkg != null) {
                setPackage(installedPkg)
            }
        }
        return runCatching {
            if (installedPkg != null) {
                context.startActivity(sendIntent)
            } else {
                val chooser = Intent.createChooser(sendIntent, "Отправить в ${target.title}").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
            true
        }.getOrElse {
            runCatching {
                val fallback = Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    },
                    "Отправить в ${target.title}"
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            }.getOrDefault(false)
        }
    }

    fun openExternalBrowser(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun openMessengerApp(context: Context, target: MessengerTarget): Boolean {
        val pkg = findInstalledPackage(context, target) ?: return false
        val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    fun readClipboardText(context: Context): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /**
     * Builds a direct URL to open a specific chat inside web.telegram.org or web.max.ru.
     * Falls back to the messenger home URL when chatId is blank.
     */
    fun buildWebChatUrl(target: MessengerTarget, chatId: String?, detailHint: String? = null): String {
        val cleanId = chatId?.trim().orEmpty()
        if (cleanId.isEmpty()) return target.webUrl
        return when (target) {
            MessengerTarget.TELEGRAM -> {
                "https://web.telegram.org/a/#$cleanId"
            }
            MessengerTarget.MAX -> {
                val hint = detailHint?.trim().orEmpty()
                when {
                    hint.startsWith("https://") && hint.contains("max.ru") -> hint
                    cleanId.startsWith("https://") && cleanId.contains("max.ru") -> cleanId
                    else -> "https://web.max.ru/chat/$cleanId"
                }
            }
        }
    }
}
