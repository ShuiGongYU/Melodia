package com.lin0721.linmusic.desktop.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lin0721.linmusic.core.log.AppLogger
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

private const val TAG = "LocalLibraryPrefs"

// 桌面本地曲库的来源与扫描过滤偏好
class LocalLibraryPreferences(private val dataStore: DataStore<Preferences>) {

    companion object {
        const val STORE_NAME = "local_library_prefs"

        private val KEY_SOURCES = stringPreferencesKey("library_sources")
        private val KEY_SCAN_FILTER = stringPreferencesKey("scan_filter")
        private val json = Json { ignoreUnknownKeys = true }
    }

    suspend fun loadSources(): LocalLibrarySources = decodeSources(dataStore.data.first()[KEY_SOURCES])

    suspend fun updateSources(transform: (LocalLibrarySources) -> LocalLibrarySources): LocalLibrarySources {
        var updated = LocalLibrarySources()
        dataStore.edit { prefs ->
            updated = transform(decodeSources(prefs[KEY_SOURCES]))
            prefs[KEY_SOURCES] = json.encodeToString(LocalLibrarySources.serializer(), updated)
        }
        return updated
    }

    suspend fun loadFilter(): LocalScanFilter = decodeFilter(dataStore.data.first()[KEY_SCAN_FILTER])

    suspend fun saveFilter(filter: LocalScanFilter) {
        dataStore.edit { prefs ->
            prefs[KEY_SCAN_FILTER] = json.encodeToString(LocalScanFilter.serializer(), filter)
        }
    }

    private fun decodeSources(raw: String?): LocalLibrarySources {
        if (raw.isNullOrBlank()) return LocalLibrarySources()
        return runCatching { json.decodeFromString(LocalLibrarySources.serializer(), raw) }
            .onFailure { AppLogger.w(TAG, "音乐库来源反序列化失败", it) }
            .getOrDefault(LocalLibrarySources())
    }

    private fun decodeFilter(raw: String?): LocalScanFilter {
        if (raw.isNullOrBlank()) return LocalScanFilter()
        return runCatching { json.decodeFromString(LocalScanFilter.serializer(), raw) }
            .onFailure { AppLogger.w(TAG, "扫描过滤设置反序列化失败", it) }
            .getOrDefault(LocalScanFilter())
    }
}
