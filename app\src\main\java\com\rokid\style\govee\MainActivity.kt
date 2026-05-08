package com.rokid.style.govee

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rokid.style.govee.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: Prefs

    private var goveeService: GoveeService? = null
    private var serviceBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, iBinder: IBinder?) {
            val binder = iBinder as GoveeService.LocalBinder
            goveeService = binder.getService()
            serviceBound = true
            observeService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            goveeService = null
            serviceBound = false
        }
    }

    // ─── Permission launcher ──────────────────────────────────────────────────

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) {
            startGoveeService()
        } else {
            Toast.makeText(
                this,
                "Microphone permission is required for voice control",
                Toast.LENGTH_LONG
            ).show()
            binding.btnStartStop.text = getString(R.string.start_service)
        }
    }

    // ─── Lifecycle ────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = Prefs(this)

        binding.btnStartStop.setOnClickListener { onStartStopClicked() }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        updateStartStopButton()
    }

    override fun onStart() {
        super.onStart()
        // Bind to the service if it's running
        val intent = Intent(this, GoveeService::class.java)
        bindService(intent, serviceConnection, 0)
    }

    override fun onStop() {
        super.onStop()
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
    }

    override fun onResume() {
        super.onResume()
        updateStartStopButton()
        // Show API key warning if not set
        if (prefs.apiKey.isBlank()) {
            binding.tvApiKeyWarning.visibility = View.VISIBLE
        } else {
            binding.tvApiKeyWarning.visibility = View.GONE
        }
    }

    // ─── UI logic ─────────────────────────────────────────────────────────────

    private fun onStartStopClicked() {
        if (prefs.serviceEnabled) {
            stopGoveeService()
        } else {
            checkPermissionsAndStart()
        }
    }

    private fun checkPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            startGoveeService()
        } else {
            permissionsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun startGoveeService() {
        prefs.serviceEnabled = true
        updateStartStopButton()
        val intent = Intent(this, GoveeService::class.java).apply {
            action = GoveeService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
        // Bind so we can observe state
        bindService(Intent(this, GoveeService::class.java), serviceConnection, 0)
    }

    private fun stopGoveeService() {
        prefs.serviceEnabled = false
        updateStartStopButton()
        val intent = Intent(this, GoveeService::class.java).apply {
            action = GoveeService.ACTION_STOP
        }
        startService(intent)
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        goveeService = null
        binding.tvStatus.text = getString(R.string.service_stopped)
        binding.tvDeviceList.text = ""
    }

    private fun updateStartStopButton() {
        binding.btnStartStop.text = if (prefs.serviceEnabled) {
            getString(R.string.stop_service)
        } else {
            getString(R.string.start_service)
        }
    }

    private fun observeService() {
        val service = goveeService ?: return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    service.statusMessage.collect { msg ->
                        binding.tvStatus.text = msg
                    }
                }
                launch {
                    service.devices.collect { list ->
                        updateDeviceList(list)
                    }
                }
            }
        }
    }

    private fun updateDeviceList(devices: List<DeviceWithState>) {
        if (devices.isEmpty()) {
            binding.tvDeviceList.text = getString(R.string.no_devices)
            return
        }
        val sb = StringBuilder()
        devices.forEach { dws ->
            val state = dws.state
            val status = when {
                state == null          -> "unknown"
                !state.isOnline        -> "offline"
                state.isOn             -> "ON  (${state.brightness}%)"
                else                   -> "off"
            }
            sb.appendLine("• ${dws.device.deviceName}  —  $status")
        }
        binding.tvDeviceList.text = sb.toString().trimEnd()
    }
}
