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
import com.example.domain.GatewayLogic
import com.example.domain.WebBridgeLogic
import com.example.ui.GatewayUiState
import com.example.ui.bridge.WebBridgeState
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
    bridgeState: WebBridgeState,
    onToggleAutoRelay: () -> Unit,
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

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("dashboard_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            HeroGatewayBanner(
                autoRelayEnabled = state.settings.autoRelayEnabled,
                maxWsConnected = bridgeState.maxWsConnected,
                relayedCount = bridgeState.relayedCount,
                onOpenWebMax = { onOpenWebSession(com.example.domain.MessengerTarget.MAX) }
            )
        }

        item {
            QuickStartStepsCard(
                autoRelayEnabled = state.settings.autoRelayEnabled,
                maxLoggedIn = state.maxSessionLoggedIn,
                maxWsConnected = bridgeState.maxWsConnected,
                tgLoggedIn = state.tgSessionLoggedIn,
                tgReady = bridgeState.tgCommitted && bridgeState.tgAlive,
                tgOpenChatId = bridgeState.tgOpenChatId,
                activeMappingsCount = state.activeMappingsCount,
                onOpenMax = { onOpenWebSession(com.example.domain.MessengerTarget.MAX) },
                onOpenTg = { onOpenWebSession(com.example.domain.MessengerTarget.TELEGRAM) },
                onOpenMappings = onOpenMappings
            )
        }

        item {
            SectionHeader(
                title = "Автомост MAX ↔ TG на телефоне",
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
                    title = "Лимит отправки",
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
                title = "Состояние автодублирования",
                actionLabel = "Параметры",
                onAction = onOpenSettings
            )
        }

        item {
            AutoBridgeStatusCard(
                autoRelayEnabled = state.settings.autoRelayEnabled,
                keepScreenOn = state.settings.keepScreenOn,
                intervalSec = state.settings.relayIntervalSec,
                activeMappings = state.activeMappingsCount,
                bridgeState = bridgeState,
                onToggleAutoRelay = onToggleAutoRelay,
                onOpenSessions = { onOpenWebSession(com.example.domain.MessengerTarget.MAX) }
            )
        }

        item {
            SectionHeader(
                title = "Готовность локального моста",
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
                title = "Прямое дублирование без VPS и токенов",
                body = "Войдите в MAX Web и Telegram Web во вкладке «Сессии» и создайте связку. Новые сообщения из MAX (WebSocket) и открытого чата Telegram Web дублируются автоматически, пока приложение открыто на экране.",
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
private fun QuickStartStepsCard(
    autoRelayEnabled: Boolean,
    maxLoggedIn: Boolean,
    maxWsConnected: Boolean,
    tgLoggedIn: Boolean,
    tgReady: Boolean,
    tgOpenChatId: String,
    activeMappingsCount: Int,
    onOpenMax: () -> Unit,
    onOpenTg: () -> Unit,
    onOpenMappings: () -> Unit
) {
    val hint = remember(autoRelayEnabled, maxWsConnected, tgReady, tgOpenChatId, activeMappingsCount) {
        WebBridgeLogic.computeBridgeHint(
            autoRelayEnabled = autoRelayEnabled,
            maxWsConnected = maxWsConnected,
            tgReady = tgReady,
            tgOpenChatId = tgOpenChatId,
            activeMappingsCount = activeMappingsCount
        )
    }
    val allReady = autoRelayEnabled && maxWsConnected && tgReady && activeMappingsCount > 0

    GlassCard(modifier = Modifier.testTag("dashboard_quick_start_card")) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Как запустить автомост (3 шага)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                StatusPill(
                    text = if (allReady) "ГОТОВ" else "НАСТРОЙКА",
                    tone = if (allReady) BadgeTone.SUCCESS else BadgeTone.WARNING,
                    dot = true
                )
            }

            QuickStartStepRow(
                step = "1",
                title = "Войти в MAX Web",
                subtitle = if (maxWsConnected) "WebSocket подключён" else if (maxLoggedIn) "Сессия сохранена — откройте MAX" else "По номеру или QR-коду",
                done = maxWsConnected || maxLoggedIn,
                actionLabel = "Открыть",
                onAction = onOpenMax,
                tag = "quick_step_max"
            )
            QuickStartStepRow(
                step = "2",
                title = "Войти в Telegram Web",
                subtitle = if (tgOpenChatId.isNotBlank()) "Открыт чат $tgOpenChatId" else if (tgLoggedIn) "Для TG → MAX откройте нужный чат" else "По номеру или QR-коду",
                done = tgLoggedIn,
                actionLabel = "Открыть",
                onAction = onOpenTg,
                tag = "quick_step_tg"
            )
            QuickStartStepRow(
                step = "3",
                title = "Создать и включить связку",
                subtitle = if (activeMappingsCount > 0) "Активных связок: $activeMappingsCount" else "Выберите пару чатов MAX и Telegram",
                done = activeMappingsCount > 0,
                actionLabel = "Связки",
                onAction = onOpenMappings,
                tag = "quick_step_mappings"
            )

            InfoBanner(
                icon = Icons.Outlined.Bolt,
                title = "Статус",
                body = hint,
                tone = if (allReady) BadgeTone.SUCCESS else BadgeTone.INFO
            )
        }
    }
}

