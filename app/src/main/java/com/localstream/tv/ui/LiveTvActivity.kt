package com.localstream.tv.ui

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.recyclerview.widget.LinearLayoutManager
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.databinding.ActivityLiveTvBinding
import com.localstream.tv.player.ExoPlayerFactory
import com.localstream.tv.player.LiveScheduleEngine
import com.localstream.tv.util.TimeFormatter
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class LiveTvActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLiveTvBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private var exoPlayer: ExoPlayer? = null
    private var channels: List<LiveChannel> = emptyList()
    private var currentChannelIndex: Int = 0
    private var activeChannelNumber: Int = 1
    private var isGuideOpen: Boolean = false

    private lateinit var guideAdapter: ChannelGuideAdapter

    private val uiHandler = Handler(Looper.getMainLooper())
    private val numericBuffer = StringBuilder()

    private val hideOsdRunnable = Runnable {
        binding.osdContainer.animate()
            .alpha(0f)
            .setDuration(250)
            .withEndAction { binding.osdContainer.visibility = View.GONE }
            .start()
    }

    private val commitNumericZapRunnable = Runnable {
        commitNumericZap()
    }

    private val osdProgressTicker = object : Runnable {
        override fun run() {
            if (binding.osdContainer.visibility == View.VISIBLE) {
                updateOsdProgress()
                uiHandler.postDelayed(this, 500L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val channel = channels.getOrNull(currentChannelIndex) ?: return
            val videoIdx = exoPlayer?.currentMediaItemIndex ?: 0
            updateOsdMetadata(channel, videoIdx)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Enforce continuous live playback — prevent accidental pause state
            val player = exoPlayer ?: return
            if (!isPlaying && !player.playWhenReady && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                player.playWhenReady = true
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = exoPlayer ?: return
            val channel = channels.getOrNull(currentChannelIndex) ?: return
            if (channel.videos.size > 1) {
                val nextIndex = (player.currentMediaItemIndex + 1) % channel.videos.size
                player.seekTo(nextIndex, 0L)
                player.prepare()
                player.playWhenReady = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityLiveTvBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveMode()

        // Completely disable interactive ExoPlayer controls in Live TV mode
        binding.playerView.useController = false
        binding.playerView.isFocusable = false
        binding.playerView.isFocusableInTouchMode = false

        val requestedChannel = intent.getIntExtra(EXTRA_CHANNEL_NUMBER, -1)
        activeChannelNumber = if (requestedChannel > 0) requestedChannel else app.prefs.lastWatchedChannel

        guideAdapter = ChannelGuideAdapter { selectedIndex ->
            closeChannelGuide()
            tuneToChannel(selectedIndex, showOsd = true)
        }
        binding.rvChannelGuide.layoutManager = LinearLayoutManager(this)
        binding.rvChannelGuide.adapter = guideAdapter

        binding.btnEmptyRescan.setOnClickListener {
            app.mediaLibrary.triggerScan(eventMessage = "Buscando videos…")
        }
        binding.btnEmptyBack.setOnClickListener { finish() }

        observeLibrary()
    }

    override fun onStart() {
        super.onStart()
        initializePlayer()
        rebuildChannelsAndTune(showOsd = true)
    }

    override fun onStop() {
        super.onStop()
        uiHandler.removeCallbacksAndMessages(null)
        releasePlayer()
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun initializePlayer() {
        if (exoPlayer != null) return
        val player = ExoPlayerFactory.create(this)
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(playerListener)
        binding.playerView.player = player
        exoPlayer = player
    }

    private fun releasePlayer() {
        exoPlayer?.let { player ->
            player.removeListener(playerListener)
            binding.playerView.player = null
            player.release()
        }
        exoPlayer = null
    }

    private fun observeLibrary() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.mediaLibrary.scanResult.collect {
                        if (exoPlayer != null) {
                            rebuildChannelsAndTune(showOsd = false)
                        }
                    }
                }
                launch {
                    app.mediaLibrary.statusEvents.collect { msg ->
                        Toast.makeText(this@LiveTvActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun rebuildChannelsAndTune(showOsd: Boolean) {
        val scan = app.mediaLibrary.scanResult.value
        val built = LiveScheduleEngine.buildChannels(
            channelCount = app.prefs.channelCount,
            mode = app.prefs.assignmentMode,
            manualMap = app.prefs.getManualChannelMap(),
            categories = scan.categories
        )

        val previousChannel = channels.getOrNull(currentChannelIndex)
        channels = built

        if (channels.isEmpty()) {
            closeChannelGuide()
            binding.emptyStateContainer.visibility = View.VISIBLE
            binding.playerView.visibility = View.GONE
            binding.osdContainer.visibility = View.GONE
            exoPlayer?.stop()
            binding.btnEmptyRescan.post { binding.btnEmptyRescan.requestFocus() }
            return
        }

        binding.emptyStateContainer.visibility = View.GONE
        binding.playerView.visibility = View.VISIBLE

        val targetIndex = channels.indexOfFirst { it.number == activeChannelNumber }
            .let { if (it >= 0) it else 0 }

        val targetChannel = channels[targetIndex]
        val isSamePlaylistAlreadyPlaying =
            previousChannel != null &&
                previousChannel.number == targetChannel.number &&
                previousChannel.videos == targetChannel.videos &&
                exoPlayer?.playbackState != Player.STATE_IDLE

        currentChannelIndex = targetIndex
        activeChannelNumber = targetChannel.number

        if (!isSamePlaylistAlreadyPlaying) {
            tuneToChannel(targetIndex, showOsd = showOsd)
        }
    }

    /**
     * Tunes to the requested linear channel using real-time monotonic clock calculation
     * (`SystemClock.elapsedRealtime() % T_total`) with zero background playback overhead.
     */
    private fun tuneToChannel(index: Int, showOsd: Boolean = true) {
        val player = exoPlayer ?: return
        if (channels.isEmpty()) return

        val safeIndex = ((index % channels.size) + channels.size) % channels.size
        currentChannelIndex = safeIndex
        val channel = channels[safeIndex]
        activeChannelNumber = channel.number
        app.prefs.lastWatchedChannel = channel.number

        val playbackPoint = LiveScheduleEngine.resolvePlaybackPoint(
            channel = channel,
            elapsedRealtimeMs = SystemClock.elapsedRealtime()
        ) ?: return

        val mediaItems = channel.videos.map { video ->
            MediaItem.Builder()
                .setUri(Uri.fromFile(File(video.filePath)))
                .setMediaId(video.id)
                .build()
        }

        player.repeatMode = Player.REPEAT_MODE_ALL
        player.setMediaItems(mediaItems, playbackPoint.videoIndex, playbackPoint.positionMs)
        player.prepare()
        player.playWhenReady = true

        updateOsdMetadata(channel, playbackPoint.videoIndex)
        if (showOsd) {
            showOsdBanner()
        }
    }

    private fun openChannelGuide() {
        if (channels.isEmpty() || isGuideOpen) return
        isGuideOpen = true

        uiHandler.removeCallbacks(hideOsdRunnable)
        binding.osdContainer.visibility = View.GONE

        binding.txtGuideChannelCount.text = "${channels.size} EN VIVO"
        guideAdapter.submit(channels, currentChannelIndex)
        binding.channelGuideDrawer.visibility = View.VISIBLE
        binding.rvChannelGuide.scrollToPosition(currentChannelIndex)
        binding.rvChannelGuide.post {
            val vh = binding.rvChannelGuide.findViewHolderForAdapterPosition(currentChannelIndex)
            if (vh != null) {
                vh.itemView.requestFocus()
            } else {
                binding.rvChannelGuide.requestFocus()
            }
        }
    }

    private fun closeChannelGuide() {
        if (!isGuideOpen) return
        isGuideOpen = false
        binding.channelGuideDrawer.visibility = View.GONE
    }

    private fun updateOsdMetadata(channel: LiveChannel, videoIndex: Int) {
        val currentVideo = channel.videos.getOrNull(videoIndex) ?: channel.videos.firstOrNull()
        val nextVideo = if (channel.videos.size > 1) {
            channel.videos[(videoIndex + 1) % channel.videos.size]
        } else {
            null
        }

        binding.txtOsdChannelNumber.text = String.format(Locale.US, "CH %02d", channel.number)
        binding.txtOsdCategory.text = channel.categoryName
        binding.txtOsdVideoTitle.text = currentVideo?.title ?: "Sin señal"
        binding.txtOsdNextUp.text = if (nextVideo != null) {
            "A continuación: ${nextVideo.title}"
        } else {
            "Transmisión continua"
        }
        updateOsdProgress()
    }

    private fun updateOsdProgress() {
        val player = exoPlayer ?: return
        val channel = channels.getOrNull(currentChannelIndex) ?: return
        val video = channel.videos.getOrNull(player.currentMediaItemIndex) ?: return
        val duration = video.durationMs.coerceAtLeast(1L)
        val pos = player.currentPosition.coerceIn(0L, duration)

        val progressPermille = ((pos * 1000L) / duration).toInt().coerceIn(0, 1000)
        binding.osdProgressBar.progress = progressPermille
        binding.txtOsdTime.text =
            "${TimeFormatter.formatDuration(pos)} / ${TimeFormatter.formatDuration(duration)}"
    }

    private fun showOsdBanner() {
        uiHandler.removeCallbacks(hideOsdRunnable)
        uiHandler.removeCallbacks(osdProgressTicker)

        binding.osdContainer.animate().cancel()
        binding.osdContainer.alpha = 1f
        binding.osdContainer.visibility = View.VISIBLE

        updateOsdProgress()
        uiHandler.post(osdProgressTicker)
        uiHandler.postDelayed(hideOsdRunnable, OSD_DISPLAY_DURATION_MS)
    }

    private fun handleNumericDigit(digit: Char) {
        if (channels.isEmpty()) return
        if (isGuideOpen) closeChannelGuide()

        uiHandler.removeCallbacks(commitNumericZapRunnable)
        if (numericBuffer.length >= 2) {
            numericBuffer.clear()
        }
        numericBuffer.append(digit)

        binding.txtZapDigits.text = "CH $numericBuffer"
        binding.txtZapDigits.visibility = View.VISIBLE

        val maxChannels = channels.size
        val enteredSoFar = numericBuffer.toString().toIntOrNull() ?: 0

        val canHaveSecondDigit = numericBuffer.length == 1 && (enteredSoFar * 10) <= maxChannels && enteredSoFar > 0
        if (!canHaveSecondDigit) {
            uiHandler.postDelayed(commitNumericZapRunnable, 220L)
        } else {
            uiHandler.postDelayed(commitNumericZapRunnable, NUMERIC_ZAP_DELAY_MS)
        }
    }

    private fun commitNumericZap() {
        val raw = numericBuffer.toString()
        numericBuffer.clear()
        binding.txtZapDigits.visibility = View.GONE

        val requestedNum = raw.toIntOrNull() ?: return
        val targetIndex = channels.indexOfFirst { it.number == requestedNum }
        if (targetIndex >= 0) {
            tuneToChannel(targetIndex, showOsd = true)
        } else {
            Toast.makeText(
                this,
                "Canal $requestedNum no disponible (1–${channels.size})",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (channels.isEmpty()) {
            return super.dispatchKeyEvent(event)
        }

        val keyCode = event.keyCode

        // 1. Strictly block pause, seek, fast-forward, rewind, and left/right navigation in Live TV mode
        if (isBlockedLiveTvKey(keyCode)) {
            return true
        }

        // 2. When MagisTV Channel Guide Drawer is open, let D-Pad UP/DOWN/OK navigate it; BACK closes it
        if (isGuideOpen) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    closeChannelGuide()
                }
                return true
            }
            val digit = keyCodeToDigit(keyCode)
            if (digit != null) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    handleNumericDigit(digit)
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 3. Fullscreen Live TV Controls: channel up/down, numeric zap, OK for MagisTV guide, INFO for OSD
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    tuneToChannel(currentChannelIndex + 1, showOsd = true)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    tuneToChannel(currentChannelIndex - 1, showOsd = true)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    openChannelGuide()
                    return true
                }

                KeyEvent.KEYCODE_INFO,
                KeyEvent.KEYCODE_MENU -> {
                    showOsdBanner()
                    return true
                }

                KeyEvent.KEYCODE_BACK -> {
                    finish()
                    return true
                }

                else -> {
                    val digit = keyCodeToDigit(keyCode)
                    if (digit != null) {
                        handleNumericDigit(digit)
                        return true
                    }
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_CHANNEL_UP ||
                keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER ||
                keyCode == KeyEvent.KEYCODE_INFO ||
                keyCode == KeyEvent.KEYCODE_MENU ||
                keyCodeToDigit(keyCode) != null
            ) {
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun isBlockedLiveTvKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
            KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_STEP_FORWARD,
            KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_SPACE -> true
            else -> false
        }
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
        const val EXTRA_CHANNEL_NUMBER = "extra_channel_number"
        private const val OSD_DISPLAY_DURATION_MS = 3_000L
        private const val NUMERIC_ZAP_DELAY_MS = 1_100L
    }
}
