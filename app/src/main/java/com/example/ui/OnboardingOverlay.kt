package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.JarvisLanguage
import com.example.ui.theme.AmberListening
import com.example.ui.theme.JarvisBackground
import com.example.ui.theme.JarvisOutlineSubtle
import com.example.ui.theme.JarvisSurfaceElevated
import com.example.ui.theme.JarvisTextMuted
import com.example.ui.theme.JarvisTextPrimary
import com.example.ui.theme.JarvisTextSecondary
import com.example.ui.theme.VioletThinking

/**
 * First-run setup flow:
 * Step 0: Language (Telugu, English, Hindi)
 * Step 1: Gemini API key (skippable)
 * Step 2: Permissions one at a time with plain reason
 */
@Composable
fun OnboardingOverlay(
    selectedLanguage: JarvisLanguage,
    hasMicPermission: Boolean,
    onSelectLanguage: (JarvisLanguage) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onRequestMic: () -> Unit,
    onRequestContacts: () -> Unit,
    onFinish: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var apiKeyDraft by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "JARVIS",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 18.sp,
                    letterSpacing = 5.sp
                ),
                color = JarvisTextPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "STEP ${step + 1} OF 3",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisTextMuted
            )

            Spacer(Modifier.height(28.dp))

            when (step) {
                0 -> {
                    Icon(
                        Icons.Outlined.Translate,
                        contentDescription = null,
                        tint = VioletThinking,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Choose your language",
                        style = MaterialTheme.typography.headlineSmall,
                        color = JarvisTextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "This sets speech recognition, replies, and voice. You can switch anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        JarvisLanguage.entries.forEach { lang ->
                            val active = selectedLanguage == lang
                            Surface(
                                color = if (active) VioletThinking.copy(alpha = 0.16f) else JarvisSurfaceElevated,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        1.2.dp,
                                        if (active) VioletThinking else JarvisOutlineSubtle,
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSelectLanguage(lang) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        lang.nativeName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = JarvisTextPrimary
                                    )
                                    Text(
                                        lang.bcp47,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) VioletThinking else JarvisTextMuted
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Button(
                        onClick = { step = 1 },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VioletThinking,
                            contentColor = JarvisBackground
                        ),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_next_0")
                    ) {
                        Text("Continue")
                    }
                }

                1 -> {
                    Icon(
                        Icons.Outlined.Key,
                        contentDescription = null,
                        tint = AmberListening,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Add Gemini API key",
                        style = MaterialTheme.typography.headlineSmall,
                        color = JarvisTextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Your key stays encrypted on this phone. You can skip this for now and still use offline phone controls.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("Gemini API key (optional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = {
                            if (apiKeyDraft.isNotBlank()) onSaveApiKey(apiKeyDraft)
                            step = 2
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberListening,
                            contentColor = JarvisBackground
                        ),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_next_1")
                    ) {
                        Text(if (apiKeyDraft.isBlank()) "Skip for now" else "Save & continue")
                    }
                }

                2 -> {
                    Icon(
                        Icons.Outlined.Mic,
                        contentDescription = null,
                        tint = VioletThinking,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Quick permissions",
                        style = MaterialTheme.typography.headlineSmall,
                        color = JarvisTextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Grant only what you need. JARVIS will never crash if a permission is declined.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = JarvisTextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(20.dp))
                    Surface(
                        color = JarvisSurfaceElevated,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().border(1.dp, JarvisOutlineSubtle, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Microphone", color = JarvisTextPrimary, fontWeight = FontWeight.Medium)
                                    Text(
                                        "Needed to hear voice commands and wake words.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JarvisTextMuted
                                    )
                                }
                                TextButton(onClick = onRequestMic) {
                                    Text(if (hasMicPermission) "Granted" else "Allow", color = AmberListening)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Contacts (optional)", color = JarvisTextPrimary, fontWeight = FontWeight.Medium)
                                    Text(
                                        "Only used when you ask to call or message someone by name.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JarvisTextMuted
                                    )
                                }
                                TextButton(onClick = onRequestContacts) {
                                    Text("Allow", color = VioletThinking)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = onFinish,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VioletThinking,
                            contentColor = JarvisBackground
                        ),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_finish")
                    ) {
                        Text("Start JARVIS")
                    }
                }
            }
        }
    }
}
