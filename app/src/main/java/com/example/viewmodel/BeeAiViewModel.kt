package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BeeAiDatabase
import com.example.data.local.BeeAiPreferences
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.PreferencesRepository
import com.example.data.remote.AudioPayload
import com.example.data.remote.DirectApiClient
import com.example.data.remote.ImagePayload
import com.example.data.repository.ChatRepository
import com.example.model.AiModel
import com.example.model.AiModelCatalog
import com.example.model.ApiProvider
import com.example.model.AttachmentItem
import com.example.model.ChatMode
import com.example.model.ConnectionStatus
import com.example.model.DirectApiCatalog
import com.example.model.DirectApiConfig
import com.example.model.MessageRole
import com.example.model.Modality
import com.example.model.ModelFilterTab
import com.example.utils.AttachmentHelper
import com.example.utils.VoiceRecognizerHelper
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BeeAiUiState(
  val isDarkTheme: Boolean = false,
  val chatMode: ChatMode = ChatMode.DIRECT,
  val modality: Modality = Modality.AUTO,
  val primaryModelId: String = AiModelCatalog.MAX_ROUTER_ID,
  val secondaryModelId: String = "gemini-3.8-flash-high",
  val connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED,
  val availableModels: List<AiModel> = AiModelCatalog.defaultModels,
  val conversations: List<ConversationEntity> = emptyList(),
  val activeConversationId: String? = null,
  val messages: List<MessageEntity> = emptyList(),
  val promptText: String = "",
  val pendingAttachment: AttachmentItem? = null,
  val pendingAttachments: List<AttachmentItem> = emptyList(),
  val isListeningVoice: Boolean = false,
  val voiceRmsAmplitude: Float = 0f,
  val isStreaming: Boolean = false,
  val isViewMoreExpanded: Boolean = false,
  val mentionQuery: String? = null,
  val modelFilterTab: ModelFilterTab = ModelFilterTab.TEXT,
  val modelSearchQuery: String = "",
  val isAttachSheetOpen: Boolean = false,
  val isModalityMenuOpen: Boolean = false,
  val isModelSheetOpen: Boolean = false,
  val isSettingsOpen: Boolean = false,
  val isIconPreviewOpen: Boolean = false,
  val zoomedMediaUrl: String? = null,
  val previewHtmlCode: String? = null,
  val snackbarMessage: String? = null,
  val isApiKeyOpen: Boolean = false,
  val apiProviderId: String = "",
  val apiKey: String = "",
  val apiModel: String = "",
  val apiBaseUrl: String = "",
  val savedConfigs: Map<String, DirectApiConfig> = emptyMap(),
) {
  val primaryModel: AiModel
    get() = availableModels.firstOrNull { it.id == primaryModelId } ?: availableModels.first()

  val secondaryModel: AiModel
    get() =
      availableModels.firstOrNull { it.id == secondaryModelId }
        ?: availableModels.getOrElse(1) { availableModels.first() }

  val currentModelPillLabel: String
    get() = primaryModel.name
}

class BeeAiViewModel(application: Application) : AndroidViewModel(application) {
  private val prefsRepo = PreferencesRepository(application)
  private val chatRepo = ChatRepository(BeeAiDatabase.getInstance(application).beeAiDao())

  private val activeConversationId = MutableStateFlow<String?>(null)
  private val draftState = MutableStateFlow(DraftOverlayState())

  private var activeMessageAId: String? = null
  private var lastMediaA = ""
  private var doneA = false
  private var speakNextReply = false
  private var voiceBaseText = ""

  private var tts: TextToSpeech? = null
  private var isTtsReady = false

  init {
    tts =
      TextToSpeech(application) { status ->
        if (status == TextToSpeech.SUCCESS) {
          val bnResult = tts?.setLanguage(Locale("bn", "BD"))
          if (bnResult == TextToSpeech.LANG_MISSING_DATA ||
            bnResult == TextToSpeech.LANG_NOT_SUPPORTED
          ) {
            tts?.setLanguage(Locale.US)
          }
          isTtsReady = true
        }
      }
  }

