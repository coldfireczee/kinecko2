package com.streamfinder.app.model

data class VideoItem(
    val title: String,
    val thumbnailUrl: String?,
    val videoUrl: String,
    val year: String? = null,
    val quality: String? = null,
    val category: String = ""
)
