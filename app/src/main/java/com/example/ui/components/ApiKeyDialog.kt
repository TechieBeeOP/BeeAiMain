package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.model.ApiProvider
import com.example.model.DirectApiConfig
import com.example.ui.theme.EmeraldConnected
import com.example.ui.theme.LocalBeeAiColors

/**
 * Multi-provider API Vault Dialog:
 * Supports multiple independent Custom (OpenAI-compatible) endpoints alongside built-in providers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeyDialog(
  initialProviderId: String,
  initialApiKey: String,
  initialModel: String,
  initialBaseUrl: String,
  savedConfigs: Map<String, DirectApiConfig> = emptyMap(),
  onSave: (slotId: String, apiKey: String, model: String, baseUrl: String) -> Unit,
  onRemoveProvider: (slotId: String) -> Unit = {},
  onClear: () -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = LocalBeeAiColors.current
  val startProvider = ApiProvider.fromId(initialProviderId) ?: ApiProvider.GEMINI
  val customConfigs =
    savedConfigs.values.filter { ApiProvider.isCustomSlot(it.slotId) && it.isUsable }

  val initialSlotId =
    when {
      ApiProvider.isCustomSlot(initialProviderId) && savedConfigs.containsKey(initialProviderId) ->
        initialProviderId
      startProvider == ApiProvider.CUSTOM ->
        customConfigs.firstOrNull()?.slotId ?: ApiProvider.newCustomSlotId()
      else -> startProvider.id
    }

  val startSaved = savedConfigs[initialSlotId]

  var provider by remember { mutableStateOf(startProvider) }
  var activeSlotId by remember { mutableStateOf(initialSlotId) }
  var apiKey by remember { mutableStateOf(startSaved?.apiKey ?: initialApiKey) }
  var model by remember {
    mutableStateOf(startSaved?.model ?: initialModel.ifBlank { startProvider.defaultModel })
  }
  var baseUrl by remember {
    mutableStateOf(startSaved?.baseUrl ?: initialBaseUrl.ifBlank { startProvider.defaultBaseUrl })
  }

  fun selectSlot(targetProvider: ApiProvider, targetSlotId: String) {
    provider = targetProvider
    activeSlotId = targetSlotId
    val existing = savedConfigs[targetSlotId]
    if (existing != null) {
      apiKey = existing.apiKey
      model = existing.model
      baseUrl = existing.baseUrl
    } else {
      apiKey = ""
      model = targetProvider.defaultModel
      baseUrl = targetProvider.defaultBaseUrl
    }
  }

  fun selectProvider(next: ApiProvider) {
    if (next == provider && next != ApiProvider.CUSTOM) return
    if (next == ApiProvider.CUSTOM) {
      val firstCustom = customConfigs.firstOrNull()
      if (firstCustom != null) {
        selectSlot(ApiProvider.CUSTOM, firstCustom.slotId)
      } else {
        selectSlot(ApiProvider.CUSTOM, ApiProvider.newCustomSlotId())
      }
    } else {
      selectSlot(next, next.id)
    }
  }

  val isCurrentSlotSaved = savedConfigs[activeSlotId]?.isUsable == true
  val canSave = apiKey.isNotBlank() && model.isNotBlank() && baseUrl.isNotBlank()

  Dialog(onDismissRequest = onDismiss) {
    FrostedGlassCard(shape = RoundedCornerShape(28.dp), elevation = 16.dp) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Key,
              contentDescription = null,
              tint = colors.primaryAccent,
            )
            Text(
              text = "Manage AI API Keys",
              style = MaterialTheme.typography.titleLarge,
              color = colors.textPrimary,
            )
          }
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = colors.textSecondary)
          }
        }

        Text(
          text =
            "Save keys for multiple providers and unlimited Custom endpoints. Saved items appear Live in your model list.",
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )

        Text(
          text = "Provider (${savedConfigs.count { it.value.isUsable }} saved)",
          style = MaterialTheme.typography.labelLarge,
          color = colors.textPrimary,
        )

        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ApiProvider.entries.forEach { candidate ->
            val active = candidate == provider
            val isSaved =
              if (candidate == ApiProvider.CUSTOM) {
                customConfigs.isNotEmpty()
              } else {
                savedConfigs[candidate.id]?.isUsable == true
              }
            Surface(
              onClick = { selectProvider(candidate) },
              shape = RoundedCornerShape(999.dp),
              color = if (active) colors.primaryAccent.copy(alpha = 0.16f) else colors.glassSurface,
              border =
                BorderStroke(
                  1.dp,
                  when {
                    active -> colors.primaryAccent
                    isSaved -> EmeraldConnected.copy(alpha = 0.6f)
                    else -> colors.glassBorder
                  },
                ),
              modifier = Modifier.testTag("api_provider_${candidate.id}"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                if (isSaved) {
                  Box(
                    modifier =
                      Modifier.size(7.dp)
                        .background(EmeraldConnected, CircleShape)
                  )
                }
                Text(
                  text =
                    if (candidate == ApiProvider.CUSTOM && customConfigs.size > 1) {
                      "${candidate.label} (${customConfigs.size})"
                    } else {
                      candidate.label
                    },
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = if (active || isSaved) FontWeight.SemiBold else FontWeight.Normal,
                  color =
                    when {
                      active -> colors.primaryAccent
                      isSaved -> EmeraldConnected
                      else -> colors.textPrimary
                    },
                )
              }
            }
          }
        }

        // Custom endpoints switcher + "+ Add new" button
        if (provider == ApiProvider.CUSTOM) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "Saved Custom APIs (${customConfigs.size})",
              style = MaterialTheme.typography.labelMedium,
              color = colors.textSecondary,
            )
            FlowRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              customConfigs.forEach { cfg ->
                val isSlotActive = cfg.slotId == activeSlotId
                Surface(
                  onClick = { selectSlot(ApiProvider.CUSTOM, cfg.slotId) },
                  shape = RoundedCornerShape(999.dp),
                  color =
                    if (isSlotActive) {
                      EmeraldConnected.copy(alpha = 0.16f)
                    } else {
                      colors.glassSurface
                    },
                  border =
                    BorderStroke(
                      1.dp,
                      if (isSlotActive) EmeraldConnected else EmeraldConnected.copy(alpha = 0.45f),
                    ),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Box(
                      modifier =
                        Modifier.size(6.dp)
                          .background(EmeraldConnected, CircleShape)
                    )
                    Text(
                      text = cfg.model,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = if (isSlotActive) FontWeight.Bold else FontWeight.Medium,
                      color = if (isSlotActive) EmeraldConnected else colors.textPrimary,
                    )
                  }
                }
              }

              // "+ Add new" chip to create a fresh custom endpoint without overwriting existing ones
              val isAddingNew = !isCurrentSlotSaved
              Surface(
                onClick = {
                  if (!isAddingNew) {
                    selectSlot(ApiProvider.CUSTOM, ApiProvider.newCustomSlotId())
                  }
                },
                shape = RoundedCornerShape(999.dp),
                color =
                  if (isAddingNew) {
                    colors.primaryAccent.copy(alpha = 0.16f)
                  } else {
                    colors.glassSurface
                  },
                border =
                  BorderStroke(
                    1.dp,
                    if (isAddingNew) colors.primaryAccent else colors.glassBorder,
                  ),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add new custom API",
                    tint = if (isAddingNew) colors.primaryAccent else colors.textPrimary,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text = "Add new",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isAddingNew) colors.primaryAccent else colors.textPrimary,
                  )
                }
              }
            }
          }
        }

        OutlinedTextField(
          value = model,
          onValueChange = { model = it },
          label = { Text("Model name") },
          placeholder = { Text(provider.defaultModel.ifBlank { "model-name" }) },
          singleLine = true,
          shape = RoundedCornerShape(16.dp),
          colors = fieldColors(),
          modifier = Modifier.fillMaxWidth().testTag("api_model_input"),
        )

        OutlinedTextField(
          value = apiKey,
          onValueChange = { apiKey = it },
          label = { Text("API key") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
          shape = RoundedCornerShape(16.dp),
          colors = fieldColors(),
          modifier = Modifier.fillMaxWidth().testTag("api_key_input"),
        )

        OutlinedTextField(
          value = baseUrl,
          onValueChange = { baseUrl = it },
          label = { Text("Base URL") },
          singleLine = true,
          shape = RoundedCornerShape(16.dp),
          colors = fieldColors(),
          modifier = Modifier.fillMaxWidth().testTag("api_base_url_input"),
        )

        Text(
          text =
            when (provider) {
              ApiProvider.GEMINI -> "Get a key at aistudio.google.com. Model example: gemini-2.5-flash"
              ApiProvider.OPENAI -> "Get a key at platform.openai.com. Model example: gpt-4o-mini"
              ApiProvider.ANTHROPIC -> "Get a key at console.anthropic.com. Model example: claude-sonnet-4-5"
              ApiProvider.OPENROUTER -> "OpenRouter uses one key for many models. Model example: openai/gpt-4o-mini"
              ApiProvider.CUSTOM -> "Add as many OpenAI-compatible servers as you want (AgentRouter, Groq, DeepSeek, etc.)."
            },
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = { onSave(activeSlotId, apiKey, model, baseUrl) },
            enabled = canSave,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAccent),
            modifier = Modifier.weight(1f).testTag("api_key_save"),
          ) {
            Text(
              if (isCurrentSlotSaved) "Update Key" else "Save Key",
              color = Color.White,
              fontWeight = FontWeight.SemiBold,
            )
          }
          if (isCurrentSlotSaved) {
            TextButton(
              onClick = {
                onRemoveProvider(activeSlotId)
                if (provider == ApiProvider.CUSTOM) {
                  selectSlot(ApiProvider.CUSTOM, ApiProvider.newCustomSlotId())
                } else {
                  apiKey = ""
                  model = provider.defaultModel
                  baseUrl = provider.defaultBaseUrl
                }
              },
              modifier = Modifier.testTag("api_key_clear"),
            ) {
              Text("Remove", color = Color(0xFFEF4444))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
  focusedBorderColor = LocalBeeAiColors.current.primaryAccent,
  unfocusedBorderColor = LocalBeeAiColors.current.glassBorder,
)
