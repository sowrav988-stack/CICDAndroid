package com.code4galaxy.cicdandroiddemo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF0E1D23),
                    surface = Color(0xFF0D4E5E),
                    primary = Color(0xFFF1C40F)
                )
            ) {
                ReaderScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen() {
    val context = LocalContext.current
    val chapters by PlaybackState.chapters.collectAsState()
    val chapterIdx by PlaybackState.chapterIndex.collectAsState()
    val paraIdx by PlaybackState.paragraphIndex.collectAsState()
    val isPlaying by PlaybackState.isPlaying.collectAsState()
    val voiceStatus by PlaybackState.voiceStatus.collectAsState()
    val listState = rememberLazyListState()

    val pickEpub = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val loaded = EpubReader.loadFromUri(context, uri)
            PlaybackState.chapters.value = loaded
            PlaybackState.chapterIndex.value = 0
            PlaybackState.paragraphIndex.value = 0
        }
    }

    LaunchedEffect(paraIdx, chapterIdx) {
        if (chapters.isNotEmpty()) listState.animateScrollToItem(paraIdx)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        chapters.getOrNull(chapterIdx)?.title ?: "ReadEra Lite",
                        maxLines = 1
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0D4E5E)),
                actions = {
                    IconButton(onClick = { pickEpub.launch("application/epub+zip") }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Open EPUB")
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color(0xFF0D4E5E)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(voiceStatus, fontSize = 11.sp, color = Color(0xFFB0BEC5))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            if (chapterIdx > 0) {
                                PlaybackState.chapterIndex.value = chapterIdx - 1
                                PlaybackState.paragraphIndex.value = 0
                            }
                        }) { Icon(Icons.Default.SkipPrevious, "Prev Chapter") }

                        FloatingActionButton(
                            onClick = {
                                val action = if (isPlaying) "PAUSE" else "PLAY"
                                context.startForegroundService(
                                    Intent(context, TtsPlaybackService::class.java).setAction(action)
                                )
                            },
                            containerColor = Color(0xFFF1C40F),
                            contentColor = Color.Black
                        ) {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause"
                            )
                        }

                        IconButton(onClick = {
                            if (chapterIdx < chapters.lastIndex) {
                                PlaybackState.chapterIndex.value = chapterIdx + 1
                                PlaybackState.paragraphIndex.value = 0
                            }
                        }) { Icon(Icons.Default.SkipNext, "Next Chapter") }
                    }
                }
            }
        }
    ) { padding ->
        val paragraphs = chapters.getOrNull(chapterIdx)?.paragraphs.orEmpty()
        if (paragraphs.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Button(onClick = { pickEpub.launch("application/epub+zip") }) {
                    Text("Open EPUB File")
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
            ) {
                itemsIndexed(paragraphs) { index, text ->
                    val active = index == paraIdx
                    Text(
                        text = text,
                        fontSize = 18.sp,
                        lineHeight = 28.sp,
                        color = if (active) Color(0xFFF1C40F) else Color(0xFFE0E0E0),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (active) Color(0xFF16323B) else Color.Transparent)
                            .clickable {
                                PlaybackState.paragraphIndex.value = index
                                context.startForegroundService(
                                    Intent(context, TtsPlaybackService::class.java).setAction("PLAY")
                                )
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                    )
                }
            }
        }
    }
}
