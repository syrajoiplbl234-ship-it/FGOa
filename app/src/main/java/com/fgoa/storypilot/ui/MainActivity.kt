package com.fgoa.storypilot.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.fgoa.storypilot.R
import com.fgoa.storypilot.core.AppPreferences
import com.fgoa.storypilot.core.LogBus
import com.fgoa.storypilot.databinding.ActivityMainBinding
import com.fgoa.storypilot.service.FgoaAccessibilityService

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val fgoNaPackage = "com.aniplex.fategrandorder.en"

    private val logListener: (List<String>, String) -> Unit = { entries, _ ->
        binding.tvLogs.text = if (entries.isEmpty()) {
            "Chưa có hoạt động nào. Bật 2 quyền rồi nhấn nút vàng phía trên để bắt đầu!"
        } else {
            entries.joinToString("\n")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupToggles()
        setupButtons()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        LogBus.addListener(logListener)
    }

    override fun onPause() {
        LogBus.removeListener(logListener)
        super.onPause()
    }

    private fun setupToggles() {
        val current = AppPreferences.load(this)
        binding.swAutoSkills.isChecked = current.autoSkills
        binding.swAutoAdvanceCutscene.isChecked = current.autoAdvanceCutscene
        binding.swAllowApples.isChecked = current.allowApples
        binding.swAutoFriendDecline.isChecked = current.autoFriendDecline

        val saveCurrent = {
            AppPreferences.save(
                this,
                current.copy(
                    autoSkills = binding.swAutoSkills.isChecked,
                    autoAdvanceCutscene = binding.swAutoAdvanceCutscene.isChecked,
                    allowApples = binding.swAllowApples.isChecked,
                    autoFriendDecline = binding.swAutoFriendDecline.isChecked
                )
            )
        }

        binding.swAutoSkills.setOnCheckedChangeListener { _, _ -> saveCurrent() }
        binding.swAutoAdvanceCutscene.setOnCheckedChangeListener { _, _ -> saveCurrent() }
        binding.swAllowApples.setOnCheckedChangeListener { _, _ -> saveCurrent() }
        binding.swAutoFriendDecline.setOnCheckedChangeListener { _, _ -> saveCurrent() }
    }

    private fun setupButtons() {
        binding.btnGrantAccessibility.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Hãy mở Cài đặt → Trợ năng → FGOa Story Auto", Toast.LENGTH_LONG).show()
            }
        }

        binding.btnGrantOverlay.setOnClickListener {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Hãy cấp quyền Hiển thị trên ứng dụng khác cho FGOa", Toast.LENGTH_LONG).show()
            }
        }

        binding.btnOpenAppInfo.setOnClickListener {
            try {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } catch (_: Exception) {
            }
        }

        binding.btnClearLogs.setOnClickListener {
            LogBus.clear()
        }

        binding.btnLaunchFgo.setOnClickListener {
            val service = FgoaAccessibilityService.instance
            if (service == null) {
                Toast.makeText(this, "Bước 1: Hãy bật quyền Trợ năng cho FGOa trước nhé!", Toast.LENGTH_LONG).show()
                binding.btnGrantAccessibility.performClick()
                return@setOnClickListener
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Bước 2: Hãy bật quyền Hiển thị trên ứng dụng khác nhé!", Toast.LENGTH_LONG).show()
                binding.btnGrantOverlay.performClick()
                return@setOnClickListener
            }

            service.showOverlay()

            val launchIntent = packageManager.getLaunchIntentForPackage(fgoNaPackage)
            if (launchIntent != null) {
                startActivity(launchIntent)
                Toast.makeText(this, "Đã mở thanh nổi FGOa! Bấm nút Play để tự cày Story.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Thanh nổi đã bật! Hãy tự mở game FGO NA và bấm Play.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun updatePermissionStatus() {
        val accEnabled = isAccessibilityServiceEnabled()
        val overlayEnabled = Settings.canDrawOverlays(this)

        binding.tvAccessibilityStatus.text = if (accEnabled) "Đã bật ✓" else "Chưa bật"
        binding.tvAccessibilityStatus.setTextColor(
            ContextCompat.getColor(this, if (accEnabled) R.color.green_ok else R.color.amber_warn)
        )
        binding.btnGrantAccessibility.text = if (accEnabled) "Đã xong" else "Mở cài đặt"

        binding.tvOverlayStatus.text = if (overlayEnabled) "Đã bật ✓" else "Chưa bật"
        binding.tvOverlayStatus.setTextColor(
            ContextCompat.getColor(this, if (overlayEnabled) R.color.green_ok else R.color.amber_warn)
        )
        binding.btnGrantOverlay.text = if (overlayEnabled) "Đã xong" else "Mở cài đặt"
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        if (FgoaAccessibilityService.instance != null) return true
        val expected = "$packageName/${FgoaAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }
}
