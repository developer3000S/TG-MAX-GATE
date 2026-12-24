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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ChatMappingEntity
import com.example.domain.FormattingConversionResult
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper

@Composable
fun RelayBridgeSheet(
    initialText: String,
    mappings: List<ChatMappingEntity> = emptyList(),
    initialMappingId: Long? = null,
    isSendingDirect: Boolean = false,
    directSendStatus: String? = null,
    onSendDirect: ((target: MessengerTarget, chatId: String, text: String, mappingTitle: String, direction: String) -> Unit)? = null,
    onRelaySent: (direction: String, charCount: Int, parts: Int) -> Unit,
    onOpenTargetWeb: (target: MessengerTarget, chatId: String?) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activeMappings = remember(mappings) { mappings.filter { it.direction != "DISABLED" } }
    var selectedMappingId by remember(initialMappingId) { mutableStateOf(initialMappingId) }
    val selectedMapping = remember(activeMappings, selectedMappingId) {
        activeMappings.firstOrNull { it.id == selectedMappingId }
    }

    val initialDir = remember(initialMappingId, activeMappings) {
        when (activeMappings.firstOrNull { it.id == initialMappingId }?.direction) {
            "MAX_TO_TG" -> "MAX_TO_TG"
            else -> "TG_TO_MAX"
        }
    }
    var direction by remember(initialMappingId) { mutableStateOf(initialDir) }
    var text by remember(initialText) { mutableStateOf(initialText) }

    val target = if (direction == "TG_TO_MAX") MessengerTarget.MAX else MessengerTarget.TELEGRAM
    val targetChatId = remember(selectedMapping, target) {
        selectedMapping?.let {
            if (target == MessengerTarget.MAX) it.maxChatId else it.tgChatId
        }?.trim()?.takeIf { it.isNotBlank() }
    }
    val isTargetInstalled = remember(target) { RelayHelper.isAppInstalled(context, target) }

    val conversion = remember(text, direction) {
        if (direction == "TG_TO_MAX") {
            GatewayLogic.convertTelegramToMaxFormatting(text)
        } else {
            FormattingConversionResult(text, emptyList())
        }
    }
    val splitResult = remember(conversion.converted, direction) {
        val limit = if (direction == "TG_TO_MAX") GatewayLogic.MAX_TEXT_LIMIT else GatewayLogic.TG_TEXT_LIMIT
        GatewayLogic.splitForMax(conversion.converted, limit)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Мост пересылки сообщений",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Отправляйте напрямую через встроенный веб-мост MAX Web ↔ Telegram Web. Текст не сохраняется в базе.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (activeMappings.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Связка чатов",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedMapping == null,
                            onClick = { selectedMappingId = null },
                            label = { Text("Без связки") },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("relay_mapping_none")
                        )
                    }
                    items(activeMappings, key = { it.id }) { mapping ->
                        FilterChip(
                            selected = selectedMappingId == mapping.id,
                            onClick = {
                                selectedMappingId = mapping.id
                                when (mapping.direction) {
                                    "MAX_TO_TG" -> direction = "MAX_TO_TG"
                                    "TG_TO_MAX" -> direction = "TG_TO_MAX"
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.AltRoute,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(mapping.title, maxLines = 1) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("relay_mapping_${mapping.id}")
                        )
                    }
                }
                if (selectedMapping != null && targetChatId != null) {
                    StatusPill(
                        text = "Цель: ${target.title} · $targetChatId",
                        tone = if (target == MessengerTarget.MAX) BadgeTone.PRIMARY else BadgeTone.SUCCESS,
                        dot = true
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = direction == "TG_TO_MAX",
                onClick = { direction = "TG_TO_MAX" },
                label = { Text("Telegram → MAX") },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            )
            FilterChip(
                selected = direction == "MAX_TO_TG",
                onClick = { direction = "MAX_TO_TG" },
                label = { Text("MAX → Telegram") },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            )
        }

        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Текст для пересылки") },
            placeholder = { Text("Вставьте или поделитесь сообщением из MAX / Telegram") },
            minLines = 3,
            maxLines = 7,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("relay_text_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = {
                    val clip = RelayHelper.readClipboardText(context)
                    if (clip.isNotBlank()) text = clip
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

        if (splitResult.totalChars > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(
                    text = "${splitResult.totalChars} симв.",
                    tone = if (splitResult.wasSplit) BadgeTone.WARNING else BadgeTone.SUCCESS
                )
                StatusPill(
                    text = "Частей: ${splitResult.parts.size}",
                    tone = BadgeTone.PRIMARY
                )
                StatusPill(
                    text = if (isTargetInstalled) "${target.title} найден" else "Через Поделиться",
                    tone = if (isTargetInstalled) BadgeTone.SUCCESS else BadgeTone.NEUTRAL
                )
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

        if (targetChatId != null && text.isNotBlank() && onSendDirect != null) {
            Button(
                onClick = {
                    onSendDirect(target, targetChatId, text, selectedMapping?.title.orEmpty(), direction)
                },
                enabled = !isSendingDirect,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("relay_send_direct_button")
            ) {
                if (isSendingDirect) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isSendingDirect) "Отправка через веб-мост…" else "Отправить напрямую в ${target.title} Web",
                    maxLines = 1
                )
            }
        }

        if (!directSendStatus.isNullOrBlank()) {
            InfoBanner(
                icon = Icons.Outlined.Sync,
                title = "Результат веб-моста",
                body = directSendStatus,
                tone = BadgeTone.INFO
            )
        }

        FilledTonalButton(
            onClick = {
                val prepared = splitResult.parts.firstOrNull() ?: text
                if (prepared.isNotBlank()) {
                    RelayHelper.copyToClipboard(context, "TG-MAX", prepared)
                    onRelaySent(direction, prepared.length, splitResult.parts.size.coerceAtLeast(1))
                }
                onOpenTargetWeb(target, targetChatId)
                onClose()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("relay_open_web_chat_button")
        ) {
            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = when {
                    selectedMapping != null && text.isNotBlank() ->
                        "Скопировать и открыть в ${target.title}"
                    selectedMapping != null ->
                        "Открыть «${selectedMapping.title}» в ${target.title}"
                    else -> "Скопировать и открыть ${target.title} Web"
                },
                maxLines = 1
            )
        }

        if (splitResult.parts.size == 1 && text.isNotBlank()) {
            OutlinedButton(
                onClick = {
                    val sent = RelayHelper.shareTextToTarget(context, splitResult.parts.first(), target)
                    if (sent) {
                        onRelaySent(direction, splitResult.totalChars, 1)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("relay_send_single_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Поделиться в приложение ${target.title}")
            }
        } else if (splitResult.parts.size > 1) {
            splitResult.parts.forEachIndexed { idx, part ->
                GlassCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Часть ${idx + 1}/${splitResult.parts.size} · ${part.length} симв.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = part.take(90) + if (part.length > 90) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        IconButton(
                            onClick = { RelayHelper.copyToClipboard(context, "Часть ${idx + 1}", part) }
                        ) {
                            Icon(
                                Icons.Outlined.ContentCopy,
                                contentDescription = "Скопировать часть ${idx + 1}",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                if (RelayHelper.shareTextToTarget(context, part, target)) {
                                    onRelaySent(direction, part.length, splitResult.parts.size)
                                }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(16.dp))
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
