package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Webhook
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.network.EndpointCheckResult
import com.example.domain.GatewayLogic
import com.example.ui.GatewayUiState
import com.example.ui.components.BadgeTone
import com.example.ui.components.GlassCard
import com.example.ui.components.InfoBanner
import com.example.ui.components.MetricCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberWarn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: GatewayUiState,
    onRunWatchdog: () -> Unit,
    onResubscribeMax: () -> Unit,
    onRunPurge: () -> Unit,
    onOpenWebSession: (com.example.domain.MessengerTarget) -> Unit,
    onOpenRelay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMappings: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenDlq: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSplitterSheet by remember { mutableStateOf(false) }
    val isUserWeb = state.settings.connectionMode == "USER_WEB"

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("dashboard_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroGatewayBanner(
                state = state,
                isUserWeb = isUserWeb,
                onOpenWebMax = { onOpenWebSession(com.example.domain.MessengerTarget.MAX) },
                onOpenSettings = onOpenSettings
            )
        }

        item {
            SectionHeader(
                title = "Обычная авторизация (без бота)",
                actionLabel = "Мост пересылки",
                onAction = onOpenRelay
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassCard(
                    onClick = { onOpenWebSession(com.example.domain.MessengerTarget.MAX) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_open_max_web")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            text = if (state.maxSessionLoggedIn) "ВХОД ВЫПОЛНЕН" else "НУЖЕН ВХОД",
                            tone = if (state.maxSessionLoggedIn) BadgeTone.SUCCESS else BadgeTone.WARNING,
                            dot = true
                        )
                        Text(
                            text = "MAX Web",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (state.availableMaxChats.isNotEmpty()) {
                                "Чатов в базе: ${state.availableMaxChats.size}"
                            } else {
                                "По номеру или QR-коду"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                GlassCard(
                    onClick = { onOpenWebSession(com.example.domain.MessengerTarget.TELEGRAM) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_open_tg_web")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            text = if (state.tgSessionLoggedIn) "ВХОД ВЫПОЛНЕН" else "НУЖЕН ВХОД",
                            tone = if (state.tgSessionLoggedIn) BadgeTone.SUCCESS else BadgeTone.WARNING,
                            dot = true
                        )
                        Text(
                            text = "Telegram Web",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (state.availableTgChats.isNotEmpty()) {
                                "Чатов в базе: ${state.availableTgChats.size}"
                            } else {
                                "По номеру или QR-коду"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = onOpenRelay,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("dashboard_relay_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Переслать сообщение Telegram ↔ MAX")
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Активные связки",
                    value = "${state.activeMappingsCount}",
                    subtitle = "Всего: ${state.mappings.size} пар чатов",
                    icon = Icons.AutoMirrored.Outlined.AltRoute,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Очередь DLQ",
                    value = "${state.pendingDlqCount}",
                    subtitle = "Без тел сообщений",
                    icon = Icons.Outlined.ErrorOutline,
                    accent = if (state.pendingDlqCount > 0) AmberWarn else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Лимит MAX API",
                    value = "${state.settings.maxRpsLimit} rps",
                    subtitle = "Потолок: ${GatewayLogic.MAX_API_CEILING_RPS} rps",
                    icon = Icons.Outlined.Speed,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Квота tmpfs",
                    value = "${state.settings.tmpfsQuotaMb / 1024f} ГБ".replace(".0 ", " "),
                    subtitle = "TTL ${state.settings.metadataTtlDays} дн · RAM",
                    icon = Icons.Outlined.Memory,
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            SectionHeader(
                title = "Подписки Webhook и Watchdog",
                actionLabel = if (state.isCheckingNetwork) "Проверка…" else "Проверить",
                onAction = { if (!state.isCheckingNetwork) onRunWatchdog() }
            )
        }

        item {
            WatchdogStatusCard(
                maxResult = state.maxCheckResult,
                tgResult = state.tgCheckResult,
                vpsResult = state.vpsCheckResult,
                hasVps = state.settings.vpsBaseUrl.isNotBlank(),
                isChecking = state.isCheckingNetwork,
                lastCheckTs = state.lastWatchdogTimestamp,
                onCheckNow = onRunWatchdog,
                onResubscribeMax = onResubscribeMax
            )
        }

        if (state.maxCheckResult?.needsRussianCaHint == true) {
            item {
                InfoBanner(
                    icon = Icons.Outlined.VerifiedUser,
                    title = "Требуется сертификат Минцифры",
                    body = "platform-api2.max.ru использует цепочку Russian Trusted CA. Добавьте сертификат УЦ в trust store контейнеров и устройства.",
                    tone = BadgeTone.WARNING
                )
            }
        }

        item {
            SectionHeader(
                title = "Готовность к production (Рев. 3.0)",
                actionLabel = "Открыть",
                onAction = onOpenSecurity
            )
        }

        item {
            GlassCard(
                onClick = onOpenSecurity,
                modifier = Modifier.testTag("dashboard_checklist_card")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Outlined.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Чек-лист безопасности и egress",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${state.checklistDoneCount}/${state.checklistItems.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { state.checklistProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = "Deny-by-default",
                            tone = if (state.settings.egressDenyByDefault) BadgeTone.SUCCESS else BadgeTone.WARNING,
                            dot = true
                        )
                        StatusPill(
                            text = "Блокировок egress: ${state.blockedEgressEvents}",
                            tone = if (state.blockedEgressEvents > 0) BadgeTone.ERROR else BadgeTone.NEUTRAL
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Инструменты оператора")
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = { showSplitterSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_splitter_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Сплиттер 4000")
                }
                OutlinedButton(
                    onClick = onRunPurge,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("run_purge_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Purge TTL")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenMappings,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.AltRoute,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Связки")
                }
                OutlinedButton(
                    onClick = onOpenDlq,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("DLQ")
                }
            }
        }

        item {
            InfoBanner(
                icon = Icons.Outlined.Bolt,
                title = "Обычный вход без создания бота",
                body = "Вкладка «Сессии» открывает официальные web.max.ru и web.telegram.org (вход по номеру или QR-коду). Чтобы переслать сообщение из MAX или Telegram, нажмите «Поделиться» → «TG-MAX Шлюз».",
                tone = BadgeTone.PRIMARY
            )
        }
    }

    if (showSplitterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSplitterSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SplitterInspectorContent(onClose = { showSplitterSheet = false })
        }
    }
}

@Composable
private fun HeroGatewayBanner(
    state: GatewayUiState,
    isUserWeb: Boolean,
    onOpenWebMax: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Box(modifier = Modifier.height(176.dp)) {
            Image(
                painter = painterResource(id = R.drawable.img_gateway_hero_1798071626082),
                contentDescription = "Фоновая иллюстрация шлюза MAX и Telegram",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = if (isUserWeb) "ВЕБ-СЕССИИ · БЕЗ БОТА" else "РЕЖИМ A · BOT API",
                        tone = if (isUserWeb) BadgeTone.SUCCESS else BadgeTone.PRIMARY,
                        dot = true
                    )
                    StatusPill(
                        text = if (isUserWeb) "ОФИЦ. ВХОД" else if (state.isConfigured) "ТОКЕНЫ ЗАДАНЫ" else "ОЖИДАЕТ",
                        tone = if (isUserWeb || state.isConfigured) BadgeTone.SUCCESS else BadgeTone.WARNING
                    )
                }

                Column {
                    Text(
                        text = "Telegram ↔ MAX",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isUserWeb) {
                            "Обычная авторизация (номер / QR) + мост пересылки"
                        } else {
                            "Консоль Bot API-шлюза · Zero-History · TLS 1.3"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = if (isUserWeb) onOpenWebMax else onOpenSettings,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("hero_configure_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = if (isUserWeb) Icons.Outlined.Sync else Icons.Outlined.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isUserWeb) "Открыть сессии" else "Настроить ботов",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    StatusPill(
                        text = "152-ФЗ · РФ",
                        tone = BadgeTone.INFO
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchdogStatusCard(
    maxResult: EndpointCheckResult?,
    tgResult: EndpointCheckResult?,
    vpsResult: EndpointCheckResult?,
    hasVps: Boolean,
    isChecking: Boolean,
    lastCheckTs: Long?,
    onCheckNow: () -> Unit,
    onResubscribeMax: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    GlassCard {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Webhook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Автопроверка каждые 15 мин",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(
                        text = lastCheckTs?.let { fmt.format(Date(it)) } ?: "Не запускался",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            EndpointRow(
                name = "MAX Bot API",
                host = "platform-api2.max.ru",
                result = maxResult,
                hint = "Защита от автоотписки за 8 ч не-200"
            )
            EndpointRow(
                name = "Telegram Bot API",
                host = "api.telegram.org",
                result = tgResult,
                hint = "setWebhook + X-Telegram-Bot-Api-Secret-Token"
            )
            if (hasVps || vpsResult != null) {
                EndpointRow(
                    name = "VPS Admin API",
                    host = vpsResult?.host ?: "WireGuard 10.8.0.1",
                    result = vpsResult,
                    hint = "Только внутренняя сеть WireGuard"
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onCheckNow,
                    enabled = !isChecking,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("watchdog_check_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Опросить API")
                }
                OutlinedButton(
                    onClick = onResubscribeMax,
                    enabled = !isChecking,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("max_resubscribe_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Подписать MAX")
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(
    name: String,
    host: String,
    result: EndpointCheckResult?,
    hint: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = host,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val (label, tone) = when {
                    result == null -> "ОЖИДАЕТ" to BadgeTone.NEUTRAL
                    result.ok -> "${result.latencyMs} мс · OK" to BadgeTone.SUCCESS
                    result.httpStatus != null -> "HTTP ${result.httpStatus}" to BadgeTone.WARNING
                    else -> "ОШИБКА" to BadgeTone.ERROR
                }
                StatusPill(text = label, tone = tone, dot = result != null)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = result?.let { "${it.summary}: ${it.detail}" } ?: hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SplitterInspectorContent(
    onClose: () -> Unit
) {
    var inputText by remember {
        mutableStateOf(
            "<b>Отчёт шлюза</b>\n<u>Важно:</u> проверьте ||скрытый текст|| и ссылку tg://user?id=123456\n> Цитата первой строки"
        )
    }
    val converted = remember(inputText) { GatewayLogic.convertTelegramToMaxFormatting(inputText) }
    val splitResult = remember(converted) { GatewayLogic.splitForMax(converted.converted) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Инспектор сплиттера и разметки",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Проверяет реальную конвертацию TG (4096) → MAX (4000) и fallback неподдерживаемой разметки (Рев. 2.0 §4).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = inputText,
            onValueChange = { inputText = it },
            label = { Text("Исходный текст Telegram") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("splitter_input"),
            minLines = 4,
            maxLines = 8
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            StatusPill(
                text = "Символов: ${splitResult.totalChars}",
                tone = if (splitResult.wasSplit) BadgeTone.WARNING else BadgeTone.SUCCESS
            )
            StatusPill(
                text = "Частей MAX: ${splitResult.parts.size}",
                tone = BadgeTone.PRIMARY
            )
            OutlinedButton(
                onClick = {
                    val sampleBlock = "Строка проверки лимита 4000 символов для шлюза Telegram ↔ MAX. "
                    inputText = sampleBlock.repeat(75)
                },
                modifier = Modifier.height(48.dp)
            ) {
                Text("Тест 4800 симв.")
            }
        }

        AnimatedVisibility(visible = converted.fallbacks.isNotEmpty()) {
            InfoBanner(
                icon = Icons.Outlined.Sync,
                title = "Применены правила деградации",
                body = converted.fallbacks.joinToString(" · "),
                tone = BadgeTone.WARNING
            )
        }

        splitResult.parts.forEachIndexed { index, part ->
            GlassCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Часть ${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${part.length} / 4000",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (part.length > 280) part.take(280) + "…" else part,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("Готово")
        }
    }
}
