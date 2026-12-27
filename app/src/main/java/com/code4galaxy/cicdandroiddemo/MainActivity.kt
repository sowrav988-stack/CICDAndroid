package com.code4galaxy.cicdandroiddemo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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

    val paragraphs = chapters.getOrNull(chapterIdx)?.paragraphs.orEmpty()
    val pageSize = 5
    val pages = remember(paragraphs) { paragraphs.chunked(pageSize) }
    val initialPage = (paraIdx / pageSize).coerceIn(0, (pages.lastIndex).coerceAtLeast(0))
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { pages.size }
    )

    val pickEpub = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val loaded = EpubReader.loadFromUri(context, uri)
            PlaybackState.chapters.value = loaded
            PlaybackState.chapterIndex.value = 0
            PlaybackState.paragraphIndex.value = 0
        }
    }

    fun sendService(action: String, rate: Float? = null) {
        val intent = Intent(context, TtsPlaybackService::class.java).setAction(action)
        if (rate != null) intent.putExtra("speech_rate", rate)
        context.startForegroundService(intent)
    }

    LaunchedEffect(paraIdx, chapterIdx, chapters.size, swipeMode, pages.size) {
        val maxPara = paragraphs.size - 1
        if (chapters.isNotEmpty() && paraIdx in 0..maxPara && pages.isNotEmpty()) {
            if (swipeMode) {
                val targetPage = (paraIdx / pageSize).coerceIn(0, pages.lastIndex)
                if (pagerState.currentPage != targetPage) pagerState.animateScrollToPage(targetPage)
            } else {
                listState.animateScrollToItem(paraIdx)
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, swipeMode, pages.size) {
        if (swipeMode && chapters.isNotEmpty() && pages.isNotEmpty()) {
            val pageStart = pagerState.currentPage * pageSize
            val currentPageEnd = (pageStart + pages[pagerState.currentPage].size - 1).coerceAtLeast(pageStart)
            if (PlaybackState.paragraphIndex.value !in pageStart..currentPageEnd) {
                PlaybackState.paragraphIndex.value = pageStart
                if (PlaybackState.isPlaying.value) {
                    sendService("PLAY", speeds[speedIdx])
                }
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
                            label = { Text("Scroll") }
                        )
                    }
                    Text("Font Size: ${fontSizeSp.toInt()}sp", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Slider(
                        value = fontSizeSp,
                        onValueChange = { fontSizeSp = it },
                        valueRange = 14f..26f
                    )
                    Text("Line Spacing", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1.3f to "Tight", 1.55f to "Normal", 1.85f to "Wide").forEach { (valSp, lbl) ->
                            FilterChip(
                                selected = lineSpacingMultiplier == valSp,
                                onClick = { lineSpacingMultiplier = valSp },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    Text("Font & Speed", color = Color(0xFFB0BEC5), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = useSerif,
                            onClick = { useSerif = !useSerif },
                            label = { Text(if (useSerif) "Serif" else "Sans") }
                        )
                        FilterChip(
                            selected = true,
                            onClick = {
                                speedIdx = (speedIdx + 1) % speeds.size
                                if (PlaybackState.isPlaying.value) sendService("SET_RATE", speeds[speedIdx])
                            },
                            label = { Text("Speed ${speeds[speedIdx]}x") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettings = false }) {
                    Text("Done", color = Color(0xFFF1C40F))
                }
            }
        )
    }

    val activeTitle = chapters.getOrNull(chapterIdx)?.title?.takeIf { it.isNotBlank() } ?: "InkVoice"

    Scaffold(
        containerColor = currentTheme.bg,
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clickable { if (chapters.isNotEmpty()) showContents = true }) {
                        Text(
                            text = activeTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 16.sp,
                            color = Color.White
                        )
                        Text(
                            text = voiceStatus,
                            maxLines = 1,
                            fontSize = 10.sp,
                            color = Color(0xFFB0BEC5)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = currentTheme.barBg),
                actions = {
                    IconButton(onClick = { if (chapters.isNotEmpty()) showContents = true }) {
                        Icon(Icons.Default.List, "Contents", tint = Color.White)
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Tune, "Settings", tint = Color.White)
                    }
                    IconButton(onClick = { pickEpub.launch("application/epub+zip") }) {
                        Icon(Icons.Default.FolderOpen, "Open EPUB", tint = Color.White)
                    }
                }
            )
        },
        floatingActionButton = {
            if (chapters.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        val action = if (isPlaying) "PAUSE" else "PLAY"
                        sendService(action, speeds[speedIdx])
                    },
                    shape = CircleShape,
                    containerColor = Color(0xFFF1C40F),
                    contentColor = Color.Black
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause"
                    )
                }
            }
        },
        bottomBar = {
            if (chapters.isNotEmpty()) {
                Surface(color = currentTheme.barBg) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { stepParagraph(-1) }) {
                            Icon(Icons.Default.ChevronLeft, "Previous paragraph", tint = Color.White)
                        }
                        val totalParas = paragraphs.size
                        Text(
                            text = "Ch ${chapterIdx + 1}/${chapters.size}  •  Para ${paraIdx + 1}/$totalParas",
                            fontSize = 12.sp,
                            color = Color(0xFFE0E0E0)
                        )
                        IconButton(onClick = { stepParagraph(1) }) {
                            Icon(Icons.Default.ChevronRight, "Next paragraph", tint = Color.White)
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (paragraphs.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF102A33)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = Color(0xFFF1C40F),
                            modifier = Modifier.size(48.dp)
                        )
                        Text("InkVoice", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(
                            "Open an EPUB to start reading and listening with en-us-x-iol-local.",
                            fontSize = 13.sp,
                            color = Color(0xFFB0BEC5)
                        )
                        Button(
                            onClick = { pickEpub.launch("application/epub+zip") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF1C40F),
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Open EPUB Book", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else if (swipeMode) {
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                pageSpacing = 12.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) { pageIndex ->
                val pageParagraphs = pages[pageIndex]
                val baseIndex = pageIndex * pageSize
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    pageParagraphs.forEachIndexed { offset, text ->
                        val index = baseIndex + offset
                        val active = index == paraIdx
                        Text(
                            text = text,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) currentTheme.highlightBg else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    PlaybackState.paragraphIndex.value = index
                                    sendService("PLAY", speeds[speedIdx])
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            softWrap = true,
                            fontSize = fontSizeSp.sp,
                            lineHeight = (fontSizeSp * lineSpacingMultiplier).sp,
                            fontFamily = if (useSerif) FontFamily.Serif else FontFamily.SansSerif,
                            color = if (active && currentTheme == ReaderTheme.NIGHT) Color(0xFFF1C40F) else currentTheme.text
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 18.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 84.dp)
            ) {
                itemsIndexed(paragraphs) { index, text ->
                    val active = index == paraIdx
                    Text(
                        text = text,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * lineSpacingMultiplier).sp,
                        fontFamily = if (useSerif) FontFamily.Serif else FontFamily.SansSerif,
                        color = if (active && currentTheme == ReaderTheme.NIGHT) Color(0xFFF1C40F) else currentTheme.text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (active) currentTheme.highlightBg else Color.Transparent,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                PlaybackState.paragraphIndex.value = index
                                sendService("PLAY", speeds[speedIdx])
                            }
                            .padding(vertical = 8.dp, horizontal = 8.dp)
                    )
                }
            }
        }
    }
}
