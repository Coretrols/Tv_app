package com.localstream.tv.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.R
import com.localstream.tv.data.AssignmentMode
import com.localstream.tv.data.PrefsManager
import com.localstream.tv.data.ScanResult
import com.localstream.tv.databinding.ActivitySetupWizardBinding
import com.localstream.tv.util.PermissionHelper
import kotlinx.coroutines.launch

class SetupWizardActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupWizardBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private var isFirstRun: Boolean = true
    private var selectedChannels: Int = PrefsManager.DEFAULT_CHANNEL_COUNT
    private var pinEnabled: Boolean = false
    private var pinCode: String = PrefsManager.DEFAULT_PIN
    private var assignmentMode: AssignmentMode = AssignmentMode.AUTO
    private val manualAssignments = mutableMapOf<Int, String>()
    private var detectedCategoryNames: List<String> = emptyList()

    private val setPinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val newPin = result.data?.getStringExtra(PinGateActivity.EXTRA_PIN_RESULT)
            if (!newPin.isNullOrBlank() && newPin.length == PrefsManager.PIN_LENGTH) {
                pinCode = newPin
                pinEnabled = true
                updatePinUi()
                Toast.makeText(this, "PIN guardado: $pinCode", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetupWizardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        isFirstRun = intent.getBooleanExtra(EXTRA_FIRST_RUN, !app.prefs.isSetupComplete)
        loadCurrentPrefs()
        configureHeader()
        setupChannelControls()
        setupPinControls()
        setupAssignmentModeControls()
        setupFooterControls()
        observeStorage()

        updateAllUi()
        binding.btnChannelPlus.post { binding.btnChannelPlus.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        updateStorageStatus(app.mediaLibrary.scanResult.value)
    }

    private fun loadCurrentPrefs() {
        selectedChannels = app.prefs.channelCount
        pinEnabled = app.prefs.pinEnabled
        pinCode = app.prefs.pinCode
        assignmentMode = app.prefs.assignmentMode
        manualAssignments.clear()
        manualAssignments.putAll(app.prefs.getManualChannelMap())
    }

    private fun configureHeader() {
        if (isFirstRun) {
            binding.txtWizardTitle.text = "Bienvenido a LocalStreamTV"
            binding.txtWizardSubtitle.text =
                "Configuración inicial • Usa el control remoto (D-Pad) para ajustar tus canales"
            binding.btnSave.text = "Guardar y Comenzar"
            binding.btnCancel.visibility = View.GONE
        } else {
            binding.txtWizardTitle.text = "Configuración de LocalStreamTV"
            binding.txtWizardSubtitle.text =
                "Modifica la cantidad de canales, PIN de privacidad o asignación de carpetas"
            binding.btnSave.text = "Guardar Cambios"
            binding.btnCancel.visibility = View.VISIBLE
        }
    }

    private fun setupChannelControls() {
        binding.btnChannelMinus.setOnClickListener {
            if (selectedChannels > PrefsManager.MIN_CHANNELS) {
                selectedChannels--
                updateChannelUi()
                rebuildManualRows()
            }
        }
        binding.btnChannelPlus.setOnClickListener {
            if (selectedChannels < PrefsManager.MAX_CHANNELS) {
                selectedChannels++
                updateChannelUi()
                rebuildManualRows()
            }
        }

        val presets = listOf(
            binding.btnPreset1 to 1,
            binding.btnPreset3 to 3,
            binding.btnPreset5 to 5,
            binding.btnPreset10 to 10,
            binding.btnPreset15 to 15,
            binding.btnPreset20 to 20
        )
        for ((button, count) in presets) {
            button.setOnClickListener {
                selectedChannels = count
                updateChannelUi()
                rebuildManualRows()
            }
        }
    }

    private fun setupPinControls() {
        binding.btnTogglePin.setOnClickListener {
            pinEnabled = !pinEnabled
            updatePinUi()
            if (pinEnabled && pinCode == PrefsManager.DEFAULT_PIN && isFirstRun) {
                launchSetPinScreen()
            }
        }
        binding.btnEditPin.setOnClickListener {
            launchSetPinScreen()
        }
    }

    private fun launchSetPinScreen() {
        val intent = Intent(this, PinGateActivity::class.java).apply {
            putExtra(PinGateActivity.EXTRA_MODE, PinGateActivity.MODE_SET_PIN)
        }
        setPinLauncher.launch(intent)
    }

    private fun setupAssignmentModeControls() {
        binding.btnModeAuto.setOnClickListener {
            assignmentMode = AssignmentMode.AUTO
            updateAssignmentModeUi()
        }
        binding.btnModeManual.setOnClickListener {
            assignmentMode = AssignmentMode.MANUAL
            updateAssignmentModeUi()
            rebuildManualRows()
        }
        binding.btnWizardRescan.setOnClickListener {
            app.mediaLibrary.triggerScan(eventMessage = "Carpetas actualizadas")
        }
        binding.btnWizardPermission.setOnClickListener {
            PermissionHelper.requestStoragePermissions(this)
        }
    }

    private fun setupFooterControls() {
        binding.btnSave.setOnClickListener {
            app.prefs.saveWizardConfig(
                channels = selectedChannels,
                enablePin = pinEnabled,
                pin = pinCode,
                mode = assignmentMode,
                manualAssignments = manualAssignments
            )
            // Keep session unlocked immediately after saving settings/wizard
            app.isPinUnlockedInSession = true
            setResult(RESULT_OK)
            if (isFirstRun) {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                })
            }
            finish()
        }

        binding.btnCancel.setOnClickListener {
            setResult(RESULT_CANCELED)
            finish()
        }
    }

    private fun observeStorage() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.mediaLibrary.scanResult.collect { scan ->
                    detectedCategoryNames = scan.categories.map { it.name }
                    updateStorageStatus(scan)
                    if (assignmentMode == AssignmentMode.MANUAL) {
                        rebuildManualRows()
                    }
                }
            }
        }
    }

    private fun updateAllUi() {
        updateChannelUi()
        updatePinUi()
        updateAssignmentModeUi()
        updateStorageStatus(app.mediaLibrary.scanResult.value)
        rebuildManualRows()
    }

    private fun updateChannelUi() {
        val label = if (selectedChannels == 1) "1 canal" else "$selectedChannels canales"
        binding.txtChannelCountValue.text = label
        binding.btnPreset1.isSelected = selectedChannels == 1
        binding.btnPreset3.isSelected = selectedChannels == 3
        binding.btnPreset5.isSelected = selectedChannels == 5
        binding.btnPreset10.isSelected = selectedChannels == 10
        binding.btnPreset15.isSelected = selectedChannels == 15
        binding.btnPreset20.isSelected = selectedChannels == 20
    }

    private fun updatePinUi() {
        binding.btnTogglePin.isSelected = pinEnabled
        binding.btnTogglePin.text = if (pinEnabled) {
            "PIN de privacidad: ACTIVADO"
        } else {
            "PIN de privacidad: DESACTIVADO"
        }
        binding.btnEditPin.visibility = if (pinEnabled) View.VISIBLE else View.GONE
        binding.btnEditPin.text = "Cambiar PIN (Actual: $pinCode)"
    }

    private fun updateAssignmentModeUi() {
        val isManual = assignmentMode == AssignmentMode.MANUAL
        binding.btnModeAuto.isSelected = !isManual
        binding.btnModeManual.isSelected = isManual
        binding.manualAssignmentContainer.visibility = if (isManual) View.VISIBLE else View.GONE
    }

    private fun updateStorageStatus(scan: ScanResult) {
        val hasPerm = PermissionHelper.hasFullStorageAccess(this)
        val permText = if (hasPerm) "Permiso concedido" else "Permiso pendiente"
        val usbText = if (scan.connectedUsbPaths.isNotEmpty()) {
            "${scan.connectedUsbPaths.size} USB"
        } else {
            "Sin USB"
        }
        binding.txtStorageStatus.text =
            "Almacenamiento: $permText • ${scan.categories.size} carpetas • ${scan.totalVideos} videos • $usbText"
        binding.btnWizardPermission.visibility = if (hasPerm) View.GONE else View.VISIBLE
    }

    private fun rebuildManualRows() {
        val container = binding.manualRowsList
        container.removeAllViews()

        if (assignmentMode != AssignmentMode.MANUAL) return

        val options = buildList {
            add("") // Empty = Automatic fallback
            addAll(detectedCategoryNames)
        }

        binding.txtManualHint.text = if (detectedCategoryNames.isEmpty()) {
            "Aún no se detectan carpetas con videos. Copia carpetas a /storage/emulated/0/LocalStreamTV o conecta un USB y presiona Reescanear."
        } else {
            "Presiona OK o ◄/► sobre cada canal para elegir la carpeta que transmitirá:"
        }

        val inflater = LayoutInflater.from(this)
        for (channelNum in 1..selectedChannels) {
            val row = inflater.inflate(R.layout.item_manual_channel, container, false)
            val txtChannel = row.findViewById<TextView>(R.id.txtManualChannelNum)
            val txtCategory = row.findViewById<TextView>(R.id.txtManualCategoryValue)

            txtChannel.text = String.format("Canal %02d", channelNum)

            fun refreshLabel() {
                val assigned = manualAssignments[channelNum].orEmpty()
                txtCategory.text = if (assigned.isBlank()) {
                    "Automático"
                } else if (assigned !in detectedCategoryNames && detectedCategoryNames.isNotEmpty()) {
                    "$assigned (no conectada)"
                } else {
                    assigned
                }
            }

            fun cycleOption(delta: Int) {
                if (options.size <= 1) return
                val current = manualAssignments[channelNum].orEmpty()
                val idx = options.indexOf(current).let { if (it < 0) 0 else it }
                val nextIdx = (idx + delta + options.size) % options.size
                val nextVal = options[nextIdx]
                if (nextVal.isBlank()) {
                    manualAssignments.remove(channelNum)
                } else {
                    manualAssignments[channelNum] = nextVal
                }
                refreshLabel()
            }

            refreshLabel()

            row.setOnClickListener { cycleOption(+1) }
            row.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            cycleOption(+1)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            cycleOption(-1)
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }

            container.addView(row)
        }
    }

    companion object {
        const val EXTRA_FIRST_RUN = "extra_first_run"
    }
}
