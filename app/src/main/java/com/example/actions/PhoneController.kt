package com.example.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.data.AppLaunchCandidate
import com.example.data.JarvisLanguage
import com.example.data.LocalizedMessages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.min

sealed interface ActionExecutionResult {
    data class Spoken(val message: String) : ActionExecutionResult
    data class DisambiguateApps(
        val candidates: List<AppLaunchCandidate>,
        val message: String
    ) : ActionExecutionResult
    data class LanguageChange(val language: JarvisLanguage, val message: String) : ActionExecutionResult
    data class NeedCityForBriefing(val message: String) : ActionExecutionResult
    data class SaveNote(val content: String, val message: String) : ActionExecutionResult
}

/**
 * Executes real Android phone controls with zero mock replies.
 * Honest when Android restricts an action (opens the corresponding settings screen).
 */
class PhoneController(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // Aliases for Telugu, Hindi, and common spoken app names
    private val appAliases = mapOf(
        "వాట్సాప్" to "whatsapp",
        "व्हाट्सऐप" to "whatsapp",
        "व्हाट्सएप" to "whatsapp",
        "what's app" to "whatsapp",
        "whats app" to "whatsapp",
        "యూట్యూబ్" to "youtube",
        "यूट्यूब" to "youtube",
        "you tube" to "youtube",
        "కెమెరా" to "camera",
        "कैमरा" to "camera",
        "సెట్టింగ్స్" to "settings",
        "सेटिंग्स" to "settings",
        "గూగుల్ మ్యాప్స్" to "maps",
        "మ్యాప్స్" to "maps",
        "मैप्स" to "maps",
        "ఇన్‌స్టాగ్రామ్" to "instagram",
        "इंस्टाग्राम" to "instagram",
        "క్రోమ్" to "chrome",
        "क्रोम" to "chrome",
        "ఫోన్" to "phone",
        "फोन" to "phone",
        "క్యాలిక్యులేటర్" to "calculator",
        "कैलकुलेटर" to "calculator",
        "గడియారం" to "clock",
        "घड़ी" to "clock",
        "గ్యాలరీ" to "photos",
        "गैलरी" to "gallery",
        "మెసేజెస్" to "messages",
        "मैसेज" to "messages",
        "జీమెయిల్" to "gmail",
        "जीमेल" to "gmail",
        "స్పాటిఫై" to "spotify",
        "स्पॉटिफाई" to "spotify"
    )

    suspend fun execute(
        action: PhoneAction,
        language: JarvisLanguage,
        weatherCity: String
    ): ActionExecutionResult {
        return when (action) {
            is PhoneAction.SwitchLanguage -> {
                ActionExecutionResult.LanguageChange(
                    action.language,
                    LocalizedMessages.languageSwitched(action.language)
                )
            }

            is PhoneAction.GoodMorningBriefing -> buildGoodMorningBriefing(language, weatherCity)

            is PhoneAction.OpenApp -> openAppByName(action.appQuery, language)

            is PhoneAction.YouTubeSearch -> openYouTubeSearch(action.query, language)

            is PhoneAction.AdjustVolume -> adjustVolume(action, language)

            is PhoneAction.MediaControl -> controlMedia(action.operation, language)

            is PhoneAction.SetFlashlight -> setFlashlight(action.on, language)

            is PhoneAction.SetBrightness -> setBrightness(action, language)

            is PhoneAction.SetAlarm -> setAlarm(action, language)

            is PhoneAction.SetTimer -> setTimer(action, language)

            is PhoneAction.SetReminder -> setReminder(action.title, language)

            is PhoneAction.DialContact -> dialContact(action.target, language)

            is PhoneAction.PrepareMessage -> prepareMessage(action, language)

            is PhoneAction.OpenCamera -> openCamera(language)

            is PhoneAction.NavigateMaps -> openMapsNavigation(action.destination, language)

            is PhoneAction.WebSearch -> openWebSearch(action.query, language)

            is PhoneAction.BatteryStatus -> ActionExecutionResult.Spoken(batteryMessage(language))

            is PhoneAction.TimeAndDate -> ActionExecutionResult.Spoken(timeDateMessage(language))

            is PhoneAction.OpenSettingsPanel -> openSettingsPanel(action.target, language)

            is PhoneAction.CreateVoiceNote -> ActionExecutionResult.SaveNote(
                content = action.content,
                message = LocalizedMessages.noteSaved(language)
            )
        }
    }

    fun launchCandidate(candidate: AppLaunchCandidate, language: JarvisLanguage): String {
        val intent = context.packageManager.getLaunchIntentForPackage(candidate.packageName)
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                context.startActivity(intent)
                when (language) {
                    JarvisLanguage.TELUGU -> "${candidate.label} తెరుస్తున్నాను."
                    JarvisLanguage.HINDI -> "${candidate.label} खोल रहा हूँ।"
                    JarvisLanguage.ENGLISH -> "Opening ${candidate.label}."
                }
            }.getOrElse {
                when (language) {
                    JarvisLanguage.TELUGU -> "${candidate.label} తెరవలేకపోయాను."
                    JarvisLanguage.HINDI -> "${candidate.label} नहीं खोल सका।"
                    JarvisLanguage.ENGLISH -> "Couldn't launch ${candidate.label}."
                }
            }
        } else {
            LocalizedMessages.appNotFound(language, candidate.label)
        }
    }

    private fun openAppByName(rawQuery: String, language: JarvisLanguage): ActionExecutionResult {
        val normalized = normalizeAppName(rawQuery)
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(mainIntent, 0)
            .map { info ->
                AppLaunchCandidate(
                    label = info.loadLabel(pm).toString(),
                    packageName = info.activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }

        // 1. Exact case-insensitive label match
        val exact = resolved.filter { it.label.equals(normalized, ignoreCase = true) }
        if (exact.size == 1) {
            return ActionExecutionResult.Spoken(launchCandidate(exact.first(), language))
        }

        // 2. Substring match
        val contains = resolved.filter {
            it.label.lowercase().contains(normalized) ||
                it.packageName.lowercase().contains(normalized.replace(" ", ""))
        }
        if (contains.size == 1) {
            return ActionExecutionResult.Spoken(launchCandidate(contains.first(), language))
        }
        if (contains.size > 1) {
            val top = contains.take(4)
            val names = top.joinToString(", ") { it.label }
            return ActionExecutionResult.DisambiguateApps(
                top,
                LocalizedMessages.multipleAppsMatch(language, names)
            )
        }

        // 3. Fuzzy Levenshtein match
        val fuzzy = resolved
            .map { it to levenshtein(normalized, it.label.lowercase()) }
            .filter { (cand, dist) ->
                val maxAllowed = maxOf(2, min(normalized.length, cand.label.length) / 2)
                dist <= maxAllowed
            }
            .sortedBy { it.second }
            .take(3)

        if (fuzzy.size == 1 || (fuzzy.size > 1 && fuzzy[0].second + 2 <= fuzzy[1].second)) {
            return ActionExecutionResult.Spoken(launchCandidate(fuzzy.first().first, language))
        }
        if (fuzzy.size > 1) {
            val top = fuzzy.map { it.first }
            val names = top.joinToString(", ") { it.label }
            return ActionExecutionResult.DisambiguateApps(
                top,
                LocalizedMessages.multipleAppsMatch(language, names)
            )
        }

        return ActionExecutionResult.Spoken(LocalizedMessages.appNotFound(language, rawQuery))
    }

    private fun openYouTubeSearch(query: String, language: JarvisLanguage): ActionExecutionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val appIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedApp = runCatching {
            if (appIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(appIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)

        if (!launchedApp) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=$encoded")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(webIntent) }
        }

        val msg = when (language) {
            JarvisLanguage.TELUGU -> "YouTube లో $query వెతుకుతున్నాను."
            JarvisLanguage.HINDI -> "YouTube पर $query खोज रहा हूँ।"
            JarvisLanguage.ENGLISH -> "Searching YouTube for $query."
        }
        return ActionExecutionResult.Spoken(msg)
    }

    private fun adjustVolume(
        action: PhoneAction.AdjustVolume,
        language: JarvisLanguage
    ): ActionExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (action.target) {
            VolumeTarget.MEDIA -> AudioManager.STREAM_MUSIC
            VolumeTarget.RING -> AudioManager.STREAM_RING
            VolumeTarget.ALARM -> AudioManager.STREAM_ALARM
        }
        val label = when (action.target) {
            VolumeTarget.MEDIA -> "Media"
            VolumeTarget.RING -> "Ring"
            VolumeTarget.ALARM -> "Alarm"
        }

        return try {
            when (action.operation) {
                VolumeOperation.UP -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    val pct = currentPercent(am, stream)
                    ActionExecutionResult.Spoken(volumeReply(language, label, pct))
                }
                VolumeOperation.DOWN -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    val pct = currentPercent(am, stream)
                    ActionExecutionResult.Spoken(volumeReply(language, label, pct))
                }
                VolumeOperation.MUTE -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult.Spoken(
                        when (language) {
                            JarvisLanguage.TELUGU -> "$label వాల్యూమ్ మ్యూట్ చేసాను."
                            JarvisLanguage.HINDI -> "$label वॉल्यूम म्यूट कर दिया।"
                            JarvisLanguage.ENGLISH -> "$label volume muted."
                        }
                    )
                }
                VolumeOperation.UNMUTE -> {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                    val pct = currentPercent(am, stream)
                    ActionExecutionResult.Spoken(volumeReply(language, label, pct))
                }
                VolumeOperation.SET_PERCENT -> {
                    val pct = (action.percent ?: 50).coerceIn(0, 100)
                    val max = am.getStreamMaxVolume(stream)
                    val targetIdx = ((pct / 100f) * max).toInt().coerceIn(0, max)
                    am.setStreamVolume(stream, targetIdx, AudioManager.FLAG_SHOW_UI)
                    ActionExecutionResult.Spoken(volumeReply(language, label, pct))
                }
            }
        } catch (_: SecurityException) {
            openSettingsPanel(SettingsPanelTarget.WIFI, language)
            ActionExecutionResult.Spoken(
                when (language) {
                    JarvisLanguage.TELUGU -> "Do Not Disturb కారణంగా ఆ వాల్యూమ్ మార్చలేను."
                    JarvisLanguage.HINDI -> "Do Not Disturb के कारण यह वॉल्यूम नहीं बदल सका।"
                    JarvisLanguage.ENGLISH -> "Android blocked changing $label volume because of Do Not Disturb."
                }
            )
        }
    }

    private fun currentPercent(am: AudioManager, stream: Int): Int {
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        return (am.getStreamVolume(stream) * 100) / max
    }

    private fun volumeReply(language: JarvisLanguage, label: String, pct: Int): String = when (language) {
        JarvisLanguage.TELUGU -> "$label వాల్యూమ్ $pct శాతం పెట్టాను."
        JarvisLanguage.HINDI -> "$label वॉल्यूम $pct प्रतिशत कर दिया।"
        JarvisLanguage.ENGLISH -> "$label volume set to $pct percent."
    }

    private fun controlMedia(op: MediaOperation, language: JarvisLanguage): ActionExecutionResult {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (op) {
            MediaOperation.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaOperation.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaOperation.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaOperation.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))

        val label = when (op) {
            MediaOperation.PLAY -> "play"
            MediaOperation.PAUSE -> "pause"
            MediaOperation.NEXT -> "next track"
            MediaOperation.PREVIOUS -> "previous track"
        }
        val msg = when (language) {
            JarvisLanguage.TELUGU -> "మీడియా $label కమాండ్ పంపాను."
            JarvisLanguage.HINDI -> "मीडिया $label कमांड भेज दिया।"
            JarvisLanguage.ENGLISH -> "Sent $label command to media."
        }
        return ActionExecutionResult.Spoken(msg)
    }

    private fun setFlashlight(on: Boolean, language: JarvisLanguage): ActionExecutionResult {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId == null) {
                ActionExecutionResult.Spoken(
                    when (language) {
                        JarvisLanguage.TELUGU -> "ఈ ఫోన్‌లో ఫ్లాష్‌లైట్ కనిపించలేదు."
                        JarvisLanguage.HINDI -> "इस फोन में फ्लैशलाइट उपलब्ध नहीं है।"
                        JarvisLanguage.ENGLISH -> "No flashlight hardware was found on this device."
                    }
                )
            } else {
                cm.setTorchMode(cameraId, on)
                ActionExecutionResult.Spoken(
                    when (language) {
                        JarvisLanguage.TELUGU -> if (on) "ఫ్లాష్‌లైట్ ఆన్ చేసాను." else "ఫ్లాష్‌లైట్ ఆఫ్ చేసాను."
                        JarvisLanguage.HINDI -> if (on) "फ्लैशलाइट चालू कर दी।" else "फ्लैशलाइट बंद कर दी।"
                        JarvisLanguage.ENGLISH -> if (on) "Flashlight turned on." else "Flashlight turned off."
                    }
                )
            }
        } catch (_: Exception) {
            ActionExecutionResult.Spoken(
                when (language) {
                    JarvisLanguage.TELUGU -> "ఫ్లాష్‌లైట్ మార్చలేకపోయాను. కెమెరా వాడుకలో ఉండవచ్చు."
                    JarvisLanguage.HINDI -> "फ्लैशलाइट नहीं बदल सका। शायद कैमरा उपयोग में है।"
                    JarvisLanguage.ENGLISH -> "Couldn't toggle the flashlight right now."
                }
            )
        }
    }

    private fun setBrightness(
        action: PhoneAction.SetBrightness,
        language: JarvisLanguage
    ): ActionExecutionResult {
        if (!Settings.System.canWrite(context)) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return ActionExecutionResult.Spoken(LocalizedMessages.writeSettingsNeeded(language))
        }

        val current = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        val currentPct = (current * 100) / 255
        val targetPct = (action.percent ?: (currentPct + action.delta)).coerceIn(5, 100)
        val targetValue = ((targetPct / 100f) * 255).toInt().coerceIn(10, 255)

        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                targetValue
            )
            ActionExecutionResult.Spoken(
                when (language) {
                    JarvisLanguage.TELUGU -> "బ్రైట్‌నెస్ $targetPct శాతం పెట్టాను."
                    JarvisLanguage.HINDI -> "ब्राइटनेस $targetPct प्रतिशत कर दी।"
                    JarvisLanguage.ENGLISH -> "Screen brightness set to $targetPct percent."
                }
            )
        } catch (_: Exception) {
            ActionExecutionResult.Spoken(LocalizedMessages.writeSettingsNeeded(language))
        }
    }

    private fun setAlarm(action: PhoneAction.SetAlarm, language: JarvisLanguage): ActionExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, action.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(intent) }.isSuccess
        return ActionExecutionResult.Spoken(
            if (started) {
                val formatted = String.format(Locale.US, "%02d:%02d", action.hour, action.minute)
                when (language) {
                    JarvisLanguage.TELUGU -> "$formatted కి అలారం సెట్ చేస్తున్నాను."
                    JarvisLanguage.HINDI -> "$formatted का अलार्म सेट कर रहा हूँ।"
                    JarvisLanguage.ENGLISH -> "Opening Clock to set an alarm for $formatted."
                }
            } else {
                when (language) {
                    JarvisLanguage.TELUGU -> "క్లాక్ యాప్ అందుబాటులో లేదు."
                    JarvisLanguage.HINDI -> "क्लॉक ऐप उपलब्ध नहीं मिला।"
                    JarvisLanguage.ENGLISH -> "No Clock app was available to set that alarm."
                }
            }
        )
    }

    private fun setTimer(action: PhoneAction.SetTimer, language: JarvisLanguage): ActionExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, action.seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(intent) }.isSuccess
        return ActionExecutionResult.Spoken(
            if (started) {
                val label = if (action.seconds >= 60) "${action.seconds / 60} min" else "${action.seconds} sec"
                when (language) {
                    JarvisLanguage.TELUGU -> "$label టైమర్ పెడుతున్నాను."
                    JarvisLanguage.HINDI -> "$label का टाइमर सेट कर रहा हूँ।"
                    JarvisLanguage.ENGLISH -> "Starting a $label timer in Clock."
                }
            } else {
                "No Clock app was available to set that timer."
            }
        )
    }

    private fun setReminder(title: String, language: JarvisLanguage): ActionExecutionResult {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(intent) }.isSuccess
        return ActionExecutionResult.Spoken(
            if (started) {
                when (language) {
                    JarvisLanguage.TELUGU -> "$title కోసం రిమైండర్ తెరుస్తున్నాను."
                    JarvisLanguage.HINDI -> "$title के लिए रिमाइंडर खोल रहा हूँ।"
                    JarvisLanguage.ENGLISH -> "Opening Calendar to save the reminder: $title."
                }
            } else {
                "No Calendar app was found to add that reminder."
            }
        )
    }

    private fun dialContact(target: String, language: JarvisLanguage): ActionExecutionResult {
        val digitsOnly = target.filter { it.isDigit() || it == '+' }
        val number = if (digitsOnly.length >= 3 && digitsOnly.count { it.isDigit() } >= target.count { it.isLetter() }) {
            digitsOnly
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return ActionExecutionResult.Spoken(LocalizedMessages.contactsNeeded(language))
            }
            lookupContactNumber(target)
        }

        if (number.isNullOrBlank()) {
            return ActionExecutionResult.Spoken(
                when (language) {
                    JarvisLanguage.TELUGU -> "$target నంబర్ కాంటాక్ట్స్‌లో దొరకలేదు."
                    JarvisLanguage.HINDI -> "$target का नंबर कॉन्टैक्ट्स में नहीं मिला।"
                    JarvisLanguage.ENGLISH -> "I couldn't find a phone number for $target."
                }
            )
        }

        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
        return ActionExecutionResult.Spoken(
            when (language) {
                JarvisLanguage.TELUGU -> "$target కి డయలర్ తెరుస్తున్నాను."
                JarvisLanguage.HINDI -> "$target के लिए डायलर खोल रहा हूँ।"
                JarvisLanguage.ENGLISH -> "Opening the dialer for $target."
            }
        )
    }

    private fun prepareMessage(action: PhoneAction.PrepareMessage, language: JarvisLanguage): ActionExecutionResult {
        val encodedBody = URLEncoder.encode(action.body, "UTF-8")
        val number = if (action.recipient.any { it.isDigit() }) {
            action.recipient.filter { it.isDigit() || it == '+' }
        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            lookupContactNumber(action.recipient)
        } else null

        if (action.app.equals("whatsapp", ignoreCase = true)) {
            val cleanNumber = number?.filter { it.isDigit() }
            val intent = if (!cleanNumber.isNullOrEmpty()) {
                Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$cleanNumber&text=$encodedBody"))
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage("com.whatsapp")
                    putExtra(Intent.EXTRA_TEXT, action.body)
                }
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            val ok = runCatching { context.startActivity(intent) }.isSuccess
            return ActionExecutionResult.Spoken(
                if (ok) {
                    when (language) {
                        JarvisLanguage.TELUGU -> "WhatsApp మెసేజ్ సిద్ధం చేసాను. దయచేసి Send నొక్కండి."
                        JarvisLanguage.HINDI -> "WhatsApp मैसेज तैयार है। कृपया Send दबाएँ।"
                        JarvisLanguage.ENGLISH -> "Prepared your WhatsApp message. Please review and press send."
                    }
                } else {
                    "WhatsApp is not installed on this phone."
                }
            )
        } else {
            val smsUri = if (!number.isNullOrBlank()) Uri.parse("smsto:${Uri.encode(number)}") else Uri.parse("smsto:")
            val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                putExtra("sms_body", action.body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent) }.isSuccess
            return ActionExecutionResult.Spoken(
                if (ok) {
                    when (language) {
                        JarvisLanguage.TELUGU -> "SMS సిద్ధం చేసాను. దయచేసి Send నొక్కండి."
                        JarvisLanguage.HINDI -> "SMS तैयार है। कृपया Send दबाएँ।"
                        JarvisLanguage.ENGLISH -> "Prepared your SMS. Please review and press send."
                    }
                } else {
                    "No messaging app was found on this device."
                }
            )
        }
    }

    private fun openCamera(language: JarvisLanguage): ActionExecutionResult {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        return ActionExecutionResult.Spoken(
            if (ok) {
                when (language) {
                    JarvisLanguage.TELUGU -> "కెమెరా తెరుస్తున్నాను."
                    JarvisLanguage.HINDI -> "कैमरा खोल रहा हूँ।"
                    JarvisLanguage.ENGLISH -> "Opening camera."
                }
            } else {
                "No camera app was available."
            }
        )
    }

    private fun openMapsNavigation(destination: String, language: JarvisLanguage): ActionExecutionResult {
        val uri = Uri.parse("google.navigation:q=${Uri.encode(destination)}")
        val navIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { context.startActivity(navIntent) }.isSuccess
        if (!ok) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(destination)}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(webIntent) }
        }
        return ActionExecutionResult.Spoken(
            when (language) {
                JarvisLanguage.TELUGU -> "$destination కి రూట్ తెరుస్తున్నాను."
                JarvisLanguage.HINDI -> "$destination का रास्ता खोल रहा हूँ।"
                JarvisLanguage.ENGLISH -> "Opening Maps navigation to $destination."
            }
        )
    }

    private fun openWebSearch(query: String, language: JarvisLanguage): ActionExecutionResult {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${URLEncoder.encode(query, "UTF-8")}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
        return ActionExecutionResult.Spoken(
            when (language) {
                JarvisLanguage.TELUGU -> "$query కోసం వెబ్ సెర్చ్ తెరుస్తున్నాను."
                JarvisLanguage.HINDI -> "$query के लिए वेब सर्च खोल रहा हूँ।"
                JarvisLanguage.ENGLISH -> "Searching the web for $query."
            }
        )
    }

    private fun openSettingsPanel(target: SettingsPanelTarget, language: JarvisLanguage): ActionExecutionResult {
        val (action, label) = when (target) {
            SettingsPanelTarget.WIFI -> {
                val act = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_WIFI
                } else {
                    Settings.ACTION_WIFI_SETTINGS
                }
                act to "Wi-Fi"
            }
            SettingsPanelTarget.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth"
            SettingsPanelTarget.MOBILE_DATA -> {
                val act = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                } else {
                    Settings.ACTION_DATA_ROAMING_SETTINGS
                }
                act to "mobile data"
            }
        }
        runCatching {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        return ActionExecutionResult.Spoken(LocalizedMessages.cannotToggleSetting(language, label))
    }

    fun getBatteryInfo(): Pair<Int, Boolean> {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun batteryMessage(language: JarvisLanguage): String {
        val (pct, charging) = getBatteryInfo()
        if (pct < 0) return "Battery level is unavailable right now."
        return when (language) {
            JarvisLanguage.TELUGU -> if (charging) "బ్యాటరీ $pct శాతం ఉంది, ఛార్జ్ అవుతోంది." else "బ్యాటరీ $pct శాతం ఉంది."
            JarvisLanguage.HINDI -> if (charging) "बैटरी $pct प्रतिशत है और चार्ज हो रही है।" else "बैटरी $pct प्रतिशत है।"
            JarvisLanguage.ENGLISH -> if (charging) "Battery is at $pct percent and charging." else "Battery is at $pct percent."
        }
    }

    private fun timeDateMessage(language: JarvisLanguage): String {
        val now = Date()
        val time = SimpleDateFormat("h:mm a", Locale.US).format(now)
        val date = SimpleDateFormat("EEEE, MMMM d", Locale.US).format(now)
        return when (language) {
            JarvisLanguage.TELUGU -> "ఇప్పుడు సమయం $time. ఈ రోజు $date."
            JarvisLanguage.HINDI -> "अभी $time बज रहे हैं। आज $date है।"
            JarvisLanguage.ENGLISH -> "It is $time on $date."
        }
    }

    private suspend fun buildGoodMorningBriefing(
        language: JarvisLanguage,
        weatherCity: String
    ): ActionExecutionResult {
        if (weatherCity.isBlank()) {
            return ActionExecutionResult.NeedCityForBriefing(
                LocalizedMessages.askCityForWeather(language)
            )
        }
        val weatherSummary = fetchLiveWeather(weatherCity)
        val timePart = timeDateMessage(language)
        val batteryPart = batteryMessage(language)
        val weatherPart = if (weatherSummary != null) {
            when (language) {
                JarvisLanguage.TELUGU -> "$weatherCity లో వాతావరణం $weatherSummary."
                JarvisLanguage.HINDI -> "$weatherCity में मौसम $weatherSummary है।"
                JarvisLanguage.ENGLISH -> "In $weatherCity, it is currently $weatherSummary."
            }
        } else {
            when (language) {
                JarvisLanguage.TELUGU -> "$weatherCity వాతావరణ సమాచారం ప్రస్తుతం అందుబాటులో లేదు."
                JarvisLanguage.HINDI -> "$weatherCity का मौसम अभी नहीं मिल सका।"
                JarvisLanguage.ENGLISH -> "Weather for $weatherCity is unavailable right now."
            }
        }
        val greeting = when (language) {
            JarvisLanguage.TELUGU -> "శుభోదయం. $timePart $weatherPart $batteryPart"
            JarvisLanguage.HINDI -> "सुप्रभात। $timePart $weatherPart $batteryPart"
            JarvisLanguage.ENGLISH -> "Good morning. $timePart $weatherPart $batteryPart"
        }
        return ActionExecutionResult.Spoken(greeting)
    }

    private suspend fun fetchLiveWeather(city: String): String? = withContext(Dispatchers.IO) {
        try {
            val encodedCity = URLEncoder.encode(city, "UTF-8")
            val geoReq = Request.Builder()
                .url("https://geocoding-api.open-meteo.com/v1/search?name=$encodedCity&count=1&format=json")
                .build()
            val geoJson = httpClient.newCall(geoReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                JSONObject(resp.body?.string() ?: return@withContext null)
            }
            val results = geoJson.optJSONArray("results") ?: return@withContext null
            if (results.length() == 0) return@withContext null
            val first = results.getJSONObject(0)
            val lat = first.getDouble("latitude")
            val lon = first.getDouble("longitude")

            val weatherReq = Request.Builder()
                .url("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code&timezone=auto")
                .build()
            val wJson = httpClient.newCall(weatherReq).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                JSONObject(resp.body?.string() ?: return@withContext null)
            }
            val current = wJson.optJSONObject("current") ?: return@withContext null
            val temp = current.optDouble("temperature_2m")
            val code = current.optInt("weather_code", -1)
            val condition = weatherCodeToText(code)
            "${temp.toInt()}°C and $condition"
        } catch (_: Exception) {
            null
        }
    }

    private fun weatherCodeToText(code: Int): String = when (code) {
        0 -> "clear"
        1, 2 -> "partly cloudy"
        3 -> "overcast"
        45, 48 -> "foggy"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> "rainy"
        71, 73, 75, 85, 86 -> "snowy"
        95, 96, 99 -> "stormy"
        else -> "pleasant"
    }

    private fun lookupContactNumber(nameQuery: String): String? {
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$nameQuery%")
            context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(1)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeAppName(raw: String): String {
        val cleaned = raw.trim().lowercase()
        appAliases[cleaned]?.let { return it }
        appAliases[raw.trim()]?.let { return it }
        return cleaned
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[a.length][b.length]
    }
}
