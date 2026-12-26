package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AssistantState
import com.example.ui.theme.AmberListening
import com.example.ui.theme.JarvisOutlineSubtle
import com.example.ui.theme.JarvisTextMuted
import com.example.ui.theme.PinkSpeaking
import com.example.ui.theme.VioletThinking

@Composable
fun StateChipsRow(
    currentState: AssistantState,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatePillChip(
            label = stringResource(R.string.chip_listening),
            activeColor = AmberListening,
            isActive = currentState == AssistantState.LISTENING
        )
        StatePillChip(
            label = stringResource(R.string.chip_thinking),
            activeColor = VioletThinking,
            isActive = currentState == AssistantState.THINKING
        )
        StatePillChip(
            label = stringResource(R.string.chip_speaking),
            activeColor = PinkSpeaking,
            isActive = currentState == AssistantState.SPEAKING
        )
    }
}

@Composable
private fun StatePillChip(
    label: String,
    activeColor: Color,
    isActive: Boolean
) {
    val borderColor by animateColorAsState(
        targetValue = if (isActive) activeColor else JarvisOutlineSubtle,
        animationSpec = tween(260),
        label = "chip_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (isActive) activeColor else JarvisTextMuted,
        animationSpec = tween(260),
        label = "chip_text"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isActive) activeColor.copy(alpha = 0.14f) else Color.Transparent,
        animationSpec = tween(260),
        label = "chip_bg"
    )

    Box(
        modifier = Modifier
            .drawBehind {
                if (isActive) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(activeColor.copy(alpha = 0.30f), Color.Transparent),
                            radius = size.maxDimension * 0.85f
                        ),
                        radius = size.maxDimension * 0.85f
                    )
                }
            }
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(width = if (isActive) 1.2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (isActive) activeColor else JarvisTextMuted.copy(alpha = 0.35f))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 10.sp,
                    letterSpacing = 1.9.sp
                ),
                color = textColor,
                maxLines = 1
            )
        }
    }
}
