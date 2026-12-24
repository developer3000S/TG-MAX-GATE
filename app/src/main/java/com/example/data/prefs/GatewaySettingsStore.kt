package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.MessengerTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.gatewayDataStore by preferencesDataStore(name = "gateway_settings")

data class GatewaySettings(
    val connectionMode: String = "USER_WEB",     // "USER_WEB", "BOT_DIRECT", or "VPS_ADMIN"
    val vpsBaseUrl: String = "",
    val vpsAdminToken: String = "",
    val tgBotToken: String = "",
    val tgWebhookSecret: String = "",
    val maxRpsLimit: Int = 20,
    val tmpfsQuotaMb: Int = 2048,
    val metadataTtlDays: Int = 30,
    val maxRetryAttempts: Int = 12,
    val egressDenyByDefault: Boolean = true,
    val maxWebLoggedIn: Boolean = false,
    val tgWebLoggedIn: Boolean = false
)

class GatewaySettingsStore(private val context: Context) {
    private object Keys {
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val VPS_BASE_URL = stringPreferencesKey("vps_base_url")
        val VPS_ADMIN_TOKEN = stringPreferencesKey("vps_admin_token")
        val TG_BOT_TOKEN = stringPreferencesKey("tg_bot_token")
        val TG_WEBHOOK_SECRET = stringPreferencesKey("tg_webhook_secret")
        val MAX_RPS_LIMIT = intPreferencesKey("max_rps_limit")
        val TMPFS_QUOTA_MB = intPreferencesKey("tmpfs_quota_mb")
        val METADATA_TTL_DAYS = intPreferencesKey("metadata_ttl_days")
        val MAX_RETRY_ATTEMPTS = intPreferencesKey("max_retry_attempts")
        val EGRESS_DENY_BY_DEFAULT = booleanPreferencesKey("egress_deny_by_default")
        val MAX_WEB_LOGGED_IN = booleanPreferencesKey("max_web_logged_in")
        val TG_WEB_LOGGED_IN = booleanPreferencesKey("tg_web_logged_in")
    }

    val settingsFlow: Flow<GatewaySettings> = context.gatewayDataStore.data.map { prefs ->
        GatewaySettings(
            connectionMode = prefs[Keys.CONNECTION_MODE] ?: "USER_WEB",
            vpsBaseUrl = prefs[Keys.VPS_BASE_URL] ?: "",
            vpsAdminToken = prefs[Keys.VPS_ADMIN_TOKEN] ?: "",
            tgBotToken = prefs[Keys.TG_BOT_TOKEN] ?: "",
            tgWebhookSecret = prefs[Keys.TG_WEBHOOK_SECRET] ?: "",
            maxRpsLimit = prefs[Keys.MAX_RPS_LIMIT] ?: 20,
            tmpfsQuotaMb = prefs[Keys.TMPFS_QUOTA_MB] ?: 2048,
            metadataTtlDays = prefs[Keys.METADATA_TTL_DAYS] ?: 30,
            maxRetryAttempts = prefs[Keys.MAX_RETRY_ATTEMPTS] ?: 12,
            egressDenyByDefault = prefs[Keys.EGRESS_DENY_BY_DEFAULT] ?: true,
            maxWebLoggedIn = prefs[Keys.MAX_WEB_LOGGED_IN] ?: false,
            tgWebLoggedIn = prefs[Keys.TG_WEB_LOGGED_IN] ?: false
        )
    }

    suspend fun save(settings: GatewaySettings) {
        context.gatewayDataStore.edit { prefs ->
            prefs[Keys.CONNECTION_MODE] = settings.connectionMode
            prefs[Keys.VPS_BASE_URL] = settings.vpsBaseUrl
            prefs[Keys.VPS_ADMIN_TOKEN] = settings.vpsAdminToken
            prefs[Keys.TG_BOT_TOKEN] = settings.tgBotToken
            prefs[Keys.TG_WEBHOOK_SECRET] = settings.tgWebhookSecret
            prefs[Keys.MAX_RPS_LIMIT] = settings.maxRpsLimit
            prefs[Keys.TMPFS_QUOTA_MB] = settings.tmpfsQuotaMb
            prefs[Keys.METADATA_TTL_DAYS] = settings.metadataTtlDays
            prefs[Keys.MAX_RETRY_ATTEMPTS] = settings.maxRetryAttempts
            prefs[Keys.EGRESS_DENY_BY_DEFAULT] = settings.egressDenyByDefault
        }
    }

    suspend fun setSessionLoggedIn(target: MessengerTarget, loggedIn: Boolean) {
        context.gatewayDataStore.edit { prefs ->
            when (target) {
                MessengerTarget.MAX -> prefs[Keys.MAX_WEB_LOGGED_IN] = loggedIn
                MessengerTarget.TELEGRAM -> prefs[Keys.TG_WEB_LOGGED_IN] = loggedIn
            }
        }
    }
}