  private val voiceHelper =
    VoiceRecognizerHelper(
      context = application,
      onPartial = { partial ->
        val combined =
          if (voiceBaseText.isEmpty()) partial else "$voiceBaseText $partial"
        updatePromptText(combined)
      },
      onFinal = { finalText ->
        val combined =
          if (voiceBaseText.isEmpty()) finalText else "$voiceBaseText $finalText"
        updatePromptText(combined)
      },
      onRms = { rms -> draftState.value = draftState.value.copy(voiceRmsAmplitude = rms) },
      onError = { err -> draftState.value = draftState.value.copy(snackbarMessage = err) },
      onFinished = {
        draftState.value = draftState.value.copy(isListeningVoice = false, voiceRmsAmplitude = 0f)
      },
      onAudioRecorded = { base64Audio, mimeType ->
        sendVoiceAudioPrompt(AudioPayload(base64Audio, mimeType))
      },
    )

  private val activeMessagesFlow =
    activeConversationId.flatMapLatest { convId ->
      if (convId == null) flowOf(emptyList()) else chatRepo.observeMessages(convId)
    }

  val uiState: StateFlow<BeeAiUiState> =
    combine(
        prefsRepo.preferences,
        flowOf(ConnectionStatus.CONNECTED),
        flowOf(AiModelCatalog.defaultModels),
        chatRepo.conversations,
        activeMessagesFlow,
        activeConversationId,
        draftState,
      ) { values ->
        @Suppress("UNCHECKED_CAST")
        val prefs = values[0] as BeeAiPreferences
        val conn = values[1] as ConnectionStatus
        @Suppress("UNCHECKED_CAST")
        val models = values[2] as List<AiModel>
        @Suppress("UNCHECKED_CAST")
        val convs = values[3] as List<ConversationEntity>
        @Suppress("UNCHECKED_CAST")
        val msgs = values[4] as List<MessageEntity>
        val convId = values[5] as String?
        val draft = values[6] as DraftOverlayState

        BeeAiUiState(
          isDarkTheme = prefs.isDarkTheme,
          chatMode = ChatMode.DIRECT,
          modality = prefs.modality,
          primaryModelId = prefs.primaryModelId,
          secondaryModelId = prefs.secondaryModelId,
          connectionStatus = conn,
          availableModels = withDirectApiModels(models, prefs),
          apiProviderId = prefs.apiProviderId,
          apiKey = prefs.apiKey,
          apiModel = prefs.apiModel,
          apiBaseUrl = prefs.apiBaseUrl,
          savedConfigs = prefs.savedConfigs,
          isApiKeyOpen = draft.isApiKeyOpen,
          conversations = convs,
          activeConversationId = convId,
          messages = msgs,
          promptText = draft.promptText,
          pendingAttachment = draft.pendingAttachments.firstOrNull(),
          pendingAttachments = draft.pendingAttachments,
          isListeningVoice = draft.isListeningVoice,
          voiceRmsAmplitude = draft.voiceRmsAmplitude,
          isStreaming = draft.isStreaming,
          isViewMoreExpanded = draft.isViewMoreExpanded,
          mentionQuery = draft.mentionQuery,
          modelFilterTab = draft.modelFilterTab,
          modelSearchQuery = draft.modelSearchQuery,
          isAttachSheetOpen = draft.isAttachSheetOpen,
          isModalityMenuOpen = draft.isModalityMenuOpen,
          isModelSheetOpen = draft.isModelSheetOpen,
          isSettingsOpen = draft.isSettingsOpen,
          isIconPreviewOpen = draft.isIconPreviewOpen,
          zoomedMediaUrl = draft.zoomedMediaUrl,
          previewHtmlCode = draft.previewHtmlCode,
          snackbarMessage = draft.snackbarMessage,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BeeAiUiState(),
      )

  private fun withDirectApiModels(
    models: List<AiModel>,
    prefs: BeeAiPreferences,
  ): List<AiModel> {
    val cleanBase = models.filterNot { DirectApiCatalog.isDirectApiModel(it.id) }
    val vaultModels =
      prefs.savedConfigs.values
        .filter { it.isUsable }
        .map { DirectApiCatalog.toAiModel(it) }
    return vaultModels + cleanBase
  }

  private fun resolveConfigForState(state: BeeAiUiState): DirectApiConfig {
    val selectedSlotId = DirectApiCatalog.providerIdFromModelId(state.primaryModelId)
    if (selectedSlotId != null) {
      state.savedConfigs[selectedSlotId]?.let { if (it.isUsable) return it }
    }
    state.savedConfigs[state.apiProviderId]?.let { if (it.isUsable) return it }
    state.savedConfigs.values.firstOrNull { it.isUsable }?.let { return it }

    val fallbackProvider = ApiProvider.fromId(state.apiProviderId) ?: ApiProvider.GEMINI
    return DirectApiConfig(
      provider = fallbackProvider,
      apiKey = state.apiKey,
      model = state.apiModel,
      baseUrl = state.apiBaseUrl,
      slotId = state.apiProviderId.ifBlank { fallbackProvider.id },
    )
  }

  private fun resolveGeminiConfigForState(state: BeeAiUiState): DirectApiConfig {
    state.savedConfigs[ApiProvider.GEMINI.id]?.let { if (it.isUsable) return it }
    return resolveConfigForState(state)
  }

  /**
   * Resolves Cloudflare token and optional account ID from savedConfigs / current apiKey / baseUrl.
   * Users can enter either just the token in API Key, or "<TOKEN>|<ACCOUNT_ID>" / "<TOKEN>:<ACCOUNT_ID>",
   * or put the Account ID in Base URL.
   */
  private fun resolveCloudflareCredentials(state: BeeAiUiState): Pair<String, String> {
    val cfEntry =
      state.savedConfigs.entries.firstOrNull { (slot, cfg) ->
        cfg.isUsable &&
          (slot.contains("cloudflare", ignoreCase = true) ||
            slot.contains("cf", ignoreCase = true) ||
            cfg.model.contains("flux", ignoreCase = true) ||
            cfg.model.contains("@cf/", ignoreCase = true) ||
            cfg.baseUrl.contains("cloudflare", ignoreCase = true))
      }?.value

    val activeCfg = cfEntry ?: resolveConfigForState(state)

    val rawKey =
      if (activeCfg.apiKey.isNotBlank()) activeCfg.apiKey.trim()
      else state.apiKey.trim()

    val rawBase =
      if (activeCfg.baseUrl.isNotBlank()) activeCfg.baseUrl.trim()
      else state.apiBaseUrl.trim()

    val accountFromBase =
      when {
        rawBase.contains("accounts/", ignoreCase = true) ->
          rawBase.substringAfter("accounts/", "").substringBefore("/").trim()
        rawBase.matches(Regex("^[a-fA-F0-9]{16,}$")) -> rawBase.trim()
        else -> ""
      }

    return rawKey to accountFromBase
  }

  fun updatePromptText(text: String) {
    val atIndex = text.lastIndexOf('@')
    val mention =
      if (atIndex >= 0 && (atIndex == 0 || text[atIndex - 1].isWhitespace())) {
        val tail = text.substring(atIndex + 1)
        if (!tail.contains(' ')) tail else null
      } else {
        null
      }
    draftState.value = draftState.value.copy(promptText = text, mentionQuery = mention)
  }

  fun insertMentionModel(model: AiModel) {
    val current = draftState.value.promptText
    val atIndex = current.lastIndexOf('@')
    val updatedPrompt = if (atIndex >= 0) current.substring(0, atIndex).trimEnd() else current
    selectModel(model, false)
    draftState.value =
      draftState.value.copy(
        promptText = updatedPrompt,
        mentionQuery = null,
        snackbarMessage = "Model: ${model.name}",
      )
  }

  fun toggleTheme(dark: Boolean) {
    viewModelScope.launch { prefsRepo.setDarkTheme(dark) }
  }

  fun selectChatMode(mode: ChatMode) {
    viewModelScope.launch { prefsRepo.setChatMode(ChatMode.DIRECT) }
  }

  fun selectModality(modality: Modality) {
    viewModelScope.launch { prefsRepo.setModality(modality) }
    draftState.value = draftState.value.copy(isModalityMenuOpen = false)
  }

  fun selectModel(model: AiModel, asSecondary: Boolean = false) {
    val state = uiState.value
    viewModelScope.launch {
      prefsRepo.setSelectedModels(model.id, state.secondaryModelId)
      prefsRepo.setChatMode(ChatMode.DIRECT)
      val slotId = DirectApiCatalog.providerIdFromModelId(model.id)
      if (slotId != null) {
        val cfg = state.savedConfigs[slotId]
        if (cfg != null && cfg.isUsable) {
          prefsRepo.setApiConfig(cfg.slotId, cfg.apiKey, cfg.model, cfg.baseUrl)
        }
      }
    }
  }

  fun toggleViewMore() {
    draftState.value = draftState.value.copy(isViewMoreExpanded = !draftState.value.isViewMoreExpanded)
  }

  fun applyQuickAction(action: QuickActionType) {
    viewModelScope.launch {
      when (action) {
        QuickActionType.BUILD_WEBSITE -> {
          prefsRepo.setModality(Modality.CODE)
          updatePromptText("Build a modern frosted-glass landing page website for a design studio")
        }
        QuickActionType.GENERATE_IMAGES -> {
          prefsRepo.setModality(Modality.IMAGE)
          updatePromptText("Generate an iridescent violet and cyan 3D glass sculpture in soft studio light")
        }
        QuickActionType.SEARCH_WEB -> {
          prefsRepo.setModality(Modality.WEB_SEARCH)
          updatePromptText("Search the web for the latest top-ranked AI models")
        }
        QuickActionType.VIDEO -> {
          prefsRepo.setModality(Modality.VIDEO)
          updatePromptText("Generate a smooth orbital video of glowing crystal ribbons in lavender mist")
        }
        QuickActionType.CODING -> {
          prefsRepo.setModality(Modality.CODE)
          updatePromptText("Write a clean Jetpack Compose animated glass card component")
        }
        QuickActionType.HARD_PROMPTS -> {
          prefsRepo.setModality(Modality.TEXT)
          updatePromptText("Explain how Elo ratings work in competitive AI evaluation")
        }
        QuickActionType.CUSTOM_API -> {
          draftState.value = draftState.value.copy(isApiKeyOpen = true)
        }
      }
    }
  }

  fun startNewChat() {
    tts?.stop()
    voiceHelper.cancelAll()
    activeConversationId.value = null
    activeMessageAId = null
    resetTurnFlags()
    viewModelScope.launch {
      prefsRepo.setModality(Modality.AUTO)
    }
    draftState.value =
      draftState.value.copy(
        promptText = "",
        pendingAttachments = emptyList(),
        isListeningVoice = false,
        voiceRmsAmplitude = 0f,
        isStreaming = false,
        mentionQuery = null,
      )
  }

  fun openConversation(conversationId: String) {
    tts?.stop()
    voiceHelper.cancelAll()
    activeConversationId.value = conversationId
    activeMessageAId = null
    resetTurnFlags()
    draftState.value =
      draftState.value.copy(
        isListeningVoice = false,
        voiceRmsAmplitude = 0f,
        isStreaming = false,
        mentionQuery = null,
      )
  }

  fun deleteConversation(conversationId: String) {
    viewModelScope.launch {
      chatRepo.deleteConversation(conversationId)
      if (activeConversationId.value == conversationId) {
        activeConversationId.value = null
      }
    }
  }

  fun attachUri(uri: Uri, defaultName: String = "Attachment") {
    viewModelScope.launch {
      val item = AttachmentHelper.readAttachment(getApplication(), uri, defaultName)
      val updated = (draftState.value.pendingAttachments + item).distinctBy { it.uriString }
      draftState.value =
        draftState.value.copy(
          pendingAttachments = updated,
          isAttachSheetOpen = false,
        )
    }
  }

  fun attachUris(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      val loaded =
        uris.mapIndexed { idx, uri ->
          AttachmentHelper.readAttachment(getApplication(), uri, "Attachment_${idx + 1}")
        }
      val updated = (draftState.value.pendingAttachments + loaded).distinctBy { it.uriString }
      draftState.value =
        draftState.value.copy(
          pendingAttachments = updated,
          isAttachSheetOpen = false,
        )
    }
  }

