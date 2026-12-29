package com.king.maya

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SetupActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val keyStore = SecureKeyStore(this)
        val brain = AiBrain(keyStore, PhoneController(this))

        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0E17"))
            setPadding(pad, pad * 2, pad, pad)
        }

        val title = TextView(this).apply {
            text = "Maya AI Activation"
            textSize = 26f
            setTextColor(Color.parseColor("#00E5FF"))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val subtitle = TextView(this).apply {
            text = "Pehle apni API key verify karke register karein. Key aapke phone mein AES-GCM encrypted save hoti hai."
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(0, 18, 0, 36)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        val rbGemini = RadioButton(this).apply {
            text = "Gemini (Google)"
            setTextColor(Color.WHITE)
            isChecked = keyStore.getProvider() == "gemini"
        }
        val rbOpenAi = RadioButton(this).apply {
            text = "OpenAI (ChatGPT)"
            setTextColor(Color.WHITE)
            isChecked = keyStore.getProvider() == "openai"
            setPadding(36, 0, 0, 0)
        }
        radioGroup.addView(rbGemini)
        radioGroup.addView(rbOpenAi)

        val keyInput = EditText(this).apply {
            hint = "API key yahan paste karein..."
            setHintTextColor(Color.parseColor("#78909C"))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#161F33"))
            setPadding(28, 28, 28, 28)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }

        val modelInput = EditText(this).apply {
            hint = "Model name (optional - blank chhod sakte ho)"
            setHintTextColor(Color.parseColor("#78909C"))
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#161F33"))
            setPadding(28, 28, 28, 28)
            setText(keyStore.getModel())
        }

        val spacer = TextView(this).apply { height = 24 }

        val statusText = TextView(this).apply {
            text = ""
            textSize = 14f
            setTextColor(Color.parseColor("#FFD740"))
            setPadding(0, 24, 0, 24)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val verifyBtn = Button(this).apply {
            text = "Verify & Activate Maya"
            setBackgroundColor(Color.parseColor("#00E5FF"))
            setTextColor(Color.BLACK)
            setPadding(24, 32, 24, 32)
        }

        verifyBtn.setOnClickListener {
            val provider = if (rbGemini.isChecked) "gemini" else "openai"
            val apiKey = keyInput.text.toString().trim()
            val customModel = modelInput.text.toString().trim()

            if (apiKey.isBlank()) {
                statusText.setTextColor(Color.parseColor("#FF5252"))
                statusText.text = "Pehle apni API key paste karein."
                return@setOnClickListener
            }

            verifyBtn.isEnabled = false
            statusText.setTextColor(Color.parseColor("#FFD740"))
            statusText.text = "Key verify ho rahi hai..."

            scope.launch {
                val res = brain.verifyAndDetectModel(provider, apiKey, customModel)
                res.onSuccess { model ->
                    keyStore.saveConfig(provider, apiKey, model)
                    statusText.setTextColor(Color.parseColor("#00E676"))
                    statusText.text = "Verified! Model: $model"
                    startActivity(Intent(this@SetupActivity, MainActivity::class.java))
                    finish()
                }.onFailure { err ->
                    verifyBtn.isEnabled = true
                    statusText.setTextColor(Color.parseColor("#FF5252"))
                    statusText.text = "Fail: ${err.message}"
                }
            }
        }

        root.addView(title)
        root.addView(subtitle)
        root.addView(radioGroup)
        root.addView(keyInput)
        root.addView(spacer)
        root.addView(modelInput)
        root.addView(statusText)
        root.addView(verifyBtn)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0E17"))
            addView(root)
        })
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
