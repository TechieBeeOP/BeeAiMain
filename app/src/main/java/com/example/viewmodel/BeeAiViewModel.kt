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
      onPartial = { partial -> updatePromptText(partial) },
      onFinal = { finalText ->
        updatePromptText(finalText)
        if (finalText.isNotBlank()) {
          speakNextReply = true
          sendPrompt()
        }
      },
      onRms = { rms -> draftState.value = draftState.value.copy(voiceRmsAmplitude = rms) },
      onError = { err -> draftState.value = draftState.value.copy(snackbarMessage = err) },
      onFinished = {
        draftState.value = draftState.value.copy(isListeningVoice = false, voiceRmsAmplitude = 0f)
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
          availableModels = withDirectApiModel(models, prefs),
          apiProviderId = prefs.apiProviderId,
          apiKey = prefs.apiKey,
          apiModel = prefs.apiModel,
          apiBaseUrl = prefs.apiBaseUrl,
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

  private fun withDirectApiModel(
    models: List<AiModel>,
    prefs: BeeAiPreferences,
  ): List<AiModel> {
    val provider = ApiProvider.fromId(prefs.apiProviderId) ?: ApiProvider.GEMINI
    val config = DirectApiConfig(provider, prefs.apiKey, prefs.apiModel, prefs.apiBaseUrl)
    if (!prefs.hasApiKey || !config.isUsable) {
      return models.filterNot { DirectApiCatalog.isDirectApiModel(it.id) }
    }
    val directModel = DirectApiCatalog.toAiModel(config)
    return models.filterNot { DirectApiCatalog.isDirectApiModel(it.id) } + directModel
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
    val state = uiState.value
    viewModelScope.launch {
      prefsRepo.setSelectedModels(model.id, state.secondaryModelId)
      prefsRepo.setChatMode(ChatMode.DIRECT)
    }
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
    activeConversationId.value = null
    activeMessageAId = null
    resetTurnFlags()
    draftState.value =
      draftState.value.copy(
        promptText = "",
        pendingAttachments = emptyList(),
        isStreaming = false,
        mentionQuery = null,
      )
  }

  fun openConversation(conversationId: String) {
    tts?.stop()
    activeConversationId.value = conversationId
    activeMessageAId = null
    resetTurnFlags()
    draftState.value = draftState.value.copy(isStreaming = false, mentionQuery = null)
  }

  fun deleteConversation(conversationId: String) {
    viewModelScope.launch {
      chatRepo.deleteConversation(conversationId)
      if (activeConversationId.value == conversationId) {
        activeConversation