  fun removeAttachment(uriString: String) {
    draftState.value =
      draftState.value.copy(
        pendingAttachments = draftState.value.pendingAttachments.filterNot { it.uriString == uriString }
      )
  }

  fun clearAttachment() {
    draftState.value = draftState.value.copy(pendingAttachments = emptyList())
  }

  fun startVoiceListening() {
    tts?.stop()
    voiceBaseText = draftState.value.promptText.trim()
    draftState.value = draftState.value.copy(isListeningVoice = true)
    voiceHelper.startListening()
  }

  fun stopVoiceListening() {
    voiceHelper.stopListening()
    draftState.value = draftState.value.copy(isListeningVoice = false, voiceRmsAmplitude = 0f)
  }

  private fun sendVoiceAudioPrompt(audioPayload: AudioPayload) {
    val state = uiState.value
    val config = resolveGeminiConfigForState(state)

    draftState.value =
      draftState.value.copy(
        snackbarMessage = "Transcribing voice to text...",
      )

    viewModelScope.launch {
      val transcribePrompt =
        "Transcribe this audio accurately into text in the exact language spoken (e.g., Bengali script if spoken in Bengali, English if spoken in English). Output ONLY the transcribed words without any quotes, labels, or extra explanation."

      DirectApiClient.complete(config, transcribePrompt, emptyList(), audioPayload).fold(
        onSuccess = { transcript ->
          val cleanText = transcript.trim()
          if (cleanText.isNotBlank()) {
            val combined = if (voiceBaseText.isEmpty()) cleanText else "$voiceBaseText $cleanText"
            updatePromptText(combined)
            draftState.value = draftState.value.copy(snackbarMessage = null)
          } else {
            draftState.value =
              draftState.value.copy(snackbarMessage = "Could not hear clear speech. Try again.")
          }
        },
        onFailure = { error ->
          draftState.value =
            draftState.value.copy(
              snackbarMessage = "Voice transcription error: ${error.message ?: "Unknown error"}"
            )
        },
      )
    }
  }

