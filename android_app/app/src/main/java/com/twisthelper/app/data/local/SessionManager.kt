package com.twisthelper.app.data.local

import android.content.Context
import com.twisthelper.app.data.model.AccountSession
import com.twisthelper.app.data.model.AppSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SessionManager(context: Context) {
    private val prefs = context.getSharedPreferences("twist_helper_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    companion object {
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_PHONE = "active_phone"
        private const val KEY_SETTINGS = "app_settings"
    }

    fun getAccounts(): List<AccountSession> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AccountSession>>(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getActiveAccount(): AccountSession? {
        val accounts = getAccounts()
        if (accounts.isEmpty()) return null
        val activePhone = prefs.getString(KEY_ACTIVE_PHONE, null)
        return accounts.firstOrNull { it.phone == activePhone } ?: accounts.first()
    }

    fun saveOrUpdateAccount(account: AccountSession, setActive: Boolean = true) {
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.phone == account.phone }
        if (idx >= 0) {
            current[idx] = account
        } else {
            current.add(account)
        }
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(current)).apply()
        if (setActive) {
            prefs.edit().putString(KEY_ACTIVE_PHONE, account.phone).apply()
        }
    }

    fun switchActiveAccount(phone: String) {
        prefs.edit().putString(KEY_ACTIVE_PHONE, phone).apply()
    }

    fun removeAccount(phone: String) {
        val remaining = getAccounts().filterNot { it.phone == phone }
        prefs.edit().putString(KEY_ACCOUNTS, json.encodeToString(remaining)).apply()
        val active = prefs.getString(KEY_ACTIVE_PHONE, null)
        if (active == phone) {
            val nextPhone = remaining.firstOrNull()?.phone
            prefs.edit().putString(KEY_ACTIVE_PHONE, nextPhone).apply()
        }
    }

    fun getSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return try {
            json.decodeFromString<AppSettings>(raw)
        } catch (_: Exception) {
            AppSettings()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings): AppSettings {
        val updated = transform(getSettings())
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
        return updated
    }
}
