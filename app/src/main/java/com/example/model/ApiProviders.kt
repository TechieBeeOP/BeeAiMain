package com.example.model

/** Wire format used by a provider's chat API. */
enum class ApiStyle {
  GEMINI,
  OPENAI,
  ANTHROPIC,
}

/**
 * Providers a user can add with their own API key.
 * CUSTOM covers any OpenAI-compatible endpoint (Groq, DeepSeek, Together, AgentRouter, local servers, ...).
 */
enum class ApiProvider(
  val id: String,
  val label: String,
  val defaultModel: String,
  val defaultBaseUrl: String,
  val style: ApiStyle,
  val brand: ModelBrand,
) {
  GEMINI(
    id = "gemini",
    label = "Google Gemini",
    defaultModel = "gemini-2.5-flash",
    defaultBaseUrl = "https://generativelanguage.googleapis.com",
    style = ApiStyle.GEMINI,
    brand = ModelBrand.GOOGLE,
  ),
  OPENAI(
    id = "openai",
    label = "OpenAI",
    defaultModel = "gpt-4o-mini",
    defaultBaseUrl = "https://api.openai.com",
    style = ApiStyle.OPENAI,
    brand = ModelBrand.OPENAI,
  ),
  ANTHROPIC(
    id = "anthropic",
    label = "Anthropic Claude",
    defaultModel = "claude-sonnet-4-5",
    defaultBaseUrl = "https://api.anthropic.com",
    style = ApiStyle.ANTHROPIC,
    brand = ModelBrand.ANTHROPIC,
  ),
  OPENROUTER(
    id = "openrouter",
    label = "OpenRouter",
    defaultModel = "openai/gpt-4o-mini",
    defaultBaseUrl = "https://openrouter.ai/api",
    style = ApiStyle.OPENAI,
    brand = ModelBrand.CUSTOM_GENERIC,
  ),
  CUSTOM(
    id = "custom",
    label = "Custom (OpenAI-compatible)",
    defaultModel = "",
    defaultBaseUrl = "",
    style = ApiStyle.OPENAI,
    brand = ModelBrand.CUSTOM_GENERIC,
  ),
  ;

  companion object {
    const val CUSTOM_SLOT_PREFIX = "custom_"

    fun isCustomSlot(slotId: String?): Boolean =
      slotId == CUSTOM.id || (slotId?.startsWith(CUSTOM_SLOT_PREFIX) == true)

    fun newCustomSlotId(): String = "$CUSTOM_SLOT_PREFIX${System.currentTimeMillis()}"

    fun fromId(id: String?): ApiProvider? =
      when {
        id == null -> null
        isCustomSlot(id) -> CUSTOM
        else -> entries.firstOrNull { it.id == id }
      }
  }
}

const val DIRECT_API_PREFIX = "api:"

data class DirectApiConfig(
  val provider: ApiProvider,
  val apiKey: String,
  val model: String,
  val baseUrl: String,
  val slotId: String = provider.id,
) {
  val isUsable: Boolean
    get() = apiKey.isNotBlank() && model.isNotBlank() && baseUrl.isNotBlank()
}

object DirectApiCatalog {
  fun isDirectApiModel(modelId: String): Boolean = modelId.startsWith(DIRECT_API_PREFIX)

  fun providerIdFromModelId(modelId: String): String? {
    if (!isDirectApiModel(modelId)) return null
    val rest = modelId.removePrefix(DIRECT_API_PREFIX)
    return rest.substringBefore(':', missingDelimiterValue = "").ifBlank { null }
  }

  fun modelIdFor(slotId: String, model: String): String =
    DIRECT_API_PREFIX + slotId + ":" + model

  fun toAiModel(config: DirectApiConfig): AiModel {
    val tabs =
      if (config.provider == ApiProvider.GEMINI) {
        setOf(ModelFilterTab.TEXT, ModelFilterTab.CODE, ModelFilterTab.IMAGE, ModelFilterTab.WEB)
      } else {
        setOf(ModelFilterTab.TEXT, ModelFilterTab.CODE, ModelFilterTab.WEB)
      }

    val inferred = AiModelCatalog.inferBrandForId(config.model)
    val resolvedBrand =
      if (inferred != ModelBrand.CUSTOM_GENERIC) {
        inferred
      } else {
        config.provider.brand
      }

    return AiModel(
      id = modelIdFor(config.slotId, config.model),
      name = config.model,
      provider = config.provider.label,
      brand = resolvedBrand,
      filterTabs = tabs,
      capabilities = emptySet(),
      eloScore = 1500,
      badge = "Live",
      contextWindow = "Provider",
    )
  }
}