  fun sendPrompt() {
    val state = uiState.value
    val prompt = state.promptText.trim()
    val attachments = state.pendingAttachments
    if (prompt.isEmpty() && attachments.isEmpty()) return

    val finalPrompt =
      prompt.ifEmpty {
        if (attachments.size == 1) {
          "Analyze attached ${attachments.first().displayName}"
        } else {
          "Analyze attached ${attachments.size} files: ${attachments.joinToString(", ") { it.displayName }}"
        }
      }
    val combinedNames = attachments.joinToString(", ") { it.displayName }
    val firstAttachment = attachments.firstOrNull()

    val convId = state.activeConversationId ?: UUID.randomUUID().toString()
    val existingTitle = state.conversations.firstOrNull { it.id == convId }?.title
    val conversationTitle = existingTitle ?: finalPrompt
    activeConversationId.value = convId

    val turnGroupId = UUID.randomUUID().toString()
    val userMsgId = UUID.randomUUID().toString()
    val msgAId = UUID.randomUUID().toString()

    activeMessageAId = msgAId
    resetTurnFlags()

    val activeConfig = resolveConfigForState(state)
    val modelForTurn = state.primaryModel
    val shouldSpeakReply = speakNextReply
    speakNextReply = false

    draftState.value =
      draftState.value.copy(
        promptText = "",
        pendingAttachments = emptyList(),
        mentionQuery = null,
        isStreaming = true,
        isViewMoreExpanded = false,
      )

    viewModelScope.launch {
      chatRepo.saveConversation(
        id = convId,
        title = conversationTitle,
        chatMode = ChatMode.DIRECT,
        modality = state.modality,
        primaryModelId = modelForTurn.id,
        secondaryModelId = state.secondaryModelId,
      )
      chatRepo.insertMessage(
        id = userMsgId,
        conversationId = convId,
        turnGroupId = turnGroupId,
        role = MessageRole.USER,
        modelId = "user",
        content = finalPrompt,
        attachmentUri = firstAttachment?.uriString.orEmpty(),
        attachmentName = combinedNames,
      )

      val displayLabel =
        if (state.modality == Modality.IMAGE) {
          "Flux-1-Schnell"
        } else if (modelForTurn.id == AiModelCatalog.MAX_ROUTER_ID && activeConfig.isUsable) {
          "BeeMax → ${activeConfig.model}"
        } else {
          modelForTurn.name
        }

      chatRepo.insertMessage(
        id = msgAId,
        conversationId = convId,
        turnGroupId = turnGroupId,
        role = MessageRole.ASSISTANT_A,
        modelId = modelForTurn.id,
        revealedModelName = displayLabel,
        content = "",
        isStreaming = true,
      )

      val imagePayloads = attachments.mapNotNull { readImagePayload(it.uriString) }
      if (state.modality == Modality.IMAGE) {
        runCloudflareImageTurn(state, msgAId, finalPrompt, imagePayloads)
      } else {
        runDirectApiTurn(activeConfig, msgAId, finalPrompt, imagePayloads, null, shouldSpeakReply)
      }
    }
  }

