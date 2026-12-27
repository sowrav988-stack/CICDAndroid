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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ReaderTheme(
    val label: String,
    val bg: Color,
    val text: Color,
    val highlightBg: Color,
    val barBg: Color
) {
    NIGHT("Night", Color(0xFF000000), Color(0xFFDCDCDC), Color(0xFF2B2814), Color(0xFF0B3C49)),
    SEPIA("Sepia", Color(0xFFF4ECD8), Color(0xFF3E3022), Color(0xFFE6D5A8), Color(0xFF5D4632)),
    DAY("Day", Color(0xFFFFFFFF), Color(0xFF1E1E1E), Color(0xFFFFF3CD), Color(0xFF0D4E5E))
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("reader", MODE_PRIVATE)
        PlaybackState.chapterIndex.value = prefs.getInt("chapter", 0)
        PlaybackState.paragraphIndex.value = prefs.getInt("paragraph", 0)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF000000),
                    surface = Color(0xFF0B3C49),
                    primary = Color(0xFFF1C40F)
                )
            ) {
                InkVoiceApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InkVoiceApp() {
    val context = LocalContext.current
    val chapters by PlaybackState.chapters.collectAsState()
    val chapterIdx by PlaybackState.chapterIndex.collectAsState()
    val paraIdx by PlaybackState.paragraphIndex.collectAsState()
    val isPlaying by PlaybackState.isPlaying.collectAsState()
    val voiceStatus by PlaybackState.voiceStatus.collectAsState()
    val listState = rememberLazyListState()

    var currentTheme by remember { mutableStateOf(ReaderTheme.NIGHT) }
    var fontSizeSp by remember { mutableFloatStateOf(18f) }
    var lineSpacingMultiplier by remember { mutableFloatStateOf(1.55f) }
    var useSerif by remember { mutableStateOf(true) }
    var swipeMode by remember { mutableStateOf(true) }
    val speeds = listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)
    var speedIdx by remember { mutableIntStateOf(1) }

    var showContents by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var bookTitle by remember { mutableStateOf("Reading Now") }

    val paragraphs = chapters.getOrNull(chapterIdx)?.paragraphs.orEmpty()
    val pagerState = rememberPagerState(
        initialPage = paraIdx.coerceIn(0, (paragraphs.lastIndex).coerceAtLeast(0)),
        pageCount = { paragraphs.size }
    )

    val pickEpub = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val loaded = EpubReader.loadFromUri(context, uri)
            PlaybackState.chapters.value = loaded
            PlaybackState.chapterIndex.value = 0
            PlaybackState.paragraphIndex.value = 0
            bookTitle = loaded.firstOrNull()?.title?.take(28) ?: "Current Book"
        }
    }

    fun sendService(action: String, rate: Float? = null) {
        val intent = Intent(context, TtsPlaybackService::class.java).setAction(action)
        if (rate != null) intent.putExtra("speech_rate", rate)
        context.startForegroundService(intent)
    }

    LaunchedEffect(paraIdx, chapterIdx, chapters.size, swipeMode) {
        val maxIdx = paragraphs.size - 1
        if (chapters.isNotEmpty() && paraIdx in 0..maxIdx) {
            if (swipeMode) {
                if (pagerState.currentPage != paraIdx) pagerState.animateScrollToPage(paraIdx)
            } else {
                listState.animateScrollToItem(paraIdx)
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, swipeMode) {
        if (swipeMode && chapters.isNotEmpty() && pagerState.currentPage != PlaybackState.paragraphIndex.value) {
            PlaybackState.paragraphIndex.value = pagerState.currentPage
            if (PlaybackState.isPlaying.value) {
                sendService("PLAY", speeds[speedIdx])
            }
        }
    }

    fun stepParagraph(delta: Int) {
        val chs = PlaybackState.chapters.value
        if (chs.isEmpty()) return
        var c = PlaybackState.chapterIndex.value.coerceIn(0, chs.lastIndex)
        var p = PlaybackState.paragraphIndex.value + delta

        while (delta > 0 && p >= chs[c].paragraphs.size) {
            if (c < chs.lastIndex) {
                c++
                p = 0
            } else {
                p = chs[c].paragraphs.lastIndex
                break
            }
        }
        while (delta < 0 && p < 0) {
            if (c > 0) {
                c--
                p = chs[c].paragraphs.lastIndex
            } else {
                p = 0
                break
            }
        }

        PlaybackState.chapterIndex.value = c
        PlaybackState.paragraphIndex.value = p
        if (PlaybackState.isPlaying.value) {
            sendService("PLAY", speeds[speedIdx])
        }
    }

    if (showContents && chapters.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showContents = false },
            containerColor = Color(0xFF102A33),
            title = { Text("Contents", fontWeight = FontWeight.Bold, color = Color.White) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    itemsIndexed(chapters) { idx, ch ->
                        val active = idx == chapterIdx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) Color(0xFF194250) else Color.Transparent,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable {
                                    PlaybackState.chapterIndex.value = idx
                                    PlaybackState.paragraphIndex.value = 0
                                    showContents = false
                                    if (PlaybackState.isPlaying.value) {
                                        sendService("PLAY", speeds[speedIdx])
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = ch.title,
                                color = if (active) Color(0xFFF1C40F) else Color(0xFFE0E0E0),
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${ch.paragraphs.size}p",
                                color = Color(0xFF90A4AE),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showContents = false }) {
                    Text("Close", color = Color(0xFFF1C40F))
                }
            }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = Color(0xFF102A33),
            title = { Text("Reading Settings", fontWeight = FontWeight.Bold, color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Color Mode", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReaderTheme.entries.forEach { t ->
                            FilterChip(
                                selected = currentTheme == t,
                                onClick = { currentTheme = t },
                                label = { Text(t.label) }
                            )
                        }
                    }
                    Text("Navigation Mode", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = swipeMode,
                            onClick = { swipeMode = true },
                            label = { Text("Swipe") }
                        )
                        FilterChip(
                            selected = !swipeMode,
                            onClick = { swipeMode = false },
                            label = {
