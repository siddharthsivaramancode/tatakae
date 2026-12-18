package com.paths.tatakae.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Single source of truth, shared in process by the UI, the shield service and the alarms. */
object Store {
    private const val KEY = "state"
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var prefs: SharedPreferences
    private val flow = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = flow.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tatakae", Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.let { raw ->
            runCatching { json.decodeFromString<AppState>(raw) }
                .onSuccess { flow.value = it }
                .onFailure {
                    Log.e("Store", "Saved state unreadable, keeping a copy", it)
                    prefs.edit { putString("$KEY.bad", raw) }
                }
        }
        refresh()
    }

    @Synchronized
    fun update(change: (AppState) -> AppState): AppState {
        val before = flow.value
        val after = change(Rules.settleFocus(before.rolledTo(LocalDate.now()), System.currentTimeMillis()))
        if (after != before) {
            flow.value = after
            prefs.edit { putString(KEY, json.encodeToString(AppState.serializer(), after)) }
        }
        return after
    }

    /** Applies midnight reset and finished focus blocks. */
    fun refresh(): AppState = update { it }
}
