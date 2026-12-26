package com.example.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.KeyTestState
import com.example.R
import com.example.ai.GeminiModelInfo
import com.example.audio.VoiceOption
import com.example.data.GeminiModelTier
import com.example.data.JarvisLanguage
import com.example.data.JarvisSettings
import com.example.ui.theme.AmberListening
import com.example.ui.theme.JarvisBackground
import com.example.ui.theme.JarvisOutline
import com.example.ui.theme.JarvisOutlineSubtle
import com.example.ui.theme.JarvisSurface
import com.example.ui.theme.JarvisSurfaceElevated
import com.example.ui.theme.JarvisTextMuted
import com.example.ui.theme.JarvisTextPrimary
import com.example.ui.theme.JarvisTextSecondary
import com.example.ui.theme.PinkSpeaking
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusOk
import com.example.ui.theme.VioletThinking
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: JarvisSettings,
    maskedKeyPreview: String,
    keyTestState: KeyTestState,
    availableModels: List<GeminiModelInfo>,
    availableVoices: List<VoiceOption>,
    voiceDataMissing: Boolean,
    hasMicPermission: Boolean,
    onBack: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onDeleteApiKey: () -> Unit,
    onTestApiKey: () -> Unit,
    onRefreshModels: () -> Unit,
    onSelectModelTier: (GeminiModelTier) -> Unit,
    onSelectCustomModel: (String) -> Unit,
    onSelectLanguage: (JarvisLanguage) -> Unit,
    onToggleRobotic: (Boolean) -> Unit,
    onPitchChange: (Float) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onEffectStrengthChange: (Float) -> Unit,
    onSelectVoice: (String?) -> Unit,
    onTestVoice: () -> Unit,
    onInstallVoiceData: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleBackgroundMode: (Boolean) -> Unit,
    onSaveWeatherCity: (String) -> Unit,
    onRequestMic: () -> Unit,
    onRequestContacts: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    var keyDraft by remember { mutableStateOf("") }
    var showKeyInput by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showVoiceMenu by remember { mutableStateOf(false) }
    var showModelMenu by remember { mutableStateOf(false) }
    var cityDraft by remember(settings.weatherCity) { mutableStateOf(settings.weatherCity) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = JarvisTextPrimary
                    )
                }
                Text(
                    text = "SETTINGS",
                    style = MaterialTheme.typography.titleSmall,
                    color = JarvisTextPrimary,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Gemini API Key Section
                item {
                    SettingsSectionCard(title = "GEMINI API KEY") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Key,
                                contentDescription = null,
                                tint = if (settings.hasApiKey) StatusOk else AmberListening,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (settings.hasApiKey) "Saved (encrypted): $maskedKeyPreview"
                                else "No API key saved yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (settings.hasApiKey) StatusOk else JarvisTextSecondary
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        OutlinedTextField(
                            value = keyDraft,
                            onValueChange = { keyDraft = it },
                            label = {
                                Text(if (settings.hasApiKey) "Replace API key" else "Enter Gemini API key")
                            },
                            placeholder = { Text("Supports AQ. and standard keys", color = JarvisTextMuted) },
                            singleLine = true,
                            visualTransformation = if (showKeyInput) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKeyInput = !showKeyInput }) {
                                    Icon(
                                        imageVector = if (showKeyInput) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (showKeyInput) "Hide key" else "Show key",
                                        tint = JarvisTextSecondary
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VioletThinking,
                                unfocusedBorderColor = JarvisOutline,
                                focusedTextColor = JarvisTextPrimary,
                                unfocusedTextColor = JarvisTextPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_key_input")
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (keyDraft.isNotBlank()) {
                                        onSaveApiKey(keyDraft)
                                        keyDraft = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VioletThinking,
                                    contentColor = JarvisBackground
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_key_button")
                            ) {
                                Text(if (settings.hasApiKey) "Replace" else "Add")
                            }

                            OutlinedButton(
                                onClick = onTestApiKey,
                                enabled = settings.hasApiKey && !keyTestState.testing,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_key_button")
                            ) {
                                if (keyTestState.testing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = VioletThinking
                                    )
                                } else {
                                    Text("Test", color = JarvisTextPrimary)
                                }
                            }

                            if (settings.hasApiKey) {
                                IconButton(
                                    onClick = { showDeleteConfirm = true },
                                    modifier = Modifier.testTag("delete_key_button")
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete API key",
                                        tint = StatusError
                                    )
                                }
                            }
                        }

                        if (keyTestState.message.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = keyTestState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = when (keyTestState.success) {
                                    true -> StatusOk
                                    false -> StatusError
                                    null -> JarvisTextSecondary
                                }
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Encrypted with Android Keystore AES-GCM, excluded from backups, and sent only in the x-goog-api-key header.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JarvisTextMuted
                        )
                    }
                }

                // 2. Gemini Models Section
                item {
                    SettingsSectionCard(title = "AI MODEL") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GeminiModelTier.entries.forEach { tier ->
                                val active = settings.modelTier == tier
                                Surface(
                                    color = if (active) VioletThinking.copy(alpha = 0.18f) else JarvisSurface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (active) VioletThinking else JarvisOutlineSubtle,
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectModelTier(tier) }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = tier.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (active) VioletThinking else JarvisTextPrimary
                                        )
                                        Text(
                                            text = tier.defaultModelId,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = JarvisTextMuted,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { showModelMenu = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Active: ${settings.activeModelId}",
                                        color = JarvisTextPrimary,
                                        maxLines = 1
                                    )
                                }
                                DropdownMenu(
                                    expanded = showModelMenu,
                                    onDismissRequest = { showModelMenu = false }
                                ) {
                                    val list = availableModels.ifEmpty {
                                        listOf(
                                            GeminiModelInfo("gemini-3.5-flash-lite", "Fast (Default)"),
                                            GeminiModelInfo("gemini-3.8-flash", "Smart")
                                        )
                                    }
                                    list.forEach { m ->
                                        DropdownMenuItem(
                                            text = { Text("${m.displayName} (${m.id})") },
                                            onClick = {
                                                onSelectCustomModel(m.id)
                                                showModelMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = onRefreshModels,
                                modifier = Modifier.testTag("refresh_models_button")
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = "Refresh model list",
                                    tint = VioletThinking
                                )
                            }
                        }
                    }
                }

                // 3. Language & Robotic Voice
                item {
                    SettingsSectionCard(title = "LANGUAGE & ROBOTIC VOICE") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            JarvisLanguage.entries.forEach { lang ->
                                val selected = settings.language == lang
                                Surface(
                                    color = if (selected) PinkSpeaking.copy(alpha = 0.16f) else JarvisSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(
                                            1.dp,
                                            if (selected) PinkSpeaking else JarvisOutlineSubtle,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectLanguage(lang) }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = lang.nativeName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = if (selected) PinkSpeaking else JarvisTextPrimary
                                        )
                                        Text(
                                            text = lang.bcp47,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = JarvisTextMuted
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Robotic voice effect", color = JarvisTextPrimary)
                                Text(
                                    "50 Hz ring modulation + 15 ms echo",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JarvisTextMuted
                                )
                            }
                            Switch(
                                checked = settings.roboticEffectEnabled,
                                onCheckedChange = onToggleRobotic,
                                colors = SwitchDefaults.colors(checkedTrackColor = PinkSpeaking)
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        LabeledSlider(
                            label = "Pitch",
                            valueText = String.format(Locale.US, "%.2f", settings.pitch),
                            value = settings.pitch,
                            valueRange = 0.5f..1.5f,
                            onValueChange = onPitchChange
                        )
                        LabeledSlider(
                            label = "Speed",
                            valueText = String.format(Locale.US, "%.2f×", settings.speed),
                            value = settings.speed,
                            valueRange = 0.6f..1.6f,
                            onValueChange = onSpeedChange
                        )
                        LabeledSlider(
                            label = "Effect strength",
                            valueText = "${(settings.effectStrength * 100).toInt()}%",
                            value = settings.effectStrength,
                            valueRange = 0f..0.8f,
                            enabled = settings.roboticEffectEnabled,
                            onValueChange = onEffectStrengthChange
                        )

                        Spacer(Modifier.height(6.dp))

                        Box {
                            val selectedName = settings.selectedVoiceNames[settings.language.code]
                            val currentLabel = availableVoices.firstOrNull { it.name == selectedName }?.label
                                ?: "System default (${settings.language.bcp47})"
                            OutlinedButton(
                                onClick = { showVoiceMenu = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Voice: $currentLabel", color = JarvisTextPrimary, maxLines = 1)
                            }
                            DropdownMenu(
                                expanded = showVoiceMenu,
                                onDismissRequest = { showVoiceMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("System default") },
                                    onClick = {
                                        onSelectVoice(null)
                                        showVoiceMenu = false
                                    }
                                )
                                availableVoices.forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text(v.label) },
                                        onClick = {
                                            onSelectVoice(v.name)
                                            showVoiceMenu = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onTestVoice,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PinkSpeaking,
                                    contentColor = JarvisBackground
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_voice_button")
                            ) {
                                Icon(Icons.Outlined.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Test voice")
                            }
                            if (voiceDataMissing) {
                                OutlinedButton(
                                    onClick = onInstallVoiceData,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Install voice", color = AmberListening)
                                }
                            }
                        }
                    }
                }

                // 4. Wake Words & Background Mode
                item {
                    SettingsSectionCard(title = "WAKE WORDS & BACKGROUND") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Wake word detection", color = JarvisTextPrimary)
                                Text(
                                    "Jarvis, Hey Jarvis, జార్విస్, जार्विस",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JarvisTextMuted
                                )
                            }
                            Switch(
                                checked = settings.wakeWordEnabled,
                                onCheckedChange = onToggleWakeWord,
                                colors = SwitchDefaults.colors(checkedTrackColor = AmberListening)
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Background mode", color = JarvisTextPrimary)
                                Text(
                                    "Foreground microphone service with notification",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = JarvisTextMuted
                                )
                            }
                            Switch(
                                checked = settings.backgroundModeEnabled,
                                onCheckedChange = onToggleBackgroundMode,
                                colors = SwitchDefaults.colors(checkedTrackColor = AmberListening),
                                modifier = Modifier.testTag("background_mode_switch")
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = AmberListening,
                                modifier = Modifier.size(16.dp).padding(top = 2.dp)
                            )
                            Text(
                                text = "Background listening uses extra battery and may be stopped automatically by some phone manufacturers.",
                                style = MaterialTheme.typography.bodySmall,
                                color = JarvisTextMuted
                            )
                        }
                    }
                }

                // 5. Morning Briefing City
                item {
                    SettingsSectionCard(title = "GOOD MORNING BRIEFING") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = cityDraft,
                                onValueChange = { cityDraft = it },
                                label = { Text("Weather city") },
                                placeholder = { Text("e.g., Hyderabad, Mumbai") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onSaveWeatherCity(cityDraft) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AmberListening,
                                    contentColor = JarvisBackground
                                )
                            ) {
                                Text("Save")
                            }
                        }
                    }
                }

                // 6. Permissions Helper
                item {
                    SettingsSectionCard(title = "PERMISSIONS") {
                        PermissionRow(
                            title = "Microphone",
                            status = if (hasMicPermission) "Granted" else "Not granted",
                            granted = hasMicPermission,
                            actionLabel = if (hasMicPermission) "App Info" else "Grant",
                            onClick = {
                                if (hasMicPermission) {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                } else onRequestMic()
                            }
                        )
                        PermissionRow(
                            title = "Contacts",
                            status = "Optional — for calling & messaging by name",
                            granted = false,
                            actionLabel = "Allow",
                            onClick = onRequestContacts
                        )
                        PermissionRow(
                            title = "Modify system settings",
                            status = if (Settings.System.canWrite(context)) "Granted" else "Needed for brightness control",
                            granted = Settings.System.canWrite(context),
                            actionLabel = "Open",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            }
                        )
                        PermissionRow(
                            title = "Display over other apps",
                            status = if (Settings.canDrawOverlays(context)) "Granted" else "Helps open apps from background",
                            granted = Settings.canDrawOverlays(context),
                            actionLabel = "Open",
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            }
                        )
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = JarvisSurfaceElevated,
            title = { Text("Delete API Key?", color = JarvisTextPrimary) },
            text = {
                Text(
                    "This removes your Gemini API key completely from this device. AI questions will ask for a key again; offline phone controls will keep working.",
                    color = JarvisTextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteApiKey()
                    }
                ) {
                    Text("Delete", color = StatusError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = JarvisTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        color = JarvisSurfaceElevated,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, JarvisOutlineSubtle, RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = JarvisTextMuted,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            content()
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) JarvisTextSecondary else JarvisTextMuted
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) PinkSpeaking else JarvisTextMuted
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = PinkSpeaking,
                activeTrackColor = PinkSpeaking,
                inactiveTrackColor = JarvisOutline
            )
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    status: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = JarvisTextPrimary)
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) StatusOk else JarvisTextMuted
            )
        }
        TextButton(onClick = onClick) {
            Text(actionLabel, color = VioletThinking)
        }
    }
}
