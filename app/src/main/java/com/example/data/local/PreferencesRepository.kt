package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ApiProvider
import com.example.model.ChatMode
import com.example.model.DirectApiConfig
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
  val savedConfigs: Map<String, DirectApiConfig> = emptyMap(),
) {
  val hasApiKey: Boolean
    get() = savedConfigs.values.any { it.isUsable } || (apiKey.isNotBlank() && apiModel.isNotBlank())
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

    fun providerKey(providerId: String) = stringPreferencesKey("vault_key_$providerId")
    fun providerModel(providerId: String) = stringPreferencesKey("vault_model_$providerId")
    fun providerBaseUrl(providerId: String) = stringPreferencesKey("vault_url_$providerId")
  }

  val preferences: Flow<BeeAiPreferences> =
    context.dataStore.data.map { prefs ->
      val legacyProviderId = prefs[Keys.API_PROVIDER].orEmpty()
      val legacyKey = prefs[Keys.API_KEY].orEmpty()
      val legacyModel = prefs[Keys.API_MODEL].orEmpty()
      val legacyUrl = prefs[Keys.API_BASE_URL].orEmpty()

      val vaultMap = mutableMapOf<String, DirectApiConfig>()
      for (provider in ApiProvider.entries) {
        val k = prefs[Keys.providerKey(provider.id)].orEmpty()
        val m = prefs[Keys.providerModel(provider.id)].orEmpty()
        val u = prefs[Keys.providerBaseUrl(provider.id)].orEmpty()
        if (k.isNotBlank() && m.isNotBlank()) {
          vaultMap[provider.id] =
            DirectApiConfig(
              provider = provider,
              apiKey = k,
              model = m,
              baseUrl = u.ifBlank { provider.defaultBaseUrl },
            )
        } else if (provider.id == legacyProviderId && legacyKey.isNotBlank() && legacyModel.isNotBlank()) {
          vaultMap[provider.id] =
            DirectApiConfig(
              provider = provider,
              apiKey = legacyKey,
              model = legacyModel,
              baseUrl = legacyUrl.ifBlank { provider.defaultBaseUrl },
            )
        }
      }

      val activeConfig =
        vaultMap[legacyProviderId] ?: vaultMap.values.firstOrNull()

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
        apiProviderId = activeConfig?.provider?.id ?: legacyProviderId,
        apiKey = activeConfig?.apiKey ?: legacyKey,
        apiModel = activeConfig?.model ?: legacyModel,
        apiBaseUrl = activeConfig?.baseUrl ?: legacyUrl,
        savedConfigs = vaultMap,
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

  /** Saves or updates a single provider's API config in the multi-provider vault. */
  suspend fun setApiConfig(providerId: String, apiKey: String, model: String, baseUrl: String) {
    context.dataStore.edit {
      it[Keys.providerKey(providerId)] = apiKey
      it[Keys.providerModel(providerId)] = model
      it[Keys.providerBaseUrl(providerId)] = baseUrl

      it[Keys.API_PROVIDER] = providerId
      it[Keys.API_KEY] = apiKey
      it[Keys.API_MODEL] = model
      it[Keys.API_BASE_URL] = baseUrl
    }
  }

  /** Removes a specific provider's key from the vault (or clears legacy if blank). */
  suspend fun removeProviderConfig(providerId: String) {
    context.dataStore.edit {
      if (providerId.isNotBlank()) {
        it.remove(Keys.providerKey(providerId))
        it.remove(Keys.providerModel(providerId))
        it.remove(Keys.providerBaseUrl(providerId))
      }
      if (it[Keys.API_PROVIDER] == providerId || providerId.isBlank()) {
        it.remove(Keys.API_PROVIDER)
        it.remove(Keys.API_KEY)
        it.remove(Keys.API_MODEL)
        it.remove(Keys.API_BASE_URL)
      }
    }
  }

  suspend fun clearApiConfig() {
    context.dataStore.edit {
      for (provider in ApiProvider.entries) {
        it.remove(Keys.providerKey(provider.id))
        it.remove(Keys.providerModel(provider.id))
        it.remove(Keys.providerBaseUrl(provider.id))
      }
      it.remove(Keys.API_PROVIDER)
      it.remove(Keys.API_KEY)
      it.remove(Keys.API_MODEL)
      it.remove(Keys.API_BASE_URL)
    }
  }
}
