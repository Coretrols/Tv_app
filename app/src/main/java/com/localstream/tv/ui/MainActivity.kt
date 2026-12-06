package com.localstream.tv.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.data.ScanResult
import com.localstream.tv.databinding.ActivityMainBinding
import com.localstream.tv.util.PermissionHelper
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private val setupLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!app.prefs.isSetupComplete) {
            finish()
        } else {
            updateSummaryUi(app.mediaLibrary.scanResult.value)
            app.mediaLibrary.triggerScan()
        }
    }

    private val pinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            app.isPinUnlockedInSession = true
            binding.rootContainer.visibility = View.VISIBLE
            binding.cardLiveTv.requestFocus()
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupClickListeners()
        setupFocusAnimations()
        observeLibrary()

        if (!app.prefs.isSetupComplete) {
            val intent = Intent(this, SetupWizardActivity::class.java).apply {
                putExtra(SetupWizardActivity.EXTRA_FIRST_RUN, true)
            }
            setupLauncher.launch(intent)
            return
        }

        if (app.prefs.pinEnabled && !app.isPinUnlockedInSession) {
            binding.rootContainer.visibility = View.INVISIBLE
            val pinIntent = Intent(this, PinGateActivity::class.java).apply {
                putExtra(PinGateActivity.EXTRA_MODE, PinGateActivity.MODE_UNLOCK)
            }
            pinLauncher.launch(pinIntent)
        } else {
            binding.cardLiveTv.post { binding.cardLiveTv.requestFocus() }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        updateSummaryUi(app.mediaLibrary.scanResult.value)
        if (PermissionHelper.hasFullStorageAccess(this) &&
            app.mediaLibrary.scanResult.value.scanTimestampMs == 0L
        ) {
            app.mediaLibrary.triggerScan()
        }
    }

    private fun setupClickListeners() {
        binding.cardLiveTv.setOnClickListener {
            startActivity(Intent(this, LiveTvActivity::class.java))
        }

        binding.cardVod.setOnClickListener {
            startActivity(Intent(this, VodCatalogActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            val intent = Intent(this, SetupWizardActivity::class.java).apply {
                putExtra(SetupWizardActivity.EXTRA_FIRST_RUN, false)
            }
            setupLauncher.launch(intent)
        }

        binding.btnRescan.setOnClickListener {
            app.mediaLibrary.triggerScan(eventMessage = "Escaneando carpetas y memorias USB…")
        }

        binding.btnGrantPermission.setOnClickListener {
            PermissionHelper.requestStoragePermissions(this)
        }
    }

    private fun setupFocusAnimations() {
        val animatedCards = listOf(binding.cardLiveTv, binding.cardVod)
        for (card in animatedCards) {
            card.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(150)
                    .start()
            }
        }
    }

    private fun observeLibrary() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.mediaLibrary.scanResult.collect { result ->
                        updateSummaryUi(result)
                    }
                }
                launch {
                    app.mediaLibrary.isScanning.collect { scanning ->
                        binding.progressScan.visibility = if (scanning) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    app.mediaLibrary.statusEvents.collect { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun updateSummaryUi(result: ScanResult) {
        val channelCount = app.prefs.channelCount
        val categoryCount = result.categories.size
        val videoCount = result.totalVideos
        val usbCount = result.connectedUsbPaths.size

        binding.txtLiveSubtitle.text =
            "$channelCount canales lineales en tiempo real\nModo ${if (app.prefs.assignmentMode.key == "manual") "Manual" else "Automático"}"

        binding.txtVodSubtitle.text = if (videoCount > 0) {
            "$categoryCount categorías • $videoCount videos\nReproducción con controles completos"
        } else {
            "Sin videos detectados aún\nCopia videos a /LocalStreamTV o USB"
        }

        val usbLabel = if (usbCount > 0) " • USB conectado ($usbCount)" else ""
        val pinLabel = if (app.prefs.pinEnabled) " • PIN activo" else ""
        binding.txtStatusSummary.text =
            "$channelCount canales • $categoryCount carpetas • $videoCount videos$usbLabel$pinLabel"

        binding.badgeUsb.visibility = if (usbCount > 0) View.VISIBLE else View.GONE
    }

    private fun updatePermissionBanner() {
        val hasAccess = PermissionHelper.hasFullStorageAccess(this)
        binding.permissionBanner.visibility = if (hasAccess) View.GONE else View.VISIBLE
    }
}
