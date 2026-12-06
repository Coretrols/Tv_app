package com.localstream.tv.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import com.localstream.tv.LocalStreamApp

class UsbStorageReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        Log.i(TAG, "USB storage broadcast received: $action, data=${intent.dataString}")

        val app = context.applicationContext as? LocalStreamApp ?: return
        when (action) {
            Intent.ACTION_MEDIA_MOUNTED -> {
                app.mediaLibrary.triggerScan(
                    debounceMs = 1500L,
                    eventMessage = "Memoria USB conectada — Biblioteca actualizada"
                )
            }
            Intent.ACTION_MEDIA_UNMOUNTED,
            Intent.ACTION_MEDIA_EJECT,
            Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_BAD_REMOVAL -> {
                app.mediaLibrary.triggerScan(
                    debounceMs = 1000L,
                    eventMessage = "Memoria USB desconectada — Biblioteca actualizada"
                )
            }
        }
    }

    companion object {
        private const val TAG = "UsbStorageReceiver"

        fun createIntentFilter(): IntentFilter {
            return IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addDataScheme("file")
            }
        }
    }
}
