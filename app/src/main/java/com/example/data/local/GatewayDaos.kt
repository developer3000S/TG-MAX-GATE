package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMappingDao {
    @Query("SELECT * FROM chat_mappings ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ChatMappingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(mapping: ChatMappingEntity): Long

    @Update
    suspend fun update(mapping: ChatMappingEntity)

    @Delete
    suspend fun delete(mapping: ChatMappingEntity)

    @Query("DELETE FROM chat_mappings WHERE expiresAt < :now")
    suspend fun purgeExpired(now: Long): Int
}

@Dao
interface DlqDao {
    @Query("SELECT * FROM dlq_entries ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DlqEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: DlqEntryEntity): Long

    @Update
    suspend fun update(entry: DlqEntryEntity)

    @Delete
    suspend fun delete(entry: DlqEntryEntity)

    @Query("DELETE FROM dlq_entries WHERE expiresAt < :now")
    suspend fun purgeExpired(now: Long): Int
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM admin_audit_log ORDER BY timestamp DESC LIMIT 200")
    fun observeAll(): Flow<List<AuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: AuditLogEntity)

    @Query("DELETE FROM admin_audit_log WHERE timestamp < :cutoff")
    suspend fun purgeOlderThan(cutoff: Long): Int
}

@Dao
interface EgressRuleDao {
    @Query("SELECT * FROM egress_rules ORDER BY ruleType ASC, id ASC")
    fun observeAll(): Flow<List<EgressRuleEntity>>

    @Query("SELECT COUNT(*) FROM egress_rules")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<EgressRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: EgressRuleEntity): Long

    @Update
    suspend fun update(rule: EgressRuleEntity)

    @Delete
    suspend fun delete(rule: EgressRuleEntity)

    @Query("UPDATE egress_rules SET blockedCount = blockedCount + 1 WHERE id = :id")
    suspend fun incrementBlocked(id: Long)
}

@Dao
interface FallbackPolicyDao {
    @Query("SELECT * FROM fallback_policies ORDER BY id ASC")
    fun observeAll(): Flow<List<FallbackPolicyEntity>>

    @Query("SELECT COUNT(*) FROM fallback_policies")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(policies: List<FallbackPolicyEntity>)

    @Update
    suspend fun update(policy: FallbackPolicyEntity)
}

@Dao
interface ChecklistDao {
    @Query("SELECT * FROM checklist_items ORDER BY category ASC, id ASC")
    fun observeAll(): Flow<List<ChecklistItemEntity>>

    @Query("SELECT COUNT(*) FROM checklist_items")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ChecklistItemEntity>)

    @Query("UPDATE checklist_items SET isChecked = :checked WHERE id = :id")
    suspend fun setChecked(id: String, checked: Boolean)
}

@Dao
interface DiscoveredChatDao {
    @Query("SELECT * FROM discovered_chats ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DiscoveredChatEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DiscoveredChatEntity>)

    @Query("DELETE FROM discovered_chats WHERE updatedAt < :cutoff")
    suspend fun purgeOlderThan(cutoff: Long): Int
}