  private suspend fun readImagePayload(uriString: String): ImagePayload? =
    withContext(Dispatchers.IO) {
      runCatching {
        val uri = Uri.parse(uriString)
        val resolver = getApplication<Application>().contentResolver
        val mime = resolver.getType(uri) ?: "image/jpeg"
        if (!mime.startsWith("image/")) return@runCatching null
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        ImagePayload(base64Data = base64, mimeType = mime)
      }.getOrNull()
    }

  private suspend fun saveBase64ImageToCache(payload: ImagePayload): String? =
    withContext(Dispatchers.IO) {
      runCatching {
        val bytes = Base64.decode(payload.base64Data, Base64.DEFAULT)
        val ext =
          if (payload.mimeType.contains("jpeg") || payload.mimeType.contains("jpg")) "jpg"
          else "png"
        val dir = File(getApplication<Application>().filesDir, "generated_images").apply { mkdirs() }
        val file = File(dir, "flux_${System.currentTimeMillis()}.$ext")
        file.writeBytes(bytes)
        file.absolutePath
      }.getOrNull()
    }

  private suspend fun runCloudflareImageTurn(
    state: BeeAiUiState,
    messageId: String,
    prompt: String,
    referenceImages: List<ImagePayload>,
  ) {
    val (cfToken, cfAccountId) = resolveCloudflareCredentials(state)

    DirectApiClient.generateCloudflareFluxImage(
      prompt = prompt,
      accountId = cfAccountId,
      apiToken = cfToken,
    ).fold(
      onSuccess = { generatedPayload ->
        val localPath = saveBase64ImageToCache(generatedPayload).orEmpty()
        if (localPath.isBlank()) {
          chatRepo.updateStreamingMessage(
            id = messageId,
            content = "Could not save generated Cloudflare image.",
            mediaUrl = "",
            mediaType = "",
            isStreaming = false,
          )
          draftState.value = draftState.value.copy(isStreaming = false)
        } else {
          chatRepo.updateStreamingMessage(
            id = messageId,
            content = "Generated image with Flux-1-Schnell for: $prompt",
            mediaUrl = localPath,
            mediaType = "image",
            isStreaming = false,
          )
          draftState.value = draftState.value.copy(isStreaming = false)
        }
      },
      onFailure = { cfError ->
        val geminiConfig = resolveGeminiConfigForState(state)
        if (geminiConfig.apiKey.isNotBlank()) {
          runGeminiImageTurn(geminiConfig, messageId, prompt, referenceImages, cfError.message)
        } else {
          val reason = cfError.message ?: "Cloudflare image generation failed"
          chatRepo.updateStreamingMessage(
            id = messageId,
            content = "Cloudflare Image error: $reason",
            mediaUrl = "",
            mediaType = "",
            isStreaming = false,
          )
          draftState.value =
            draftState.value.copy(isStreaming = false, snackbarMessage = "Image error: $reason")
        }
      },
    )
  }

