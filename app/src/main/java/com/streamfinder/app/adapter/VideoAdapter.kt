package com.streamfinder.app.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.RoundedCornersTransformation
import com.streamfinder.app.R
import com.streamfinder.app.model.VideoItem

class VideoAdapter(
    private val onItemClick: (VideoItem) -> Unit
) : ListAdapter<VideoItem, VideoAdapter.ViewHolder>(VideoDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_video, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val titleText: TextView = itemView.findViewById(R.id.titleText)
        private val yearText: TextView = itemView.findViewById(R.id.yearText)
        private val qualityText: TextView = itemView.findViewById(R.id.qualityText)
        private val thumbnailImage: ImageView = itemView.findViewById(R.id.thumbnailImage)

        fun bind(item: VideoItem) {
            titleText.text = item.title
            yearText.text = item.year ?: ""
            yearText.visibility = if (item.year.isNullOrEmpty()) View.GONE else View.VISIBLE
            qualityText.text = item.quality ?: ""
            qualityText.visibility = if (item.quality.isNullOrEmpty()) View.GONE else View.VISIBLE

            if (item.thumbnailUrl != null) {
                thumbnailImage.visibility = View.VISIBLE
                thumbnailImage.load(item.thumbnailUrl) {
                    crossfade(true)
                    transformations(RoundedCornersTransformation(8f))
                    placeholder(R.drawable.ic_placeholder)
                    error(R.drawable.ic_placeholder)
                }
            } else {
                thumbnailImage.visibility = View.GONE
            }

            itemView.setOnClickListener {
                onItemClick(item)
            }
        }
    }

    class VideoDiffCallback : DiffUtil.ItemCallback<VideoItem>() {
        override fun areItemsTheSame(oldItem: VideoItem, newItem: VideoItem): Boolean {
            return oldItem.videoUrl == newItem.videoUrl
        }

        override fun areContentsTheSame(oldItem: VideoItem, newItem: VideoItem): Boolean {
            return oldItem == newItem
        }
    }
}
