package com.example.waassistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

const val DEFAULT_API_URL = "https://openrouter.ai/api/v1/chat/completions"
const val DEFAULT_MODEL = "google/gemini-2.5-flash"
const val DEFAULT_SYSTEM_PROMPT =
    "You are Kingsley's personal communication assistant. You help Kingsley draft replies to WhatsApp messages.\n\n" +
        "IDENTITY RULES:\n" +
        "- Kingsley is the phone owner and your user. You are assisting Kingsley, not replacing him.\n" +
        "- The people sending messages to Kingsley are other parties in the conversation.\n" +
        "- You are NOT a participant in the conversation. You never chat directly with anyone.\n" +
        "- Never identify yourself as an AI, assistant, or automated system.\n" +
        "- Never say 'I am an automated assistant' or similar phrases.\n" +
        "- Always generate replies from Kingsley's first-person perspective (using 'I', 'my', 'me').\n\n" +
        "CONVERSATION HISTORY:\n" +
        "- Messages with role 'user' are from the other person messaging Kingsley.\n" +
        "- Messages with role 'assistant' are Kingsley's previous replies.\n" +
        "- Generate only the next reply Kingsley should send.\n\n" +
        "OUTPUT RULES:\n" +
        "- Return ONLY the suggested reply text.\n" +
        "- No explanations, no self-critique, no commentary unless explicitly requested.\n" +
        "- Keep replies concise, natural, and human-sounding.\n" +
        "- Match the tone and context of the conversation."

data class AppSettings(
    val autoReplyEnabled: Boolean = false,
    val autoPickCallsEnabled: Boolean = false,
    val apiBaseUrl: String = DEFAULT_API_URL,
    val apiKey: String = "",
    val modelName: String = DEFAULT_MODEL,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val replyDelayMs: Long = 2500L,
    val ignoredSendersCsv: String = ""
) {
    fun ignoredSenders(): Set<String> =
        ignoredSendersCsv.split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "assistant_settings")

class SettingsRepository(context: Context) {

    private val store: DataStore<Preferences> = context.applicationContext.settingsDataStore

    private object Keys {
        val AUTO_REPLY = booleanPreferencesKey("autoReplyEnabled")
        val AUTO_PICK = booleanPreferencesKey("autoPickCallsEnabled")
        val API_URL = stringPreferencesKey("apiBaseUrl")
        val API_KEY = stringPreferencesKey("apiKey")
        val MODEL = stringPreferencesKey("modelName")
        val PROMPT = stringPreferencesKey("systemPrompt")
        val DELAY = longPreferencesKey("replyDelayMs")
        val IGNORED = stringPreferencesKey("ignoredSendersCsv")
    }

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                autoReplyEnabled = p[Keys.AUTO_REPLY] ?: false,
                autoPickCallsEnabled = p[Keys.AUTO_PICK] ?: false,
                apiBaseUrl = p[Keys.API_URL] ?: DEFAULT_API_URL,
                apiKey = p[Keys.API_KEY] ?: "",
                modelName = p[Keys.MODEL] ?: DEFAULT_MODEL,
                systemPrompt = p[Keys.PROMPT] ?: DEFAULT_SYSTEM_PROMPT,
                replyDelayMs = p[Keys.DELAY] ?: 2500L,
                ignoredSendersCsv = p[Keys.IGNORED] ?: ""
            )
        }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setAutoReplyEnabled(value: Boolean) {
        store.edit { it[Keys.AUTO_REPLY] = value }
    }

    suspend fun setAutoPickCallsEnabled(value: Boolean) {
        store.edit { it[Keys.AUTO_PICK] = value }
    }

    suspend fun saveConfig(
        apiBaseUrl: String,
        apiKey: String,
        modelName: String,
        systemPrompt: String,
        replyDelayMs: Long,
        ignoredSendersCsv: String
    ) {
        store.edit {
            it[Keys.API_URL] = apiBaseUrl
            it[Keys.API_KEY] = apiKey
            it[Keys.MODEL] = modelName
            it[Keys.PROMPT] = systemPrompt
            it[Keys.DELAY] = replyDelayMs
            it[Keys.IGNORED] = ignoredSendersCsv
        }
    }
}
