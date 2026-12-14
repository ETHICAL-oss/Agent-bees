package com.agentbee.app.overlay

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.agentbee.app.AgentBeeApplication
import com.agentbee.app.device.DeviceActionResult
import com.agentbee.app.device.IntentToolRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null
    private var panelView: View? = null
    private var isExpanded = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundOverlay()
        showFloatingBubble()
    }

    private fun startForegroundOverlay() {
        val notification: Notification = NotificationCompat.Builder(this, AgentBeeApplication.CHANNEL_FLOATING_BEE)
            .setContentTitle("Agent Bee Overlay Active")
            .setContentText("Tap the floating bee to ask or run commands")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(4201, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(4201, notification)
        }
    }

    private fun showFloatingBubble() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 48
            y = 260
        }

        val beeButton = TextView(this).apply {
            text = "BEE"
            textSize = 13f
            setTextColor(Color.parseColor("#39FF14"))
            setPadding(36, 26, 36, 26)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0D1117"))
                setStroke(4, Color.parseColor("#FFB800"))
            }
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f

        beeButton.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(beeButton, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = kotlin.math.abs(event.rawX - touchX) + kotlin.math.abs(event.rawY - touchY)
                    if (moved < 18f) toggleCompactWindow(params.x, params.y + 120)
                    true
                }
                else -> false
            }
        }

        bubbleView = beeButton
        windowManager.addView(beeButton, params)
    }

    private fun toggleCompactWindow(xPos: Int, yPos: Int) {
        if (isExpanded) {
            panelView?.let { runCatching { windowManager.removeView(it) } }
            panelView = null
            isExpanded = false
            return
        }

        val app = application as AgentBeeApplication
        val router = IntentToolRouter(app.container.deviceControl)

        val panelParams = WindowManager.LayoutParams(
            820,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = xPos.coerceAtLeast(24)
            y = yPos.coerceAtLeast(100)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#0B0F14"))
                setStroke(2, Color.parseColor("#39FF14"))
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "AGENT BEE QUICK PAD"
            setTextColor(Color.parseColor("#FFB800"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = Button(this).apply {
            text = "Close"
            setOnClickListener { stopSelf() }
        }
        headerRow.addView(title)
        headerRow.addView(closeBtn)

        val outputView = TextView(this).apply {
            text = "Ready. Try 'Turn on flashlight' or ask offline AI."
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
            setPadding(0, 16, 0, 16)
        }

        val input = EditText(this).apply {
            hint = "Ask or command..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
        }

        val sendBtn = Button(this).apply {
            text = "Run"
            setOnClickListener {
                val prompt = input.text.toString().trim()
                if (prompt.isEmpty()) return@setOnClickListener
                input.setText("")
                val actionResult = router.tryExecuteCommand(prompt)
                if (actionResult != null) {
                    outputView.text = when (actionResult) {
                        is DeviceActionResult.Success -> actionResult.message
                        is DeviceActionResult.PermissionRequired -> actionResult.reason
                        is DeviceActionResult.AppNotInstalled -> if (actionResult.isOnline) {
                            "${actionResult.appQuery} is not installed. Say 'install ${actionResult.appQuery}' to open Play Store."
                        } else {
                            "${actionResult.appQuery} is not installed (offline)."
                        }
                        is DeviceActionResult.Unsupported -> actionResult.reason
                    }
                    return@setOnClickListener
                }
                outputView.text = "Thinking..."
                scope.launch {
                    val reply = StringBuilder()
                    val res = app.container.llamaBridge.generateChatReply(
                        systemPrompt = "Be concise.",
                        historyPairs = emptyList(),
                        userMessage = prompt,
                        maxTokens = 180
                    ) { token ->
                        reply.append(token)
                        scope.launch { outputView.text = reply.toString() }
                    }
                    if (res.isFailure) {
                        outputView.text = res.exceptionOrNull()?.message ?: "Load a GGUF model first"
                    }
                }
            }
        }

        container.addView(headerRow)
        container.addView(outputView)
        container.addView(input)
        container.addView(sendBtn)

        panelView = container
        isExpanded = true
        windowManager.addView(container, panelParams)
    }

    override fun onDestroy() {
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        panelView?.let { runCatching { windowManager.removeView(it) } }
        scope.cancel()
        super.onDestroy()
    }
}
