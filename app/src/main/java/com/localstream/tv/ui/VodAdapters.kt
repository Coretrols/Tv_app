package com.localstream.tv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.localstream.tv.R
import com.localstream.tv.data.StorageSource
import com.localstream.tv.data.VideoCategory
import com.localstream.tv.data.VideoItem
import com.localstream.tv.databinding.ItemCategoryRowBinding
import com.localstream.tv.databinding.ItemVideoCardBinding
import com.localstream.tv.util.TimeFormatter
import java.io.File

class CategoryRowAdapter(
    private val onVideoClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<CategoryRowAdapter.CategoryRowViewHolder>() {

    private var categories: List<VideoCategory> = emptyList()
    private val sharedPool = RecyclerView.RecycledViewPool()

    fun submitCategories(list: List<VideoCategory>) {
        categories = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryRowViewHolder {
        val binding = ItemCategoryRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CategoryRowViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CategoryRowViewHolder, position: Int) {
        holder.bind(categories[position])
    }

    override fun getItemCount(): Int = categories.size

    inner class CategoryRowViewHolder(
        private val binding: ItemCategoryRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val videoAdapter = VideoCardAdapter(onVideoClick)

        init {
            binding.rvRowVideos.layoutManager = LinearLayoutManager(
                binding.root.context,
                LinearLayoutManager.HORIZONTAL,
                false
            )
            binding.rvRowVideos.setRecycledViewPool(sharedPool)
            binding.rvRowVideos.adapter = videoAdapter
            binding.rvRowVideos.setHasFixedSize(true)
        }

        fun bind(category: VideoCategory) {
            binding.txtCategoryTitle.text = category.name
            val countLabel = if (category.videos.size == 1) "1 video" else "${category.videos.size} videos"
            binding.txtCategoryCount.text = countLabel
            videoAdapter.submitVideos(category.videos)
        }
    }
}

class VideoCardAdapter(
    private val onVideoClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoCardAdapter.VideoCardViewHolder>() {

    private var videos: List<VideoItem> = emptyList()

    fun submitVideos(list: List<VideoItem>) {
        videos = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoCardViewHolder {
        val binding = ItemVideoCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VideoCardViewHolder(binding)
    }

    override fun onBindViewHolder(holder: VideoCardViewHolder, position: Int) {
        holder.bind(videos[position])
    }

    override fun getItemCount(): Int = videos.size

    inner class VideoCardViewHolder(
        private val binding: ItemVideoCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.root.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.07f else 1.0f
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(140)
                    .start()
                v.z = if (hasFocus) 12f else 0f
            }
        }

        fun bind(video: VideoItem) {
            binding.txtVideoTitle.text = video.title
            binding.txtVideoDuration.text = TimeFormatter.formatDuration(video.durationMs)
            binding.badgeVideoUsb.visibility =
                if (video.source == StorageSource.USB) View.VISIBLE else View.GONE

            val thumbFrameUs = (video.durationMs * 1000L / 5L).coerceIn(500_000L, 5_000_000L)
            Glide.with(binding.imgThumbnail)
                .load(File(video.filePath))
                .apply(
                    RequestOptions()
                        .frame(thumbFrameUs)
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .placeholder(R.drawable.bg_thumb_placeholder)
                        .error(R.drawable.bg_thumb_placeholder)
                )
                .into(binding.imgThumbnail)

            binding.root.setOnClickListener {
                onVideoClick(video)
            }
        }
    }
}
