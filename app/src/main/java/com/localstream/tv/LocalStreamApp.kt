package com.localstream.tv

import android.app.Application
import androidx.core.content.ContextCompat
import com.localstream.tv.data.MediaLibraryManager
import com.localstream.tv.data.PrefsManager
import com.localstream.tv.receiver.UsbStorageReceiver

class LocalStreamApp : Application() {

    lateinit var prefs: PrefsManager
        private set

    lateinit var mediaLibrary: MediaLibraryManager
        private set

    private val usbReceiver = UsbStorageReceiver()

    /**
     * Tracks whether the user has already unlocked the optional privacy PIN in this process session.
     */
    var isPinUnlockedInSession: Boolean = false

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        mediaLibrary = MediaLibraryManager(this)

        // Register dynamic hot-plug USB receiver (required for ACTION_MEDIA_* with file:// scheme)
        ContextCompat.registerReceiver(
            this,
            usbReceiver,
            UsbStorageReceiver.createIntentFilter(),
            ContextCompat.RECEIVER_EXPORTED
        )

        // Create /storage/emulated/0/LocalStreamTV + .nomedia and run initial library scan
        mediaLibrary.ensureInternalFolder()
        mediaLibrary.triggerScan()
    }
}
