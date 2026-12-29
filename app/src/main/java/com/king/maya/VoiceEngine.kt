package com.king.maya

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class VoiceEngine(
    private val context: Context,
    private val onHeard: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit,
    private val onSpeakingChanged: (Boolean) -> Unit
) : TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var shouldListen = false
    private var isSpeaking = false
    private var destroyed = false

    private val listenIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

    init {
        tts = TextToSpeech(context, this)
        mainHandler.post { initRecognizer() }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("hi", "IN"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("en", "IN"))
            }
            tts?.setPitch(1.12f)
            tts?.setSpeechRate(1.04f)
            tts?.voices?.firstOrNull {
                it.locale.language == "hi" && it.name.contains("female", true)
            }?.let { tts?.voice = it }

            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = true
                        onSpeakingChanged(true)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = false
                        onSpeakingChanged(false)
                        if (shouldListen && !destroyed) scheduleRestart(350L)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.post {
                        isSpeaking = false
                        onSpeakingChanged(false)
                        if (shouldListen && !destroyed) scheduleRestart(500L)
                    }
                }
            })
            ttsReady = true
        }
    }

    private fun initRecognizer() {
        if (destroyed || !SpeechRecognizer.isRecognitionAvailable(context)) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = onListeningChanged(true)
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = onListeningChanged(false)
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    onListeningChanged(false)
                    if (shouldListen && !isSpeaking && !destroyed) {
                        val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1200L else 600L
                        scheduleRestart(delay)
                    }
                }

                override fun onResults(results: Bundle?) {
                    onListeningChanged(false)
                    val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (heard.isNotBlank()) {
                        onHeard(heard)
                    } else if (shouldListen && !isSpeaking && !destroyed) {
                        scheduleRestart(450L)
                    }
                }
            })
        }
    }

    fun startLoop() {
        shouldListen = true
        if (!isSpeaking) scheduleRestart(150L)
    }

    fun stopLoop() {
        shouldListen = false
        mainHandler.post {
            try { recognizer?.cancel() } catch (_: Exception) {}
            onListeningChanged(false)
        }
    }

    fun triggerImmediateListen() {
        shouldListen = true
        mainHandler.post {
            try {
                tts?.stop()
                isSpeaking = false
                onSpeakingChanged(false)
                recognizer?.cancel()
                recognizer?.startListening(listenIntent)
            } catch (_: Exception) {
                initRecognizer()
            }
        }
    }

    fun speak(text: String) {
        mainHandler.post {
            try { recognizer?.cancel() } catch (_: Exception) {}
            if (ttsReady && text.isNotBlank()) {
                isSpeaking = true
                onSpeakingChanged(true)
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya_${System.currentTimeMillis()}")
            } else if (shouldListen && !destroyed) {
                scheduleRestart(400L)
            }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private val restartRunnable = Runnable {
        if (!shouldListen || isSpeaking || destroyed) return@Runnable
        try {
            recognizer?.startListening(listenIntent)
        } catch (_: Exception) {
            initRecognizer()
            try { recognizer?.startListening(listenIntent) } catch (_: Exception) {}
        }
    }

    fun destroy() {
        destroyed = true
        shouldListen = false
        mainHandler.removeCallbacksAndMessages(null)
        try { recognizer?.destroy() } catch (_: Exception) {}
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
    }
}
