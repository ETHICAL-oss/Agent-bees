package com.agentbee.app.device

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.Call
import android.telecom.CallScreeningService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface DeviceActionResult {
    data class Success(val message: String) : DeviceActionResult
    data class PermissionRequired(val permissionName: String, val reason: String) : DeviceActionResult
    data class AppNotInstalled(
        val appQuery: String,
        val playStoreUri: String,
        val webSearchUri: String,
        val isOnline: Boolean
    ) : DeviceActionResult
    data class Unsupported(val reason: String) : DeviceActionResult
}

data class CapturedNotification(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val replyAction: Notification.Action? = null,
    val remoteInputKey: String? = null
)

data class CapturedCall(
    val number: String,
    val timestamp: Long
)

class BeeAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun typeIntoFocusedField(text: String, autoTapSend: Boolean = false): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
            ?: return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (typed && autoTapSend) {
            tapSendButton(root)
        }
        return typed
    }

    fun clickNodeWithText(targetText: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(targetText)
        for (node in matches) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current.parent
            }
        }
        return false
    }

    fun scrollActiveScreen(forward: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val startY = if (forward) dm.heightPixels * 0.72f else dm.heightPixels * 0.28f
        val endY = if (forward) dm.heightPixels * 0.26f else dm.heightPixels * 0.74f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun tapAtScreenPercent(xPct: Float, yPct: Float): Boolean {
        val dm = resources.displayMetrics
        val x = (xPct.coerceIn(0.02f, 0.98f)) * dm.widthPixels
        val y = (yPct.coerceIn(0.02f, 0.98f)) * dm.heightPixels
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun readVisibleScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        val lines = mutableListOf<String>()
        fun collect(node: AccessibilityNodeInfo) {
            val txt = node.text?.toString()?.trim()
            if (!txt.isNullOrBlank() && lines.size < 25) lines.add(txt)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { collect(it) }
            }
        }
        collect(root)
        return lines.distinct().joinToString(" · ")
    }

    private fun tapSendButton(root: AccessibilityNodeInfo) {
        val candidates = listOf("Send", "Reply", "Post", "Submit")
        for (label in candidates) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            for (n in nodes) {
                if (n.isClickable) {
                    n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return
                }
            }
        }
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditable(child)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: BeeAccessibilityService? = null
            private set
    }
}

class BeeCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart ?: "Unknown caller"
        val updated = _missedOrIncomingCalls.value.toMutableList()
        updated.add(0, CapturedCall(number, System.currentTimeMillis()))
        _missedOrIncomingCalls.value = updated.take(15)
        respondToCall(callDetails, CallResponse.Builder().build())
    }

    companion object {
        private val _missedOrIncomingCalls = MutableStateFlow<List<CapturedCall>>(emptyList())
        val calls: StateFlow<List<CapturedCall>> = _missedOrIncomingCalls.asStateFlow()
    }
}

class BeeNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString().orEmpty()
        val text = extras.getCharSequence("android.text")?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        var replyAction: Notification.Action? = null
        var remoteKey: String? = null
        sbn.notification.actions?.forEach { act ->
            val inputs = act.remoteInputs
            if (!inputs.isNullOrEmpty()) {
                replyAction = act
                remoteKey = inputs[0].resultKey
            }
        }

        val appLabel = when (sbn.packageName) {
            "com.whatsapp" -> "WhatsApp"
            "com.facebook.orca" -> "Messenger"
            "com.facebook.katana" -> "Facebook"
            "com.instagram.android" -> "Instagram"
            else -> sbn.packageName.substringAfterLast(".")
        }

        val current = _notifications.value.toMutableList()
        current.removeAll { it.key == sbn.key }
        current.add(
            0,
            CapturedNotification(
                key = sbn.key,
                packageName = sbn.packageName,
                appLabel = appLabel,
                title = title,
                text = text,
                timestamp = sbn.postTime,
                replyAction = replyAction,
                remoteInputKey = remoteKey
            )
        )
        _notifications.value = current.take(25)
    }

    companion object {
        private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
        val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()
    }
}

class DeviceControlManager(private val context: Context) {

    private var torchEnabled = false

    fun setFlashlight(enable: Boolean): DeviceActionResult {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            return DeviceActionResult.Unsupported("This device does not have a camera flash unit")
        }
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return DeviceActionResult.Unsupported("No flash-capable camera found")