  private suspend fun runGeminiImageTurn(
    config: DirectApiConfig,
    messageId: String,
    prompt: String,
    referenceImages: List<ImagePayload>,
    cloudflareFallbackReason: String? = null,
  ) {
    DirectApiClient.generateGeminiNativeImage(
      config = config,
      prompt = prompt,
      referenceImages = referenceImages,
    ).fold(
      onSuccess = { generatedPayload ->
        val localPath = saveBase64ImageToCache(generatedPayload).orEmpty()
        if (localPath.isBlank()) {
          chatRepo.updateStreamingMessage(
            id = messageId,
            content = "Could not save generated Gemini image.",
            mediaUrl = "",
            mediaType = "",
            isStreaming = false,
          )
        } else {
          val caption =
            if (referenceImages.isNotEmpty()) {
              "Edited image with Gemini for: $prompt"
            } else {
              "Generated image with Gemini for: $prompt"
            }
          chatRepo.updateStreamingMessage(
            id = messageId,
            content = caption,
            mediaUrl = localPath,
            mediaType = "image",
            isStreaming = false,
          )
        }
        draftState.value = draftState.value.copy(isStreaming = false)
      },
      onFailure = { error ->
        val reason =
          if (!cloudflareFallbackReason.isNullOrBlank()) {
            "$cloudflareFallbackReason | Gemini fallback: ${error.message ?: "failed"}"
          } else {
            error.message ?: "Gemini image generation failed"
          }
        chatRepo.updateStreamingMessage(
          id = messageId,
          content = "Image error: $reason",
          mediaUrl = "",
          mediaType = "",
          isStreaming = false,
        )
        draftState.value =
          draftState.value.copy(isStreaming = false, snackbarMessage = "Image error: $reason")
      },
    )
  }

