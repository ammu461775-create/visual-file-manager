package com.visualfilemanager.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.hypot

@Composable
fun WaterDropThemeOverlay(
    triggerKey: Int,
    origin: Offset,
    flashColor: Color,
    onFinished: () -> Unit
) {
    if (triggerKey == 0) return

    val progress = remember(triggerKey) { Animatable(0f) }

    LaunchedEffect(triggerKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
        onFinished()
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val maxRadius = hypot(size.width.toDouble(), size.height.toDouble()).toFloat()
        val radius = maxRadius * progress.value
        val alpha = (1f - progress.value).coerceIn(0f, 1f) * 0.45f

        drawCircle(
            color = flashColor.copy(alpha = alpha),
            radius = radius,
            center = origin
        )
    }
}
