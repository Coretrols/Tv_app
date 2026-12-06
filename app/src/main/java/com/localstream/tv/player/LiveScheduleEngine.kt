package com.localstream.tv.player

import android.os.SystemClock
import com.localstream.tv.data.AssignmentMode
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.data.LivePlaybackPoint
import com.localstream.tv.data.VideoCategory
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

object LiveScheduleEngine {

    private const val SEED_BASE = 0x517CC1B727220A95L
    private const val SEED_MULTIPLIER = 7919L
    private const val EDGE_MARGIN_MS = 3_000L

    private data class ChannelClockState(
        val basePlaylistPosMs: Long,
        val anchorRealtimeMs: Long,
        val playlistSignature: String
    )

    private val secureRandom = SecureRandom()
    private val channelClocks = ConcurrentHashMap<Int, ChannelClockState>()

    /**
     * Builds exactly [channelCount] simulated linear TV channels from the discovered categories.
     */
    fun buildChannels(
        channelCount: Int,
        mode: AssignmentMode,
        manualMap: Map<Int, String>,
        categories: List<VideoCategory>
    ): List<LiveChannel> {
        val validCategories = categories.filter { it.videos.isNotEmpty() && it.totalDurationMs > 0L }
        if (validCategories.isEmpty() || channelCount <= 0) {
            return emptyList()
        }

        val byName = validCategories.associateBy { it.name }
        val categoryUsageCount = mutableMapOf<String, Int>()
        val channels = mutableListOf<LiveChannel>()

        val fewerFoldersThanChannels = validCategories.size < channelCount

        for (channelNum in 1..channelCount) {
            val chosenCategory: VideoCategory = if (mode == AssignmentMode.MANUAL) {
                val mappedName = manualMap[channelNum]
                if (!mappedName.isNullOrBlank() && byName.containsKey(mappedName)) {
                    byName.getValue(mappedName)
                } else {
                    validCategories[(channelNum - 1) % validCategories.size]
                }
            } else {
                validCategories[(channelNum - 1) % validCategories.size]
            }

            val usage = categoryUsageCount.getOrDefault(chosenCategory.name, 0)
            categoryUsageCount[chosenCategory.name] = usage + 1

            val shouldShuffle = fewerFoldersThanChannels || usage > 0
            val playlist = if (shouldShuffle && chosenCategory.videos.size > 1) {
                chosenCategory.videos.shuffled(Random(SEED_BASE xor (channelNum * SEED_MULTIPLIER)))
            } else {
                chosenCategory.videos
            }

            val totalDurationMs = playlist.sumOf { it.durationMs }
            channels.add(
                LiveChannel(
                    number = channelNum,
                    categoryName = chosenCategory.name,
                    videos = playlist,
                    totalDurationMs = totalDurationMs
                )
            )
        }

        return channels
    }

    /**
     * Resolves the exact current live video and millisecond offset for [channel] at [elapsedRealtimeMs].
     *
     * - The first time a channel is initialized, it picks a genuinely random starting instant inside
     *   its total playlist duration (`0 .. T_total`), independent from other channels.
     * - On every subsequent call or channel switch, it computes:
     *   `posicionActual = (basePlaylistPosMs + (now - anchorRealtimeMs)) % T_total`
     *   guaranteeing that time spent on other channels is added with exact millisecond precision.
     */
    fun resolvePlaybackPoint(
        channel: LiveChannel,
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): LivePlaybackPoint? {
        val totalDuration = channel.totalDurationMs
        if (totalDuration <= 0L || channel.videos.isEmpty()) return null

        val state = getOrCreateClockState(channel, elapsedRealtimeMs)
        val elapsedSinceAnchor = (elapsedRealtimeMs - state.anchorRealtimeMs).coerceAtLeast(0L)
        val currentPlaylistPos = floorMod(state.basePlaylistPosMs + elapsedSinceAnchor, totalDuration)

        return mapPlaylistPositionToPoint(channel, currentPlaylistPos)
    }

