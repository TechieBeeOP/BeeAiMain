package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AiOrbView(
  isListening: Boolean,
  isStreaming: Boolean,
  rmsAmplitude: Float,
  modifier: Modifier = Modifier,
  orbSize: Dp = 196.dp,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "orb_transition")

  val floatY by
    infiniteTransition.animateFloat(
      initialValue = -7f,
      targetValue = 7f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 3000, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "orb_float",
    )

  val tiltAngle by
    infiniteTransition.animateFloat(
      initialValue = -3.5f,
      targetValue = 3.5f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "orb_tilt",
    )

  val phase by
    infiniteTransition.animateFloat(
      initialValue = 0f,
      targetValue = (2f * PI).toFloat(),
      animationSpec =
        infiniteRepeatable(
          animation =
            tween(
              durationMillis = if (isStreaming || isListening) 2400 else 6000,
              easing = LinearEasing,
            ),
          repeatMode = RepeatMode.Restart,
        ),
      label = "orb_phase",
    )

  val breathe by
    infiniteTransition.animateFloat(
      initialValue = 0.96f,
      targetValue = 1.04f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "orb_breathe",
    )

  val activePulse by
    animateFloatAsState(
      targetValue =
        when {
          isListening -> 1.06f + rmsAmplitude * 0.14f
          isStreaming -> 1.05f
          else -> 1f
        },
      animationSpec = spring(dampingRatio = 0.6f),
      label = "orb_active_scale",
    )

  val scale = breathe * activePulse
  val logoSize = orbSize * 0.74f

  Box(
    modifier =
      modifier
        .size(orbSize)
        .offset(y = floatY.dp)
        .graphicsLayer {
          scaleX = scale
          scaleY = scale
          rotationZ = if (isStreaming || isListening) tiltAngle * 1.5f else tiltAngle
        }
        .semantics {
          contentDescription =
            if (isListening) "Bee Ai logo listening to voice input" else "Bee Ai animated logo"
        },
    contentAlignment = Alignment.Center,
  ) {
    // লোগোর চারপাশে লাইভ কালারফুল অরা ও রিম গ্লো
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val r = size.minDimension * 0.37f

      drawCircle(
        brush =
          Brush.radialGradient(
            colors =
              listOf(
                Color(0x77EC4899),
                Color(0x558B5CF6),
                Color(0x3806B6D4),
                Color.Transparent,
              ),
            center = center,
            radius = r * 1.48f,
          ),
        radius = r * 1.48f,
        center = center,
      )

      val glowOffset =
        Offset(
          center.x + cos(phase) * r * 0.22f,
          center.y + sin(phase) * r * 0.22f,
        )
      drawCircle(
        brush =
          Brush.radialGradient(
            colors = listOf(Color(0x6622D3EE), Color(0x33F97316), Color.Transparent),
            center = glowOffset,
            radius = r * 1.15f,
          ),
        radius = r * 1.15f,
        center = center,
      )

      drawCircle(
        brush =
          Brush.linearGradient(
            colors =
              listOf(
                Color(0xCCFFFFFF),
                Color(0x88EC4899),
                Color(0x8822D3EE),
                Color(0xAAFFFFFF),
              )
          ),
        radius = r * 1.02f,
        center = center,
        style = Stroke(width = 2.5f),
      )
    }

    // তোমার Bee Ai গোল লোগো
    Image(
      painter = painterResource(id = R.drawable.bee_orb_logo),
      contentDescription = "Bee Ai Logo",
      contentScale = ContentScale.Crop,
      modifier =
        Modifier
          .size(logoSize)
          .shadow(elevation = 14.dp, shape = CircleShape, clip = false)
          .clip(CircleShape),
    )
  }
}
