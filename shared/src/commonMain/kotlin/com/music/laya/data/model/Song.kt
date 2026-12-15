package com.music.laya.data.model
data class Song(val videoId: String, val title: String, val artist: String, val albumName: String? = null,
    val localDateAddedSeconds: Long? = null, val localDateModifiedSeconds: Long? = null, val trackNumber: Int? = null)
