package com.rokid.style.govee

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Wraps Android's [SpeechRecognizer] with continuous (auto-restart) listening.
 *
 * Recognised text is emitted on [recognisedText].  Errors are logged; most
 * transient errors (silence timeout, etc.) trigger an automatic restart so
 * the glasses always stay "listening".
 */
class SpeechManager(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var paused = false        // pause while TTS is speaking

    private val _recognisedText = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val recognisedText: SharedFlow<String> = _recognisedText.asSharedFlow()

    fun start() {
        if (listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.e(TAG, "Speech recognition not available on this device")
            return
        }
        listening = true
        createAndListen()
    }

    fun stop() {
        listening = false
        recognizer?.stopListening()
        recognizer?.destroy()
        recognizer = null
    }

    /** Temporarily pause recognition (e.g. while TTS speaks). */
    fun pause() {
        paused = true
        recognizer?.stopListening()
    }

    /** Resume recognition after a pause. */
    fun resume() {
        paused = false
        if (listening) startListening()
    }

    // ─── Internal ─────────────────────────────────────────────────────────────

    private fun createAndListen() {
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { sr ->
            sr.setRecognitionListener(listener)
        }
        startListening()
    }

    private fun startListening() {
        if (!listening || paused) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Keep listening as long as there is audio
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 0L)
        }
        recognizer?.startListening(intent)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            Log.d(TAG, "Ready for speech")
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            Log.d(TAG, "End of speech")
        }

        override fun onError(error: Int) {
            val msg = speechErrorString(error)
            Log.w(TAG, "Recognition error: $msg ($error)")
            // Restart for recoverable errors; avoid tight loop on fatal errors
            if (listening && !paused) {
                when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        // wait a tick then restart
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed({ createAndListen() }, 500)
                    }
                    SpeechRecognizer.ERROR_SERVER,
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed({ createAndListen() }, 2000)
                    }
                    else -> {
                        // no match, silence, etc. — restart immediately
                        startListening()
                    }
                }
            }
        }

        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull()?.trim()
            if (!text.isNullOrBlank()) {
                Log.i(TAG, "Recognised: $text")
                _recognisedText.tryEmit(text)
            }
            // Always restart for continuous listening
            if (listening && !paused) startListening()
        }

        override fun onPartialResults(partialResults: Bundle?) {}

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun speechErrorString(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO                -> "audio"
        SpeechRecognizer.ERROR_CLIENT               -> "client"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permissions"
        SpeechRecognizer.ERROR_NETWORK              -> "network"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT      -> "network timeout"
        SpeechRecognizer.ERROR_NO_MATCH             -> "no match"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY      -> "recognizer busy"
        SpeechRecognizer.ERROR_SERVER               -> "server"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT       -> "speech timeout"
        else                                        -> "unknown ($error)"
    }

    companion object {
        private const val TAG = "SpeechManager"
    }
}
