package com.localstream.tv.ui

import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.localstream.tv.R
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.data.StorageSource
import com.localstream.tv.data.VideoCategory
import com.localstream.tv.data.VideoItem
import com.localstream.tv.databinding.ItemCategoryChipBinding
import com.localstream.tv.databinding.ItemFolderCardBinding
import com.localstream.tv.databinding.ItemLiveChannelCardBinding
import com.localstream.tv.databinding.ItemVideoGridCardBinding
import com.localstream.tv.player.LiveScheduleEngine
import com.localstream.tv.util.TimeFormatter
import java.io.File
import java.util.Locale

class LiveChannelCardAdapter(
    private val onChannelClick: (LiveChannel) -> Unit
) : RecyclerView.Adapter<LiveChannelCardAdapter.LiveCardViewHolder>() {

    private var channels: List<LiveChannel> = emptyList()

    fun submitChannels(list: List<LiveChannel>) {
        channels = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LiveCardViewHolder {
        val binding = ItemLiveChannelCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LiveCardViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LiveCardViewHolder, position: Int) {
        holder.bind(channels[position])
    }

    override fun getItemCount(): Int = channels.size

    inner class LiveCardViewHolder(
        private val binding: ItemLiveChannelCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.root.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.06f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(130).start()
                v.z = if (hasFocus) 10f else 0f
            }
        }

        fun bind(channel: LiveChannel) {
            val nowPoint = LiveScheduleEngine.resolvePlaybackPoint(channel, SystemClock.elapsedRealtime())
            val video = nowPoint?.video ?: channel.videos.firstOrNull()

            binding.txtLiveChNum.text = String.format(Locale.US, "CH %02d", channel.number)
            binding.txtLiveChCategory.text = channel.categoryName
            binding.txtLiveChVideo.text = video?.title ?: "Sin señal"

            val duration = video?.durationMs?.coerceAtLeast(1L) ?: 1L
            val pos = nowPoint?.positionMs?.coerceIn(0L, duration) ?: 0L
            binding.progressLiveCard.progress = ((pos * 1000L) / duration).toInt().coerceIn(0, 1000)

            if (video != null) {
                val frameUs = (pos * 1000L).coerceAtLeast(500_000L)
                Glide.with(binding.imgLiveThumb)
                    .load(File(video.filePath))
                    .apply(
                        RequestOptions()
                            .frame(frameUs)
                            .centerCrop()
                            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                            .placeholder(R.drawable.bg_thumb_placeholder)
                            .error(R.drawable.bg_thumb_placeholder)
                    )
                    .into(binding.imgLiveThumb)
            } else {
                binding.imgLiveThumb.setImageResource(R.drawable.bg_thumb_placeholder)
            }

            binding.root.setOnClickListener { onChannelClick(channel) }
        }
    }
}

class CategoryChipAdapter(
    private val onSelect: (String) -> Unit
) : RecyclerView.Adapter<CategoryChipAdapter.ChipViewHolder>() {

    private var labels: List<String> = emptyList()
    private var selectedLabel: String = ALL_LABEL

    fun submitChips(categories: List<String>, selected: String) {
        labels = buildList {
            add(ALL_LABEL)
            addAll(categories)
        }
        selectedLabel = if (selected in labels) selected else ALL_LABEL
        notifyDataSetChanged()
    }

    fun setSelected(label: String) {
        if (selectedLabel == label) return
        selectedLabel = label
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChipViewHolder {
        val binding = ItemCategoryChipBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChipViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChipViewHolder, position: Int) {
        holder.bind(labels[position])
    }

    override fun getItemCount(): Int = labels.size

    inner class ChipViewHolder(
        private val binding: ItemCategoryChipBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(label: String) {
            binding.txtChipLabel.text = label
            binding.txtChipLabel.isSelected = (label == selectedLabel)
            binding.txtChipLabel.setOnClickListener {
                selectedLabel = label
                notifyDataSetChanged()
                onSelect(label)
            }
        }
    }

    companion object {
        const val ALL_LABEL = "Todos"
    }
}

class VideoGridAdapter(
    private val onVideoClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoGridAdapter.GridViewHolder>() {

    private var videos: List<VideoItem> = emptyList()

    fun submitVideos(list: List<VideoItem>) {
        videos = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GridViewHolder {
        val binding = ItemVideoGridCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return GridViewHolder(binding)
    }

    override fun onBindViewHolder(holder: GridViewHolder, position: Int) {
        holder.bind(videos[position])
    }

    override fun getItemCount(): Int = videos.size

    inner class GridViewHolder(
        private val binding: ItemVideoGridCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.root.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.06f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(130).start()
                v.z = if (hasFocus) 10f else 0f
            }
        }

        fun bind(video: VideoItem) {
            binding.txtGridTitle.text = video.title
            binding.txtGridCategory.text = video.categoryName
            binding.txtGridDuration.text = TimeFormatter.formatDuration(video.durationMs)
            binding.badgeGridUsb.visibility =
                if (video.source == StorageSource.USB) View.VISIBLE else View.GONE

            val thumbFrameUs = (video.durationMs * 1000L / 5L).coerceIn(500_000L, 5_000_000L)
            Glide.with(binding.imgGridThumbnail)
                .load(File(video.filePath))
                .apply(
                    RequestOptions()
                        .frame(thumbFrameUs)
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                        .placeholder(R.drawable.bg_thumb_placeholder)
                        .error(R.drawable.bg_thumb_placeholder)
                )
                .into(binding.imgGridThumbnail)

            binding.root.setOnClickListener { onVideoClick(video) }
        }
    }
}

class FolderGridAdapter(
    private val onFolderClick: (VideoCategory) -> Unit
) : RecyclerView.Adapter<FolderGridAdapter.FolderViewHolder>() {

    private var categories: List<VideoCategory> = emptyList()

    fun submitCategories(list: List<VideoCategory>) {
        categories = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
        val binding = ItemFolderCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FolderViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
        holder.bind(categories[position])
    }

    override fun getItemCount(): Int = categories.size

    inner class FolderViewHolder(
        private val binding: ItemFolderCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.root.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(130).start()
                v.z = if (hasFocus) 10f else 0f
            }
        }

        fun bind(category: VideoCategory) {
            binding.txtFolderName.text = category.name
            val countText = if (category.videos.size == 1) "1 video" else "${category.videos.size} videos"
            binding.txtFolderMeta.text = "$countText • ${TimeFormatter.formatDuration(category.totalDurationMs)}"

            val hasInternal = category.videos.any { it.source == StorageSource.INTERNAL }
            val hasUsb = category.videos.any { it.source == StorageSource.USB }
            binding.txtFolderSource.text = when {
                hasInternal && hasUsb -> "Interno + USB"
                hasUsb -> "USB"
                else -> "Interno"
            }

            binding.root.setOnClickListener { onFolderClick(category) }
        }
    }
}
