package com.mhaj.ai

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Phone & App controller.
 * User grants permissions; MHAJ can open apps, control system settings,
 * dial, SMS, flashlight, volume, battery, alarms, etc.
 */
object Phone {

    private fun tool(name: String, about: String, arg: String? = null) =
        JSONObject().put("name", name).put("description", about).apply {
            if (arg != null) {
                put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", JSONObject().put(arg, JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put(arg))
                )
            }
        }

    fun declarations() = JSONArray()
        .put(tool("open_app", "Open an installed app by English or common name (e.g. WhatsApp, Chrome, YouTube, Settings, Camera, Gallery, Phone, Messages, Files).", "name"))
        .put(tool("list_apps", "List installed launcher apps that match a search query. Useful when exact name is unknown.", "query"))
        .put(tool("torch", "Turn flashlight on or off. state = on | off", "state"))
        .put(tool("alarm", "Set an alarm. Time in 24-hour HH:MM format.", "time"))
        .put(tool("volume", "Change media volume. direction = up | down", "direction"))
        .put(tool("battery", "Get current battery percentage and charging status."))
        .put(tool("dial", "Open the phone dialer with a number pre-filled. User must press Call. Number as digits.", "number"))
        .put(tool("sms", "Open SMS composer for a number. User writes and sends the message.", "number"))
        .put(tool("wifi_settings", "Open Wi-Fi settings screen."))
        .put(tool("bluetooth_settings", "Open Bluetooth settings screen."))
        .put(tool("open_settings", "Open the main Android Settings app."))
        .put(tool("open_url", "Open a URL in the browser.", "url"))

    fun run(ctx: Context, name: String, args: JSONObject): String = try {
        when (name) {
            "open_app" -> openApp(ctx, args.getString("name"))
            "list_apps" -> listApps(ctx, args.optString("query", ""))
            "torch" -> torch(ctx, args.getString("state"))
            "alarm" -> setAlarm(ctx, args.getString("time"))
            "volume" -> volume(ctx, args.getString("direction"))
            "battery" -> battery(ctx)
            "dial" -> go(ctx, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", args.getString("number"), null)))
            "sms" -> go(ctx, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", args.getString("number"), null)))
            "wifi_settings" -> go(ctx, Intent(Settings.ACTION_WIFI_SETTINGS))
            "bluetooth_settings" -> go(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            "open_settings" -> go(ctx, Intent(Settings.ACTION_SETTINGS))
            "open_url" -> {
                val url = args.getString("url").let { if (it.startsWith("http")) it else "https://$it" }
                go(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            else -> "Failed: unsupported action $name"
        }
    } catch (e: Exception) {
        "Failed: ${e.message}"
    }

    private fun openApp(ctx: Context, query: String): String {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val q = query.trim()
        val match = apps.firstOrNull { it.loadLabel(pm).toString().equals(q, true) }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(q, true) }
            ?: apps.firstOrNull { it.activityInfo.packageName.contains(q, true) }

        return if (match == null) {
            "Failed: app \"$q\" not found. Try list_apps with a shorter name."
        } else {
            val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            if (intent == null) "Failed: cannot launch ${match.loadLabel(pm)}"
            else {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Opening ${match.loadLabel(pm)}"
            }
        }
    }

    private fun listApps(ctx: Context, query: String): String {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val filtered = if (query.isBlank()) apps
        else apps.filter {
            it.loadLabel(pm).toString().contains(query, true) ||
                it.activityInfo.packageName.contains(query, true)
        }
        if (filtered.isEmpty()) return "No apps matched \"$query\""
        return filtered.take(25).joinToString("\n") {
            "• ${it.loadLabel(pm)} (${it.activityInfo.packageName})"
        }
    }

    private fun torch(ctx: Context, state: String): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.first {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        val on = state.equals("on", true)
        cm.setTorchMode(id, on)
        return if (on) "Flashlight on" else "Flashlight off"
    }

    private fun setAlarm(ctx: Context, time: String): String {
        val parts = time.split(":").map { it.trim().toInt() }
        val h = parts[0]
        val m = parts.getOrElse(1) { 0 }
        go(
            ctx,
            Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                .putExtra(android.provider.AlarmClock.EXTRA_HOUR, h)
                .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, m)
        )
        return "Alarm request sent for ${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    }

    private fun volume(ctx: Context, direction: String): String {
        val up = direction.equals("up", true)
        ctx.getSystemService(AudioManager::class.java).adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
        return "Volume ${if (up) "raised" else "lowered"}"
    }

    private fun battery(ctx: Context): String {
        val b = ctx.getSystemService(BatteryManager::class.java)
        val pct = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = b.isCharging
        return "Battery $pct%, ${if (charging) "charging" else "not charging"}"
    }

    private fun go(ctx: Context, intent: Intent): String {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Opened"
    }
}
