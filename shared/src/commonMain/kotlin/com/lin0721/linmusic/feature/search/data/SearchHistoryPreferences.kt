package com.lin0721.linmusic.feature.search.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val TAG = "SearchHistoryPreferences"
private const val MAX_HISTORY_SIZE = 20

// 本地搜索历史持久化，有序（最近优先）、去重、限量；按当前平台与活跃账号隔离，未登录用独立匿名键
class SearchHistoryPreferences(
    private val dataStore: DataStore<Preferences>,
    private val userPreferences: UserPreferences? = null
) {

    private sealed interface HistoryScope {
        data class Netease(val uid: Long) : HistoryScope
        data class Kugou(val uid: String) : HistoryScope
        data object Anon : HistoryScope

        fun toKey(): Preferences.Key<String> = when (this) {
            is Netease -> stringPreferencesKey("search_history_$uid")
            is Kugou -> stringPreferencesKey("search_history_kugou_$uid")
            Anon -> stringPreferencesKey("search_history_anon")
        }
    }

    companion object {
        private val KEY_HISTORY = stringPreferencesKey("search_history")
        private val json = Json { ignoreUnknownKeys = true }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val history: Flow<List<String>> = if (userPreferences == null) {
        dataStore.data.map { prefs -> decode(prefs[KEY_HISTORY]) }
    } else {
        activeScopeFlow(userPreferences)
            .flatMapLatest { scope ->
                flow {
                    if (scope != HistoryScope.Anon) migrateLegacyIfNeeded(scope)
                    val key = scope.toKey()
                    emitAll(dataStore.data.map { prefs -> decode(prefs[key]) })
                }
            }
    }

    suspend fun addKeyword(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val scope = currentScope()
        dataStore.edit { prefs ->
            val key = activeKeyInTransaction(prefs, scope)
            val current = decode(prefs[key])
            val updated = (listOf(trimmed) + current.filterNot { it == trimmed }).take(MAX_HISTORY_SIZE)
            prefs[key] = json.encodeToString(updated)
        }
    }

    suspend fun removeKeyword(keyword: String) {
        val scope = currentScope()
        dataStore.edit { prefs ->
            val key = activeKeyInTransaction(prefs, scope)
            val current = decode(prefs[key])
            prefs[key] = json.encodeToString(current.filterNot { it == keyword })
        }
    }

    suspend fun clear() {
        val scope = currentScope()
        dataStore.edit { prefs ->
            val key = activeKeyInTransaction(prefs, scope)
            prefs.remove(key)
        }
    }

    private fun activeScopeFlow(prefs: UserPreferences): Flow<HistoryScope> =
        combine(prefs.currentPlatform, prefs.activeAccountsByPlatform) { platform, activeAccounts ->
            resolveScope(platform, activeAccounts)
        }.distinctUntilChanged()

    private suspend fun currentScope(): HistoryScope {
        val prefs = userPreferences ?: return HistoryScope.Anon
        return activeScopeFlow(prefs).first()
    }

    private fun resolveScope(
        platform: MusicPlatform,
        activeAccounts: Map<MusicPlatform, StoredAccount>
    ): HistoryScope {
        val neteaseUid = activeAccounts[MusicPlatform.NETEASE]?.uid
        val kugouUid = activeAccounts[MusicPlatform.KUGOU]?.effectivePlatformUid?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            kugouUid != null && (platform == MusicPlatform.KUGOU || neteaseUid == null) ->
                HistoryScope.Kugou(kugouUid)
            neteaseUid != null ->
                HistoryScope.Netease(neteaseUid)
            else ->
                HistoryScope.Anon
        }
    }

    private suspend fun migrateLegacyIfNeeded(scope: HistoryScope) {
        val current = dataStore.data.first()
        if (!current.contains(KEY_HISTORY)) return
        dataStore.edit { prefs ->
            migrateLegacyInTransaction(prefs, scope)
        }
    }

    private fun activeKeyInTransaction(
        prefs: MutablePreferences,
        scope: HistoryScope
    ): Preferences.Key<String> {
        if (userPreferences == null) return KEY_HISTORY
        if (scope != HistoryScope.Anon) migrateLegacyInTransaction(prefs, scope)
        return scope.toKey()
    }

    private fun migrateLegacyInTransaction(
        prefs: MutablePreferences,
        scope: HistoryScope
    ) {
        val legacy = prefs[KEY_HISTORY] ?: return
        val targetKey = scope.toKey()
        if (!prefs.contains(targetKey)) {
            prefs[targetKey] = legacy
        }
        prefs.remove(KEY_HISTORY)
    }

    private fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }
            .onFailure { AppLogger.w(TAG, "搜索历史反序列化失败", it) }
            .getOrDefault(emptyList())
    }
}
