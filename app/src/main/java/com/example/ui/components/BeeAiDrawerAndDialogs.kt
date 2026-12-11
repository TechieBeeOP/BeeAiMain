package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ConversationEntity
import com.example.ui.theme.LocalBeeAiColors
import java.io.File

@Composable
fun BeeAiDrawerContent(
    conversations: List<ConversationEntity>,
    activeConversationId: String?,
    isDarkTheme: Boolean,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onCloseDrawer: () -> Unit,
) {
    val colors = LocalBeeAiColors.current

    ModalDrawerSheet(
        drawerContainerColor = colors.glassElevated,
        modifier = Modifier.width(310.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Bee Ai",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )

                IconButton(onClick = onCloseDrawer) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close drawer",
                        tint = colors.textSecondary,
                    )
                }
            }

            Button(
                onClick = {
                    onNewChat()
                    onCloseDrawer()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("drawer_new_chat"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddComment,
                    contentDescription = null,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("New Chat")
            }

            HorizontalDivider(color = colors.glassBorder)

            Text(
                text = "Recent Chats (${conversations.size})",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (conversations.isEmpty()) {
                    item {
                        Text(
                            text = "No saved conversations yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    items(
                        items = conversations,
                        key = { it.id },
                    ) { item ->
                        val isActive = item.id == activeConversationId
                        Surface(
                            onClick = {
                                onSelectConversation(item.id)
                                onCloseDrawer()
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) {
                                colors.primaryAccent.copy(alpha = 0.16f)
                            } else {
                                colors.glassSurface.copy(alpha = 0.65f)
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isActive) {
                                    colors.primaryAccent.copy(alpha = 0.45f)
                                } else {
                                    colors.glassBorder
                                },
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = if (isActive) colors.primaryAccent else colors.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )

                                Text(
                                    text = item.title.ifBlank { "Untitled Chat" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )

                                IconButton(
                                    onClick = { onDeleteConversation(item.id) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete chat",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.glassBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) {
                            Icons.Rounded.DarkMode
                        } else {
                            Icons.Rounded.LightMode
                        },
                        contentDescription = null,
                        tint = colors.primaryAccent,
                    )

                    Text(
                        text = if (isDarkTheme) {
                            "OLED Dark Mode"
                        } else {
                            "Pastel Light Mode"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                    )
                }

                Switch(
                    checked = isDarkTheme,
                    onCheckedChange = onToggleTheme,
                    modifier = Modifier.testTag("theme_toggle_switch"),
                )
            }
        }
    }
}

@Composable
fun SettingsDialog(
    isDarkTheme: Boolean,
    hasApiKey: Boolean = false,
    onToggleTheme: (Boolean) -> Unit,
    onNewChat: () -> Unit,
    onOpenApiKeys: () -> Unit = {},
    onOpenIconPreviews: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalBeeAiColors.current

    Dialog(onDismissRequest = onDismiss) {
        FrostedGlassCard(
            shape = RoundedCornerShape(28.dp),
            elevation = 16.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Settings & Actions",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )

                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = colors.textSecondary,
                        )
                    }
                }

                Surface(
                    onClick = {
                        onNewChat()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.primaryAccent.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.AddComment,
                            contentDescription = null,
                            tint = colors.primaryAccent,
                        )

                        Text(
                            "Start New Chat",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Dark OLED Mode",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )

                    Switch(
                        checked = isDarkTheme,
                        onCheckedChange = onToggleTheme,
                    )
                }

                Surface(
                    onClick = {
                        onDismiss()
                        onOpenApiKeys()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_api_keys"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Key,
                            contentDescription = null,
                            tint = colors.primaryAccent,
                        )

                        Column {
                            Text(
                                "Add your AI API key",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )

                            Text(
                                if (hasApiKey) {
                                    "A key is saved on this device"
                                } else {
                                    "Gemini, OpenAI, Claude, OpenRouter or a custom server"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }

                Surface(
                    onClick = {
                        onDismiss()
                        onOpenIconPreviews()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = colors.glassSurface,
                    border = BorderStroke(1.dp, colors.glassBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = colors.primaryAccent,
                        )

                        Text(
                            "Adaptive Icon Mask Previews",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptiveIconMaskPreviewDialog(
    onDismiss: () -> Unit,
) {
    val colors = LocalBeeAiColors.current

    val teardropShape = remember {
        GenericShape { size, _ ->
            val w = size.width
            val h = size.height

            moveTo(w * 0.5f, 0f)
            cubicTo(w * 0.85f, 0f, w, h * 0.25f, w, h * 0.55f)
            cubicTo(w, h * 0.82f, w * 0.8f, h, w * 0.5f, h)
            cubicTo(w * 0.2f, h, 0f, h * 0.82f, 0f, h * 0.55f)
            cubicTo(0f, h * 0.15f, w * 0.15f, 0f, w * 0.5f, 0f)
            close()
        }
    }

    val masks: List<Triple<String, Shape, Boolean>> = listOf(
        Triple("Circle", CircleShape, false),
        Triple("Squircle", RoundedCornerShape(32), false),
        Triple("Rounded Sq", RoundedCornerShape(18.dp), false),
        Triple("Rounded Rect", RoundedCornerShape(12.dp), false),
        Triple("Teardrop", teardropShape, false),
        Triple("Themed Mono", CircleShape, true),
    )

    Dialog(onDismissRequest = onDismiss) {
        FrostedGlassCard(
            shape = RoundedCornerShape(28.dp),
            elevation = 16.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Bee AI Adaptive Icon Masks",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )

                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = colors.textSecondary,
                        )
                    }
                }

                Text(
                    text = "Previews of the single adaptive foreground + gradient background rendered across Android launcher shapes.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    maxItemsInEachRow = 3,
                ) {
                    masks.forEach { (label, shape, monochrome) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(shape)
                                    .background(
                                        if (monochrome) {
                                            colors.primaryAccent.copy(alpha = 0.20f)
                                        } else {
                                            Color.Transparent
                                        }
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (monochrome) {
                                    Image(
                                        painter = painterResource(
                                            id = R.drawable.ic_launcher_monochrome
                                        ),
                                        contentDescription = "$label icon preview",
                                        colorFilter = ColorFilter.tint(
                                            colors.primaryAccent
                                        ),
                                        modifier = Modifier.requiredSize(108.dp),
                                    )
                                } else {
                                    Image(
                                        painter = painterResource(
                                            id = R.drawable.ic_launcher_background
                                        ),
                                        contentDescription = null,
                                        modifier = Modifier.requiredSize(108.dp),
                                    )

                                    Image(
                                        painter = painterResource(
                                            id = R.drawable.ic_launcher_foreground
                                        ),
                                        contentDescription = "$label icon preview",
                                        modifier = Modifier.requiredSize(108.dp),
                                    )
                                }
                            }

                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ZoomedMediaDialog(
    mediaUrl: String,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }

    val model: Any = if (mediaUrl.startsWith("/")) {
        File(mediaUrl)
    } else {
        mediaUrl
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xEE0D0B14))
                .clickable(onClick = onDismiss),
        ) {
            AsyncImage(
                model = model,
                contentDescription = "Zoomed media preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 3.5f)
                        }
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = onSave,
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF6366F1),
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = 14.dp,
                            vertical = 9.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "Save",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )

                        Text(
                            "Save",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = Color(0x55FFFFFF),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close zoom",
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlLivePreviewDialog(
    htmlCode: String,
    onDismiss: () -> Unit,
) {
    val colors = LocalBeeAiColors.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.meshTop,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 16.dp,
                            vertical = 10.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Website Live Preview",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.textPrimary,
                    )

                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Close preview",
                            tint = colors.textPrimary,
                        )
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            loadDataWithBaseURL(
                                null,
                                htmlCode,
                                "text/html",
                                "utf-8",
                                null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
