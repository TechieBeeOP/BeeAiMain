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
 * Saves separate keys, models, and base URLs per provider so switching never overwrites others.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApiKeyDialog(
  initialProviderId: String,
  initialApiKey: String,
  initialModel: String,
  initialBaseUrl: String,
  savedConfigs: Map<String, DirectApiConfig> = emptyMap(),
  onSave: (providerId: String, apiKey: String, model: String, baseUrl: String) -> Unit,
  onRemoveProvider: (providerId: String) -> Unit = {},
  onClear: () -> Unit,
  onDismiss: () -> Unit,
) {
  val colors = LocalBeeAiColors.current
  val startProvider = ApiProvider.fromId(initialProviderId) ?: ApiProvider.GEMINI
  val startSaved = savedConfigs[startProvider.id]

  var provider by remember { mutableStateOf(startProvider) }
  var apiKey by remember { mutableStateOf(startSaved?.apiKey ?: initialApiKey) }
  var model by remember {
    mutableStateOf(startSaved?.model ?: initialModel.ifBlank { startProvider.defaultModel })
  }
  var baseUrl by remember {
    mutableStateOf(startSaved?.baseUrl ?: initialBaseUrl.ifBlank { startProvider.defaultBaseUrl })
  }

  fun selectProvider(next: ApiProvider) {
    if (next == provider) return
    val existing = savedConfigs[next.id]
    provider = next
    if (existing != null) {
      apiKey = existing.apiKey
      model = existing.model
      baseUrl = existing.baseUrl
    } else {
      apiKey = ""
      model = next.defaultModel
      baseUrl = next.defaultBaseUrl
    }
  }

  val isCurrentProviderSaved = savedConfigs[provider.id]?.isUsable == true
  val canSave = apiKey.isNotBlank() && model.isNotBlank() && baseUrl.isNotBlank()

  Dialog(onDismissRequest = onDismiss) {
    FrostedGlassCard(shape = RoundedCornerShape(28.dp), elevation = 16.dp) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = 580.dp)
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
            "Save keys for multiple providers independently. Saved providers appear Live in your model list.",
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
            val isSaved = savedConfigs[candidate.id]?.isUsable == true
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
                  text = candidate.label,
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
              ApiProvider.CUSTOM -> "Works with any OpenAI-compatible server (e.g. AgentRouter). Set Base URL and exact model name."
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
            onClick = { onSave(provider.id, apiKey, model, baseUrl) },
            enabled = canSave,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAccent),
            modifier = Modifier.weight(1f).testTag("api_key_save"),
          ) {
            Text(
              if (isCurrentProviderSaved) "Update ${provider.label}" else "Save ${provider.label}",
              color = Color.White,
              fontWeight = FontWeight.SemiBold,
            )
          }
          if (isCurrentProviderSaved) {
            TextButton(
              onClick = {
                onRemoveProvider(provider.id)
                apiKey = ""
                model = provider.defaultModel
                baseUrl = provider.defaultBaseUrl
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
