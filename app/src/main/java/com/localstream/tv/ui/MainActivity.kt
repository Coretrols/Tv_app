package com.localstream.tv.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.R
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.data.ScanResult
import com.localstream.tv.data.VideoCategory
import com.localstream.tv.data.VideoItem
import com.localstream.tv.databinding.ActivityMainBinding
import com.localstream.tv.player.LiveScheduleEngine
import com.localstream.tv.util.PermissionHelper
import com.localstream.tv.util.TimeFormatter
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class Section { HOME, VIDEOS, FOLDERS }

    private lateinit var binding: ActivityMainBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private var activeSection: Section = Section.HOME
    private var selectedVodCategory: String = CategoryChipAdapter.ALL_LABEL
    private var latestScan: ScanResult = ScanResult()
    private var builtLiveChannels: List<LiveChannel> = emptyList()

    private lateinit var liveCardAdapter: LiveChannelCardAdapter
    private lateinit var homeCategoryAdapter: CategoryRowAdapter
    private lateinit var chipAdapter: CategoryChipAdapter
    private lateinit var vodGridAdapter: VideoGridAdapter
    private lateinit var folderGridAdapter: FolderGridAdapter

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val livePreviewTicker = object : Runnable {
        override fun run() {
            if (activeSection == Section.HOME && builtLiveChannels.isNotEmpty()) {
                updateHeroBanner(builtLiveChannels)
                liveCardAdapter.submitChannels(builtLiveChannels)
            }
            refreshHandler.postDelayed(this, 30_000L)
        }
    }

    private val setupLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (!app.prefs.isSetupComplete) {
            finish()
        } else {
            refreshDashboard(app.mediaLibrary.scanResult.value)
            app.mediaLibrary.triggerScan()
        }
    }

    private val pinLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            app.isPinUnlockedInSession = true
            binding.rootContainer.visibility = View.VISIBLE
            binding.navHome.post { binding.navHome.requestFocus() }
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerViews()
        setupSidebarAndActions()
        observeLibrary()

        if (!app.prefs.isSetupComplete) {
            val intent = Intent(this, SetupWizardActivity::class.java).apply {
                putExtra(SetupWizardActivity.EXTRA_FIRST_RUN, true)
            }
            setupLauncher.launch(intent)
            return
        }

        if (app.prefs.pinEnabled && !app.isPinUnlockedInSession) {
            binding.rootContainer.visibility = View.INVISIBLE
            val pinIntent = Intent(this, PinGateActivity::class.java).apply {
                putExtra(PinGateActivity.EXTRA_MODE, PinGateActivity.MODE_UNLOCK)
            }
            pinLauncher.launch(pinIntent)
        } else {
            switchSection(Section.HOME)
            binding.btnHeroWatchLive.post { binding.btnHeroWatchLive.requestFocus() }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        refreshDashboard(app.mediaLibrary.scanResult.value)
        if (PermissionHelper.hasFullStorageAccess(this) &&
            app.mediaLibrary.scanResult.value.scanTimestampMs == 0L
        ) {
            app.mediaLibrary.triggerScan()
        }
        refreshHandler.removeCallbacks(livePreviewTicker)
        refreshHandler.postDelayed(livePreviewTicker, 30_000L)
    }

    override fun onPause() {
        super.onPause()
        refreshHandler.removeCallbacks(livePreviewTicker)
    }

    private fun setupRecyclerViews() {
        // Home: Live Channels Horizontal Row
        liveCardAdapter = LiveChannelCardAdapter { channel ->
            openLiveTv(channel.number)
        }
        binding.rvHomeLiveChannels.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvHomeLiveChannels.adapter = liveCardAdapter

        // Home: VOD Category Horizontal Shelves
        homeCategoryAdapter = CategoryRowAdapter { video ->
            openVodPlayer(video)
        }
        binding.rvHomeCategories.layoutManager = LinearLayoutManager(this)
        binding.rvHomeCategories.adapter = homeCategoryAdapter

        // Videos Pane: Top Category Filter Chips + 4-Column Grid
        chipAdapter = CategoryChipAdapter { categoryLabel ->
            selectedVodCategory = categoryLabel
            updateVodGrid()
        }
        binding.rvCategoryChips.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvCategoryChips.adapter = chipAdapter

        vodGridAdapter = VideoGridAdapter { video ->
            openVodPlayer(video)
        }
        binding.rvVodGrid.layoutManager = GridLayoutManager(this, 4)
        binding.rvVodGrid.adapter = vodGridAdapter

        // Folders Pane: 3-Column Folder Grid
        folderGridAdapter = FolderGridAdapter { category ->
            selectedVodCategory = category.name
            chipAdapter.setSelected(category.name)
            switchSection(Section.VIDEOS)
            updateVodGrid()
            binding.rvVodGrid.post { binding.rvVodGrid.requestFocus() }
        }
        binding.rvFoldersGrid.layoutManager = GridLayoutManager(this, 3)
        binding.rvFoldersGrid.adapter = folderGridAdapter
    }

    private fun setupSidebarAndActions() {
        // Focus previews pane seamlessly (MagisTV behavior) without stealing sidebar focus
        binding.navHome.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) switchSection(Section.HOME)
        }
        binding.navVideos.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) switchSection(Section.VIDEOS)
        }
        binding.navFolders.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) switchSection(Section.FOLDERS)
        }

        // Clicks enter the content pane or launch dedicated fullscreen activities
        binding.navHome.setOnClickListener {
            switchSection(Section.HOME)
            binding.btnHeroWatchLive.requestFocus()
        }

        binding.navLiveTv.setOnClickListener {
            openLiveTv(app.prefs.lastWatchedChannel)
        }

        binding.navVideos.setOnClickListener {
            switchSection(Section.VIDEOS)
            binding.rvCategoryChips.requestFocus()
        }

        binding.navFolders.setOnClickListener {
            switchSection(Section.FOLDERS)
            binding.rvFoldersGrid.requestFocus()
        }

        binding.navRescan.setOnClickListener {
            app.mediaLibrary.triggerScan(eventMessage = "Escaneando carpetas y memorias USB…")
        }

        binding.navSettings.setOnClickListener {
            val intent = Intent(this, SetupWizardActivity::class.java).apply {
                putExtra(SetupWizardActivity.EXTRA_FIRST_RUN, false)
            }
            setupLauncher.launch(intent)
        }

        binding.btnHeroWatchLive.setOnClickListener {
            openLiveTv(app.prefs.lastWatchedChannel)
        }

        binding.btnHeroBrowseVod.setOnClickListener {
            switchSection(Section.VIDEOS)
            binding.rvCategoryChips.post { binding.rvCategoryChips.requestFocus() }
        }

        binding.btnGrantPermission.setOnClickListener {
            PermissionHelper.requestStoragePermissions(this)
        }
    }

    private fun switchSection(section: Section) {
        activeSection = section

        binding.navHome.isSelected = (section == Section.HOME)
        binding.navVideos.isSelected = (section == Section.VIDEOS)
        binding.navFolders.isSelected = (section == Section.FOLDERS)

        binding.paneHome.visibility = if (section == Section.HOME) View.VISIBLE else View.GONE
        binding.paneVideos.visibility = if (section == Section.VIDEOS) View.VISIBLE else View.GONE
        binding.paneFolders.visibility = if (section == Section.FOLDERS) View.VISIBLE else View.GONE

        binding.txtSectionTitle.text = when (section) {
            Section.HOME -> "Inicio"
            Section.VIDEOS -> "Videos — Catálogo"
            Section.FOLDERS -> "Carpetas y Almacenamiento"
        }
    }

    private fun observeLibrary() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.mediaLibrary.scanResult.collect { result ->
                        refreshDashboard(result)
                    }
                }
                launch {
                    app.mediaLibrary.isScanning.collect { scanning ->
                        binding.progressScan.visibility = if (scanning) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    app.mediaLibrary.statusEvents.collect { msg ->
                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun refreshDashboard(result: ScanResult) {
        latestScan = result
        val channelCount = app.prefs.channelCount
        val categoryCount = result.categories.size
        val videoCount = result.totalVideos
        val usbCount = result.connectedUsbPaths.size

        binding.txtSidebarLiveCount.text = channelCount.toString()
        binding.badgeUsb.visibility = if (usbCount > 0) View.VISIBLE else View.GONE

        val usbLabel = if (usbCount > 0) " • $usbCount USB" else ""
        val pinLabel = if (app.prefs.pinEnabled) " • PIN" else ""
        binding.txtStatusSummary.text =
            "$channelCount canales • $categoryCount carpetas • $videoCount videos$usbLabel$pinLabel"

        // Build live channels for Home live row & hero preview
        builtLiveChannels = LiveScheduleEngine.buildChannels(
            channelCount = channelCount,
            mode = app.prefs.assignmentMode,
            manualMap = app.prefs.getManualChannelMap(),
            categories = result.categories
        )

        updateHeroBanner(builtLiveChannels)

        val hasContent = builtLiveChannels.isNotEmpty()
        binding.homeLiveSection.visibility = if (hasContent) View.VISIBLE else View.GONE
        binding.rvHomeCategories.visibility = if (result.categories.isNotEmpty()) View.VISIBLE else View.GONE
        binding.homeEmptyHint.visibility = if (hasContent) View.GONE else View.VISIBLE

        binding.txtHomeLiveHint.text =
            "$channelCount canales • Modo ${if (app.prefs.assignmentMode.key == "manual") "Manual" else "Automático"}"

        liveCardAdapter.submitChannels(builtLiveChannels)
        homeCategoryAdapter.submitCategories(result.categories)

        // Update Videos pane chips & grid
        val categoryNames = result.categories.map { it.name }
        if (selectedVodCategory != CategoryChipAdapter.ALL_LABEL && selectedVodCategory !in categoryNames) {
            selectedVodCategory = CategoryChipAdapter.ALL_LABEL
        }
        chipAdapter.submitChips(categoryNames, selectedVodCategory)
        updateVodGrid()

        // Update Folders pane
        updateFoldersPane(result)
    }

    private fun updateHeroBanner(channels: List<LiveChannel>) {
        val lastNum = app.prefs.lastWatchedChannel
        val featuredChannel = channels.firstOrNull { it.number == lastNum } ?: channels.firstOrNull()

        if (featuredChannel == null) {
            binding.txtHeroLiveBadge.text = "● LOCALSTREAMTV"
            binding.txtHeroCategory.text = "${app.prefs.channelCount} canales configurados"
            binding.txtHeroTitle.text = "Tu TV en Vivo y Catálogo Local"
            binding.txtHeroSubtitle.text =
                "Copia carpetas de videos en /storage/emulated/0/LocalStreamTV/ o conecta un USB"
            binding.imgHeroBackdrop.setImageResource(R.drawable.bg_screen_gradient)
            return
        }

        val nowPoint = LiveScheduleEngine.resolvePlaybackPoint(featuredChannel, SystemClock.elapsedRealtime())
        val video = nowPoint?.video ?: featuredChannel.videos.firstOrNull()

        binding.txtHeroLiveBadge.text =
            String.format(Locale.US, "● EN VIVO • CH %02d", featuredChannel.number)
        binding.txtHeroCategory.text = featuredChannel.categoryName
        binding.txtHeroTitle.text = video?.title ?: featuredChannel.categoryName

        val posStr = TimeFormatter.formatDuration(nowPoint?.positionMs ?: 0L)
        val durStr = TimeFormatter.formatDuration(video?.durationMs ?: 0L)
        binding.txtHeroSubtitle.text =
            "En emisión ahora ($posStr / $durStr) • ${channels.size} canales disponibles"

        if (video != null) {
            val frameUs = ((nowPoint?.positionMs ?: 1000L) * 1000L).coerceAtLeast(500_000L)
            Glide.with(binding.imgHeroBackdrop)
                .load(File(video.filePath))
                .apply(
                    RequestOptions()
                        .frame(frameUs)
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .placeholder(R.drawable.bg_screen_gradient)
                        .error(R.drawable.bg_screen_gradient)
                )
                .into(binding.imgHeroBackdrop)
        }
    }

    private fun updateVodGrid() {
        val categories = latestScan.categories
        val filtered: List<VideoItem> = if (selectedVodCategory == CategoryChipAdapter.ALL_LABEL) {
            categories.flatMap { it.videos }
        } else {
            categories.firstOrNull { it.name == selectedVodCategory }?.videos.orEmpty()
        }

        vodGridAdapter.submitVideos(filtered)
        val isEmpty = filtered.isEmpty()
        binding.rvVodGrid.visibility = if (isEmpty) View.GONE else View.VISIBLE
        binding.txtVideosEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    private fun updateFoldersPane(result: ScanResult) {
        val usbSummary = if (result.connectedUsbPaths.isNotEmpty()) {
            "  |  USB: ${result.connectedUsbPaths.joinToString(", ")}"
        } else {
            "  |  USB: No detectado"
        }
        binding.txtFoldersSourceInfo.text = "Interno: ${result.internalRootPath}$usbSummary"

        val categories: List<VideoCategory> = result.categories
        folderGridAdapter.submitCategories(categories)
        val isEmpty = categories.isEmpty()
        binding.rvFoldersGrid.visibility = if (isEmpty) View.GONE else View.VISIBLE
        binding.txtFoldersEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    private fun openLiveTv(channelNumber: Int) {
        val intent = Intent(this, LiveTvActivity::class.java).apply {
            putExtra(LiveTvActivity.EXTRA_CHANNEL_NUMBER, channelNumber)
        }
        startActivity(intent)
    }

    private fun openVodPlayer(video: VideoItem) {
        val intent = Intent(this, VodPlayerActivity::class.java).apply {
            putExtra(VodPlayerActivity.EXTRA_FILE_PATH, video.filePath)
            putExtra(VodPlayerActivity.EXTRA_TITLE, video.title)
            putExtra(VodPlayerActivity.EXTRA_CATEGORY, video.categoryName)
        }
        startActivity(intent)
    }

    private fun updatePermissionBanner() {
        val hasAccess = PermissionHelper.hasFullStorageAccess(this)
        binding.permissionBanner.visibility = if (hasAccess) View.GONE else View.VISIBLE
    }
}
