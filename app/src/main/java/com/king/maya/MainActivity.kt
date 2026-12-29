package com.king.maya

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var keyStore: SecureKeyStore
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keyStore = SecureKeyStore(this)

        if (!keyStore.hasVerifiedKey()) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        val pad = (22 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0E17"))
            setPadding(pad, pad * 2, pad, pad)
        }

        val header = TextView(this).apply {
            text = "MAYA AI"
            textSize = 28f
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#CFD8DC"))
            setPadding(0, 18, 0, 28)
        }

        val startBtn = makeBtn("START MAYA (Floating Avatar)", "#00E676", Color.BLACK) {
            if (!hasMicPermission()) {
                requestAllRuntimePermissions()
                Toast.makeText(this, "Mic permission allow karo, fir Start dabao.", Toast.LENGTH_SHORT).show()
                return@makeBtn
            }
            if (!Settings.canDrawOverlays(this)) {
                openOverlaySettings()
                Toast.makeText(this, "Overlay permission allow karo.", Toast.LENGTH_SHORT).show()
                return@makeBtn
            }
            val svc = Intent(this, MayaOverlayService::class.java)
            ContextCompat.startForegroundService(this, svc)
            Toast.makeText(this, "Maya active! \"Maya\" boliye ya avatar tap karein.", Toast.LENGTH_SHORT).show()
        }

        val stopBtn = makeBtn("STOP MAYA", "#FF5252", Color.WHITE) {
            stopService(Intent(this, MayaOverlayService::class.java))
            Toast.makeText(this, "Maya band kar diya.", Toast.LENGTH_SHORT).show()
        }

        val permBtn = makeBtn("1. Mic & Call Permissions", "#1E2A45", Color.WHITE) {
            requestAllRuntimePermissions()
        }

        val overlayBtn = makeBtn("2. Display Over Other Apps", "#1E2A45", Color.WHITE) {
            openOverlaySettings()
        }

        val accBtn = makeBtn("3. Accessibility (Screen Tap/Read)", "#1E2A45", Color.WHITE) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        val batteryBtn = makeBtn("4. Disable Battery Optimization", "#1E2A45", Color.WHITE) {
            try {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        val changeKeyBtn = makeBtn("Change / Reset API Key", "#2C1D3A", Color.WHITE) {
            stopService(Intent(this, MayaOverlayService::class.java))
            keyStore.clear()
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
        }

        root.addView(header)
        root.addView(statusView)
        root.addView(startBtn)
        root.addView(stopBtn)
        root.addView(permBtn)
        root.addView(overlayBtn)
        root.addView(accBtn)
        root.addView(batteryBtn)
        root.addView(changeKeyBtn)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0E17"))
            addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        if (::statusView.isInitialized) refreshStatus()
    }

    private fun refreshStatus() {
        renderStatus("CHECKING...")
        Thread {
            val granted = PhoneController(applicationContext).hasRootAccess()
            runOnUiThread {
                if (!isFinishing && !isDestroyed && ::statusView.isInitialized) {
                    renderStatus(if (granted) "GRANTED" else "NO")
                }
            }
        }.start()
    }

    private fun renderStatus(rootText: String) {
        val mic = if (hasMicPermission()) "OK" else "MISSING"
        val ov = if (Settings.canDrawOverlays(this)) "OK" else "MISSING"
        val acc = if (MayaAccessibilityService.instance != null) "OK" else "OFF"
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val bat = if (pm.isIgnoringBatteryOptimizations(packageName)) "OK" else "RESTRICTED"

        statusView.text = """
            Provider: ${keyStore.getProvider().uppercase()} (${keyStore.getModel()})
            Mic Permission: $mic
            Overlay (Avatar): $ov
            Accessibility Control: $acc
            Battery Unrestricted: $bat
            Root (Magisk su): $rootText
        """.trimIndent()
    }

    private fun makeBtn(label: String, bgHex: String, textColor: Int, onClick: () -> Unit): Button {
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 12, 0, 12) }

        return Button(this).apply {
            text = label
            setBackgroundColor(Color.parseColor(bgHex))
            setTextColor(textColor)
            setPadding(24, 28, 24, 28)
            layoutParams = params
            setOnClickListener { onClick() }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestAllRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 99)
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }
}
