package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.EgressTestOutcome
import com.example.data.local.ChecklistItemEntity
import com.example.data.local.EgressRuleEntity
import com.example.data.local.FallbackPolicyEntity
import com.example.ui.components.BadgeTone
import com.example.ui.components.GlassCard
import com.example.ui.components.InfoBanner
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill

@Composable
fun SecurityScreen(
    egressRules: List<EgressRuleEntity>,
    egressTestOutcome: EgressTestOutcome?,
    fallbackPolicies: List<FallbackPolicyEntity>,
    checklistItems: List<ChecklistItemEntity>,
    onTestHost: (String) -> Unit,
    onAddRule: (String, String, String, String) -> Unit,
    onToggleRule: (EgressRuleEntity) -> Unit,
    onDeleteRule: (EgressRuleEntity) -> Unit,
    onCycleFallback: (FallbackPolicyEntity) -> Unit,
    onToggleChecklist: (ChecklistItemEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val tabs = listOf("Egress", "Матрица", "Чек-лист")

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("security_screen")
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
                    text = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                )
            }
        }

        when (tabIndex) {
            0 -> EgressTab(
                rules = egressRules,
                testOutcome = egressTestOutcome,
                onTestHost = onTestHost,
                onAddRule = onAddRule,
                onToggleRule = onToggleRule,
                onDeleteRule = onDeleteRule
            )
            1 -> FallbackMatrixTab(
                policies = fallbackPolicies,
                onCyclePolicy = onCycleFallback
            )
            else -> ChecklistTab(
                items = checklistItems,
                onToggle = onToggleChecklist
            )
        }
    }
}

@Composable
private fun EgressTab(
    rules: List<EgressRuleEntity>,
    testOutcome: EgressTestOutcome?,
    onTestHost: (String) -> Unit,
    onAddRule: (String, String, String, String) -> Unit,
    onToggleRule: (EgressRuleEntity) -> Unit,
    onDeleteRule: (EgressRuleEntity) -> Unit
) {
    var hostInput by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val allowed = remember(rules) { rules.filter { it.ruleType == "ALLOW" } }
    val blocked = remember(rules) { rules.filter { it.ruleType == "BLOCK" } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Проверка исходящего хоста (deny-by-default)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            placeholder = { Text("tracker-api.vk-analytics.ru") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("egress_host_input")
                        )
                        Button(
                            onClick = { onTestHost(hostInput) },
                            enabled = hostInput.isNotBlank(),
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("egress_test_button")
                        ) {
                            Text("Тест")
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "platform-api2.max.ru",
                            "tracker-api.vk-analytics.ru",
                            "fcm.googleapis.com",
                            "cdn.example.ru"
                        ).forEach { sample ->
                            item {
                                FilterChip(
                                    selected = hostInput == sample,
                                    onClick = {
                                        hostInput = sample
                                        onTestHost(sample)
                                    },
                                    label = { Text(sample) },
                                    modifier = Modifier.height(48.dp)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = testOutcome != null) {
                        testOutcome?.let { res ->
                            InfoBanner(
                                icon = if (res.allowed) Icons.Outlined.CheckCircle else Icons.Outlined.Block,
                                title = if (res.allowed) "РАЗРЕШЁН: ${res.host}" else "ЗАБЛОКИРОВАН: ${res.host}",
                                body = res.reason,
                                tone = if (res.allowed) BadgeTone.SUCCESS else BadgeTone.ERROR
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Allowlist (${allowed.size})",
                actionLabel = "+ Хост",
                onAction = { showAddDialog = true }
            )
        }

        items(allowed, key = { it.id }) { rule ->
            EgressRuleCard(
                rule = rule,
                onToggle = { onToggleRule(rule) },
                onDelete = { onDeleteRule(rule) }
            )
        }

        item {
            SectionHeader(title = "Запрещённая телеметрия (${blocked.size})")
        }

        items(blocked, key = { it.id }) { rule ->
            EgressRuleCard(
                rule = rule,
                onToggle = { onToggleRule(rule) },
                onDelete = { onDeleteRule(rule) }
            )
        }
    }

    if (showAddDialog) {
        AddEgressRuleDialog(
            onAdd = { pattern, port, purpose, type ->
                onAddRule(pattern, port, purpose, type)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }
}

@Composable
private fun EgressRuleCard(
    rule: EgressRuleEntity,
    onToggle: () -> Unit,
    onDelete: () -> Unit
) {
    val isAllow = rule.ruleType == "ALLOW"
    GlassCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        text = if (isAllow) "ALLOW" else "BLOCK",
                        tone = if (isAllow) BadgeTone.SUCCESS else BadgeTone.ERROR
                    )
                    StatusPill(text = rule.port, tone = BadgeTone.NEUTRAL)
                    if (rule.blockedCount > 0) {
                        StatusPill(text = "×${rule.blockedCount}", tone = BadgeTone.WARNING)
                    }
                }
                Text(
                    text = rule.pattern,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = rule.purpose,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!rule.isSystemDefault) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Удалить правило egress",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Switch(
                checked = rule.isEnabled,
                onCheckedChange = { onToggle() }
            )
        }
    }
}

