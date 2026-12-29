package com.king.maya

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ToolSpec(
    val name: String,
    val description: String,
    val properties: JSONObject,
    val required: List<String>
)

class PhoneController(private val context: Context) {

    fun getToolSpecs(): List<ToolSpec> = listOf(
        ToolSpec(
            "open_app",
            "Installed Android app ko uske naam se kholna (jaise YouTube, WhatsApp, Settings, Camera, Chrome).",
            JSONObject().put("app_name", prop("string", "App ka naam")),
            listOf("app_name")
        ),
        ToolSpec(
            "flashlight",
            "Phone ki torch/flashlight on ya off karna.",
            JSONObject().put("state", prop("string", "on ya off")),
            listOf("state")
        ),
        ToolSpec(
            "set_volume",
            "Phone ka media, ring, ya alarm volume percentage (0-100) set karna.",
            JSONObject()
                .put("level", prop("integer", "Volume percentage 0 se 100"))
                .put("stream", prop("string", "media, ring, ya alarm")),
            listOf("level")
        ),
        ToolSpec(
            "set_brightness",
            "Screen brightness set karna (root required).",
            JSONObject().put("level", prop("integer", "Brightness percentage 5 se 100")),
            listOf("level")
        ),
        ToolSpec(
            "toggle_setting",
            "Wi-Fi, Bluetooth, mobile_data, ya airplane mode on/off karna (root required).",
            JSONObject()
                .put("setting", prop("string", "wifi, bluetooth, mobile_data, ya airplane"))
                .put("state", prop("string", "on ya off")),
            listOf("setting", "state")
        ),
        ToolSpec(
            "call_number",
            "Kisi phone number par call lagana.",
            JSONObject().put("number", prop("string", "Dial karne wala mobile number")),
            listOf("number")
        ),
        ToolSpec(
            "search_youtube",
            "YouTube par koi song ya video search karna.",
            JSONObject().put("query", prop("string", "Search query")),
            listOf("query")
        ),
        ToolSpec(
            "open_url",
            "Browser mein koi website URL kholna.",
            JSONObject().put("url", prop("string", "Full URL https:// ke saath")),
            listOf("url")
        ),
        ToolSpec(
            "device_status",
            "Battery percentage, charging status, aur current open app batana.",
            JSONObject(),
            emptyList()
        ),
        ToolSpec(
            "screen_action",
            "AccessibilityService se screen control: back, home, recents, notifications, read_screen, click_text, type_text, swipe_up, swipe_down, tap, screenshot, lock.",
            JSONObject()
                .put("action", prop("string", "Action name"))
                .put("text", prop("string", "click_text ya type_text ke liye text"))
                .put("x", prop("integer", "tap X coordinate"))
                .put("y", prop("integer", "tap Y coordinate")),
            listOf("action")
        ),
        ToolSpec(
            "run_root_shell",
            "Rooted Android phone par safe su -c shell command chalana (check info, kill app, clear cache, etc).",
            JSONObject().put("command", prop("string", "Shell command")),
            listOf("command")
        )
    )

    private fun prop(type: String, desc: String): JSONObject =
        JSONObject().put("type", type).put("description", desc)

    fun executeTool(name: String, args: JSONObject): String {
        return try {
            when (name) {
                "open_app" -> openApp(args.optString("app_name"))
                "flashlight" -> setFlashlight(args.optString("state").equals("on", true))
                "set_volume" -> setVolume(args.optInt("level", 50), args.optString("stream", "media"))
                "set_brightness" -> setBrightness(args.optInt("level", 50))
                "toggle_setting" -> toggleSetting(args.optString("setting"), args.optString("state"))
                "call_number" -> callNumber(args.optString("number"))
                "search_youtube" -> searchYouTube(args.optString("query"))
                "open_url" -> openUrl(args.optString("url"))
                "device_status" -> getDeviceStatus()
                "screen_action" -> performScreenAction(args)
                "run_root_shell" -> runRootShell(args.optString("command"))
                else -> "Unknown tool: $name"
            }
        } catch (e: Exception) {
            "Error in $name: ${e.message}"
        }
    }

