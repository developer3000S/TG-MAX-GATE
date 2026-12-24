package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Replay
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.unit.dp
import com.example.data.local.DlqEntryEntity
import com.example.domain.GatewayLogic
import com.example.ui.components.BadgeTone
import com.example.ui.components.GlassCard
import com.example.ui.components.InfoBanner
import com.example.ui.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DlqScreen(
    entries: List<DlqEntryEntity>,
    onRetry: (DlqEntryEntity) -> Unit,
    onResolve: (DlqEntryEntity) -> Unit,
    onDelete: (DlqEntryEntity) -> Unit,
    onPurge: () -> Unit,
    onRecordTestCase: (String, String, String, Int, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var filter by remember { mutableStateOf("ALL") }
    var showClassifierSheet by remember { mutableStateOf(false) }

    val filtered = remember(entries, filter) {
        entries.filter { filter == "ALL" || it.errorClass == filter }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("dlq_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            InfoBanner(
                icon = Icons.Outlined.Lock,
                title = "Политика Zero-History (Рев. 2.0 §5.2)",
                body = "В DLQ запрещено поле text. Хранятся только payload_hash, код ошибки и source_message_id для повторного скачивания из MAX.",
                tone = BadgeTone.SUCCESS
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { showClassifierSheet = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dlq_classifier_button")
                ) {
                    Icon(Icons.Outlined.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Тест кода ошибки")
                }
                OutlinedButton(
                    onClick = onPurge,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dlq_purge_button")
                ) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Purge TTL")
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = listOf(
                    "ALL" to "Все (${entries.size})",
                    "RETRYABLE" to "Retryable",
                    "PERMANENT" to "Permanent",
                    "FALLBACK" to "Fallback"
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
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Inbox,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (entries.isEmpty()) "Очередь DLQ пуста" else "Нет записей для фильтра",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Все недоставленные метаданные появятся здесь с классификацией по полю code (включая HTTP 200 + success:false). Нажмите «Тест кода ошибки», чтобы проверить классификатор MAX/TG.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { entry ->
                    DlqEntryCard(
                        entry = entry,
                        onRetry = { onRetry(entry) },
                        onResolve = { onResolve(entry) },
                        onDelete = { onDelete(entry) }
                    )
                }
            }
        }
    }

    if (showClassifierSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showClassifierSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DlqClassifierSheet(
                onRecord = { dir, chatId, msgId, status, code ->
                    onRecordTestCase(dir, chatId, msgId, status, code)
                    showClassifierSheet = false
                },
                onClose = { showClassifierSheet = false }
            )
        }
    }
}

@Composable
private fun DlqEntryCard(
    entry: DlqEntryEntity,
    onRetry: () -> Unit,
    onResolve: () -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    val classification = remember(entry.httpStatus, entry.errorCode) {
        GatewayLogic.classifyError(entry.httpStatus, entry.errorCode)
    }
    val classTone = when (entry.errorClass) {
        "PERMANENT" -> BadgeTone.ERROR
        "FALLBACK" -> BadgeTone.WARNING
        else -> BadgeTone.PRIMARY
    }
    val statusTone = when (entry.status) {
        "RESOLVED" -> BadgeTone.SUCCESS
        "RETRIED" -> BadgeTone.INFO
        else -> BadgeTone.WARNING
    }

    GlassCard {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(text = entry.errorClass, tone = classTone)
                    StatusPill(text = "HTTP ${entry.httpStatus}", tone = BadgeTone.NEUTRAL)
                    if (entry.httpStatus == 200) {
                        StatusPill(text = "success:false", tone = BadgeTone.WARNING)
                    }
                }
                StatusPill(text = entry.status, tone = statusTone)
            }

            Text(
                text = entry.errorCode,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = classification.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${entry.idempotencyKey} · #${entry.payloadHash}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${entry.attempts}/${entry.maxAttempts} · ${fmt.format(Date(entry.createdAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onRetry,
                    enabled = entry.status != "RESOLVED",
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (entry.direction == "MAX_TO_TG") "Переотправить" else "Нет source API")
                }
                IconButton(onClick = onResolve, enabled = entry.status != "RESOLVED") {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = "Закрыть запись DLQ",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Удалить метаданные DLQ",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DlqClassifierSheet(
    onRecord: (String, String, String, Int, String) -> Unit,
    onClose: () -> Unit
) {
    var direction by remember { mutableStateOf("MAX_TO_TG") }
    var httpStatusText by remember { mutableStateOf("200") }
    var errorCode by remember { mutableStateOf("attachment.not.ready") }
    var chatId by remember { mutableStateOf("-70451209") }
    var messageId by remember { mutableStateOf("mid.98341") }

    val parsedStatus = httpStatusText.toIntOrNull() ?: 200
    val preview = remember(parsedStatus, errorCode) {
        GatewayLogic.classifyError(parsedStatus, errorCode)
    }

    val presets = listOf(
        Triple(200, "attachment.not.ready", "MAX 200 not.ready"),
        Triple(200, "errors.process.attachment.movie.not.owner", "Дефект видео MAX"),
        Triple(200, "chat.denied", "MAX chat.denied"),
        Triple(429, "rate_limit", "429 Retry-After"),
        Triple(400, "proto.payload", "proto.payload")
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Классификатор ошибок MAX / TG",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = "Проверяет реальную логику Рев. 2.0 §11 (HTTP 200 + success:false) и записывает только метаданные в DLQ.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets) { (status, code, label) ->
                FilterChip(
                    selected = parsedStatus == status && errorCode == code,
                    onClick = {
                        httpStatusText = status.toString()
                        errorCode = code
                    },
                    label = { Text(label) },
                    modifier = Modifier.height(48.dp)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = direction == "MAX_TO_TG",
                onClick = { direction = "MAX_TO_TG" },
                label = { Text("MAX → TG") },
                modifier = Modifier.height(48.dp)
            )
            FilterChip(
                selected = direction == "TG_TO_MAX",
                onClick = { direction = "TG_TO_MAX" },
                label = { Text("TG → MAX") },
                modifier = Modifier.height(48.dp)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = httpStatusText,
                onValueChange = { httpStatusText = it.filter(Char::isDigit).take(3) },
                label = { Text("HTTP статус") },
                singleLine = true,
                modifier = Modifier.weight(0.4f)
            )
            OutlinedTextField(
                value = errorCode,
                onValueChange = { errorCode = it },
                label = { Text("Поле code") },
                singleLine = true,
                modifier = Modifier.weight(0.6f)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = chatId,
                onValueChange = { chatId = it },
                label = { Text("source_chat_id") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = messageId,
                onValueChange = { messageId = it },
                label = { Text("source_message_id") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        InfoBanner(
            icon = Icons.Outlined.BugReport,
            title = "Класс: ${preview.errorClass.label}",
            body = "${preview.explanation}. Действие: ${preview.action}",
            tone = when (preview.errorClass.name) {
                "PERMANENT" -> BadgeTone.ERROR
                "FALLBACK" -> BadgeTone.WARNING
                else -> BadgeTone.PRIMARY
            }
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onClose,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Отмена")
            }
            Button(
                onClick = { onRecord(direction, chatId.ifBlank { "0" }, messageId.ifBlank { "0" }, parsedStatus, errorCode.ifBlank { "unknown" }) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("record_dlq_test_button")
            ) {
                Text("Записать в DLQ")
            }
        }
    }
}
