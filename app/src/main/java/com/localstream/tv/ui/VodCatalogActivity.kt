package com.localstream.tv.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.localstream.tv.LocalStreamApp
import com.localstream.tv.data.VideoItem
import com.localstream.tv.databinding.ActivityVodCatalogBinding
import kotlinx.coroutines.launch

class VodCatalogActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVodCatalogBinding
    private val app: LocalStreamApp
        get() = application as LocalStreamApp

    private lateinit var categoryAdapter: CategoryRowAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVodCatalogBinding.inflate(layoutInflater)
        setContentView(binding.root)

        categoryAdapter = CategoryRowAdapter { video -> openVideoPlayer(video) }
        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        binding.btnVodBack.setOnClickListener { finish() }
        binding.btnVodRescan.setOnClickListener {
            app.mediaLibrary.triggerScan(eventMessage = "Catálogo actualizado")
        }

        observeLibrary()
    }

    private fun observeLibrary() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    app.mediaLibrary.scanResult.collect { result ->
                        val categories = result.categories
                        categoryAdapter.submitCategories(categories)
                        binding.txtVodHeaderStats.text =
                            "${categories.size} categorías • ${result.totalVideos} videos"

                        val isEmpty = categories.isEmpty()
                        binding.vodEmptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
                        binding.rvCategories.visibility = if (isEmpty) View.GONE else View.VISIBLE

                        if (isEmpty) {
                            binding.btnVodRescan.requestFocus()
                        } else if (currentFocus == null) {
                            binding.rvCategories.post {
                                binding.rvCategories.findViewHolderForAdapterPosition(0)
                                    ?.itemView?.requestFocus()
                            }
                        }
                    }
                }
                launch {
                    app.mediaLibrary.isScanning.collect { scanning ->
                        binding.vodProgress.visibility = if (scanning) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    app.mediaLibrary.statusEvents.collect { msg ->
                        Toast.makeText(this@VodCatalogActivity, msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun openVideoPlayer(video: VideoItem) {
        val intent = Intent(this, VodPlayerActivity::class.java).apply {
            putExtra(VodPlayerActivity.EXTRA_FILE_PATH, video.filePath)
            putExtra(VodPlayerActivity.EXTRA_TITLE, video.title)
            putExtra(VodPlayerActivity.EXTRA_CATEGORY, video.categoryName)
        }
        startActivity(intent)
    }
}
