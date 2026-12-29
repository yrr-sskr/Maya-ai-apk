package com.king.maya

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class MayaOverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.king.maya.ACTION_STOP"
        private const val CHANNEL_ID = "maya_channel"
        private const val NOTIF_ID = 101
    }

    private lateinit var windowManager: WindowManager
    private lateinit var avatarView: FloatingAvatarView
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var voiceEngine: VoiceEngine
    private lateinit var aiBrain: AiBrain

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeUntilMs = 0L
    private var isDragging = false
    private var vx = 3
    private var vy = 2

    private val patrolRunnable = object : Runnable {
        override fun run() {
            if (!isDragging && ::avatarView.isInitialized && avatarView.state != AvatarState.LISTENING) {
                val dm = resources.displayMetrics
                val maxX = (dm.widthPixels - layoutParams.width).coerceAtLeast(0)
                val maxY = (dm.heightPixels - layoutParams.height - 120).coerceAtLeast(0)
                layoutParams.x += vx
                layoutParams.y += vy
                if (layoutParams.x <= 0 || layoutParams.x >= maxX) vx = -vx
                if (layoutParams.y <= 120 || layoutParams.y >= maxY) vy = -vy
                try {
                    windowManager.updateViewLayout(avatarView, layoutParams)
                } catch (_: Exception) {}
            }
            mainHandler.postDelayed(this, 60L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startMayaForeground()

        val keyStore = SecureKeyStore(this)
        val controller = PhoneController(this)
        aiBrain = AiBrain(keyStore, controller)

        setupFloatingAvatar()

        voiceEngine = VoiceEngine(
            context = this,
            onHeard = { heard -> handleSpeech(heard) },
            onListeningChanged = { listening ->
                if (avatarView.state != AvatarState.THINKING && avatarView.state != AvatarState.SPEAKING) {
                    avatarView.state = if (listening && isActiveWindow()) AvatarState.LISTENING else AvatarState.IDLE
                }
            },
            onSpeakingChanged = { speaking ->
                avatarView.state = if (speaking) AvatarState.SPEAKING else AvatarState.IDLE
            }
        )

        voiceEngine.speak("Maya online hai. Boliye kya karna hai?")
        voiceEngine.startLoop()
        mainHandler.post(patrolRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun isActiveWindow(): Boolean = System.currentTimeMillis() < activeUntilMs

    private fun handleSpeech(raw: String) {
        val lower = raw.lowercase().trim()
        val wakeWords = listOf("hey maya", "maya", "माया")
        val matchedWake = wakeWords.firstOrNull { lower.contains(it) }

        if (lower.contains("so jao") || lower.contains("maya band") || lower.contains("sleep mode")) {
            activeUntilMs = 0L
            voiceEngine.speak("Theek hai, sleep mode mein ja rahi hoon. Jarurat ho to Maya bol dena.")
            return
        }

        val command: String
        if (matchedWake != null) {
            activeUntilMs = System.currentTimeMillis() + 25_000L
            command = raw.replace(Regex("(?i)(hey\\s+)?(maya|माया)[,\\s]*"), "").trim()
            if (command.isBlank()) {
                voiceEngine.speak("Haan boliye!")
                return
            }
        } else if (isActiveWindow()) {
            activeUntilMs = System.currentTimeMillis() + 20_000L
            command = raw
        } else {
            voiceEngine.startLoop()
            return
        }

        avatarView.state = AvatarState.THINKING
        scope.launch {
            val reply = aiBrain.ask(command)
            voiceEngine.speak(reply)
        }
    }

    private fun setupFloatingAvatar() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        avatarView = FloatingAvatarView(this)
        val sizePx = (118 * resources.displayMetrics.density).toInt()

        layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 320
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        avatarView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = layoutParams.x
                    initY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    isDragging = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    layoutParams.x = initX + dx
                    layoutParams.y = initY + dy
                    try { windowManager.updateViewLayout(avatarView, layoutParams) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    isDragging = false
                    if (!moved) {
                        activeUntilMs = System.currentTimeMillis() + 25_000L
                        avatarView.state = AvatarState.LISTENING
                        voiceEngine.triggerImmediateListen()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(avatarView, layoutParams)
    }

    private fun startMayaForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "Maya AI Service", NotificationManager.IMPORTANCE_LOW)
        nm.createNotificationChannel(channel)

        val stopIntent = Intent(this, MayaOverlayService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val openPending = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Maya AI Active")
            .setContentText("\"Maya\" boliye ya avatar par tap karein")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Band Karein", stopPending)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        scope.cancel()
        if (::voiceEngine.isInitialized) voiceEngine.destroy()
        if (::avatarView.isInitialized) {
            try { windowManager.removeView(avatarView) } catch (_: Exception) {}
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