@Composable
private fun AddEgressRuleDialog(
    onAdd: (String, String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var pattern by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("443/tcp") }
    var purpose by remember { mutableStateOf("") }
    var ruleType by remember { mutableStateOf("ALLOW") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новое правило egress") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = ruleType == "ALLOW",
                        onClick = { ruleType = "ALLOW" },
                        label = { Text("ALLOW") },
                        modifier = Modifier.height(48.dp)
                    )
                    FilterChip(
                        selected = ruleType == "BLOCK",
                        onClick = { ruleType = "BLOCK" },
                        label = { Text("BLOCK") },
                        modifier = Modifier.height(48.dp)
                    )
                }
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("Домен или *.шаблон") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    label = { Text("Порт") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    label = { Text("Назначение (аудит)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(pattern, port, purpose, ruleType) },
                enabled = pattern.isNotBlank()
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
private fun FallbackMatrixTab(
    policies: List<FallbackPolicyEntity>,
    onCyclePolicy: (FallbackPolicyEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            InfoBanner(
                icon = Icons.Outlined.SwapHoriz,
                title = "Контракт деградации (Рев. 2.0 §4 + Рев. 3.0 §3.5)",
                body = "Нажмите на карточку, чтобы переключить политику: PROXY → FALLBACK → BLOCK. Изменение логируется в аудит.",
                tone = BadgeTone.PRIMARY
            )
        }
        items(policies, key = { it.id }) { policy ->
            val (label, tone) = when (policy.mode) {
                "PROXY" -> "PROXY" to BadgeTone.SUCCESS
                "FALLBACK" -> "FALLBACK" to BadgeTone.WARNING
                else -> "BLOCK" to BadgeTone.ERROR
            }
            GlassCard(onClick = { onCyclePolicy(policy) }) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = policy.messageType,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        StatusPill(text = label, tone = tone, dot = true)
                    }
                    Text(
                        text = "TG → MAX: ${policy.tgToMaxRule}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "MAX → TG: ${policy.maxToTgRule}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ChecklistTab(
    items: List<ChecklistItemEntity>,
    onToggle: (ChecklistItemEntity) -> Unit
) {
    val done = items.count { it.isChecked }
    val progress = if (items.isEmpty()) 0f else done.toFloat() / items.size

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            GlassCard {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Готовность к production",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${(progress * 100).toInt()}% ($done/${items.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = MaterialTheme.colorScheme.secondary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )
                }
            }
        }

        items(items, key = { it.id }) { item ->
            val catTone = when (item.category) {
                "MAX" -> BadgeTone.PRIMARY
                "EGRESS" -> BadgeTone.ERROR
                "PRIVACY" -> BadgeTone.INFO
                else -> BadgeTone.SUCCESS
            }
            GlassCard(onClick = { onToggle(item) }) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = item.isChecked,
                        onCheckedChange = { onToggle(item) }
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(text = item.category, tone = catTone)
                            StatusPill(text = item.specRef, tone = BadgeTone.NEUTRAL)
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.isChecked) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }
    }
}
