package com.localstream.tv.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.data.PrefsManager
import com.localstream.tv.databinding.ActivityPinGateBinding

class PinGateActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPinGateBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private var mode: String = MODE_UNLOCK
    private val enteredDigits = StringBuilder()
    private lateinit var digitSlots: List<TextView>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPinGateBinding.inflate(layoutInflater)
        setContentView(binding.root)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_UNLOCK
        digitSlots = listOf(
            binding.pinSlot1,
            binding.pinSlot2,
            binding.pinSlot3,
            binding.pinSlot4
        )

        if (mode == MODE_SET_PIN) {
            binding.txtPinTitle.text = "Definir PIN de Privacidad"
            binding.txtPinSubtitle.text = "Ingresa 4 dígitos usando el control remoto o el teclado en pantalla"
        } else {
            binding.txtPinTitle.text = "LocalStreamTV Bloqueado"
            binding.txtPinSubtitle.text = "Ingresa tu PIN de 4 dígitos para continuar"
        }

        setupKeypad()
        updateSlots()
        binding.key1.post { binding.key1.requestFocus() }
    }

    private fun setupKeypad() {
        val numberButtons = listOf(
            binding.key0 to '0',
            binding.key1 to '1',
            binding.key2 to '2',
            binding.key3 to '3',
            binding.key4 to '4',
            binding.key5 to '5',
            binding.key6 to '6',
            binding.key7 to '7',
            binding.key8 to '8',
            binding.key9 to '9'
        )
        for ((btn, digit) in numberButtons) {
            btn.setOnClickListener { appendDigit(digit) }
        }

        binding.keyBackspace.setOnClickListener { deleteLastDigit() }
        binding.keyConfirm.setOnClickListener { submitPin() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val digit = keyCodeToDigit(keyCode)
        if (digit != null) {
            appendDigit(digit)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            deleteLastDigit()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun appendDigit(digit: Char) {
        if (enteredDigits.length >= PrefsManager.PIN_LENGTH) return
        binding.txtPinError.visibility = View.INVISIBLE
        enteredDigits.append(digit)
        updateSlots()

        if (enteredDigits.length == PrefsManager.PIN_LENGTH) {
            submitPin()
        }
    }

    private fun deleteLastDigit() {
        if (enteredDigits.isNotEmpty()) {
            enteredDigits.deleteCharAt(enteredDigits.length - 1)
            binding.txtPinError.visibility = View.INVISIBLE
            updateSlots()
        }
    }

    private fun submitPin() {
        if (enteredDigits.length < PrefsManager.PIN_LENGTH) {
            showError("Ingresa los 4 dígitos del PIN")
            return
        }

        val pin = enteredDigits.toString()
        if (mode == MODE_SET_PIN) {
            val resultIntent = Intent().putExtra(EXTRA_PIN_RESULT, pin)
            setResult(RESULT_OK, resultIntent)
            finish()
        } else {
            if (app.prefs.verifyPin(pin)) {
                setResult(RESULT_OK)
                finish()
            } else {
                enteredDigits.clear()
                updateSlots()
                showError("PIN incorrecto. Intenta nuevamente.")
            }
        }
    }

    private fun updateSlots() {
        for (i in digitSlots.indices) {
            val slot = digitSlots[i]
            if (i < enteredDigits.length) {
                slot.text = if (mode == MODE_SET_PIN) enteredDigits[i].toString() else "●"
                slot.isActivated = true
            } else {
                slot.text = ""
                slot.isActivated = false
            }
        }
    }

    private fun showError(msg: String) {
        binding.txtPinError.text = msg
        binding.txtPinError.visibility = View.VISIBLE
    }

    private fun keyCodeToDigit(keyCode: Int): Char? {
        return when (keyCode) {
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> '0'
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> '1'
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> '2'
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> '3'
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> '4'
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> '5'
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> '6'
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> '7'
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> '8'
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> '9'
            else -> null
        }
    }

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_PIN_RESULT = "extra_pin_result"
        const val MODE_UNLOCK = "unlock"
        const val MODE_SET_PIN = "set_pin"
    }
}