    /**
     * Synchronizes a channel's live clock anchor to its exact observed ExoPlayer playback point
     * right as the user leaves the channel (or exits Live TV). When the user returns later after
     * duration `Δt`, playback resumes at `observedPoint + Δt` (wrapping seamlessly across videos).
     */
    fun syncChannelPosition(
        channel: LiveChannel,
        currentVideoIndex: Int,
        currentVideoPositionMs: Long,
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ) {
        val totalDuration = channel.totalDurationMs
        if (totalDuration <= 0L || channel.videos.isEmpty()) return
        if (currentVideoIndex !in channel.videos.indices) return

        var playlistPos = 0L
        for (i in 0 until currentVideoIndex) {
            playlistPos += channel.videos[i].durationMs
        }
        val clampedVideoPos = currentVideoPositionMs.coerceIn(0L, channel.videos[currentVideoIndex].durationMs)
        playlistPos = floorMod(playlistPos + clampedVideoPos, totalDuration)

        channelClocks[channel.number] = ChannelClockState(
            basePlaylistPosMs = playlistPos,
            anchorRealtimeMs = elapsedRealtimeMs,
            playlistSignature = buildPlaylistSignature(channel)
        )
    }

    /**
     * Clears in-memory channel clocks (used by unit tests).
     */
    fun resetClocks() {
        channelClocks.clear()
    }

    private fun getOrCreateClockState(
        channel: LiveChannel,
        elapsedRealtimeMs: Long
    ): ChannelClockState {
        val signature = buildPlaylistSignature(channel)
        val existing = channelClocks[channel.number]
        if (existing != null && existing.playlistSignature == signature) {
            return existing
        }

        val randomStartMs = pickRandomStartOffsetMs(channel.totalDurationMs)
        val created = ChannelClockState(
            basePlaylistPosMs = randomStartMs,
            anchorRealtimeMs = elapsedRealtimeMs,
            playlistSignature = signature
        )
        val previous = channelClocks.putIfAbsent(channel.number, created)
        return if (previous != null && previous.playlistSignature == signature) {
            previous
        } else {
            channelClocks[channel.number] = created
            created
        }
    }

    private fun pickRandomStartOffsetMs(totalDurationMs: Long): Long {
        if (totalDurationMs <= 1L) return 0L
        // Avoid landing right at 00:00..00:03 or the final 3s when possible so random live entry is unmistakable
        return if (totalDurationMs > EDGE_MARGIN_MS * 3L) {
            val span = totalDurationMs - (EDGE_MARGIN_MS * 2L)
            EDGE_MARGIN_MS + nextRandomLong(span)
        } else {
            nextRandomLong(totalDurationMs)
        }
    }

    private fun nextRandomLong(bound: Long): Long {
        if (bound <= 1L) return 0L
        val raw = secureRandom.nextLong() and Long.MAX_VALUE
        return raw % bound
    }

    private fun mapPlaylistPositionToPoint(
        channel: LiveChannel,
        playlistPosMs: Long
    ): LivePlaybackPoint {
        var remaining = playlistPosMs
        for ((index, video) in channel.videos.withIndex()) {
            if (remaining < video.durationMs) {
                return LivePlaybackPoint(
                    videoIndex = index,
                    video = video,
                    positionMs = remaining
                )
            }
            remaining -= video.durationMs
        }
        return LivePlaybackPoint(
            videoIndex = 0,
            video = channel.videos.first(),
            positionMs = 0L
        )
    }

    private fun buildPlaylistSignature(channel: LiveChannel): String {
        val sb = StringBuilder()
        sb.append(channel.number).append(':')
        for (v in channel.videos) {
            sb.append(v.id).append('#').append(v.durationMs).append(';')
        }
        return sb.toString()
    }

    private fun floorMod(value: Long, modulus: Long): Long {
        return ((value % modulus) + modulus) % modulus
    }
}
