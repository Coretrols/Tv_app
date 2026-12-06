package com.localstream.tv.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class StorageScanner {

    private val durationCache = ConcurrentHashMap<String, Long>()

    fun ensureInternalFolderAndNomedia(): File {
        val internalDir = resolveInternalRootDir()
        try {
            if (!internalDir.exists()) {
                internalDir.mkdirs()
            }
            if (internalDir.exists() && internalDir.isDirectory) {
                val nomedia = File(internalDir, ".nomedia")
                if (!nomedia.exists()) {
                    nomedia.createNewFile()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to create LocalStreamTV folder or .nomedia: ${e.message}")
        }
        return internalDir
    }

    fun scanAll(context: Context): ScanResult {
        val internalRoot = ensureInternalFolderAndNomedia()
        val categoryBuckets = LinkedHashMap<String, MutableList<VideoItem>>()
        val seenCanonicalPaths = HashSet<String>()

        // 1. Scan internal storage: /storage/emulated/0/LocalStreamTV/
        if (internalRoot.exists() && internalRoot.isDirectory && internalRoot.canRead()) {
            scanRootDirectory(
                rootDir = internalRoot,
                source = StorageSource.INTERNAL,
                buckets = categoryBuckets,
                seenPaths = seenCanonicalPaths
            )
        }

        // 2. Scan mounted USB drives discovered via StorageManager (and Allwinner mount fallback)
        val usbRoots = detectMountedUsbRoots(context)
        val scannedUsbPaths = mutableListOf<String>()
        for (usbMount in usbRoots) {
            val dedicatedFolder = File(usbMount, FOLDER_NAME)
            val targetDir = if (dedicatedFolder.exists() && dedicatedFolder.isDirectory && dedicatedFolder.canRead()) {
                dedicatedFolder
            } else {
                usbMount
            }
            if (targetDir.exists() && targetDir.isDirectory && targetDir.canRead()) {
                scannedUsbPaths.add(targetDir.absolutePath)
                scanRootDirectory(
                    rootDir = targetDir,
                    source = StorageSource.USB,
                    buckets = categoryBuckets,
                    seenPaths = seenCanonicalPaths
                )
            }
        }

        val sortedCategories = categoryBuckets
            .filterValues { it.isNotEmpty() }
            .map { (name, items) ->
                val sortedVideos = items.sortedBy { it.title.lowercase(Locale.getDefault()) }
                VideoCategory(name = name, videos = sortedVideos)
            }
            .sortedWith(
                compareBy<VideoCategory> { it.name == GENERAL_CATEGORY }
                    .thenBy { it.name.lowercase(Locale.getDefault()) }
            )

        val totalCount = sortedCategories.sumOf { it.videos.size }

        return ScanResult(
            categories = sortedCategories,
            internalRootPath = internalRoot.absolutePath,
            connectedUsbPaths = scannedUsbPaths,
            totalVideos = totalCount,
            scanTimestampMs = System.currentTimeMillis()
        )
    }

    private fun scanRootDirectory(
        rootDir: File,
        source: StorageSource,
        buckets: MutableMap<String, MutableList<VideoItem>>,
        seenPaths: MutableSet<String>
    ) {
        val entries = rootDir.listFiles() ?: return
        for (entry in entries) {
            val name = entry.name
            if (name.startsWith(".")) continue
            if (entry.isDirectory) {
                if (name in IGNORED_SYSTEM_DIRS) continue
                val categoryName = name
                val foundVideos = mutableListOf<VideoItem>()
                collectVideosRecursively(
                    dir = entry,
                    categoryName = categoryName,
                    source = source,
                    out = foundVideos,
                    seenPaths = seenPaths
                )
                if (foundVideos.isNotEmpty()) {
                    buckets.getOrPut(categoryName) { mutableListOf() }.addAll(foundVideos)
                }
            } else if (entry.isFile && isSupportedVideo(entry)) {
                buildVideoItem(entry, GENERAL_CATEGORY, source, seenPaths)?.let { item ->
                    buckets.getOrPut(GENERAL_CATEGORY) { mutableListOf() }.add(item)
                }
            }
        }
    }

    private fun collectVideosRecursively(
        dir: File,
        categoryName: String,
        source: StorageSource,
        out: MutableList<VideoItem>,
        seenPaths: MutableSet<String>
    ) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                if (child.name in IGNORED_SYSTEM_DIRS) continue
                collectVideosRecursively(child, categoryName, source, out, seenPaths)
            } else if (child.isFile && isSupportedVideo(child)) {
                buildVideoItem(child, categoryName, source, seenPaths)?.let { out.add(it) }
            }
        }
    }

    private fun buildVideoItem(
        file: File,
        categoryName: String,
        source: StorageSource,
        seenPaths: MutableSet<String>
    ): VideoItem? {
        if (!file.canRead() || file.length() <= 0L) return null
        val canonical = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absolutePath
        }
        if (!seenPaths.add(canonical)) return null

        val durationMs = extractDurationMs(file, canonical)
        if (durationMs <= 0L) return null

        val cleanTitle = file.nameWithoutExtension
            .replace('_', ' ')
            .replace('.', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { file.name }

        return VideoItem(
            id = canonical,
            title = cleanTitle,
            filePath = file.absolutePath,
            durationMs = durationMs,
            categoryName = categoryName,
            source = source
        )
    }

    private fun extractDurationMs(file: File, canonicalPath: String): Long {
        val cacheKey = "$canonicalPath|${file.length()}|${file.lastModified()}"
        durationCache[cacheKey]?.let { return it }

        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val rawDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationMs = rawDuration?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "MediaMetadataRetriever failed for ${file.name}: ${e.message}")
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        // Fallback duration if an exotic container (e.g. legacy .avi on Allwinner) omits duration metadata
        if (durationMs <= 0L && file.length() > MIN_FALLBACK_FILE_BYTES) {
            durationMs = FALLBACK_DURATION_MS
        }

        if (durationMs > 0L) {
            durationCache[cacheKey] = durationMs
        }
        return durationMs
    }

    fun detectMountedUsbRoots(context: Context): List<File> {
        val roots = LinkedHashMap<String, File>()

        try {
            val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val volumes: List<StorageVolume> = storageManager?.storageVolumes.orEmpty()
            for (volume in volumes) {
                if (!volume.isRemovable) continue
                if (volume.state != Environment.MEDIA_MOUNTED) continue
                val dir = resolveVolumeDirectory(volume) ?: continue
                if (dir.exists() && dir.isDirectory && dir.canRead()) {
                    val key = try {
                        dir.canonicalPath
                    } catch (_: Exception) {
                        dir.absolutePath
                    }
                    roots[key] = dir
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "StorageManager volume lookup failed: ${e.message}")
        }

        // Extra fallback for Allwinner Android 12 TV boxes that mount external USB under /storage/<UUID>
        try {
            val storageRoot = File("/storage")
            storageRoot.listFiles()?.forEach { dir ->
                val name = dir.name
                if (
                    dir.isDirectory &&
                    name != "emulated" &&
                    name != "self" &&
                    name != "enc_emulated" &&
                    !name.startsWith(".") &&
                    dir.canRead()
                ) {
                    val key = try {
                        dir.canonicalPath
                    } catch (_: Exception) {
                        dir.absolutePath
                    }
                    roots.putIfAbsent(key, dir)
                }
            }
        } catch (_: Exception) {
        }

        return roots.values.toList()
    }

    private fun resolveVolumeDirectory(volume: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            volume.directory?.let { return it }
        }
        // Reflection fallback for older APIs or custom Allwinner frameworks
        return try {
            val getPathFile = volume.javaClass.getMethod("getPathFile")
            getPathFile.invoke(volume) as? File
        } catch (_: Exception) {
            try {
                val getPath = volume.javaClass.getMethod("getPath")
                val path = getPath.invoke(volume) as? String
                path?.let { File(it) }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun resolveInternalRootDir(): File {
        val explicit = File(DEFAULT_INTERNAL_PATH)
        if (explicit.parentFile?.exists() == true) {
            return explicit
        }
        return File(Environment.getExternalStorageDirectory(), FOLDER_NAME)
    }

    private fun isSupportedVideo(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.US)
        return ext in SUPPORTED_EXTENSIONS
    }

    companion object {
        private const val TAG = "StorageScanner"
        const val FOLDER_NAME = "LocalStreamTV"
        const val DEFAULT_INTERNAL_PATH = "/storage/emulated/0/LocalStreamTV"
        const val GENERAL_CATEGORY = "General"

        private const val MIN_FALLBACK_FILE_BYTES = 16_384L
        private const val FALLBACK_DURATION_MS = 60_000L

        val SUPPORTED_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm")

        private val IGNORED_SYSTEM_DIRS = setOf(
            "Android",
            "LOST.DIR",
            "System Volume Information",
            "\$RECYCLE.BIN",
            "Alarms",
            "Notifications",
            "Ringtones"
        )
    }
}
