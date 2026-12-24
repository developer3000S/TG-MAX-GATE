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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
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
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper

@Composable
fun RelayBridgeSheet(
    initialText: String,
    onRelaySent: (direction: String, charCount: Int, parts: Int) -> Unit,
    onOpenTargetWeb: (MessengerTarget) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var direction by remember { mutableStateOf("TG_TO_MAX") }
    var text by remember(initialText) { mutableStateOf(initialText) }

    val target = if (direction == "TG_TO_MAX") MessengerTarget.MAX else MessengerTarget.TELEGRAM
    val isTargetInstalled = remember(target) { RelayHelper.isAppInstalled(context, target) }

    val conversion = remember(text, direction) {
        if (direction == "TG_TO_MAX") {
            GatewayLogic.convertTelegramToMaxFormatting(text)
        } else {
            com.example.domain.FormattingConversionResult(text, emptyList())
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
            text = "Обычные аккаунты без бота: текст автоматически конвертируется и делится по лимитам платформы. Содержимое нигде не сохраняется.",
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
                    text = if (isTargetInstalled) "${target.title} найден" else "Через меню Поделиться",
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

        if (splitResult.parts.size == 1) {
            Button(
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
                Text("Отправить в ${target.title}")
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val prepared = splitResult.parts.firstOrNull() ?: text
                    if (prepared.isNotBlank()) {
                        RelayHelper.copyToClipboard(context, "MAX-TG", prepared)
                    }
                    onOpenTargetWeb(target)
                    onClose()
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Копир. и ${target.title} Web")
            }
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier
                    .weight(0.55f)
                    .height(48.dp)
            ) {
                Text("Закрыть")
            }
        }
    }
}