  private suspend fun runDirectApiTurn(
    config: DirectApiConfig,
    messageId: String,
    prompt: String,
    imagePayloads: List<ImagePayload>,
    audioPayload: AudioPayload?,
    shouldSpeakReply: Boolean,
  ) {
    DirectApiClient.complete(config, prompt, imagePayloads, audioPayload).fold(
      onSuccess = { reply ->
        val cleanReply = reply.ifBlank { "(The provider returned an empty reply.)" }
        chatRepo.updateStreamingMessage(
          id = messageId,
          content = cleanReply,
          mediaUrl = "",
          mediaType = "",
          isStreaming = false,
        )
        draftState.value = draftState.value.copy(isStreaming = false)
        if (shouldSpeakReply && isTtsReady) {
          tts?.speak(cleanReply.take(500), TextToSpeech.QUEUE_FLUSH, null, "bee_reply")
        }
      },
      onFailure = { error ->
        val reason = error.message ?: "Unknown error"
        chatRepo.updateStreamingMessage(
          id = messageId,
          content = "API error: $reason",
          mediaUrl = "",
          mediaType = "",
          isStreaming = false,
        )
        draftState.value =
          draftState.value.copy(isStreaming = false, snackbarMessage = "API error: $reason")
      },
    )
  }

  fun stopStreaming() {
    tts?.stop()
    draftState.value = draftState.value.copy(isStreaming = false)
    viewModelScope.launch {
      val id = activeMessageAId ?: return@launch
      val existing = uiState.value.messages.firstOrNull { it.id == id } ?: return@launch
      chatRepo.updateStreamingMessage(
        id = id,
        content = existing.content,
        mediaUrl = existing.mediaUrl,
        mediaType = existing.mediaType,
        isStreaming = false,
      )
    }
  }

  private fun resetTurnFlags() {
    lastMediaA = ""
    doneA = false
  }

  fun saveGeneratedMedia(mediaPathOrUrl: String) {
    viewModelScope.launch {
      val result = AttachmentHelper.saveMediaToGallery(getApplication(), mediaPathOrUrl)
      draftState.value =
        draftState.value.copy(
          snackbarMessage =
            result.fold(
              onSuccess = { it },
              onFailure = { "Could not save media: ${it.message}" },
            )
        )
    }
  }