    private fun openApp(appName: String): String {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        val query = appName.lowercase().trim()

        val exact = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == query }
        val partial = apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(query) }
        val pkgMatch = apps.firstOrNull { it.activityInfo.packageName.lowercase().contains(query) }
        val target = exact ?: partial ?: pkgMatch
            ?: return "App '$appName' nahi mila."

        val launch = pm.getLaunchIntentForPackage(target.activityInfo.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return "App launch nahi ho paya."
        context.startActivity(launch)
        return "${target.loadLabel(pm)} open kar diya."
    }

    private fun setFlashlight(enable: Boolean): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        for (id in cm.cameraIdList) {
            val hasFlash = cm.getCameraCharacteristics(id)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (hasFlash) {
                cm.setTorchMode(id, enable)
                return if (enable) "Flashlight ON." else "Flashlight OFF."
            }
        }
        return "Flashlight available nahi hai."
    }

    private fun setVolume(levelPercent: Int, streamName: String): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (streamName.lowercase()) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(stream)
        val clamped = levelPercent.coerceIn(0, 100)
        val vol = (max * clamped) / 100
        am.setStreamVolume(stream, vol, AudioManager.FLAG_SHOW_UI)
        return "$streamName volume $clamped percent set kar diya."
    }

    private fun setBrightness(levelPercent: Int): String {
        val value = ((levelPercent.coerceIn(5, 100) * 255) / 100)
        return runRootShell("settings put system screen_brightness_mode 0 && settings put system screen_brightness $value")
    }

    private fun toggleSetting(setting: String, state: String): String {
        val on = state.equals("on", true)
        val cmd = when (setting.lowercase()) {
            "wifi" -> if (on) "svc wifi enable" else "svc wifi disable"
            "bluetooth" -> if (on) "svc bluetooth enable" else "svc bluetooth disable"
            "mobile_data" -> if (on) "svc data enable" else "svc data disable"
            "airplane" -> {
                val flag = if (on) "1" else "0"
                "settings put global airplane_mode_on $flag && cmd connectivity airplane-mode ${if (on) "enable" else "disable"}"
            }
            else -> return "Setting samajh nahi aayi: $setting"
        }
        val out = runRootShell(cmd)
        return if (out.contains("denied", true) || out.contains("error", true)) out
        else "$setting ${if (on) "ON" else "OFF"} kar diya."
    }

    private fun callNumber(rawNumber: String): String {
        val num = rawNumber.replace(Regex("[^0-9+]"), "")
        if (num.isBlank()) return "Valid number nahi mila."
        val hasPerm = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        val action = if (hasPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:$num")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return if (hasPerm) "$num par call laga di." else "Dialer mein $num daal diya."
    }

    private fun searchYouTube(query: String): String {
        val uri = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "YouTube par '$query' search kar diya."
    }

    private fun openUrl(url: String): String {
        val fixed = if (url.startsWith("http")) url else "https://$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fixed)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "Website open kar di."
    }

    private fun getDeviceStatus(): String {
        val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = bm?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pkg = MayaAccessibilityService.instance?.currentPackage() ?: "unknown"
        return "Battery: $pct%, charging=$charging, foregroundApp=$pkg"
    }

    private fun performScreenAction(args: JSONObject): String {
        val acc = MayaAccessibilityService.instance
            ?: return "Maya Accessibility Service off hai. Settings mein enable karo."
        val action = args.optString("action").lowercase()
        return when (action) {
            "back" -> acc.doGlobalBack()
            "home" -> acc.doGlobalHome()
            "recents" -> acc.doGlobalRecents()
            "notifications" -> acc.doNotifications()
            "lock" -> acc.doLockScreen()
            "screenshot" -> acc.doScreenshot()
            "read_screen" -> acc.readScreenText()
            "click_text" -> acc.clickByText(args.optString("text"))
            "type_text" -> acc.typeFocusedText(args.optString("text"))
            "swipe_up" -> acc.doSwipe(up = true)
            "swipe_down" -> acc.doSwipe(up = false)
            "tap" -> acc.doTap(args.optInt("x", 540).toFloat(), args.optInt("y", 1200).toFloat())
            else -> "Unknown screen action: $action"
        }
    }

    fun hasRootAccess(): Boolean {
        return try {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            p.waitFor(4, TimeUnit.SECONDS)
            val out = p.inputStream.bufferedReader().readText()
            out.contains("uid=0")
        } catch (_: Exception) {
            false
        }
    }

    private fun runRootShell(command: String): String {
        val blocked = listOf(
            Regex("\\brm\\s+-[a-zA-Z]*r[a-zA-Z]*f", RegexOption.IGNORE_CASE),
            Regex("\\bmkfs\\b", RegexOption.IGNORE_CASE),
            Regex("\\bdd\\s+if=", RegexOption.IGNORE_CASE),
            Regex("/dev/block", RegexOption.IGNORE_CASE),
            Regex("\\breboot\\s+(bootloader|recovery|fastboot)", RegexOption.IGNORE_CASE),
            Regex("\\bformat\\b", RegexOption.IGNORE_CASE),
            Regex("\\bwipe\\b", RegexOption.IGNORE_CASE),
            Regex("factory\\s*reset", RegexOption.IGNORE_CASE)
        )
        if (blocked.any { it.containsMatchIn(command) }) {
            return "Safety block: destructive command allow nahi hai."
        }

        return try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(10, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "Command timeout ho gaya."
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (output.isBlank()) "Command done (exit ${process.exitValue()})."
            else output.take(1500)
        } catch (e: Exception) {
            "Root error: ${e.message}"
        }
    }
}
