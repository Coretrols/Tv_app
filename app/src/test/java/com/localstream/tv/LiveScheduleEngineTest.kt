package com.localstream.tv

import com.localstream.tv.data.AssignmentMode
import com.localstream.tv.data.StorageSource
import com.localstream.tv.data.VideoCategory
import com.localstream.tv.data.VideoItem
import com.localstream.tv.player.LiveScheduleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LiveScheduleEngineTest {

    private fun makeVideo(name: String, durationMs: Long, cat: String = "Peliculas") = VideoItem(
        id = "/test/$cat/$name.mp4",
        title = name,
        filePath = "/test/$cat/$name.mp4",
        durationMs = durationMs,
        categoryName = cat,
        source = StorageSource.INTERNAL
    )

    @Test
    fun resolvePlaybackPoint_advancesExactlyTenMinutesAndWraps() {
        val cat = VideoCategory(
            name = "Peliculas",
            videos = listOf(
                makeVideo("V1", 5 * 60_000L),  // 5 min
                makeVideo("V2", 8 * 60_000L),  // 8 min
                makeVideo("V3", 7 * 60_000L)   // 7 min -> total 20 min
            )
        )
        val channels = LiveScheduleEngine.buildChannels(
            channelCount = 1,
            mode = AssignmentMode.AUTO,
            manualMap = emptyMap(),
            categories = listOf(cat)
        )
        assertEquals(1, channels.size)
        val ch = channels[0]
        assertEquals(20 * 60_000L, ch.totalDurationMs)

        // At t = 2 min -> V1 at 2 min
        val p1 = LiveScheduleEngine.resolvePlaybackPoint(ch, 2 * 60_000L)
        assertNotNull(p1)
        assertEquals(0, p1!!.videoIndex)
        assertEquals(2 * 60_000L, p1.positionMs)

        // 10 minutes later (t = 12 min) -> V1(5m) finished, V2 is at 7 min
        val p2 = LiveScheduleEngine.resolvePlaybackPoint(ch, 12 * 60_000L)
        assertNotNull(p2)
        assertEquals(1, p2!!.videoIndex)
        assertEquals(7 * 60_000L, p2.positionMs)

        // Another 10 minutes later (t = 22 min) -> wraps modulo 20m -> V1 at 2 min
        val p3 = LiveScheduleEngine.resolvePlaybackPoint(ch, 22 * 60_000L)
        assertNotNull(p3)
        assertEquals(0, p3!!.videoIndex)
        assertEquals(2 * 60_000L, p3.positionMs)
    }

    @Test
    fun buildChannels_distributesWhenFewerFoldersThanChannels() {
        val catA = VideoCategory(
            name = "Accion",
            videos = (1..6).map { makeVideo("A$it", 60_000L, "Accion") }
        )
        val catB = VideoCategory(
            name = "Comedia",
            videos = (1..6).map { makeVideo("B$it", 60_000L, "Comedia") }
        )

        val channels = LiveScheduleEngine.buildChannels(
            channelCount = 5,
            mode = AssignmentMode.AUTO,
            manualMap = emptyMap(),
            categories = listOf(catA, catB)
        )
        assertEquals(5, channels.size)
        // Deterministic across repeated calls
        val channelsSecondRun = LiveScheduleEngine.buildChannels(
            channelCount = 5,
            mode = AssignmentMode.AUTO,
            manualMap = emptyMap(),
            categories = listOf(catA, catB)
        )
        assertEquals(channels.map { it.videos }, channelsSecondRun.map { it.videos })
    }
}
