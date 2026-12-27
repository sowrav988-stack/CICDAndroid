package com.code4galaxy.cicdandroiddemo

import kotlinx.coroutines.flow.MutableStateFlow

object PlaybackState {
    val chapters = MutableStateFlow<List<Chapter>>(emptyList())
    val chapterIndex = MutableStateFlow(0)
    val paragraphIndex = MutableStateFlow(0)
    val isPlaying = MutableStateFlow(false)
    val voiceStatus = MutableStateFlow("en-us-x-iol-local")
}
