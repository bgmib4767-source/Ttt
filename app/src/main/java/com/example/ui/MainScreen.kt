package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AppLaunchCandidate
import com.example.data.AssistantState
import com.example.data.CaptionState
import com.example.data.JarvisLanguage
import com.example.data.JarvisSettings
import com.example.ui.components.ParticleOrbCanvas
import com.example.ui.components.StateChipsRow
import com.example.ui.components.WordBurstCaptions
import com.example.ui.theme.AmberGlow
import com.example.ui.theme.AmberListening
import com.example.ui.theme.IdleGlow
import com.example.ui.theme.JarvisBackground
import com.example.ui.theme.JarvisOutline
import com.example.ui.theme.JarvisOutlineSubtle
import com.example.ui.theme.JarvisSurface
import com.example.ui.theme.JarvisSurfaceElevated
import com.example.ui.theme.JarvisTextMuted
import com.example.ui.theme.JarvisTextPrimary
import com.example.ui.theme.JarvisTextSecondary
import com.example.ui.theme.PinkGlow
import com.example.ui.theme.PinkSpeaking
import com.example.ui.theme.VioletGlow
import com.example.ui.theme.VioletThinking

@Composable
fun MainScreen(
    assistantState: AssistantState,
    audioLevel: Float,
    caption: CaptionState,
    settings: JarvisSettings,
    isVisible: Boolean,
    disambiguation: List<AppLaunchCandidate>,
    onOrbTap: () -> Unit,
    onMicClick: () -> Unit,
    onSendTyped: (String) -> Unit,
    onQuickCommand: (String) -> Unit,
    onSelectLanguage: (JarvisLanguage) -> Unit,
    onSelectAppCandidate: (AppLaunchCandidate) -> Unit,
    onDemoCycle: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenNotes: () -> Unit
) {
    var showComposer by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }

    val glowColor by animateColorAsState(
        targetValue = when (assistantState) {
            AssistantState.IDLE -> IdleGlow
            AssistantState.LISTENING -> AmberGlow
            AssistantState.THINKING -> VioletGlow
            AssistantState.SPEAKING -> PinkGlow
        },
        animationSpec = tween(550),
        label = "bg_glow"
    )

    val accentColor by animateColorAsState(
        targetValue = when (assistantState) {
            AssistantState.IDLE -> VioletThinking
            AssistantState.LISTENING -> AmberListening
            AssistantState.THINKING -> VioletThinking
            AssistantState.SPEAKING -> PinkSpeaking
        },
        animationSpec = tween(350),
        label = "accent"
    )

    val quickCommands = remember(settings.language) {
        when (settings.language) {
            JarvisLanguage.TELUGU -> listOf(
                "శుభోదయం జార్విస్",
                "బ్యాటరీ ఎంత",
                "సమయం ఎంత",
                "ఫ్లాష్‌లైట్ ఆన్",
                "YouTube లో Telugu songs వెతుకు"
            )
            JarvisLanguage.HINDI -> listOf(
                "सुप्रभात जार्विस",
                "बैटरी कितनी है",
                "समय क्या है",
                "टॉर्च चालू करो",
                "वॉल्यूम 50 प्रतिशत"
            )
            JarvisLanguage.ENGLISH -> listOf(
                "Good morning Jarvis",
                "Battery level",
                "Volume 50 percent",
                "Flashlight on",
                "What time is it"
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBackground)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.44f),
                        radius = size.maxDimension * 0.62f
                    )
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header: "JARVIS" + subtle actions (Demo cycle, Notes, History, Settings)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "JARVIS",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.sp,
                        letterSpacing = 4.2.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = JarvisTextPrimary.copy(alpha = 0.88f),
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .weight(1f)
                )
                IconButton(
                    onClick = onDemoCycle,
                    modifier = Modifier.testTag("demo_cycle_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = stringResource(R.string.cd_demo_cycle),
                        tint = accentColor.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onOpenNotes,
                    modifier = Modifier.testTag("notes_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.StickyNote2,
                        contentDescription = stringResource(R.string.cd_notes),
                        tint = JarvisTextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.testTag("history_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = stringResource(R.string.cd_history),
                        tint = JarvisTextSecondary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.cd_settings),
                        tint = JarvisTextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Three pill state chips: LISTENING / THINKING / SPEAKING
            StateChipsRow(
                currentState = assistantState,
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
            )

            // Large 3D particle orb
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                ParticleOrbCanvas(
                    state = assistantState,
                    audioLevel = audioLevel,
                    isVisible = isVisible,
                    contentDesc = stringResource(R.string.cd_orb),
                    onTap = onOrbTap,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Disambiguation chips when several apps match
            AnimatedVisibility(visible = disambiguation.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    items(disambiguation) { candidate ->
                        Surface(
                            color = JarvisSurfaceElevated,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .border(1.dp, AmberListening.copy(alpha = 0.6f), RoundedCornerShape(50))
                                .clip(RoundedCornerShape(50))
                                .clickable { onSelectAppCandidate(candidate) }
                                .minimumInteractiveComponentSize()
                        ) {
                            Text(
                                text = candidate.label,
                                style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.4.sp),
                                color = AmberListening,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // Captions (max 3 lines, word-burst animation)
            WordBurstCaptions(
                caption = caption,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            // Language quick switch row (TE / EN / HI)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                JarvisLanguage.entries.forEach { lang ->
                    val selected = settings.language == lang
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) accentColor.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (selected) accentColor.copy(alpha = 0.8f) else JarvisOutlineSubtle,
                                shape = RoundedCornerShape(50)
                            )
                            .clickable { onSelectLanguage(lang) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("lang_chip_${lang.code}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${lang.shortLabel} · ${lang.nativeName}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.8.sp
                            ),
                            color = if (selected) JarvisTextPrimary else JarvisTextMuted
                        )
                    }
                }
            }

            // Quick command chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
            ) {
                items(quickCommands) { cmd ->
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(50))
                            .background(JarvisSurface)
                            .border(1.dp, JarvisOutlineSubtle, RoundedCornerShape(50))
                            .clickable { onQuickCommand(cmd) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cmd,
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            // Inline typed composer (shown when Keyboard button tapped)
            AnimatedVisibility(
                visible = showComposer,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        placeholder = {
                            Text("Ask JARVIS or enter a command…", color = JarvisTextMuted)
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = accentColor,
                            unfocusedBorderColor = JarvisOutline,
                            focusedTextColor = JarvisTextPrimary,
                            unfocusedTextColor = JarvisTextPrimary,
                            cursorColor = accentColor,
                            focusedContainerColor = JarvisSurfaceElevated,
                            unfocusedContainerColor = JarvisSurface
                        ),
                        shape = RoundedCornerShape(24.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = {
                            if (draftText.isNotBlank()) {
                                onSendTyped(draftText)
                                draftText = ""
                                showComposer = false
                            }
                        }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("composer_input")
                    )
                    IconButton(
                        onClick = {
                            if (draftText.isNotBlank()) {
                                onSendTyped(draftText)
                                draftText = ""
                                showComposer = false
                            }
                        },
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                            .testTag("send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.cd_send),
                            tint = JarvisBackground
                        )
                    }
                }
            }

            // Bottom primary controls: Mic button and Keyboard button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Spacer to keep mic centered visually opposite keyboard
                Spacer(modifier = Modifier.size(56.dp))
                Spacer(modifier = Modifier.weight(1f))

                // Primary Mic / Stop control
                val isListening = assistantState == AssistantState.LISTENING
                val isSpeaking = assistantState == AssistantState.SPEAKING
                val micBg by animateColorAsState(
                    targetValue = when {
                        isListening -> AmberListening
                        isSpeaking -> PinkSpeaking
                        else -> JarvisSurfaceElevated
                    },
                    label = "mic_bg"
                )
                val micBorder by animateColorAsState(
                    targetValue = when {
                        isListening -> AmberListening
                        isSpeaking -> PinkSpeaking
                        else -> JarvisOutline
                    },
                    label = "mic_border"
                )

                Surface(
                    onClick = onMicClick,
                    shape = CircleShape,
                    color = micBg,
                    modifier = Modifier
                        .size(72.dp)
                        .border(1.5.dp, micBorder, CircleShape)
                        .testTag("mic_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                isListening || isSpeaking -> Icons.Rounded.Stop
                                else -> Icons.Rounded.Mic
                            },
                            contentDescription = if (isListening) {
                                stringResource(R.string.cd_stop_listening)
                            } else {
                                stringResource(R.string.cd_mic)
                            },
                            tint = if (isListening || isSpeaking) JarvisBackground else JarvisTextPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                // Keyboard toggle button
                Surface(
                    onClick = { showComposer = !showComposer },
                    shape = CircleShape,
                    color = if (showComposer) accentColor.copy(alpha = 0.22f) else JarvisSurface,
                    modifier = Modifier
                        .size(56.dp)
                        .border(
                            1.dp,
                            if (showComposer) accentColor else JarvisOutline,
                            CircleShape
                        )
                        .testTag("keyboard_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (showComposer) Icons.Rounded.Close else Icons.Rounded.Keyboard,
                            contentDescription = stringResource(R.string.cd_keyboard),
                            tint = if (showComposer) accentColor else JarvisTextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}
