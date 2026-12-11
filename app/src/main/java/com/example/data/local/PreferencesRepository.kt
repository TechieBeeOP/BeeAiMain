package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ChatMode
import com.example.model.Modality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "bee_ai_preferences")

data class BeeAiPreferences(
  val isDarkTheme: Boolean = false,
  val chatMode: ChatMode = ChatMode.DIRECT,
  val modality: Modality = Modality.AUTO,
  val primaryModelId: String = "max",
  val secondaryModelId: String = "gemini-3.8-flash-high",
  val apiProviderId: String = "",
  val apiKey: String = "",
  val apiModel: String = "",
  val apiBaseUrl: String = "",
) {
  val hasApiKey: Boolean
    get() = apiKey.isNotBlank() && apiModel.isNotBlank()
}

class PreferencesRepository(private val context: Context) {
  private object Keys {
    val DARK_THEME = booleanPreferencesKey("dark_theme")
    val CHAT_MODE = stringPreferencesKey("chat_mode")
    val MODALITY = stringPreferencesKey("modality")
    val PRIMARY_MODEL = stringPreferencesKey("primary_model")
    val SECONDARY_MODEL = stringPreferencesKey("secondary_model")
    val API_PROVIDER = stringPreferencesKey("api_provider")
    val API_KEY = stringPreferencesKey("api_key")
    val API_MODEL = stringPreferencesKey("api_model")
    val API_BASE_URL = stringPreferencesKey("api_base_url")
  }

  val preferences: Flow<BeeAiPreferences> =
    context.dataStore.data.map { prefs ->
      BeeAiPreferences(
        isDarkTheme = prefs[Keys.DARK_THEME] ?: false,
        chatMode =
          prefs[Keys.CHAT_MODE]?.let { runCatching { ChatMode.valueOf(it) }.getOrNull() }
            ?: ChatMode.DIRECT,
        modality =
          prefs[Keys.MODALITY]?.let { runCatching { Modality.valueOf(it) }.getOrNull() }
            ?: Modality.AUTO,
        primaryModelId = prefs[Keys.PRIMARY_MODEL] ?: "max",
        secondaryModelId = prefs[Keys.SECONDARY_MODEL] ?: "gemini-3.8-flash-high",
        apiProviderId = prefs[Keys.API_PROVIDER].orEmpty(),
        apiKey = prefs[Keys.API_KEY].orEmpty(),
        apiModel = prefs[Keys.API_MODEL].orEmpty(),
        apiBaseUrl = prefs[Keys.API_BASE_URL].orEmpty(),
      )
    }

  suspend fun setDarkTheme(enabled: Boolean) {
    context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
  }

  suspend fun setChatMode(mode: ChatMode) {
    context.dataStore.edit { it[Keys.CHAT_MODE] = mode.name }
  }

  suspend fun setModality(modality: Modality) {
    context.dataStore.edit { it[Keys.MODALITY] = modality.name }
  }

  suspend fun setSelectedModels(primaryId: String, secondaryId: String) {
    context.dataStore.edit {
      it[Keys.PRIMARY_MODEL] = primaryId
      it[Keys.SECONDARY_MODEL] = secondaryId
    }
  }

  /** Saves the user's own API key. Stored on this device only, never in the repository. */
  suspend fun setApiConfig(providerId: String, apiKey: String, model: String, baseUrl: String) {
    context.dataStore.edit {
      it[Keys.API_PROVIDER] = providerId
      it[Keys.API_KEY] = apiKey
      it[Keys.API_MODEL] = model
      it[Keys.API_BASE_URL] = baseUrl
    }
  }

  suspend fun clearApiConfig() {
    context.dataStore.edit {
      it.remove(Keys.API_PROVIDER)
      it.remove(Keys.API_KEY)
      it.remove(Keys.API_MODEL)
      it.remove(Keys.API_BASE_URL)
    }
  }
}
