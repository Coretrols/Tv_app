package com.localstream.tv.ui

import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.localstream.tv.data.LiveChannel
import com.localstream.tv.databinding.ItemGuideChannelBinding
import com.localstream.tv.player.LiveScheduleEngine
import java.util.Locale

class ChannelGuideAdapter(
    private val onSelectChannel: (Int) -> Unit
) : RecyclerView.Adapter<ChannelGuideAdapter.GuideViewHolder>() {

    private var channels: List<LiveChannel> = emptyList()
    private var activeIndex: Int = 0

    fun submit(list: List<LiveChannel>, currentIdx: Int) {
        channels = list
        activeIndex = currentIdx
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GuideViewHolder {
        val binding = ItemGuideChannelBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return GuideViewHolder(binding)
    }

    override fun onBindViewHolder(holder: GuideViewHolder, position: Int) {
        holder.bind(channels[position], position)
    }

    override fun getItemCount(): Int = channels.size

    inner class GuideViewHolder(
        private val binding: ItemGuideChannelBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(channel: LiveChannel, index: Int) {
            val isActive = (index == activeIndex)
            val nowPoint = LiveScheduleEngine.resolvePlaybackPoint(channel, SystemClock.elapsedRealtime())

            binding.txtGuideNumber.text = String.format(Locale.US, "%02d", channel.number)
            binding.txtGuideCategory.text = channel.categoryName
            binding.txtGuideNowPlaying.text = "Ahora: ${nowPoint?.video?.title ?: "Sin señal"}"
            binding.txtGuidePlayingDot.visibility = if (isActive) View.VISIBLE else View.GONE
            binding.root.isSelected = isActive

            binding.root.setOnClickListener {
                onSelectChannel(index)
            }
        }
    }
}