  fun setAttachSheetOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isAttachSheetOpen = open)
  }

  fun setModalityMenuOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isModalityMenuOpen = open)
  }

  fun setModelSheetOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isModelSheetOpen = open)
  }

  fun setModelFilterTab(tab: ModelFilterTab) {
    draftState.value = draftState.value.copy(modelFilterTab = tab)
  }

  fun setModelSearchQuery(query: String) {
    draftState.value = draftState.value.copy(modelSearchQuery = query)
  }

  fun setSettingsOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isSettingsOpen = open)
  }

  fun setApiKeyDialogOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isApiKeyOpen = open)
  }

  fun saveApiConfig(slotId: String, apiKey: String, model: String, baseUrl: String) {
    val provider = ApiProvider.fromId(slotId) ?: ApiProvider.GEMINI
    val cleanSlotId = slotId.ifBlank { provider.id }
    val cleanKey = apiKey.trim()
    val cleanModel = model.trim()
    val cleanBase = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
    if (cleanKey.isEmpty()) {
      removeProviderConfig(cleanSlotId)
      return
    }
    if (cleanModel.isEmpty()) {
      draftState.value =
        draftState.value.copy(snackbarMessage = "Enter a model name for ${provider.label}.")
      return
    }
    viewModelScope.launch {
      prefsRepo.setApiConfig(cleanSlotId, cleanKey, cleanModel, cleanBase)
      prefsRepo.setSelectedModels(
        DirectApiCatalog.modelIdFor(cleanSlotId, cleanModel),
        uiState.value.secondaryModelId,
      )
      draftState.value =
        draftState.value.copy(
          isApiKeyOpen = false,
          snackbarMessage = "$cleanModel saved & set Live",
        )
    }
  }

  fun removeProviderConfig(slotId: String) {
    viewModelScope.launch {
      prefsRepo.removeProviderConfig(slotId)
      val remaining =
        uiState.value.savedConfigs.filterKeys { it != slotId }.values.firstOrNull { it.isUsable }
      val nextPrimary =
        if (remaining != null) {
          DirectApiCatalog.modelIdFor(remaining.slotId, remaining.model)
        } else {
          AiModelCatalog.MAX_ROUTER_ID
        }
      prefsRepo.setSelectedModels(nextPrimary, uiState.value.secondaryModelId)
      draftState.value =
        draftState.value.copy(snackbarMessage = "Removed API key")
    }
  }

  fun clearApiConfig() {
    viewModelScope.launch {
      prefsRepo.clearApiConfig()
      prefsRepo.setSelectedModels(AiModelCatalog.MAX_ROUTER_ID, uiState.value.secondaryModelId)
      draftState.value =
        draftState.value.copy(isApiKeyOpen = false, snackbarMessage = "All API keys removed")
    }
  }

  fun setIconPreviewOpen(open: Boolean) {
    draftState.value = draftState.value.copy(isIconPreviewOpen = open)
  }

  fun setZoomedMediaUrl(url: String?) {
    draftState.value = draftState.value.copy(zoomedMediaUrl = url)
  }

  fun setPreviewHtmlCode(html: String?) {
    draftState.value = draftState.value.copy(previewHtmlCode = html)
  }

  fun showMessage(msg: String) {
    draftState.value = draftState.value.copy(snackbarMessage = msg)
  }

  fun clearSnackbar() {
    draftState.value = draftState.value.copy(snackbarMessage = null)
  }

  override fun onCleared() {
    super.onCleared()
    voiceHelper.cancelAll()
    tts?.stop()
    tts?.shutdown()
  }
}

enum class QuickActionType {
  BUILD_WEBSITE,
  GENERATE_IMAGES,
  SEARCH_WEB,
  VIDEO,
  CODING,
  HARD_PROMPTS,
  CUSTOM_API,
}

private data class DraftOverlayState(
  val promptText: String = "",
  val pendingAttachments: List<AttachmentItem> = emptyList(),
  val isListeningVoice: Boolean = false,
  val voiceRmsAmplitude: Float = 0f,
  val isStreaming: Boolean = false,
  val isViewMoreExpanded: Boolean = false,
  val mentionQuery: String? = null,
  val modelFilterTab: ModelFilterTab = ModelFilterTab.TEXT,
  val modelSearchQuery: String = "",
  val isAttachSheetOpen: Boolean = false,
  val isModalityMenuOpen: Boolean = false,
  val isModelSheetOpen: Boolean = false,
  val isSettingsOpen: Boolean = false,
  val isApiKeyOpen: Boolean = false,
  val isIconPreviewOpen: Boolean = false,
  val zoomedMediaUrl: String? = null,
  val previewHtmlCode: String? = null,
  val snackbarMessage: String? = null,
)