            cameraManager.setTorchMode(cameraId, enable)
            torchEnabled = enable
            DeviceActionResult.Success(if (enable) "Flashlight turned on" else "Flashlight turned off")
        } catch (e: SecurityException) {
            DeviceActionResult.PermissionRequired("CAMERA", e.message ?: "Camera access blocked")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Unable to control flashlight: ${e.message}")
        }
    }

    fun isTorchEnabled(): Boolean = torchEnabled

    fun setScreenBrightness(percent: Int): DeviceActionResult {
        if (!Settings.System.canWrite(context)) {
            return DeviceActionResult.PermissionRequired(
                "WRITE_SETTINGS",
                "Modify System Settings permission is required to adjust screen brightness."
            )
        }
        val clamped = percent.coerceIn(5, 100)
        val rawValue = (clamped * 255) / 100
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                rawValue
            )
            DeviceActionResult.Success("Screen brightness set to $clamped%")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Failed to update brightness: ${e.message}")
        }
    }

    fun setStreamVolume(streamType: Int, label: String, percent: Int): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(streamType)
        val target = ((percent.coerceIn(0, 100) * max) / 100).coerceIn(0, max)
        return try {
            audio.setStreamVolume(streamType, target, AudioManager.FLAG_SHOW_UI)
            DeviceActionResult.Success("$label volume set to $percent%")
        } catch (e: SecurityException) {
            DeviceActionResult.PermissionRequired("ACCESS_NOTIFICATION_POLICY", "Do Not Disturb access needed for ringtone changes")
        }
    }

    fun setIsolationMode(enableDnd: Boolean): DeviceActionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            return DeviceActionResult.PermissionRequired(
                "NOTIFICATION_POLICY",
                "Do Not Disturb Access is required to enable Focus / Isolation mode."
            )
        }
        nm.setInterruptionFilter(
            if (enableDnd) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return DeviceActionResult.Success(
            if (enableDnd) "Phone isolation / Do Not Disturb enabled" else "Isolation / Do Not Disturb disabled"
        )
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lm.isLocationEnabled else true
    }

    fun getLastKnownCoordinates(): Pair<Double, Double>? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return try {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            val best = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
            best?.let { it.latitude to it.longitude }
        } catch (_: SecurityException) {
            null
        }
    }

    fun getLocationStatusSummary(): DeviceActionResult {
        if (!hasLocationPermission()) {
            return DeviceActionResult.PermissionRequired(
                "LOCATION",
                "Location access permission is disabled. Grant Location permission in Settings so Agent Bee can check local weather and nearby info."
            )
        }
        val coords = getLastKnownCoordinates()
        val enabled = isLocationEnabled()
        return DeviceActionResult.Success(
            buildString {
                append("Location Service: ${if (enabled) "Enabled" else "Off (enable in Location Settings)"}")
                if (coords != null) {
                    append(" · Coordinates: ${"%.4f".format(coords.first)}, ${"%.4f".format(coords.second)}")
                } else {
                    append(" · No recent GPS fix cached yet")
                }
            }
        )
    }

    fun setAutoBrightness(enable: Boolean): DeviceActionResult {
        if (!Settings.System.canWrite(context)) {
            return DeviceActionResult.PermissionRequired(
                "WRITE_SETTINGS",
                "Modify System Settings permission is required to toggle adaptive brightness."
            )
        }
        return try {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (enable) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            DeviceActionResult.Success(if (enable) "Adaptive brightness enabled" else "Manual brightness mode enabled")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Failed to toggle adaptive brightness: ${e.message}")
        }
    }

    fun setRingerMode(mode: Int, label: String): DeviceActionResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mode == AudioManager.RINGER_MODE_SILENT && !nm.isNotificationPolicyAccessGranted) {
            return DeviceActionResult.PermissionRequired(
                "NOTIFICATION_POLICY",
                "Do Not Disturb access is required to switch the phone to Silent mode."
            )
        }
        return try {
            audio.ringerMode = mode
            DeviceActionResult.Success("Phone ringer set to $label")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Cannot change ringer mode: ${e.message}")
        }
    }

    fun openPackage(packageName: String, displayName: String): DeviceActionResult {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return DeviceActionResult.AppNotInstalled(
                appQuery = displayName,
                playStoreUri = "market://details?id=$packageName",
                webSearchUri = "https://www.google.com/search?q=${Uri.encode("$displayName Android app")}",
                isOnline = isOnline()
            )
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            DeviceActionResult.Success("Opened $displayName")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Android blocked launching $displayName: ${e.message}")
        }
    }

    fun openAppByQuery(appQuery: String): DeviceActionResult {
        val normalized = appQuery.trim().lowercase()
        when {
            normalized == "settings" || normalized == "android settings" ->
                return openSettingsScreen(Settings.ACTION_SETTINGS, "Settings")
        }

        val knownPackages = mapOf(
            "whatsapp" to ("com.whatsapp" to "WhatsApp"),
            "messenger" to ("com.facebook.orca" to "Messenger"),
            "facebook" to ("com.facebook.katana" to "Facebook"),
            "instagram" to ("com.instagram.android" to "Instagram"),
            "youtube" to ("com.google.android.youtube" to "YouTube"),
            "spotify" to ("com.spotify.music" to "Spotify"),
            "telegram" to ("org.telegram.messenger" to "Telegram"),
            "tiktok" to ("com.zhiliaoapp.musically" to "TikTok"),
            "chrome" to ("com.android.chrome" to "Chrome"),
            "gmail" to ("com.google.android.gm" to "Gmail"),
            "maps" to ("com.google.android.apps.maps" to "Google Maps"),
            "android auto" to ("com.google.android.projection.gearhead" to "Android Auto"),
            "car" to ("com.google.android.projection.gearhead" to "Android Auto"),
            "play store" to ("com.android.vending" to "Google Play Store")
        )

        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)

        // 1. Exact or token match across ALL installed launcher apps
        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().trim().lowercase() == normalized
        }
        val partial = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString().trim().lowercase()
            label.contains(normalized) || normalized.contains(label)
        }
        if (partial != null) {
            return openPackage(partial.activityInfo.packageName, partial.loadLabel(pm).toString())
        }

        // 2. Known package ID check (or Play Store direct ID suggestion if missing)
        knownPackages.entries.firstOrNull { normalized.contains(it.key) }?.let { (_, pkgPair) ->
            return openPackage(pkgPair.first, pkgPair.second)
        }

        return DeviceActionResult.AppNotInstalled(
            appQuery = appQuery.trim(),
            playStoreUri = "market://search?q=${Uri.encode(appQuery.trim())}&c=apps",
            webSearchUri = "https://www.google.com/search?q=${Uri.encode("${appQuery.trim()} Android app")}",
            isOnline = isOnline()
        )
    }

    fun openPlayStoreForApp(appQuery: String): DeviceActionResult {
        if (!isOnline()) {
            return DeviceActionResult.Unsupported(
                "Internet connection is required to install '$appQuery' from Google Play Store."
            )
        }
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://search?q=${Uri.encode(appQuery)}&c=apps")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(marketIntent)
            DeviceActionResult.Success("Opened Google Play Store to install '$appQuery'")
        } catch (_: Exception) {
            openWebsite("https://play.google.com/store/search?q=${Uri.encode(appQuery)}&c=apps")
        }
    }

    fun runAccessibilityNavigation(globalAction: Int, label: String): DeviceActionResult {
        val service = BeeAccessibilityService.instance
            ?: return DeviceActionResult.PermissionRequired(
                "ACCESSIBILITY",
                "Enable 'Agent Bee Hands-Free Typing' in Accessibility Settings so Agent Bee can navigate and interact with apps."
            )
        return if (service.performGlobalAction(globalAction)) {
            DeviceActionResult.Success("Performed $label")
        } else {
            DeviceActionResult.Unsupported("Android blocked $label")
        }
    }

    fun scrollScreen(forward: Boolean): DeviceActionResult {
        val service = BeeAccessibilityService.instance
            ?: return DeviceActionResult.PermissionRequired(
                "ACCESSIBILITY",
                "Enable 'Agent Bee Hands-Free Typing' in Accessibility Settings to scroll inside apps."
            )
        return if (service.scrollActiveScreen(forward)) {
            DeviceActionResult.Success(if (forward) "Scrolled down" else "Scrolled up")
        } else {
            DeviceActionResult.Unsupported("Unable to scroll current screen")
        }
    }

    fun tapElementByText(targetText: String): DeviceActionResult {
        val service = BeeAccessibilityService.instance
            ?: return DeviceActionResult.PermissionRequired(
                "ACCESSIBILITY",
                "Enable 'Agent Bee Hands-Free Typing' in Accessibility Settings to tap controls inside apps."
            )
        return if (service.clickNodeWithText(targetText)) {
            DeviceActionResult.Success("Tapped '$targetText'")
        } else {
            DeviceActionResult.Unsupported("Could not find clickable element '$targetText' on screen")
        }
    }

    fun readCurrentScreen(): DeviceActionResult {
        val service = BeeAccessibilityService.instance
            ?: return DeviceActionResult.PermissionRequired(
                "ACCESSIBILITY",
                "Enable 'Agent Bee Hands-Free Typing' in Accessibility Settings to read active screen content."
            )
        val txt = service.readVisibleScreenText()
        return DeviceActionResult.Success(
            if (txt.isBlank()) "No readable text found on current screen." else "Screen text: $txt"
        )
    }

    fun openSettingsScreen(action: String = Settings.ACTION_SETTINGS, label: String = "Settings"): DeviceActionResult {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Opened $label")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Cannot open $label: ${e.message}")
        }
    }

    fun setAlarm(hour: Int, minutes: Int, label: String = "Agent Bee Alarm"): DeviceActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minutes.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Created alarm for %02d:%02d".format(hour, minutes))
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("No alarm app available: ${e.message}")
        }
    }

    fun createTimer(seconds: Int, label: String = "Agent Bee Timer"): DeviceActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Started ${seconds}s timer: $label")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("No timer app available: ${e.message}")
        }
    }

    fun createReminder(title: String, delayMinutes: Int = 30): DeviceActionResult {
        val start = System.currentTimeMillis() + delayMinutes * 60_000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 30 * 60_000L)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Opened reminder creation for '$title'")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("No calendar/reminder provider available: ${e.message}")
        }
    }

    fun launchCameraForPhoto(): DeviceActionResult {
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Launched system camera")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Camera app could not be opened: ${e.message}")
        }
    }

    fun openWebsite(rawUrl: String): DeviceActionResult {
        val fixedUrl = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fixedUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            DeviceActionResult.Success("Opened $fixedUrl")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("No browser available for $fixedUrl")
        }
    }

    fun typeIntoCurrentApp(text: String, autoSend: Boolean = false): DeviceActionResult {
        val service = BeeAccessibilityService.instance
            ?: return DeviceActionResult.PermissionRequired(
                "ACCESSIBILITY",
                "Enable 'Agent Bee Hands-Free Typing' in Android Accessibility Settings to type inside other apps."
            )
        val ok = service.typeIntoFocusedField(text, autoSend)
        return if (ok) {
            DeviceActionResult.Success("Typed text into active app field")
        } else {
            DeviceActionResult.Unsupported("No editable text field is currently focused on screen")
        }
    }

    fun replyToLatestNotification(appQuery: String, replyMessage: String): DeviceActionResult {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (!enabledPackages.contains(context.packageName)) {
            return DeviceActionResult.PermissionRequired(
                "NOTIFICATION_LISTENER",
                "Notification Access is disabled. Enable Agent Bee under Settings > Notification access."
            )
        }
        val filter = appQuery.trim().lowercase()
        val match = BeeNotificationListenerService.notifications.value.firstOrNull {
            it.replyAction != null && it.remoteInputKey != null &&
                (filter.isBlank() || it.appLabel.lowercase().contains(filter) || it.packageName.lowercase().contains(filter))
        } ?: return DeviceActionResult.Unsupported("No reply-capable message notification found for '$appQuery'")

        return try {
            val replyIntent = Intent()
            val bundle = Bundle().apply { putCharSequence(match.remoteInputKey, replyMessage) }
            val remoteInputs = match.replyAction!!.remoteInputs
            RemoteInput.addResultsToIntent(remoteInputs, replyIntent, bundle)
            match.replyAction.actionIntent.send(context, 0, replyIntent)
            DeviceActionResult.Success("Sent reply to ${match.title} on ${match.appLabel}: \"$replyMessage\"")
        } catch (e: Exception) {
            DeviceActionResult.Unsupported("Failed to send inline reply: ${e.message}")
        }
    }

    fun readNotificationsAndCalls(): DeviceActionResult {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (!enabledPackages.contains(context.packageName)) {
            return DeviceActionResult.PermissionRequired(
                "NOTIFICATION_LISTENER",
                "Notification Access is disabled. Enable Agent Bee under Settings > Notification access."
            )
        }
        val items = BeeNotificationListenerService.notifications.value
        val calls = BeeCallScreeningService.calls.value
        if (items.isEmpty() && calls.isEmpty()) {
            return DeviceActionResult.Success("No recent messages or missed calls recorded.")
        }
        val msgLines = items.take(5).joinToString("\n") { "• [${it.appLabel}] ${it.title}: ${it.text}" }
        val callLines = calls.take(3).joinToString("\n") { "• Call from ${it.number}" }
        val combined = buildString {
            if (msgLines.isNotBlank()) append("Messages:\n$msgLines")
            if (callLines.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append("Recent Calls:\n$callLines")
            }
        }
        return DeviceActionResult.Success(combined)
    }
}

