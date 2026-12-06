package com.localstream.tv.data

enum class AssignmentMode(val key: String) {
    AUTO("auto"),
    MANUAL("manual");

    companion object {
        fun fromKey(key: String?): AssignmentMode {
            return entries.firstOrNull { it.key == key } ?: AUTO
        }
    }
}

enum class StorageSource(val label: String) {
    INTERNAL("Interno"),
    USB("USB")
}

data class VideoItem(
    val id: String,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val categoryName: String,
    val source: StorageSource
)

data class VideoCategory(
    val name: String,
    val videos: List<VideoItem>
) {
    val totalDurationMs: Long
        get() = videos.sumOf { it.durationMs }
}

data class LiveChannel(
    val number: Int,
    val categoryName: String,
    val videos: List<VideoItem>,
    val totalDurationMs: Long
)

data class LivePlaybackPoint(
    val videoIndex: Int,
    val video: VideoItem,
    val positionMs: Long
)

data class ScanResult(
    val categories: List<VideoCategory> = emptyList(),
    val internalRootPath: String = StorageScanner.DEFAULT_INTERNAL_PATH,
    val connectedUsbPaths: List<String> = emptyList(),
    val totalVideos: Int = 0,
    val scanTimestampMs: Long = 0L
)
