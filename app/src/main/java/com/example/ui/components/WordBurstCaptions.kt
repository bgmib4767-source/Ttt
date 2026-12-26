package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CaptionSpeaker
import com.example.data.CaptionState
import com.example.ui.theme.AmberListening
import com.example.ui.theme.JarvisCaptionPast
import com.example.ui.theme.JarvisTextMuted
import com.example.ui.theme.JarvisTextPrimary
import com.example.ui.theme.JarvisUserCaption
import com.example.ui.theme.PinkSpeaking
import kotlin.math.cos
import kotlin.math.sin

/**
 * Centered caption display (max 3 lines) where words appear one at a time.
 * Current word is bold and bright with a subtle particle burst animation; earlier words are grey.
 * User speech renders warm amber; JARVIS replies render soft white.
 */
@Composable
fun WordBurstCaptions(
    caption: CaptionState,
    modifier: Modifier = Modifier
) {
    val burstProgress = remember { Animatable(1f) }

    LaunchedEffect(caption.burstToken) {
        if (caption.words.isNotEmpty()) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
            )
        }
    }

    val burstColor = if (caption.speaker == CaptionSpeaker.USER) AmberListening else PinkSpeaking
    val brightColor = if (caption.speaker == CaptionSpeaker.USER) JarvisUserCaption else JarvisTextPrimary
    val pastColor = if (caption.speaker == CaptionSpeaker.USER) {
        JarvisUserCaption.copy(alpha = 0.55f)
    } else JarvisCaptionPast

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        // Subtle particle burst behind newly assembled word
        val p = burstProgress.value
        if (p < 0.99f && caption.words.isNotEmpty()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val alpha = (1f - p) * 0.65f
                for (i in 0 until 14) {
                    val angle = i * (Math.PI * 2.0 / 14.0) + caption.burstToken * 0.4
                    val dist = (8f + p * 46f) * density
                    val r = (1.4f + (1f - p) * 2.2f) * density
                    drawCircle(
                        color = burstColor.copy(alpha = alpha),
                        radius = r,
                        center = Offset(
                            x = cx + (cos(angle) * dist).toFloat(),
                            y = cy + (sin(angle) * dist * 0.42).toFloat()
                        )
                    )
                }
            }
        }

        if (caption.words.isEmpty()) {
            Text(
                text = caption.fullText,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    letterSpacing = 0.2.sp
                ),
                color = JarvisTextMuted,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            val activeIdx = caption.activeWordIndex.coerceIn(0, caption.words.lastIndex)
            // Keep a crisp trailing window so captions never overflow past 3 lines
            val windowStart = if (activeIdx > 12) activeIdx - 10 else 0
            val visibleEnd = minOf(caption.words.size, activeIdx + 1)

            val annotated = buildAnnotatedString {
                for (i in windowStart until visibleEnd) {
                    val word = caption.words[i]
                    val isCurrent = i == activeIdx
                    pushStyle(
                        SpanStyle(
                            color = if (isCurrent) brightColor else pastColor,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            fontSize = if (isCurrent) 20.sp else 17.sp
                        )
                    )
                    append(word)
                    pop()
                    if (i < visibleEnd - 1) append(" ")
                }
            }

            Text(
                text = annotated,
                style = MaterialTheme.typography.bodyLarge.copy(
                    lineHeight = 27.sp
                ),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
