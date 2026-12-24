package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ForwardToInbox
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ChatMappingEntity
import com.example.domain.DiscoveredChat
import com.example.domain.GatewayLogic
import com.example.domain.MessengerTarget
import com.example.ui.components.BadgeTone
import com.example.ui.components.ChatPickerSheetContent
import com.example.ui.components.GlassCard
import com.example.ui.components.InfoBanner
import com.example.ui.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MappingsScreen(
    mappings: List<ChatMappingEntity>,
    availableMaxChats: List<DiscoveredChat>,
    availableTgChats: List<DiscoveredChat>,
    isDiscoveringMax: Boolean,
    isDiscoveringTg: Boolean,
    maxDiscoveryStatus: String?,
    maxDiscoveryError: String?,
    tgDiscoveryStatus: String?,
    tgDiscoveryError: String?,
    onRefreshMaxChats: () -> Unit,
    onRefreshTgChats: () -> Unit,
    onOpenWebSession: (MessengerTarget) -> Unit,
    onSaveMapping: (ChatMappingEntity) -> Unit,
    onToggleEnabled: (ChatMappingEntity) -> Unit,
    onDeleteMapping: (ChatMappingEntity) -> Unit,
    onSyncMapping: (ChatMappingEntity) -> Unit = {},
    onRelayMapping: (ChatMappingEntity) -> Unit = {},
    autoRelayEnabled: Boolean = true,
    maxWsConnected: Boolean = false,
    onToggleAutoRelay: () -> Unit = {},
    openEditorSignal: Int,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("ALL") }
    var editingMapping by remember { mutableStateOf<ChatMappingEntity?>(null) }
    var showSheet by remember(openEditorSignal) { mutableStateOf(openEditorSignal > 0) }

    val filtered = remember(mappings, query, filter) {
        mappings.filter { item ->
            val matchesFilter = filter == "ALL" || item.direction == filter
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.maxChatId.lowercase().contains(q) ||
                item.tgChatId.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("mappings_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Поиск по названию, chat_id MAX/TG") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mappings_search_input"),
                shape = MaterialTheme.shapes.medium
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    "ALL" to "Все (${mappings.size})",
                    "BIDIRECTIONAL" to "Двусторонний",
                    "MAX_TO_TG" to "MAX → TG",
                    "TG_TO_MAX" to "TG → MAX",
                    "DISABLED" to "Выкл"
                )
                items(options) { (key, label) ->
                    FilterChip(
                        selected = filter == key,
                        onClick = { filter = key },
                        label = { Text(label) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }

            val (bannerTitle, bannerBody, bannerTone) = when {
                autoRelayEnabled && maxWsConnected -> Triple(
                    "Автомост активен (MAX WS подключён)",
                    "Новые сообщения автоматически дублируются между MAX Web и Telegram Web прямо на телефоне, пока приложение открыто.",
                    BadgeTone.SUCCESS
                )
                autoRelayEnabled -> Triple(
                    "Автомост включён — ожидает веб-сессии",
                    "Войдите в MAX Web и Telegram Web во вкладке «Сессии», чтобы сообщения начали дублироваться автоматически.",
                    BadgeTone.INFO
                )
                else -> Triple(
                    "Автомост на паузе",
                    "Автоматическое дублирование остановлено. Включите его ниже или используйте ручную пересылку и историю.",
                    BadgeTone.WARNING
                )
            }
            InfoBanner(
                icon = Icons.Outlined.Info,
                title = bannerTitle,
                body = bannerBody,
                tone = bannerTone
            )
            OutlinedButton(
                onClick = onToggleAutoRelay,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("mappings_toggle_auto_relay_button")
            ) {
                Text(if (autoRelayEnabled) "Поставить автомост на паузу" else "Включить автомост MAX ↔ TG")
            }
        }

        if (filtered.isEmpty()) {
            EmptyMappingsView(
                isFiltered = mappings.isNotEmpty(),
                onAddClick = {
                    editingMapping = null
                    showSheet = true
                }
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { mapping ->
                    MappingCard(
                        mapping = mapping,
                        onToggle = { onToggleEnabled(mapping) },
                        onRelay = { onRelayMapping(mapping) },
                        onSync = { onSyncMapping(mapping) },
                        onEdit = {
                            editingMapping = mapping
                            showSheet = true
                        },
                        onDelete = { onDeleteMapping(mapping) }
                    )
                }
            }
        }
    }

    if (showSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                showSheet = false
                editingMapping = null
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            MappingEditorSheet(
                initial = editingMapping,
                availableMaxChats = availableMaxChats,
                availableTgChats = availableTgChats,
                isDiscoveringMax = isDiscoveringMax,
                isDiscoveringTg = isDiscoveringTg,
                maxDiscoveryStatus = maxDiscoveryStatus,
                maxDiscoveryError = maxDiscoveryError,
                tgDiscoveryStatus = tgDiscoveryStatus,
                tgDiscoveryError = tgDiscoveryError,
                onRefreshMaxChats = onRefreshMaxChats,
                onRefreshTgChats = onRefreshTgChats,
                onOpenWebSession = { target ->
                    showSheet = false
                    editingMapping = null
                    onOpenWebSession(target)
                },
                onSave = { entity ->
                    onSaveMapping(entity)
                    showSheet = false
                    editingMapping = null
                },
                onCancel = {
                    showSheet = false
                    editingMapping = null
                }
            )
        }
    }
}