@Composable
private fun QuickStartStepRow(
    step: String,
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (done) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (done) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "Выполнено",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(
                        text = step,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OutlinedButton(
            onClick = onAction,
            modifier = Modifier
                .height(48.dp)
                .testTag(tag),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
        ) {
            Text(actionLabel, maxLines = 1)
        }
    }
}

@Composable
private fun HeroGatewayBanner(
    autoRelayEnabled: Boolean,
    maxWsConnected: Boolean,
    relayedCount: Int,
    onOpenWebMax: () -> Unit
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
                        text = if (autoRelayEnabled) "АВТОМОСТ АКТИВЕН" else "АВТОМОСТ НА ПАУЗЕ",
                        tone = if (autoRelayEnabled) BadgeTone.SUCCESS else BadgeTone.WARNING,
                        dot = true
                    )
                    StatusPill(
                        text = if (maxWsConnected) "MAX WS: OK" else "ОЖИДАНИЕ WS",
                        tone = if (maxWsConnected) BadgeTone.SUCCESS else BadgeTone.NEUTRAL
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
                        text = "Локальный веб-мост без VPS и ботов · Zero-History",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenWebMax,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("hero_configure_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Открыть сессии",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    StatusPill(
                        text = "Переслано: $relayedCount",
                        tone = BadgeTone.INFO
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoBridgeStatusCard(
    autoRelayEnabled: Boolean,
    keepScreenOn: Boolean,
    intervalSec: Int,
    activeMappings: Int,
    bridgeState: WebBridgeState,
    onToggleAutoRelay: () -> Unit,
    onOpenSessions: () -> Unit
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
                        imageVector = Icons.Outlined.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Встроенный ретранслятор",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = bridgeState.lastRelayAt?.let { fmt.format(Date(it)) } ?: "Интервал ${intervalSec}с",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            BridgeStatusRow(
                name = "MAX WebSocket (вх./исх.)",
                host = "wss://ws-api.oneme.ru/websocket",
                ok = bridgeState.maxWsConnected,
                statusText = if (bridgeState.maxWsConnected) "ПОДКЛЮЧЁН" else "ОЖИДАЕТ ВХОДА",
                hint = if (bridgeState.maxWsConnected) "Слушает opcode 128 и отправляет через opcode 64" else "Откройте MAX Web во вкладке «Сессии»"
            )
            BridgeStatusRow(
                name = "Telegram Web A",
                host = "https://web.telegram.org/a/",
                ok = bridgeState.tgCommitted && bridgeState.tgAlive,
                statusText = if (bridgeState.tgOpenChatId.isNotBlank()) "ЧАТ ${bridgeState.tgOpenChatId}" else "ГОТОВ",
                hint = if (bridgeState.tgOpenChatId.isNotBlank()) "Активен опрос новых сообщений в открытом чате" else "Для TG → MAX держите нужный чат открытым в TG Web"
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(text = "Переслано: ${bridgeState.relayedCount}", tone = BadgeTone.SUCCESS)
                StatusPill(text = "Связок: $activeMappings", tone = BadgeTone.PRIMARY)
                if (keepScreenOn) {
                    StatusPill(text = "ЭКРАН ВКЛ", tone = BadgeTone.INFO)
                }
            }

            Text(
                text = bridgeState.lastRelayStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onToggleAutoRelay,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dashboard_toggle_auto_relay")
                ) {
                    Text(if (autoRelayEnabled) "Поставить на паузу" else "Включить автомост", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenSessions,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Сессии", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BridgeStatusRow(
    name: String,
    host: String,
    ok: Boolean,
    statusText: String,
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
                StatusPill(
                    text = statusText,
                    tone = if (ok) BadgeTone.SUCCESS else BadgeTone.WARNING,
                    dot = true
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = hint,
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
