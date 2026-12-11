package com.mimo.journal.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.mimoSettings by preferencesDataStore("mimo-settings")

internal data class Settings(
    val echo: Boolean = true, val lock: Boolean = false,
    val widgetGuideSeen: Boolean = false
)

internal class SettingsStore(context: Context) {
    private val store = context.mimoSettings
    private val echo = booleanPreferencesKey("echo")
    private val lock = booleanPreferencesKey("lock_app")

    private val widgetGuide = booleanPreferencesKey("widget_guide_seen")

    val flow = store.data.map {
        Settings(it[echo] ?: true, it[lock] ?: false, it[widgetGuide] ?: false)
    }

    suspend fun markWidgetGuideSeen() { store.edit { it[widgetGuide] = true } }
    suspend fun setEcho(value: Boolean) { store.edit { it[echo] = value } }
    suspend fun setLock(value: Boolean) { store.edit { it[lock] = value } }
}
