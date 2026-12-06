package com.localstream.tv.ui

import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.localstream.tv.databinding.ActivityVodPlayerBinding
import com.localstream.tv.player.ExoPlayerFactory
import java.io.File

class VodPlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVodPlayerBinding
    private var exoPlayer: ExoPlayer? = null

    private var filePath: String = ""
    private var videoTitle: String = ""
    private var categoryName: String = ""
    private var savedPositionMs: Long = 0L

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityVodPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enableImmersiveMode()

        filePath = intent.getStringExtra(EXTRA_FILE_PATH).orEmpty()
        videoTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        categoryName = intent.getStringExtra(EXTRA_CATEGORY).orEmpty()

        if (savedInstanceState != null) {
            savedPositionMs = savedInstanceState.getLong(STATE_POSITION, 0L)
        }

        if (filePath.isBlank() || !File(filePath).exists()) {
            Toast.makeText(this, "No se encontró el archivo de video", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.txtVodPlayerTitle.text = videoTitle
        binding.txtVodPlayerCategory.text = categoryName

        binding.vodPlayerView.useController = true
        binding.vodPlayerView.controllerShowTimeoutMs = 4_000
        binding.vodPlayerView.controllerAutoShow = true
        binding.vodPlayerView.setShowNextButton(false)
        binding.vodPlayerView.setShowPreviousButton(false)
        binding.vodPlayerView.setShowRewindButton(true)
        binding.vodPlayerView.setShowFastForwardButton(true)
        binding.vodPlayerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                binding.vodTopHeader.visibility = visibility
            }
        )
    }

    override fun onStart() {
        super.onStart()
        initializePlayer()
    }

    override fun onStop() {
        super.onStop()
        exoPlayer?.let {
            savedPositionMs = it.currentPosition
        }
        releasePlayer()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_POSITION, exoPlayer?.currentPosition ?: savedPositionMs)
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
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@VodPlayerActivity,
                    "Error al reproducir el video: ${error.errorCodeName}",
                    Toast.LENGTH_LONG
                ).show()
            }
        })

        val mediaItem = MediaItem.fromUri(Uri.fromFile(File(filePath)))
        player.setMediaItem(mediaItem)
        player.seekTo(savedPositionMs)
        player.prepare()
        player.playWhenReady = true

        binding.vodPlayerView.player = player
        exoPlayer = player
    }

    private fun releasePlayer() {
        exoPlayer?.let {
            binding.vodPlayerView.player = null
            it.release()
        }
        exoPlayer = null
    }

    @OptIn(UnstableApi::class)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val player = exoPlayer
        if (event.action == KeyEvent.ACTION_DOWN && player != null) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_SPACE -> {
                    if (player.isPlaying) player.pause() else player.play()
                    binding.vodPlayerView.showController()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    player.play()
                    binding.vodPlayerView.showController()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player.pause()
                    binding.vodPlayerView.showController()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekBy(player, +SEEK_STEP_MS)
                    binding.vodPlayerView.showController()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekBy(player, -SEEK_STEP_MS)
                    binding.vodPlayerView.showController()
                    return true
                }

                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!binding.vodPlayerView.isControllerFullyVisible) {
                        seekBy(player, +SEEK_STEP_MS)
                        binding.vodPlayerView.showController()
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!binding.vodPlayerView.isControllerFullyVisible) {
                        seekBy(player, -SEEK_STEP_MS)
                        binding.vodPlayerView.showController()
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!binding.vodPlayerView.isControllerFullyVisible) {
                        if (player.isPlaying) player.pause() else player.play()
                        binding.vodPlayerView.showController()
                        return true
                    }
                }

                KeyEvent.KEYCODE_BACK -> {
                    if (binding.vodPlayerView.isControllerFullyVisible) {
                        binding.vodPlayerView.hideController()
                        return true
                    }
                    finish()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun seekBy(player: ExoPlayer, deltaMs: Long) {
        val duration = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration)
        player.seekTo(target)
    }

    companion object {
        const val EXTRA_FILE_PATH = "extra_file_path"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_CATEGORY = "extra_category"
        private const val STATE_POSITION = "state_position"
        private const val SEEK_STEP_MS = 10_000L
    }
}
