package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BeeAiDatabase
import com.example.data.local.BeeAiPreferences
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.local.PreferencesRepository
import com.example.data.remote.DirectApiClient
import com.example.data.repository.ChatRepository
import com.example.model.ApiProvider
import com.example.model.AiModelCatalog
import com.example.model.AiModel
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
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

  // সিঙ্গেল প্রম্পট মোড: প্রতি টার্নে শুধু একটা উত্তর (A) ট্র্যাক করা হয়।
  private var activeMessageAId: String? = null
  private var lastMediaA = ""
  private var doneA = false

  private val voiceHelper =
    VoiceRecognizerHelper(
      context = application,
      onPartial = { partial -> updatePromptText(partial) },
      onFinal = { finalText -> updatePromptText(finalText) },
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
        started = SharingStarted.WhileSubscribed(5000),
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

  // সিঙ্গেল মোড: "@" দিয়ে মডেল বাছলে শুধু প্রাইমারি মডেল বদলায়, মোড বদলায় না।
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

  // সিঙ্গেল প্রম্পট মোড ছাড়া অন্য মোড সমর্থিত নয়, তাই সবসময় DIRECT রাখা হয়।
  fun selectChatMode(mode: ChatMode) {
    viewModelScope.launch { prefsRepo.setChatMode(ChatMode.DIRECT) }
  }

  fun selectModality(modality: Modality) {
    viewModelScope.launch { prefsRepo.setModality(modality) }
    draftState.value = draftState.value.copy(isModalityMenuOpen = false)
  }

  // সিঙ্গেল মোড: সবসময় প্রাইমারি মডেল বদলায়। asSecondary-এর জন্য আলাদা মডেল নেই।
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
    activeConversationId.value = conversationId
    activeMessageAId = null
    resetTurnFlags()
    draftState.value = draftState.value.copy(isStreaming = false, mentionQuery = null)
  }

  fun deleteConversation(conversationId: String) {
    val targetTitle =
      uiState.value.conversations.firstOrNull { it.id == conversationId }?.title.orEmpty()
    if (targetTitle.isNotBlank()) {
    }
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
    draftState.value = draftState.value.copy(isListeningVoice = true)
    voiceHelper.startListening()
  }

  fun stopVoiceListening() {
    voiceHelper.stopListening()
    draftState.value = draftState.value.copy(isListeningVoice = false, voiceRmsAmplitude = 0f)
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
    // নতুন কথোপকথনের শিরোনাম হবে প্রথম প্রম্পট; পরের প্রম্পটে শিরোনাম বদলাবে না।
    val existingTitle = state.conversations.firstOrNull { it.id == convId }?.title
    val conversationTitle = existingTitle ?: finalPrompt
    activeConversationId.value = convId

    val turnGroupId = UUID.randomUUID().toString()
    val userMsgId = UUID.randomUUID().toString()
    val msgAId = UUID.randomUUID().toString()

    activeMessageAId = msgAId
    resetTurnFlags()

    // সিঙ্গেল মোড: শুধু প্রাইমারি মডেল।
    val modelForTurn = state.primaryModel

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

      val routed =
        if (modelForTurn.id == AiModelCatalog.MAX_ROUTER_ID) {
          AiModelCatalog.resolveMaxRouteTarget(state.modality, finalPrompt)
        } else {
          modelForTurn
        }
      chatRepo.insertMessage(
        id = msgAId,
        conversationId = convId,
        turnGroupId = turnGroupId,
        role = MessageRole.ASSISTANT_A,
        modelId = routed.id,
        revealedModelName =
          if (modelForTurn.id == AiModelCatalog.MAX_ROUTER_ID) {
            "Max → ${routed.name}"
          } else {
            modelForTurn.name
          },
        content = "",
        isStreaming = true,
      )

      runDirectApiTurn(state, msgAId, finalPrompt)
    }
  }

  /** Sends the prompt straight to the provider whose API key the user saved. */
  private suspend fun runDirectApiTurn(
    state: BeeAiUiState,
    messageId: String,
    prompt: String,
  ) {
    val provider = ApiProvider.fromId(state.apiProviderId) ?: ApiProvider.GEMINI
    val config = DirectApiConfig(provider, state.apiKey, state.apiModel, state.apiBaseUrl)
    DirectApiClient.complete(config, prompt).fold(
      onSuccess = { reply ->
        chatRepo.updateStreamingMessage(
          id = messageId,
          content = reply.ifBlank { "(The provider returned an empty reply.)" },
          mediaUrl = "",
          mediaType = "",
          isStreaming = false,
        )
        draftState.value = draftState.value.copy(isStreaming = false)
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

  // ব্যবহারকারী উত্তর থামালে বর্তমান কনটেন্ট ও মিডিয়া অক্ষত রেখে স্ট্রিমিং বন্ধ করা হয়।
  fun stopStreaming() {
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

  fun saveApiConfig(providerId: String, apiKey: String, model: String, baseUrl: String) {
    val provider = ApiProvider.fromId(providerId) ?: ApiProvider.GEMINI
    val cleanKey = apiKey.trim()
    val cleanModel = model.trim()
    val cleanBase = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
    if (cleanKey.isEmpty()) {
      clearApiConfig()
      return
    }
    if (cleanModel.isEmpty()) {
      draftState.value =
        draftState.value.copy(snackbarMessage = "Enter a model name for ${provider.label}.")
      return
    }
    viewModelScope.launch {
      prefsRepo.setApiConfig(provider.id, cleanKey, cleanModel, cleanBase)
      prefsRepo.setSelectedModels(
        DirectApiCatalog.modelIdFor(provider.id, cleanModel),
        uiState.value.secondaryModelId,
      )
      draftState.value =
        draftState.value.copy(
          isApiKeyOpen = false,
          snackbarMessage = "Using ${provider.label} with your key",
        )
    }
  }

  fun clearApiConfig() {
    viewModelScope.launch {
      prefsRepo.clearApiConfig()
      prefsRepo.setSelectedModels(AiModelCatalog.MAX_ROUTER_ID, uiState.value.secondaryModelId)
      draftState.value =
        draftState.value.copy(isApiKeyOpen = false, snackbarMessage = "API key removed")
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
    voiceHelper.stopListening()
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
