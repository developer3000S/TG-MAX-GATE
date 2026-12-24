package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.AuditLogEntity
import com.example.data.prefs.GatewaySettings
import com.example.ui.components.BadgeTone
import com.example.ui.components.GlassCard
import com.example.ui.components.InfoBanner
import com.example.ui.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AuditSettingsScreen(
    auditLogs: List<AuditLogEntity>,
    dlqEntries: List<com.example.data.local.DlqEntryEntity>,
    egressRules: List<com.example.data.local.EgressRuleEntity>,
    egressTestOutcome: com.example.data.EgressTestOutcome?,
    fallbackPolicies: List<com.example.data.local.FallbackPolicyEntity>,
    checklistItems: List<com.example.data.local.ChecklistItemEntity>,
    settings: GatewaySettings,
    initialTab: Int,
    onSaveSettings: (GatewaySettings) -> Unit,
    onRunWatchdog: () -> Unit,
    onRunPurge: () -> Unit,
    onTestHost: (String) -> Unit,
    onAddRule: (String, String, String, String) -> Unit,
    onToggleRule: (com.example.data.local.EgressRuleEntity) -> Unit,
    onDeleteRule: (com.example.data.local.EgressRuleEntity) -> Unit,
    onCycleFallback: (com.example.data.local.FallbackPolicyEntity) -> Unit,
    onToggleChecklist: (com.example.data.local.ChecklistItemEntity) -> Unit,
    onRetryDlq: (com.example.data.local.DlqEntryEntity) -> Unit,
    onResolveDlq: (com.example.data.local.DlqEntryEntity) -> Unit,
    onDeleteDlq: (com.example.data.local.DlqEntryEntity) -> Unit,
    onRecordDlqTest: (String, String, String, Int, String) -> Unit,
    onBuildExport: () -> String,
    modifier: Modifier = Modifier
) {
    var tabIndex by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val tabs = listOf("Параметры", "Защита", "Журнал", "DLQ")

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("audit_settings_screen")
    ) {
        PrimaryTabRow(
            selectedTabIndex = tabIndex,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    modifier = Modifier.height(48.dp),
                    text = { Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                )
            }
        }

        when (tabIndex) {
            0 -> SettingsTab(
                settings = settings,
                onSave = onSaveSettings,
                onTestConnection = onRunWatchdog,
                onRunPurge = onRunPurge
            )
            1 -> SecurityScreen(
                egressRules = egressRules,
                egressTestOutcome = egressTestOutcome,
                fallbackPolicies = fallbackPolicies,
                checklistItems = checklistItems,
                onTestHost = onTestHost,
                onAddRule = onAddRule,
                onToggleRule = onToggleRule,
                onDeleteRule = onDeleteRule,
                onCycleFallback = onCycleFallback,
                onToggleChecklist = onToggleChecklist
            )
            2 -> AuditLogTab(
                logs = auditLogs,
                onBuildExport = onBuildExport
            )
            else -> DlqScreen(
                entries = dlqEntries,
                onRetry = onRetryDlq,
                onResolve = onResolveDlq,
                onDelete = onDeleteDlq,
                onPurge = onRunPurge,
                onRecordTestCase = onRecordDlqTest
            )
        }
    }
}

