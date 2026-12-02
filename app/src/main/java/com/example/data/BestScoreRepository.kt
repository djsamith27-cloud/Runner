package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "temple_runner_prefs")

class BestScoreRepository(private val context: Context) {

    private val bestScoreKey = intPreferencesKey("tr_best")

    val bestScoreFlow: Flow<Int> = context.dataStore.data.map { prefs ->
        prefs[bestScoreKey] ?: 0
    }

    suspend fun saveBestScore(score: Int) {
        context.dataStore.edit { prefs ->
            val current = prefs[bestScoreKey] ?: 0
            if (score > current) {
                prefs[bestScoreKey] = score
            }
        }
    }
}
