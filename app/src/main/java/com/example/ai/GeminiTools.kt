package com.example.ai

import com.example.actions.MediaOperation
import com.example.actions.PhoneAction
import com.example.actions.SettingsPanelTarget
import com.example.actions.VolumeOperation
import com.example.actions.VolumeTarget
import com.example.data.JarvisLanguage
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini function declarations for real phone actions and grounded web search fallback.
 */
object GeminiTools {

    fun buildFunctionDeclarations(): JSONArray {
        return JSONArray().apply {
            put(decl("open_app", "Open an installed app on the user's Android phone by name.",
                obj("app_name" to strProp("App name to open, e.g., WhatsApp, YouTube, Camera")), listOf("app_name")))

            put(decl("youtube_search", "Search YouTube or play videos matching a query.",
                obj("query" to strProp("Search query for YouTube")), listOf("query")))

            put(decl("set_volume", "Adjust media, ring, or alarm volume.",
                obj(
                    "target" to enumProp("Volume stream", listOf("media", "ring", "alarm")),
                    "operation" to enumProp("Action", listOf("up", "down", "mute", "unmute", "set_percent")),
                    "percent" to intProp("Percentage 0 to 100 when operation is set_percent")
                ), listOf("operation")))

            put(decl("media_control", "Control currently playing media.",
                obj("operation" to enumProp("Media action", listOf("play", "pause", "next", "previous"))),
                listOf("operation")))

            put(decl("set_flashlight", "Turn the phone flashlight on or off.",
                obj("on" to boolProp("True to turn on, false to turn off")), listOf("on")))

            put(decl("set_brightness", "Adjust screen brightness percentage (requires Modify system settings).",
                obj("percent" to intProp("Brightness percentage from 5 to 100")), listOf("percent")))

            put(decl("set_alarm", "Open Clock app to set an alarm.",
                obj(
                    "hour" to intProp("Hour in 24-hour format (0-23)"),
                    "minute" to intProp("Minute (0-59)"),
                    "label" to strProp("Optional alarm label")
                ), listOf("hour", "minute")))

            put(decl("set_timer", "Open Clock app to start a countdown timer.",
                obj(
                    "seconds" to intProp("Duration in seconds"),
                    "label" to strProp("Optional timer label")
                ), listOf("seconds")))

            put(decl("set_reminder", "Open Calendar to add a reminder event.",
                obj("title" to strProp("Reminder title")), listOf("title")))

            put(decl("dial_contact", "Open the phone dialer with a contact or phone number.",
                obj("target" to strProp("Contact name or phone number")), listOf("target")))

            put(decl("send_message", "Prepare a WhatsApp or SMS message for the user to review and send.",
                obj(
                    "app" to enumProp("Messaging app", listOf("whatsapp", "sms")),
                    "recipient" to strProp("Contact name or phone number"),
                    "body" to strProp("Message text")
                ), listOf("app", "recipient", "body")))

            put(decl("open_camera", "Open the camera app.", JSONObject(), emptyList()))

            put(decl("navigate_maps", "Open Google Maps navigation to a destination.",
                obj("destination" to strProp("Destination name or address")), listOf("destination")))

            put(decl("open_settings_panel", "Open Wi-Fi, Bluetooth, or Mobile Data settings panel.",
                obj("target" to enumProp("Setting panel", listOf("wifi", "bluetooth", "mobile_data"))),
                listOf("target")))

            put(decl("get_device_status", "Get current phone battery level or current time and date.",
                obj("type" to enumProp("Info type", listOf("battery", "time_date"))), listOf("type")))

            put(decl("switch_language", "Switch assistant language between Telugu, English, and Hindi.",
                obj("language" to enumProp("Language code", listOf("te", "en", "hi"))), listOf("language")))

            put(decl("create_voice_note", "Save a personal voice note locally on the device.",
                obj("content" to strProp("Text of the note to save")), listOf("content")))

            put(decl("web_search", "Run a separate Google Search grounded query for live news, weather, sports scores, prices, or current events.",
                obj("query" to strProp("Concise search query")), listOf("query")))
        }
    }