@Composable
private fun EmptyMappingsView(
    isFiltered: Boolean,
    onAddClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_bridge_1798071626953),
            contentDescription = "Два неподключённых узла моста",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .height(160.dp)
                .clip(MaterialTheme.shapes.large)
        )
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = if (isFiltered) "Ничего не найдено" else "Связки чатов не созданы",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (isFiltered) {
                "Попробуйте сбросить фильтр или изменить поисковый запрос."
            } else {
                "Добавьте связку между группой или каналом MAX Web и чатом Telegram."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (!isFiltered) {
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onAddClick,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("empty_add_mapping_button")
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Создать первую связку")
            }
        }
    }
}

@Composable
private fun MappingCard(
    mapping: ChatMappingEntity,
    onToggle: () -> Unit,
    onRelay: () -> Unit,
    onSync: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd.MM.yy", Locale.getDefault()) }
    val (dirLabel, dirTone) = when (mapping.direction) {
        "BIDIRECTIONAL" -> "ДВУСТОРОННИЙ" to BadgeTone.SUCCESS
        "MAX_TO_TG" -> "MAX → TG" to BadgeTone.PRIMARY
        "TG_TO_MAX" -> "TG → MAX" to BadgeTone.INFO
        else -> "ВЫКЛЮЧЕН" to BadgeTone.NEUTRAL
    }
    val typeLabel = when (mapping.chatType) {
        "CHANNEL" -> "Канал"
        "BOT_DIALOG" -> "Диалог с ботом"
        else -> "Группа"
    }

    GlassCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mapping.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(text = dirLabel, tone = dirTone, dot = mapping.direction != "DISABLED")
                        StatusPill(text = typeLabel, tone = BadgeTone.NEUTRAL)
                    }
                }
                Switch(
                    checked = mapping.direction != "DISABLED",
                    onCheckedChange = { onToggle() }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MAX chat_id",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = mapping.maxChatId,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Icon(
                    imageVector = if (mapping.direction == "BIDIRECTIONAL") {
                        Icons.Outlined.SwapHoriz
                    } else {
                        Icons.AutoMirrored.Outlined.ArrowForward
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text(
                        text = "TG chat_id",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = mapping.tgChatId,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onSync,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("mapping_sync_${mapping.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("История", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onRelay,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("mapping_relay_${mapping.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ForwardToInbox,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Переслать", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "TTL до ${fmt.format(Date(mapping.expiresAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Редактировать связку",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Удалить связку",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MappingEditorSheet(
    initial: ChatMappingEntity?,
    availableMaxChats: List<DiscoveredChat>,
    availableTgChats: List<DiscoveredChat>,
    isDiscoveringMax: Boolean,
    isDiscoveringTg: Boolean,
    maxDiscoveryStatus: String?,
    maxDiscoveryError: String?,
    tgDiscoveryStatus: String?,
    tgDiscoveryError: String?,
    onRefreshMaxChats: () -> Unit,
    onRefreshTgChats: () -> Unit,
    onOpenWebSession: (MessengerTarget) -> Unit,
    onSave: (ChatMappingEntity) -> Unit,
    onCancel: () -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var maxChatId by remember { mutableStateOf(initial?.maxChatId ?: "") }
    var tgChatId by remember { mutableStateOf(initial?.tgChatId ?: "") }
    var selectedMaxTitle by remember { mutableStateOf<String?>(null) }
    var selectedTgTitle by remember { mutableStateOf<String?>(null) }
    var chatType by remember { mutableStateOf(initial?.chatType ?: "GROUP") }
    var direction by remember { mutableStateOf(initial?.direction ?: "BIDIRECTIONAL") }
    var linkCode by remember { mutableStateOf(initial?.linkCode ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var pickerTarget by remember { mutableStateOf<MessengerTarget?>(null) }

    // Keep picker outside verticalScroll and inside the same ModalBottomSheet to prevent
    // nested ModalBottomSheet touch/hit-testing failures when selecting MAX or Telegram chats.
    BackHandler(enabled = pickerTarget != null) {
        pickerTarget = null
    }

    val activePickerTarget = pickerTarget
    if (activePickerTarget != null) {
        val isMax = activePickerTarget == MessengerTarget.MAX
        ChatPickerSheetContent(
            platform = activePickerTarget,
            chats = if (isMax) availableMaxChats else availableTgChats,
            selectedId = if (isMax) maxChatId else tgChatId,
            isLoading = if (isMax) isDiscoveringMax else isDiscoveringTg,
            statusNote = if (isMax) maxDiscoveryStatus else tgDiscoveryStatus,
            errorNote = if (isMax) maxDiscoveryError else tgDiscoveryError,
            onRefresh = { if (isMax) onRefreshMaxChats() else onRefreshTgChats() },
            onSelectChat = { chat ->
                if (isMax) {
                    maxChatId = chat.id
                    selectedMaxTitle = chat.title
                } else {
                    tgChatId = chat.id
                    selectedTgTitle = chat.title
                }
                if (title.isBlank() && chat.title.isNotBlank()) {
                    title = chat.title
                }
                chatType = chat.chatType
                validationError = null
                pickerTarget = null
            },
            onApplyManualId = { id ->
                if (isMax) {
                    maxChatId = id
                    selectedMaxTitle = null
                } else {
                    tgChatId = id
                    selectedTgTitle = null
                }
                validationError = null
                pickerTarget = null
            },
            onOpenWebSession = {
                pickerTarget = null
                onOpenWebSession(activePickerTarget)
            },
            onDismiss = { pickerTarget = null }
        )
        return
    }

    val resolvedMaxHelper = selectedMaxTitle
        ?: availableMaxChats.firstOrNull { it.id == maxChatId }?.title
        ?: if (availableMaxChats.isNotEmpty()) {
            "Доступно чатов MAX: ${availableMaxChats.size} — нажмите для выбора"
        } else {
            "Нажмите, чтобы выбрать из MAX Web или ввести ID вручную"
        }
    val resolvedTgHelper = selectedTgTitle
        ?: availableTgChats.firstOrNull { it.id == tgChatId }?.title
        ?: if (availableTgChats.isNotEmpty()) {
            "Доступно чатов Telegram: ${availableTgChats.size} — нажмите для выбора"
        } else {
            "Нажмите, чтобы выбрать из Telegram Web или ввести вручную"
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
            text = if (initial == null) "Новая связка чатов" else "Редактирование связки",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        InfoBanner(
            icon = Icons.Outlined.AdminPanelSettings,
            title = "Выбор чатов из веб-сессий",
            body = "Чаты MAX и Telegram подтягиваются автоматически после входа во вкладке «Сессии» и сохраняются локально без текстов сообщений.",
            tone = BadgeTone.INFO
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Название связки") },
            placeholder = { Text("Например: Дежурная смена") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mapping_title_input")
        )

        ChatIdSelectorField(
            label = "MAX chat_id",
            value = maxChatId,
            placeholder = "Нажмите для выбора группы / канала MAX",
            helperText = resolvedMaxHelper,
            testTag = "mapping_max_id_input",
            onClick = {
                pickerTarget = MessengerTarget.MAX
                onRefreshMaxChats()
            }
        )

        ChatIdSelectorField(
            label = "TG chat_id",
            value = tgChatId,
            placeholder = "Нажмите для выбора группы / канала Telegram",
            helperText = resolvedTgHelper,
            testTag = "mapping_tg_id_input",
            onClick = {
                pickerTarget = MessengerTarget.TELEGRAM
                onRefreshTgChats()
            }
        )

        Text(
            text = "Тип чата",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("GROUP" to "Группа", "CHANNEL" to "Канал", "BOT_DIALOG" to "user↔бот").forEach { (key, label) ->
                FilterChip(
                    selected = chatType == key,
                    onClick = { chatType = key },
                    label = { Text(label) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        Text(
            text = "Направление",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "BIDIRECTIONAL" to "Двусторонний",
                "MAX_TO_TG" to "MAX → TG",
                "TG_TO_MAX" to "TG → MAX",
                "DISABLED" to "Выкл"
            ).forEach { (key, label) ->
                item {
                    FilterChip(
                        selected = direction == key,
                        onClick = { direction = key },
                        label = { Text(label) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (chatType == "BOT_DIALOG") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = linkCode,
                    onValueChange = { linkCode = it },
                    label = { Text("Link-код привязки") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { linkCode = GatewayLogic.generateLinkCode() },
                    modifier = Modifier.height(52.dp)
                ) {
                    Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Код")
                }
            }
        }

        validationError?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Отмена")
            }
            Button(
                onClick = {
                    if (title.isBlank() || maxChatId.isBlank() || tgChatId.isBlank()) {
                        validationError = "Заполните название и оба идентификатора chat_id."
                        return@Button
                    }
                    onSave(
                        (initial ?: ChatMappingEntity(title = "", maxChatId = "", tgChatId = "", chatType = chatType, direction = direction))
                            .copy(
                                title = title.trim(),
                                maxChatId = maxChatId.trim(),
                                tgChatId = tgChatId.trim(),
                                chatType = chatType,
                                direction = direction,
                                linkCode = linkCode.trim()
                            )
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_mapping_button")
            ) {
                Text("Сохранить")
            }
        }
    }
}

@Composable
private fun ChatIdSelectorField(
    label: String,
    value: String,
    placeholder: String,
    helperText: String,
    testTag: String,
    onClick: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            supportingText = { Text(helperText) },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = "Открыть список чатов для $label"
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(onClick = onClick)
                .testTag(testTag)
        )
    }
}