@Composable
private fun AuditLogTab(
    logs: List<AuditLogEntity>,
    onBuildExport: () -> String
) {
    val context = LocalContext.current
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                InfoBanner(
                    icon = Icons.Outlined.History,
                    title = "admin_audit_log · хранение 1 год",
                    body = "Событий: ${logs.size}. Тела переписки не пишутся.",
                    tone = BadgeTone.INFO,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        val export = onBuildExport()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "TG-MAX Шлюз — Журнал аудита")
                            putExtra(Intent.EXTRA_TEXT, export)
                        }
                        context.startActivity(Intent.createChooser(intent, "Экспорт аудита"))
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("export_audit_button")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = "Экспортировать аудит", modifier = Modifier.size(18.dp))
                }
            }
        }

        items(logs, key = { it.id }) { log ->
            val tone = when (log.severity) {
                "SECURITY" -> BadgeTone.ERROR
                "WARN" -> BadgeTone.WARNING
                else -> BadgeTone.PRIMARY
            }
            GlassCard {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = log.action, tone = tone)
                        Text(
                            text = fmt.format(Date(log.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = log.target,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = log.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: GatewaySettings,
    onSave: (GatewaySettings) -> Unit,
    onTestConnection: () -> Unit,
    onRunPurge: () -> Unit
) {
    var mode by remember { mutableStateOf(settings.connectionMode) }
    var vpsUrl by remember { mutableStateOf(settings.vpsBaseUrl) }
    var vpsToken by remember { mutableStateOf(settings.vpsAdminToken) }
    var maxToken by remember { mutableStateOf(settings.maxBotToken) }
    var maxWebhookUrl by remember { mutableStateOf(settings.maxWebhookUrl) }
    var maxWebhookSecret by remember { mutableStateOf(settings.maxWebhookSecret) }
    var tgToken by remember { mutableStateOf(settings.tgBotToken) }
    var tgWebhookSecret by remember { mutableStateOf(settings.tgWebhookSecret) }
    var rps by remember { mutableFloatStateOf(settings.maxRpsLimit.toFloat()) }
    var tmpfsGb by remember { mutableFloatStateOf((settings.tmpfsQuotaMb / 1024f).coerceIn(1f, 4f)) }
    var ttlDays by remember { mutableFloatStateOf(settings.metadataTtlDays.toFloat()) }
    var maxRetries by remember { mutableFloatStateOf(settings.maxRetryAttempts.toFloat()) }
    var egressDeny by remember { mutableStateOf(settings.egressDenyByDefault) }

    LaunchedEffect(settings) {
        mode = settings.connectionMode
        vpsUrl = settings.vpsBaseUrl
        vpsToken = settings.vpsAdminToken
        maxToken = settings.maxBotToken
        maxWebhookUrl = settings.maxWebhookUrl
        maxWebhookSecret = settings.maxWebhookSecret
        tgToken = settings.tgBotToken
        tgWebhookSecret = settings.tgWebhookSecret
        rps = settings.maxRpsLimit.toFloat()
        tmpfsGb = (settings.tmpfsQuotaMb / 1024f).coerceIn(1f, 4f)
        ttlDays = settings.metadataTtlDays.toFloat()
        maxRetries = settings.maxRetryAttempts.toFloat()
        egressDeny = settings.egressDenyByDefault
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.VpnLock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Режим подключения", style = MaterialTheme.typography.titleSmall)
                    }
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = mode == "USER_WEB",
                                onClick = { mode = "USER_WEB" },
                                label = { Text("Веб-вход (без бота)") },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = mode == "BOT_DIRECT",
                                onClick = { mode = "BOT_DIRECT" },
                                label = { Text("Bot API") },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = mode == "VPS_ADMIN",
                                onClick = { mode = "VPS_ADMIN" },
                                label = { Text("VPS WireGuard") },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                    }
                    if (mode == "USER_WEB") {
                        InfoBanner(
                            icon = Icons.Outlined.VerifiedUser,
                            title = "Активен режим обычной авторизации",
                            body = "Вход в MAX (web.max.ru) и Telegram (web.telegram.org) выполняется по номеру телефона или QR-коду во вкладке «Сессии». Токены ботов ниже не обязательны.",
                            tone = BadgeTone.SUCCESS
                        )
                    }
                    if (mode == "VPS_ADMIN") {
                        OutlinedTextField(
                            value = vpsUrl,
                            onValueChange = { vpsUrl = it },
                            label = { Text("Адрес админки VPS") },
                            placeholder = { Text("https://10.8.0.1:8081") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = vpsToken,
                            onValueChange = { vpsToken = it },
                            label = { Text("Admin Bearer / JWT токен") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (mode == "USER_WEB") "Токены Bot API (опционально)" else "Учётные данные Bot API (локально)",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    OutlinedTextField(
                        value = maxToken,
                        onValueChange = { maxToken = it },
                        label = { Text("MAX Bot Token (Authorization header)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_max_token_input")
                    )
                    OutlinedTextField(
                        value = maxWebhookUrl,
                        onValueChange = { maxWebhookUrl = it },
                        label = { Text("MAX Webhook URL (HTTPS:443)") },
                        placeholder = { Text("https://gw.example.ru/webhooks/max") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = maxWebhookSecret,
                        onValueChange = { maxWebhookSecret = it },
                        label = { Text("X-Max-Bot-Api-Secret") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tgToken,
                        onValueChange = { tgToken = it },
                        label = { Text("Telegram Bot Token (@BotFather)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_tg_token_input")
                    )
                    OutlinedTextField(
                        value = tgWebhookSecret,
                        onValueChange = { tgWebhookSecret = it },
                        label = { Text("X-Telegram-Bot-Api-Secret-Token") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Лимиты и Zero-History TTL", style = MaterialTheme.typography.titleSmall)
                    }

                    Text("Лимит исходящих в MAX: ${rps.toInt()} rps (потолок 30)", style = MaterialTheme.typography.bodySmall)
                    Slider(value = rps, onValueChange = { rps = it }, valueRange = 5f..30f, steps = 24)

                    Text("Квота tmpfs для медиа: ${tmpfsGb.toInt()} ГБ", style = MaterialTheme.typography.bodySmall)
                    Slider(value = tmpfsGb, onValueChange = { tmpfsGb = it }, valueRange = 1f..4f, steps = 2)

                    Text("TTL метаданных: ${ttlDays.toInt()} дн.", style = MaterialTheme.typography.bodySmall)
                    Slider(value = ttlDays, onValueChange = { ttlDays = it }, valueRange = 7f..90f)

                    Text("Макс. попыток ретраев: ${maxRetries.toInt()}", style = MaterialTheme.typography.bodySmall)
                    Slider(value = maxRetries, onValueChange = { maxRetries = it }, valueRange = 3f..15f, steps = 11)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Egress deny-by-default",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = egressDeny, onCheckedChange = { egressDeny = it })
                    }
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onSave(
                            GatewaySettings(
                                connectionMode = mode,
                                vpsBaseUrl = vpsUrl.trim(),
                                vpsAdminToken = vpsToken.trim(),
                                maxBotToken = maxToken.trim(),
                                maxWebhookUrl = maxWebhookUrl.trim(),
                                maxWebhookSecret = maxWebhookSecret.trim(),
                                tgBotToken = tgToken.trim(),
                                tgWebhookSecret = tgWebhookSecret.trim(),
                                maxRpsLimit = rps.toInt(),
                                tmpfsQuotaMb = tmpfsGb.toInt() * 1024,
                                metadataTtlDays = ttlDays.toInt(),
                                maxRetryAttempts = maxRetries.toInt(),
                                egressDenyByDefault = egressDeny
                            )
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_settings_button")
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Сохранить")
                }
                OutlinedButton(
                    onClick = {
                        onSave(
                            GatewaySettings(
                                connectionMode = mode,
                                vpsBaseUrl = vpsUrl.trim(),
                                vpsAdminToken = vpsToken.trim(),
                                maxBotToken = maxToken.trim(),
                                maxWebhookUrl = maxWebhookUrl.trim(),
                                maxWebhookSecret = maxWebhookSecret.trim(),
                                tgBotToken = tgToken.trim(),
                                tgWebhookSecret = tgWebhookSecret.trim(),
                                maxRpsLimit = rps.toInt(),
                                tmpfsQuotaMb = tmpfsGb.toInt() * 1024,
                                metadataTtlDays = ttlDays.toInt(),
                                maxRetryAttempts = maxRetries.toInt(),
                                egressDenyByDefault = egressDeny
                            )
                        )
                        onTestConnection()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("test_connection_button")
                ) {
                    Icon(Icons.Outlined.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Проверить")
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onRunPurge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Запустить очистку истекших метаданных (Purge)")
            }
        }
    }
}