    fun toPhoneAction(name: String, args: JSONObject): PhoneAction? {
        return when (name) {
            "open_app" -> args.optString("app_name").takeIf { it.isNotBlank() }?.let { PhoneAction.OpenApp(it) }
            "youtube_search" -> args.optString("query").takeIf { it.isNotBlank() }?.let { PhoneAction.YouTubeSearch(it) }
            "set_volume" -> {
                val target = when (args.optString("target").lowercase()) {
                    "ring" -> VolumeTarget.RING
                    "alarm" -> VolumeTarget.ALARM
                    else -> VolumeTarget.MEDIA
                }
                val op = when (args.optString("operation").lowercase()) {
                    "up" -> VolumeOperation.UP
                    "down" -> VolumeOperation.DOWN
                    "mute" -> VolumeOperation.MUTE
                    "unmute" -> VolumeOperation.UNMUTE
                    else -> VolumeOperation.SET_PERCENT
                }
                val pct = if (args.has("percent")) args.optInt("percent", 50).coerceIn(0, 100) else null
                PhoneAction.AdjustVolume(target, op, pct)
            }
            "media_control" -> {
                val op = when (args.optString("operation").lowercase()) {
                    "pause" -> MediaOperation.PAUSE
                    "next" -> MediaOperation.NEXT
                    "previous" -> MediaOperation.PREVIOUS
                    else -> MediaOperation.PLAY
                }
                PhoneAction.MediaControl(op)
            }
            "set_flashlight" -> PhoneAction.SetFlashlight(args.optBoolean("on", true))
            "set_brightness" -> PhoneAction.SetBrightness(args.optInt("percent", 60).coerceIn(5, 100))
            "set_alarm" -> PhoneAction.SetAlarm(
                hour = args.optInt("hour", 7).coerceIn(0, 23),
                minute = args.optInt("minute", 0).coerceIn(0, 59),
                label = args.optString("label", "JARVIS Alarm").ifBlank { "JARVIS Alarm" }
            )
            "set_timer" -> PhoneAction.SetTimer(
                seconds = args.optInt("seconds", 60).coerceAtLeast(1),
                label = args.optString("label", "JARVIS Timer").ifBlank { "JARVIS Timer" }
            )
            "set_reminder" -> args.optString("title").takeIf { it.isNotBlank() }?.let { PhoneAction.SetReminder(it) }
            "dial_contact" -> args.optString("target").takeIf { it.isNotBlank() }?.let { PhoneAction.DialContact(it) }
            "send_message" -> {
                val app = args.optString("app", "sms")
                val recipient = args.optString("recipient")
                val body = args.optString("body")
                if (body.isNotBlank()) PhoneAction.PrepareMessage(app, recipient, body) else null
            }
            "open_camera" -> PhoneAction.OpenCamera
            "navigate_maps" -> args.optString("destination").takeIf { it.isNotBlank() }?.let { PhoneAction.NavigateMaps(it) }
            "open_settings_panel" -> {
                val t = when (args.optString("target").lowercase()) {
                    "bluetooth" -> SettingsPanelTarget.BLUETOOTH
                    "mobile_data" -> SettingsPanelTarget.MOBILE_DATA
                    else -> SettingsPanelTarget.WIFI
                }
                PhoneAction.OpenSettingsPanel(t)
            }
            "get_device_status" -> {
                if (args.optString("type").lowercase() == "battery") PhoneAction.BatteryStatus
                else PhoneAction.TimeAndDate
            }
            "switch_language" -> PhoneAction.SwitchLanguage(JarvisLanguage.fromCode(args.optString("language")))
            "create_voice_note" -> args.optString("content").takeIf { it.isNotBlank() }?.let { PhoneAction.CreateVoiceNote(it) }
            else -> null
        }
    }

    private fun decl(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject = JSONObject().apply {
        put("name", name)
        put("description", description)
        if (properties.length() > 0) {
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", properties)
                if (required.isNotEmpty()) {
                    put("required", JSONArray(required))
                }
            })
        }
    }

    private fun obj(vararg entries: Pair<String, JSONObject>): JSONObject =
        JSONObject().apply { entries.forEach { (k, v) -> put(k, v) } }

    private fun strProp(desc: String): JSONObject = JSONObject().apply {
        put("type", "STRING")
        put("description", desc)
    }

    private fun intProp(desc: String): JSONObject = JSONObject().apply {
        put("type", "INTEGER")
        put("description", desc)
    }

    private fun boolProp(desc: String): JSONObject = JSONObject().apply {
        put("type", "BOOLEAN")
        put("description", desc)
    }

    private fun enumProp(desc: String, values: List<String>): JSONObject = JSONObject().apply {
        put("type", "STRING")
        put("description", desc)
        put("enum", JSONArray(values))
    }
}