class IntentToolRouter(private val device: DeviceControlManager) {

    fun parseWeatherQuery(prompt: String): String? {
        val q = prompt.trim().lowercase()
        if (!q.contains("weather") && !q.contains("forecast") && !q.contains("temperature outside")) return null
        val match = Regex("(?:weather|forecast)\\s+(?:in|for|at)\\s+([a-zA-Z0-9 ,.-]+)").find(q)
        return match?.groupValues?.get(1)?.trim() ?: ""
    }

    fun parseWebSearchQuery(prompt: String): String? {
        val q = prompt.trim()
        val lower = q.lowercase()
        return when {
            lower.startsWith("search web for ") -> q.substring(15).trim()
            lower.startsWith("search the web for ") -> q.substring(19).trim()
            lower.startsWith("web search ") -> q.substring(11).trim()
            lower.startsWith("google ") -> q.substring(7).trim()
            lower.startsWith("search for ") -> q.substring(11).trim()
            else -> null
        }
    }

    fun tryExecuteCommand(prompt: String): DeviceActionResult? {
        val q = prompt.trim().lowercase()
        return when {
            q.contains("flashlight on") || q.contains("torch on") -> device.setFlashlight(true)
            q.contains("flashlight off") || q.contains("torch off") -> device.setFlashlight(false)
            q.contains("auto brightness") || q.contains("adaptive brightness") ->
                device.setAutoBrightness(!q.contains("off") && !q.contains("disable"))
            q.contains("brightness") -> {
                val pct = Regex("(\\d{1,3})").find(q)?.groupValues?.get(1)?.toIntOrNull()
                    ?: if (q.contains("max") || q.contains("up")) 90 else if (q.contains("low") || q.contains("dim")) 25 else 60
                device.setScreenBrightness(pct)
            }
            q.contains("vibrate mode") || q.contains("vibration mode") ->
                device.setRingerMode(AudioManager.RINGER_MODE_VIBRATE, "Vibrate")
            q.contains("silent mode") ->
                device.setRingerMode(AudioManager.RINGER_MODE_SILENT, "Silent")
            q.contains("normal sound") || q.contains("ringer normal") ->
                device.setRingerMode(AudioManager.RINGER_MODE_NORMAL, "Normal")
            q.contains("volume") || q.contains("sound") -> {
                val pct = Regex("(\\d{1,3})").find(q)?.groupValues?.get(1)?.toIntOrNull()
                    ?: if (q.contains("mute") || q.contains("silent")) 0 else if (q.contains("max")) 100 else 65
                val stream = if (q.contains("ring")) AudioManager.STREAM_RING else if (q.contains("alarm")) AudioManager.STREAM_ALARM else AudioManager.STREAM_MUSIC
                val label = if (stream == AudioManager.STREAM_RING) "Ringtone" else if (stream == AudioManager.STREAM_ALARM) "Alarm" else "Media"
                device.setStreamVolume(stream, label, pct)
            }
            q.contains("isolation") || q.contains("do not disturb") || q.contains("dnd") -> {
                val enable = !q.contains("off") && !q.contains("disable")
                device.setIsolationMode(enable)
            }
            q.startsWith("install ") -> {
                val app = prompt.substringAfter("install ", "").replace("from play store", "", ignoreCase = true).trim()
                device.openPlayStoreForApp(app)
            }
            q.startsWith("reply to whatsapp ") -> {
                val msg = prompt.substringAfter("reply to whatsapp ", "").trim()
                device.replyToLatestNotification("whatsapp", msg)
            }
            q.startsWith("reply to facebook ") || q.startsWith("reply to messenger ") -> {
                val msg = prompt.substringAfter(" ", "").substringAfter(" ", "").substringAfter(" ", "").trim()
                device.replyToLatestNotification("messenger", msg)
            }
            q.startsWith("type ") -> {
                val txt = prompt.substringAfter("type ", "").trim()
                device.typeIntoCurrentApp(txt, autoSend = false)
            }
            q.startsWith("tap ") || q.startsWith("click ") -> {
                val label = prompt.substringAfter(" ", "").trim()
                device.tapElementByText(label)
            }
            q.contains("scroll down") -> device.scrollScreen(forward = true)
            q.contains("scroll up") -> device.scrollScreen(forward = false)
            q == "go back" || q == "back" ->
                device.runAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_BACK, "Back")
            q == "go home" || q == "home screen" ->
                device.runAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_HOME, "Home")
            q.contains("recent apps") || q == "recents" ->
                device.runAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_RECENTS, "Recent Apps")
            q.contains("quick settings") ->
                device.runAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Quick Settings Shade")
            q.contains("notification shade") || q.contains("pull down notifications") ->
                device.runAccessibilityNavigation(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Notification Shade")
            q.contains("read screen") -> device.readCurrentScreen()
            q.contains("location status") || q.contains("my location") || q.contains("check gps") ->
                device.getLocationStatusSummary()
            q.contains("location settings") || q.contains("gps settings") ->
                device.openSettingsScreen(Settings.ACTION_LOCATION_SOURCE_SETTINGS, "Location & GPS Settings")
            q.contains("create timer") || q.contains("set timer") -> {
                val mins = Regex("(\\d+)\\s*min").find(q)?.groupValues?.get(1)?.toIntOrNull()
                val secs = mins?.times(60) ?: Regex("(\\d+)\\s*sec").find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 60
                device.createTimer(secs, "Agent Bee Timer")
            }
            q.contains("create reminder") || q.contains("remind me") -> {
                val title = prompt.replace(Regex("(?i)(create reminder|remind me to|remind me)"), "").trim().ifBlank { "Follow up" }
                device.createReminder(title)
            }
            q.startsWith("open website ") ->
                device.openWebsite(prompt.substringAfter("open website ", "").trim())
            q.startsWith("open ") ->
                device.openAppByQuery(prompt.substringAfter("open ", "").trim())
            q.startsWith("launch ") ->
                device.openAppByQuery(prompt.substringAfter("launch ", "").trim())
            q.contains("take a photo") || q.contains("open camera") ->
                device.launchCameraForPhoto()
            q.contains("read notifications") || q.contains("read messages") || q.contains("missed calls") ->
                device.readNotificationsAndCalls()
            q.contains("set alarm") -> {
                val match = Regex("(\\d{1,2})[:.](\\d{2})").find(q)
                val h = match?.groupValues?.get(1)?.toIntOrNull() ?: 7
                val m = match?.groupValues?.get(2)?.toIntOrNull() ?: 30
                device.setAlarm(h, m)
            }
            q.contains("wifi settings") || q.contains("wi-fi settings") ->
                device.openSettingsScreen(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi Settings")
            q.contains("bluetooth settings") ->
                device.openSettingsScreen(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth Settings")
            q.contains("mobile data") || q.contains("network settings") ->
                device.openSettingsScreen(Settings.ACTION_WIRELESS_SETTINGS, "Network & Mobile Data Settings")
            q.contains("airplane mode") ->
                device.openSettingsScreen(Settings.ACTION_AIRPLANE_MODE_SETTINGS, "Airplane Mode Settings")
            q.contains("sound settings") ->
                device.openSettingsScreen(Settings.ACTION_SOUND_SETTINGS, "Sound Settings")
            q.contains("display settings") ->
                device.openSettingsScreen(Settings.ACTION_DISPLAY_SETTINGS, "Display Settings")
            q.contains("battery settings") ->
                device.openSettingsScreen(Settings.ACTION_BATTERY_SAVER_SETTINGS, "Battery Saver Settings")
            q.contains("storage settings") ->
                device.openSettingsScreen(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage Settings")
            q.contains("security settings") ->
                device.openSettingsScreen(Settings.ACTION_SECURITY_SETTINGS, "Security Settings")
            q.contains("app settings") ->
                device.openSettingsScreen(Settings.ACTION_APPLICATION_SETTINGS, "Apps & Permissions Settings")
            else -> null
        }
    }
}
