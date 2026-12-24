package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        ChatMappingEntity::class,
        DlqEntryEntity::class,
        AuditLogEntity::class,
        EgressRuleEntity::class,
        FallbackPolicyEntity::class,
        ChecklistItemEntity::class,
        DiscoveredChatEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class GatewayDatabase : RoomDatabase() {
    abstract fun chatMappingDao(): ChatMappingDao
    abstract fun dlqDao(): DlqDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun egressRuleDao(): EgressRuleDao
    abstract fun fallbackPolicyDao(): FallbackPolicyDao
    abstract fun checklistDao(): ChecklistDao
    abstract fun discoveredChatDao(): DiscoveredChatDao

    companion object {
        @Volatile
        private var INSTANCE: GatewayDatabase? = null

        fun getInstance(context: Context): GatewayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GatewayDatabase::class.java,
                    "maxtg_gateway_metadata.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { db ->
                        INSTANCE = db
                        CoroutineScope(Dispatchers.IO).launch {
                            ensureSeeded(db)
                        }
                    }
            }
        }

        private suspend fun ensureSeeded(db: GatewayDatabase) {
            runCatching {
                val sqlDb = db.openHelper.writableDatabase
                sqlDb.execSQL("DELETE FROM egress_rules WHERE pattern = 'platform-api2.max.ru'")
                sqlDb.execSQL("DELETE FROM checklist_items WHERE id IN ('max_1','max_2','max_3','max_4','max_5')")
            }
            if (db.egressRuleDao().count() == 0) {
                db.egressRuleDao().insertAll(SpecSeedData.egressRules)
            }
            if (db.fallbackPolicyDao().count() == 0) {
                db.fallbackPolicyDao().insertAll(SpecSeedData.fallbackPolicies)
            }
            if (db.checklistDao().count() == 0) {
                db.checklistDao().insertAll(SpecSeedData.checklistItems)
                db.auditLogDao().insert(
                    AuditLogEntity(
                        actor = "Система",
                        action = "INIT_SPEC_V3",
                        target = "Конфигурация Ревизии 3.0",
                        detail = "Загружены allowlist egress, матрица конвертации (16 типов) и чек-лист production (15 пунктов)",
                        severity = "INFO"
                    )
                )
            }
        }
    }
}
