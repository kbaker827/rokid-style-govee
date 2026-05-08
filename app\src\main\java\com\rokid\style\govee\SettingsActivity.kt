package com.rokid.style.govee

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.rokid.style.govee.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = Prefs(this)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.settings_title)

        // ── Populate fields ────────────────────────────────────────────────
        binding.etApiKey.setText(prefs.apiKey)
        binding.etPollInterval.setText(prefs.pollIntervalSeconds.toString())

        // ── Save button ────────────────────────────────────────────────────
        binding.btnSave.setOnClickListener {
            saveSettings()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    private fun saveSettings() {
        val key = binding.etApiKey.text?.toString()?.trim() ?: ""
        val intervalStr = binding.etPollInterval.text?.toString()?.trim() ?: ""
        val interval = intervalStr.toIntOrNull()

        if (key.isBlank()) {
            binding.etApiKey.error = "API key cannot be empty"
            return
        }

        if (interval == null || interval < 5) {
            binding.etPollInterval.error = "Poll interval must be at least 5 seconds"
            return
        }

        prefs.apiKey = key
        prefs.pollIntervalSeconds = interval

        Toast.makeText(this, "Settings saved. Restart the service to apply.", Toast.LENGTH_SHORT).show()
        finish()
    }
}
