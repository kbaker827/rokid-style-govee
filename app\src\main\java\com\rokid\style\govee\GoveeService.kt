package com.rokid.style.govee

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service that:
 *  1. Polls Govee device states on a configurable interval.
 *  2. Runs continuous voice recognition via [SpeechManager].
 *  3. Routes recognised text to [VoiceCommandHandler].
 *  4. Speaks confirmations via [TtsManager].
 *  5. Keeps a persistent notification showing current device status.
 */
class GoveeService : Service() {

    // ─── Coroutines ───────────────────────────────────────────────────────────
    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.Main + serviceJob)

    // ─── Dependencies ─────────────────────────────────────────────────────────
    private lateinit var prefs: Prefs
    private lateinit var tts: TtsManager
    private lateinit var speech: SpeechManager
    private lateinit var commandHandler: VoiceCommandHandler

    private var apiClient: GoveeApiClient? = null
    private var pollJob: Job? = null

    // ─── State ────────────────────────────────────────────────────────────────
    private val _devices = MutableStateFlow<List<DeviceWithState>>(emptyList())
    val devices: StateFlow<List<DeviceWithState>> = _devices.asStateFlow()

    private val _statusMessage = MutableStateFlow("Starting…")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    // ─── Binder (for MainActivity) ────────────────────────────────────────────
    inner class LocalBinder : Binder() {
        fun getService(): GoveeService = this@GoveeService
    }
    private val binder = LocalBinder()
    override fun onBind(intent: Intent?): IBinder = binder

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)

        tts = TtsManager(this).also { it.init() }
        speech = SpeechManager(this)

        commandHandler = VoiceCommandHandler(
            scope = scope,
            tts = tts,
            getDevices = { _devices.value },
            apiClientProvider = { apiClient },
            onRefreshRequested = { scope.launch { loadDevices() } }
        )

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Govee: starting…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startService()
            ACTION_STOP  -> stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        speech.stop()
        tts.shutdown()
        scope.cancel()
    }

    // ─── Service logic ────────────────────────────────────────────────────────

    private fun startService() {
        val key = prefs.apiKey
        if (key.isBlank()) {
            updateNotification("Govee: API key not set")
            _statusMessage.value = "API key not configured. Open Settings."
            tts.speakAsync("Govee API key not configured. Please open settings.")
            return
        }

        apiClient = GoveeApiClient(key)

        // Initial device load
        scope.launch {
            loadDevices()
            startPolling()
            startVoiceRecognition()
            tts.speak("Govee service started. Say lights on, lights off, or status.")
        }
    }

    private suspend fun loadDevices() {
        val client = apiClient ?: return
        try {
            _statusMessage.value = "Loading devices…"
            val rawDevices = withContext(Dispatchers.IO) { client.listDevices() }
            Log.i(TAG, "Loaded ${rawDevices.size} devices")

            // Fetch state for each device concurrently using individual jobs
            val withStates = rawDevices.map { device ->
                val state = try {
                    withContext(Dispatchers.IO) { client.getDeviceState(device) }
                } catch (e: Exception) {
                    Log.w(TAG, "Could not get state for ${device.deviceName}: ${e.message}")
                    null
                }
                DeviceWithState(device, state)
            }

            _devices.value = withStates
            refreshNotification(withStates)
            _statusMessage.value = "Listening… (${withStates.size} devices)"
        } catch (e: GoveeApiException) {
            Log.e(TAG, "Failed to load devices", e)
            _statusMessage.value = "Error: ${e.message}"
            updateNotification("Govee: error loading devices")
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (true) {
                val interval = prefs.pollIntervalSeconds.toLong()
                delay(interval * 1000)
                Log.d(TAG, "Poll: refreshing device states")
                loadDevices()
            }
        }
    }

    private fun startVoiceRecognition() {
        scope.launch {
            speech.recognisedText.collect { text ->
                Log.i(TAG, "Voice: $text")
                // Pause recognition while we process + speak
                speech.pause()
                commandHandler.handle(text)
                // Resume after a short delay to allow TTS to finish
                delay(500)
                speech.resume()
            }
        }
        speech.start()
    }

    // ─── Notification ─────────────────────────────────────────────────────────

    private fun refreshNotification(list: List<DeviceWithState>) {
        val total = list.size
        val onCount = list.count { it.state?.isOn == true }
        updateNotification("Govee: $onCount/$total lights on")
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Rokid Govee Control")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Govee Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Foreground service for Govee voice control"
        }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "GoveeService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "govee_service_channel"

        const val ACTION_START = "com.rokid.style.govee.ACTION_START"
        const val ACTION_STOP  = "com.rokid.style.govee.ACTION_STOP"
    }
}
