package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Strictly zero-history entities (Rev 2.0 §5 & Rev 3.0).
 * Message bodies are NEVER stored in the database.
 */

@Entity(tableName = "chat_mappings")
data class ChatMappingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val maxChatId: String,
    val tgChatId: String,
    val chatType: String,       // "GROUP", "CHANNEL", "BOT_DIALOG"
    val direction: String,      // "BIDIRECTIONAL", "MAX_TO_TG", "TG_TO_MAX", "DISABLED"
    val linkCode: String = "",
    val hasAdminReadAll: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000
)

@Entity(tableName = "dlq_entries")
data class DlqEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val idempotencyKey: String,
    val direction: String,          // "MAX_TO_TG" or "TG_TO_MAX"
    val sourceChatId: String,
    val sourceMessageId: String,
    val payloadHash: String,        // SHA-256 prefix only; NO text body!
    val httpStatus: Int,
    val errorCode: String,
    val errorClass: String,         // "RETRYABLE", "PERMANENT", "FALLBACK"
    val attempts: Int,
    val maxAttempts: Int = 12,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 30L * 24 * 60 * 60 * 1000,
    val status: String = "PENDING"  // "PENDING", "RETRIED", "RESOLVED"
)

@Entity(tableName = "admin_audit_log")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val actor: String = "Администратор",
    val action: String,
    val target: String,
    val detail: String,
    val severity: String = "INFO",  // "INFO", "WARN", "SECURITY"
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "egress_rules")
data class EgressRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,
    val port: String,
    val purpose: String,
    val ruleType: String,           // "ALLOW" or "BLOCK"
    val isEnabled: Boolean = true,
    val isSystemDefault: Boolean = true,
    val blockedCount: Int = 0
)

@Entity(tableName = "fallback_policies")
data class FallbackPolicyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageType: String,
    val tgToMaxRule: String,
    val maxToTgRule: String,
    val mode: String,               // "PROXY", "FALLBACK", "BLOCK"
    val isLossy: Boolean = false
)

@Entity(tableName = "checklist_items")
data class ChecklistItemEntity(
    @PrimaryKey val id: String,
    val category: String,           // "MAX", "SECURITY", "PRIVACY", "EGRESS"
    val title: String,
    val specRef: String,
    val isChecked: Boolean = false
)

@Entity(tableName = "discovered_chats")
data class DiscoveredChatEntity(
    @PrimaryKey val uniqueKey: String, // "${platform}_${chatId}"
    val platform: String,              // "MAX" or "TELEGRAM"
    val chatId: String,
    val title: String,
    val chatType: String,              // "GROUP", "CHANNEL", "BOT_DIALOG"
    val source: String,                // "WEB_SESSION", "EXISTING_MAPPING"
    val detail: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)
