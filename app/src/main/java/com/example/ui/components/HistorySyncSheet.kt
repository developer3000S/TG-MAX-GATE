package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.ChatMappingEntity
import com.example.domain.FormattingConversionResult
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper

@Composable
fun HistorySyncSheet(
    mapping: ChatMappingEntity,
    initialDirection: String,
    initialLimit: Int,
    initialText: String,
    isSendingDirect: Boolean = false,
    directSendStatus: String? = null,
    onOpenSourceChat: (target: MessengerTarget, chatId: String, direction: String, limit: Int) -> Unit,
    onOpenDestinationChat: (target: MessengerTarget, chatId: String) -> Unit,
    onSendDirectPart: ((target: MessengerTarget, chatId: String, text: String, direction: String, limit: Int, totalParts: Int, onDone: (Boolean) -> Unit) -> Unit)? = null,
    onBatchSynced: (direction: String, limit: Int, charCount: Int, parts: Int) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val defaultDir = remember(mapping.direction, initialDirection) {
        when {
            initialDirection == "MAX_TO_TG" || initialDirection == "TG_TO_MAX" -> initialDirection
            mapping.direction == "MAX_TO_TG" -> "MAX_TO_TG"
            else -> "TG_TO_MAX"
        }
    }

    var direction by remember(mapping.id, defaultDir) { mutableStateOf(defaultDir) }
    var limit by remember(mapping.id, initialLimit) { mutableIntStateOf(if (initialLimit in setOf(20, 50, 100)) initialLimit else 50) }
    var rawText by remember(mapping.id, initialText) { mutableStateOf(initialText) }
    var completedParts by remember(mapping.id, initialText, direction) { mutableStateOf(setOf<Int>()) }

    val sourceTarget = if (direction == "TG_TO_MAX") MessengerTarget.TELEGRAM else MessengerTarget.MAX
    val destTarget = if (direction == "TG_TO_MAX") MessengerTarget.MAX else MessengerTarget.TELEGRAM
    val sourceChatId = if (sourceTarget == MessengerTarget.MAX) mapping.maxChatId else mapping.tgChatId
    val destChatId = if (destTarget == MessengerTarget.MAX) mapping.maxChatId else mapping.tgChatId

    val conversion = remember(rawText, direction) {
        if (direction == "TG_TO_MAX") {
            GatewayLogic.convertTelegramToMaxFormatting(rawText)
        } else {
            FormattingConversionResult(rawText, emptyList())
        }
    }
    val splitResult = remember(conversion.converted, direction) {
        val maxLen = if (direction == "TG_TO_MAX") GatewayLogic.MAX_TEXT_LIMIT else GatewayLogic.TG_TEXT_LIMIT
        GatewayLogic.splitForMax(conversion.converted, maxLen)
    }

    val totalParts = splitResult.parts.size
    val doneCount = completedParts.count { it < totalParts }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
            .testTag("history_sync_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Синхронизация старых сообщений",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = mapping.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(text = "MAX: ${mapping.maxChatId}", tone = BadgeTone.PRIMARY)
            StatusPill(text = "TG: ${mapping.tgChatId}", tone = BadgeTone.INFO)
        }

        Text(
            text = "Заберите видимую историю из веб-сессии и отправьте напрямую через встроенный веб-мост MAX ↔ TG. Тексты не сохраняются в локальной базе.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = direction == "TG_TO_MAX",
                onClick = { direction = "TG_TO_MAX" },
                label = { Text("Telegram → MAX", maxLines = 1) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("sync_dir_tg_to_max")
            )
            FilterChip(
                selected = direction == "MAX_TO_TG",
                onClick = { direction = "MAX_TO_TG" },
                label = { Text("MAX → Telegram", maxLines = 1) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("sync_dir_max_to_tg")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Глубина захвата видимых сообщений",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(20, 50, 100).forEach { count ->
                    FilterChip(
                        selected = limit == count,
                        onClick = { limit = count },
                        label = { Text("До $count") },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("sync_limit_$count")
                    )
                }
            }
        }

        Button(
            onClick = { onOpenSourceChat(sourceTarget, sourceChatId, direction, limit) },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("sync_open_source_button")
        ) {
            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Открыть чат ${sourceTarget.title} и забрать историю", maxLines = 1)
        }

        if (!directSendStatus.isNullOrBlank()) {
            InfoBanner(
                icon = Icons.Outlined.Sync,
                title = "Статус веб-моста",
                body = directSendStatus,
                tone = BadgeTone.INFO
            )
        }

        OutlinedTextField(
            value = rawText,
            onValueChange = { rawText = it },
            label = { Text("Скопированные или захваченные сообщения") },
            placeholder = { Text("Нажмите «Открыть чат…», прокрутите к старым сообщениям или вставьте текст из буфера") },
            minLines = 3,
            maxLines = 7,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_text_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val clip = RelayHelper.readClipboardText(context)
                    if (clip.isNotBlank()) rawText = clip
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Из буфера")
            }
            OutlinedButton(
                onClick = {
                    direction = if (direction == "TG_TO_MAX") "MAX_TO_TG" else "TG_TO_MAX"
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Поменять")
            }
        }

        AnimatedVisibility(visible = conversion.fallbacks.isNotEmpty()) {
            InfoBanner(
                icon = Icons.Outlined.Sync,
                title = "Адаптирована разметка",
                body = conversion.fallbacks.joinToString(" · "),
                tone = BadgeTone.WARNING
            )
        }

        if (totalParts > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Пакеты для отправки в ${destTarget.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    StatusPill(
                        text = "Готово: $doneCount / $totalParts",
                        tone = if (doneCount == totalParts) BadgeTone.SUCCESS else BadgeTone.PRIMARY,
                        dot = true
                    )
                }

                LinearProgressIndicator(
                    progress = { doneCount.toFloat() / totalParts.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )

                splitResult.parts.forEachIndexed { idx, part ->
                    val isDone = idx in completedParts
                    GlassCard(
                        containerColor = if (isDone) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (isDone) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = "Отправлено",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = "Часть ${idx + 1}/$totalParts · ${part.length} симв.",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        RelayHelper.copyToClipboard(context, "История ${idx + 1}/$totalParts", part)
                                        completedParts = completedParts + idx
                                        onBatchSynced(direction, limit, part.length, totalParts)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Скопировать часть ${idx + 1}",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = part.take(120) + if (part.length > 120) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3
                            )
                            if (onSendDirectPart != null) {
                                Button(
                                    onClick = {
                                        onSendDirectPart(destTarget, destChatId, part, direction, limit, totalParts) { ok ->
                                            if (ok) completedParts = completedParts + idx
                                        }
                                    },
                                    enabled = !isSendingDirect,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    if (isSendingDirect) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Отправить напрямую в ${destTarget.title}", maxLines = 1)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        RelayHelper.copyToClipboard(context, "История ${idx + 1}/$totalParts", part)
                                        completedParts = completedParts + idx
                                        onBatchSynced(direction, limit, part.length, totalParts)
                                        onOpenDestinationChat(destTarget, destChatId)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("В ${destTarget.title} Web", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (RelayHelper.shareTextToTarget(context, part, destTarget)) {
                                            completedParts = completedParts + idx
                                            onBatchSynced(direction, limit, part.length, totalParts)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Поделиться", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("Закрыть")
        }
    }
}
