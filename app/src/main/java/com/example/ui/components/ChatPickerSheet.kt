package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ChatSource
import com.example.domain.DiscoveredChat
import com.example.domain.MessengerTarget

@Composable
fun ChatPickerSheetContent(
    platform: MessengerTarget,
    chats: List<DiscoveredChat>,
    selectedId: String,
    isLoading: Boolean,
    statusNote: String?,
    errorNote: String?,
    onRefresh: () -> Unit,
    onSelectChat: (DiscoveredChat) -> Unit,
    onApplyManualId: (String) -> Unit,
    onOpenWebSession: () -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf("ALL") }
    var manualId by remember(selectedId) { mutableStateOf(selectedId) }

    val filteredChats = remember(chats, searchQuery, typeFilter) {
        val q = searchQuery.trim().lowercase()
        chats
            .distinctBy { it.id }
            .filter { chat ->
                val matchesType = typeFilter == "ALL" || chat.chatType == typeFilter
                val matchesQuery = q.isEmpty() ||
                    chat.title.lowercase().contains(q) ||
                    chat.id.lowercase().contains(q) ||
                    chat.detail.lowercase().contains(q)
                matchesType && matchesQuery
            }
    }

    val platformLabel = if (platform == MessengerTarget.MAX) "MAX" else "Telegram"
    val idPlaceholder = if (platform == MessengerTarget.MAX) "-70123456" else "-1001234567890"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
            .testTag("chat_picker_sheet_${platform.name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Выбор чата $platformLabel",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (chats.isEmpty()) {
                        "Группы, каналы и диалоги пользователя"
                    } else {
                        "Доступно чатов: ${chats.size}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("chat_picker_refresh_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Обновить список чатов $platformLabel",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("chat_picker_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Закрыть выбор чата",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!errorNote.isNullOrBlank()) {
            InfoBanner(
                icon = Icons.Outlined.ErrorOutline,
                title = "Ограничение загрузки",
                body = errorNote,
                tone = BadgeTone.WARNING
            )
        } else if (!statusNote.isNullOrBlank() && chats.isEmpty()) {
            InfoBanner(
                icon = Icons.Outlined.Info,
                title = "Источник списка",
                body = statusNote,
                tone = BadgeTone.INFO
            )
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Поиск по названию или chat_id") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_picker_search_input"),
            shape = MaterialTheme.shapes.medium
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val groupCount = chats.count { it.chatType == "GROUP" }
            val channelCount = chats.count { it.chatType == "CHANNEL" }
            val dialogCount = chats.count { it.chatType == "BOT_DIALOG" }
            val options = listOf(
                "ALL" to "Все (${chats.size})",
                "GROUP" to "Группы ($groupCount)",
                "CHANNEL" to "Каналы ($channelCount)",
                "BOT_DIALOG" to "Диалоги ($dialogCount)"
            )
            items(options) { (key, label) ->
                FilterChip(
                    selected = typeFilter == key,
                    onClick = { typeFilter = key },
                    label = { Text(label) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        if (filteredChats.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Forum,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = if (chats.isEmpty()) {
                            "Чаты $platformLabel ещё не считаны"
                        } else {
                            "По фильтру ничего не найдено"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (chats.isEmpty()) {
                            if (platform == MessengerTarget.MAX) {
                                "Откройте веб-сессию MAX Web и войдите в аккаунт — список групп и каналов считается автоматически и сохранится локально. Также можно ввести ID вручную ниже."
                            } else {
                                "Откройте веб-сессию Telegram и войдите в аккаунт — список групп и каналов появится автоматически. Также можно задать токен бота в Настройках или ввести ID ниже."
                            }
                        } else {
                            "Сбросьте фильтр или измените поисковый запрос."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (chats.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onOpenWebSession,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("chat_picker_open_session_button")
                            ) {
                                Text("Открыть сессию", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onRefresh,
                                enabled = !isLoading,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("chat_picker_retry_api_button")
                            ) {
                                Text(
                                    if (platform == MessengerTarget.MAX) "Обновить" else "Из Bot API",
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 300.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredChats, key = { "${it.platform.name}_${it.id}" }) { chat ->
                    ChatPickerRow(
                        chat = chat,
                        isSelected = chat.id == selectedId,
                        onClick = { onSelectChat(chat) }
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Text(
            text = "Или введите chat_id вручную",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = manualId,
                onValueChange = { manualId = it },
                placeholder = { Text(idPlaceholder) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_picker_manual_input")
            )
            Button(
                onClick = {
                    val normalized = normalizeManualChatId(platform, manualId)
                    if (normalized.isNotEmpty()) {
                        onApplyManualId(normalized)
                    }
                },
                enabled = manualId.trim().isNotEmpty(),
                modifier = Modifier
                    .height(52.dp)
                    .testTag("chat_picker_apply_manual_button")
            ) {
                Text("ОК")
            }
        }
    }
}

private fun normalizeManualChatId(platform: MessengerTarget, raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    if (platform == MessengerTarget.MAX && trimmed.contains("max.ru", ignoreCase = true)) {
        val match = Regex("""/(?:chat|chats|c)/(-?\d{4,22}|@[A-Za-z0-9_]{3,})|web\.max\.ru/(-?\d{4,22})""").find(trimmed)
        val extracted = match?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        if (!extracted.isNullOrBlank()) return extracted
    }
    if (platform == MessengerTarget.TELEGRAM && (trimmed.contains("web.telegram.org", ignoreCase = true) || trimmed.contains("t.me/", ignoreCase = true))) {
        val match = Regex("""#(-?\d{4,22}|@[A-Za-z0-9_]{3,})|t\.me/([A-Za-z0-9_]{3,})""").find(trimmed)
        val extracted = match?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        if (!extracted.isNullOrBlank()) {
            return if (trimmed.contains("t.me/", ignoreCase = true) && !extracted.startsWith("@") && !extracted.startsWith("-")) {
                "@$extracted"
            } else {
                extracted
            }
        }
    }
    return trimmed
}

@Composable
private fun ChatPickerRow(
    chat: DiscoveredChat,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val (typeIcon, typeLabel) = when (chat.chatType) {
        "CHANNEL" -> Icons.Outlined.Campaign to "Канал"
        "BOT_DIALOG" -> Icons.Outlined.Person to "Диалог"
        else -> Icons.Outlined.Groups to "Группа"
    }
    val sourceTone = when (chat.source) {
        ChatSource.WEB_SESSION -> BadgeTone.SUCCESS
        ChatSource.BOT_API -> BadgeTone.PRIMARY
        ChatSource.EXISTING_MAPPING -> BadgeTone.NEUTRAL
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = BorderStroke(
            width = if (isSelected) 1.dp else 0.5.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("chat_picker_item_${chat.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(36.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = typeIcon,
                    contentDescription = typeLabel,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = chat.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = chat.id,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (chat.platform == MessengerTarget.MAX) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    StatusPill(text = typeLabel, tone = BadgeTone.NEUTRAL)
                }
            }

            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(text = chat.source.label, tone = sourceTone)
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "Выбран",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.width(18.dp))
                }
            }
        }
    }
}
