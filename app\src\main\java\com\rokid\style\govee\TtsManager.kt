package com.rokid.style.govee

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Wraps Android TTS.  Call [speak] from any coroutine; it suspends until the
 * utterance finishes (or fails) so callers can sequence speech reliably.
 */
class TtsManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false

    private val pendingQueue = ArrayDeque<String>()

    fun init() {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                ready = true
                // drain anything queued before init finished
                while (pendingQueue.isNotEmpty()) {
                    val text = pendingQueue.removeFirst()
                    enqueueSpeech(text, UUID.randomUUID().toString())
                }
            } else {
                Log.e(TAG, "TTS init failed, status=$status")
            }
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    /**
     * Speak [text] and suspend until the utterance completes or is interrupted.
     * Safe to call from any coroutine context.
     */
    suspend fun speak(text: String) = suspendCancellableCoroutine<Unit> { cont ->
        Log.d(TAG, "TTS speak: $text")
        val utteranceId = UUID.randomUUID().toString()

        if (!ready || tts == null) {
            pendingQueue.addLast(text)
            cont.resume(Unit)
            return@suspendCancellableCoroutine
        }

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId) cont.resume(Unit)
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) cont.resume(Unit)
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == this@TtsManager.toString()) cont.resume(Unit)
            }
        })

        cont.invokeOnCancellation { tts?.stop() }
        enqueueSpeech(text, utteranceId)
    }

    /** Non-suspending fire-and-forget speak. */
    fun speakAsync(text: String) {
        Log.d(TAG, "TTS speakAsync: $text")
        if (!ready || tts == null) {
            pendingQueue.addLast(text)
            return
        }
        enqueueSpeech(text, UUID.randomUUID().toString())
    }

    private fun enqueueSpeech(text: String, utteranceId: String) {
        val bundle = Bundle()
        tts?.speak(text, TextToSpeech.QUEUE_ADD, bundle, utteranceId)
    }

    companion object {
        private const val TAG = "TtsManager"
    }
}
