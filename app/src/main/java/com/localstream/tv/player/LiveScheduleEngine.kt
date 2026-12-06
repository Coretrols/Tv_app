package com.localstream.tv.player

import android.os.SystemClock
import com.localstream.tv.data.AssignmentMode
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.data.LivePlaybackPoint
import com.localstream.tv.data.VideoCategory
import kotlin.random.Random

object LiveScheduleEngine {

    private const val SEED_BASE = 0x517CC1B727220A95L
    private const val SEED_MULTIPLIER = 7919L

    /**
     * Builds exactly [channelCount] simulated linear TV channels from the discovered categories.
     *
     * - In MANUAL mode, each channel uses its user-assigned category when available (falling back
     *   to automatic assignment if unassigned or unplugged).
     * - When categories >= channels, each channel receives a distinct category.
     * - When categories < channels, categories are distributed across all N channels and shuffled
     *   using a deterministic per-channel seed so each channel carries distinct programming while
     *   remaining 100% consistent across channel switches.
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
     * Computes the exact video index and millisecond offset for a live channel at [elapsedRealtimeMs]
     * using `posicionActual = tiempoTranscurrido % T_total`.
     *
     * Because this calculation is purely deterministic from the monotonic clock, inactive channels
     * consume zero CPU/memory in the background while advancing in real time.
     */
    fun resolvePlaybackPoint(
        channel: LiveChannel,
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): LivePlaybackPoint? {
        val totalDuration = channel.totalDurationMs
        if (totalDuration <= 0L || channel.videos.isEmpty()) return null

        var remaining = ((elapsedRealtimeMs % totalDuration) + totalDuration) % totalDuration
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
}
