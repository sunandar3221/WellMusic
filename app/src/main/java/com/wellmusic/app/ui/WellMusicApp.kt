package com.wellmusic.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.wellmusic.app.data.AlbumArtCache
import com.wellmusic.app.data.AudioRepository
import com.wellmusic.app.editor.AudioExportEngine
import com.wellmusic.app.editor.ExportFormat
import com.wellmusic.app.lyrics.LocalLrcStorage
import com.wellmusic.app.lyrics.LrcParser
import com.wellmusic.app.lyrics.LyricResult
import com.wellmusic.app.lyrics.LyricSource
import com.wellmusic.app.lyrics.LyricsRepository
import com.wellmusic.app.model.AudioEffectParams
import com.wellmusic.app.model.AudioTrack
import com.wellmusic.app.model.RepeatMode
import com.wellmusic.app.model.SortOrder
import com.wellmusic.app.player.PlaybackState
import com.wellmusic.app.player.WellAudioController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ln
import kotlin.math.roundToInt

private enum class MainTab(val label: String) {
    LIBRARY("Pustaka"),
    PLAYER("Pemutar & Lirik"),
    EDITOR("Editor Suara"),
}

@Composable
fun WellMusicApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { WellAudioController.getInstance(context) }
    val playbackState by controller.state.collectAsState()
    val audioRepo = remember { AudioRepository(context) }
    val lyricsRepo = remember { LyricsRepository() }
    val snackbarHostState = remember { SnackbarHostState() }

    val audioPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }

    var tracks by remember { mutableStateOf<List<AudioTrack>>(emptyList()) }
    var sortOrder by remember { mutableStateOf(SortOrder.TITLE) }
    var searchQuery by remember { mutableStateOf("") }
    var currentTab by remember { mutableStateOf(MainTab.LIBRARY) }

    BackHandler(enabled = currentTab != MainTab.LIBRARY || searchQuery.isNotEmpty()) {
        when {
            currentTab != MainTab.LIBRARY -> currentTab = MainTab.LIBRARY
            searchQuery.isNotEmpty() -> searchQuery = ""
        }
    }

    fun refreshLibrary() {
        if (!hasPermission) return
        scope.launch {
            tracks = audioRepo.loadTracks(sortOrder)
        }
    }

    LaunchedEffect(hasPermission, sortOrder) {
        if (hasPermission) {
            tracks = audioRepo.loadTracks(sortOrder)
        }
    }

    val filteredTracks = remember(tracks, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) tracks
        else tracks.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.artist.contains(q, ignoreCase = true) ||
                it.album.contains(q, ignoreCase = true)
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column(modifier = Modifier.background(SurfaceCard)) {
                val activeTrack = playbackState.currentTrack
                if (activeTrack != null && currentTab != MainTab.PLAYER) {
                    MiniPlayerBar(
                        track = activeTrack,
                        isPlaying = playbackState.isPlaying,
                        onTogglePlay = { controller.togglePlayPause() },
                        onNext = { controller.next() },
                        onClick = { currentTab = MainTab.PLAYER },
                    )
                    HorizontalDivider(color = SurfaceElevated, thickness = 1.dp)
                }
                NavigationBar(containerColor = SurfaceCard) {
                    MainTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            MainTab.LIBRARY -> AppIcons.MusicNote
                            MainTab.PLAYER -> AppIcons.Lyrics
                            MainTab.EDITOR -> AppIcons.Tune
                        }
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AccentCyan,
                                selectedTextColor = AccentCyan,
                                indicatorColor = SurfaceElevated,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!hasPermission) {
                PermissionScreen(
                    onRequestPermission = { permissionLauncher.launch(audioPermission) },
                )
            } else {
                when (currentTab) {
                    MainTab.LIBRARY -> LibraryScreen(
                        tracks = filteredTracks,
                        totalCount = tracks.size,
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        sortOrder = sortOrder,
                        onSortChange = { sortOrder = it },
                        currentTrackId = playbackState.currentTrack?.id,
                        onTrackClick = { track ->
                            controller.playTrack(track, filteredTracks)
                        },
                        onRefresh = { refreshLibrary() },
                    )

                    MainTab.PLAYER -> PlayerAndLyricsScreen(
                        state = playbackState,
                        controller = controller,
                        lyricsRepo = lyricsRepo,
                        onShowMessage = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                    )

                    MainTab.EDITOR -> AudioEditorScreen(
                        state = playbackState,
                        controller = controller,
                        onExportSuccess = { msg ->
                            refreshLibrary()
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                        onExportError = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequestPermission: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = AppIcons.MusicNote,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.size(64.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "WellMusic",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Izinkan akses penyimpanan audio agar WellMusic dapat memindai dan memutar musik berkualitas tinggi di perangkat Anda.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRequestPermission,
            colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgObsidian),
        ) {
            Text("Izinkan Akses Audio", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun LibraryScreen(
    tracks: List<AudioTrack>,
    totalCount: Int,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sortOrder: SortOrder,
    onSortChange: (SortOrder) -> Unit,
    currentTrackId: Long?,
    onTrackClick: (AudioTrack) -> Unit,
    onRefresh: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "WellMusic",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Text(
                    text = "$totalCount lagu tersedia • Tanpa Iklan",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(AppIcons.Refresh, contentDescription = "Muat ulang", tint = AccentCyan)
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Cari judul, artis, atau album...") },
            leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SortOrder.entries.forEach { order ->
                FilterChip(
                    selected = sortOrder == order,
                    onClick = { onSortChange(order) },
                    label = { Text(order.label) },
                )
            }
        }

        if (tracks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Tidak ada lagu ditemukan", color = TextSecondary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(tracks, key = { it.id }) { track ->
                    val isCurrent = track.id == currentTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTrackClick(track) }
                            .background(if (isCurrent) SurfaceElevated.copy(alpha = 0.65f) else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArtwork(track = track, sizeDp = 48)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = if (isCurrent) AccentCyan else TextPrimary,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = track.formatBadge,
                                    color = AccentCyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatDuration(track.durationMs),
                                color = TextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    track: AudioTrack,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArtwork(track = track, sizeDp = 40)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp,
            )
            Text(
                text = "${track.artist} • ${track.formatBadge}",
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 12.sp,
            )
        }
        IconButton(onClick = onTogglePlay) {
            Icon(
                imageVector = if (isPlaying) AppIcons.Pause else AppIcons.Play,
                contentDescription = "Play/Pause",
                tint = AccentCyan,
            )
        }
        IconButton(onClick = onNext) {
            Icon(
                imageVector = AppIcons.SkipNext,
                contentDescription = "Next",
                tint = TextPrimary,
            )
        }
    }
}

@Composable
private fun PlayerAndLyricsScreen(
    state: PlaybackState,
    controller: WellAudioController,
    lyricsRepo: LyricsRepository,
    onShowMessage: (String) -> Unit,
) {
    val track = state.currentTrack
    if (track == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Pilih lagu dari Pustaka untuk mulai memutar", color = TextSecondary)
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var lyricQuery by remember(track.id) { mutableStateOf("${track.artist} - ${track.title}") }
    var selectedSource by remember { mutableStateOf(LyricSource.ALL) }
    var lyricResults by remember(track.id) { mutableStateOf<List<LyricResult>>(emptyList()) }
    var selectedResultIdx by remember(track.id) { mutableIntStateOf(0) }
    var isLoadingLyrics by remember(track.id) { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var showLyricSearchUi by remember(track.id) { mutableStateOf(true) }

    val lrcPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }?.takeIf { it.isNotBlank() }
            if (content != null) {
                LocalLrcStorage.save(context, track.id, content)
                val imported = LocalLrcStorage.load(context, track.id, track.title, track.artist)
                if (imported != null) {
                    lyricResults = listOf(imported) + lyricResults.filterNot { it.source == LyricSource.LOCAL_LRC }
                    selectedResultIdx = 0
                    showLyricSearchUi = false
                    onShowMessage("LRC lokal berhasil diimpor")
                    return@launch
                }
            }
            onShowMessage("Gagal membaca file LRC")
        }
    }

    BackHandler(enabled = showLyrics) {
        if (showLyricSearchUi && lyricResults.isNotEmpty()) {
            showLyricSearchUi = false
        } else {
            showLyrics = false
        }
    }

    fun searchLyrics(query: String, source: LyricSource) {
        scope.launch {
            isLoadingLyrics = true
            val found = lyricsRepo.search(query, source)
            lyricResults = found
            selectedResultIdx = 0
            isLoadingLyrics = false
            if (found.isNotEmpty()) {
                showLyricSearchUi = false
            }
        }
    }

    LaunchedEffect(track.id, showLyrics) {
        if (showLyrics && lyricResults.isEmpty()) {
            val local = LocalLrcStorage.load(context, track.id, track.title, track.artist)
            if (local != null) {
                lyricResults = listOf(local)
                selectedResultIdx = 0
                showLyricSearchUi = false
            } else {
                searchLyrics("${track.artist} - ${track.title}", LyricSource.ALL)
            }
        }
    }

    val currentLyric = lyricResults.getOrNull(selectedResultIdx)
    val syncedLines = remember(currentLyric?.syncedLyrics) {
        LrcParser.parse(currentLyric?.syncedLyrics)
    }
    val activeLineIdx = remember(syncedLines, state.positionMs) {
        if (syncedLines.isEmpty()) -1
        else syncedLines.indexOfLast { it.timeMs <= state.positionMs }
    }
    val lyricsListState = rememberLazyListState()

    LaunchedEffect(activeLineIdx) {
        if (activeLineIdx >= 0 && syncedLines.isNotEmpty()) {
            lyricsListState.animateScrollToItem((activeLineIdx - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (!showLyrics) {
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TrackArtwork(track = track, sizeDp = 220)
                Spacer(Modifier.height(20.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChipBadge(track.formatBadge)
                    if (state.effectParams.isModified) {
                        val badgeText = if (state.effectParams.linkPitchAndTempo) {
                            "Laju ${(state.effectParams.effectiveTempo * 100f).roundToInt()}%"
                        } else {
                            "Pitch ${formatSemitones(state.effectParams.pitchSemitones)} • ${
                                String.format("%.2fx", state.effectParams.effectiveTempo)
                            }"
                        }
                        AssistChipBadge(badgeText)
                    }
                }
            }
            Spacer(Modifier.weight(1f))

            // Seekbar
            val duration = state.durationMs.coerceAtLeast(1L)
            Slider(
                value = state.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                onValueChange = { controller.seekTo(it.toLong()) },
                valueRange = 0f..duration.toFloat(),
                colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentCyan),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatDuration(state.positionMs), fontSize = 11.sp, color = TextSecondary)
                Text(formatDuration(state.durationMs), fontSize = 11.sp, color = TextSecondary)
            }

            // Transport Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { controller.toggleShuffle() }) {
                    Icon(
                        AppIcons.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (state.shuffleEnabled) AccentCyan else TextSecondary,
                    )
                }
                IconButton(onClick = { controller.previous() }) {
                    Icon(AppIcons.SkipPrevious, contentDescription = "Prev", tint = TextPrimary)
                }
                FilledIconButton(
                    onClick = { controller.togglePlayPause() },
                    modifier = Modifier.size(52.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AccentCyan,
                        contentColor = BgObsidian,
                    ),
                ) {
                    Icon(
                        if (state.isPlaying) AppIcons.Pause else AppIcons.Play,
                        contentDescription = "Play/Pause",
                    )
                }
                IconButton(onClick = { controller.next() }) {
                    Icon(AppIcons.SkipNext, contentDescription = "Next", tint = TextPrimary)
                }
                IconButton(onClick = { controller.cycleRepeat() }) {
                    Icon(
                        AppIcons.Repeat,
                        contentDescription = "Repeat",
                        tint = if (state.repeatMode != RepeatMode.OFF) AccentCyan else TextSecondary,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { showLyrics = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(AppIcons.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Buka Lirik (LyricCatcher)")
            }
        } else {
            // Top: LyricCatcher Header + Search (hideable) + Lyrics Box
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (showLyricSearchUi) "LyricCatcher" else "Lirik",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { lrcPickerLauncher.launch(arrayOf("*/*")) }) {
                        Text("Import LRC", fontSize = 12.sp, color = AccentCyan)
                    }
                    if (showLyricSearchUi && currentLyric != null) {
                        TextButton(onClick = { showLyricSearchUi = false }) {
                            Text("Sembunyikan", fontSize = 12.sp, color = TextSecondary)
                        }
                    } else if (!showLyricSearchUi) {
                        TextButton(onClick = { showLyricSearchUi = true }) {
                            Icon(AppIcons.Search, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cari", fontSize = 12.sp)
                        }
                    }
                    if (currentLyric != null) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(currentLyric.plainLyrics))
                                onShowMessage("Lirik disalin ke clipboard")
                            },
                        ) {
                            Icon(AppIcons.Copy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Salin", fontSize = 12.sp)
                        }
                    }
                    TextButton(onClick = { showLyrics = false }) {
                        Text("Tutup", fontSize = 12.sp, color = TextSecondary)
                    }
                }
            }

            if (showLyricSearchUi) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = lyricQuery,
                        onValueChange = { lyricQuery = it },
                        singleLine = true,
                        placeholder = { Text("Artis - Judul Lagu") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Button(
                        onClick = { searchLyrics(lyricQuery, selectedSource) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = BgObsidian),
                    ) {
                        Icon(AppIcons.Search, contentDescription = "Cari Lirik", modifier = Modifier.size(18.dp))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LyricSource.entries.filter { it != LyricSource.LOCAL_LRC }.forEach { src ->
                        FilterChip(
                            selected = selectedSource == src,
                            onClick = {
                                selectedSource = src
                                searchLyrics(lyricQuery, src)
                            },
                            label = { Text(src.displayName, fontSize = 11.sp) },
                        )
                    }
                }

                if (lyricResults.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        lyricResults.forEachIndexed { idx, res ->
                            FilterChip(
                                selected = idx == selectedResultIdx,
                                onClick = { selectedResultIdx = idx },
                                label = { Text("${res.source.displayName}: ${res.title}", fontSize = 11.sp, maxLines = 1) },
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceCard)
                    .padding(14.dp),
            ) {
                when {
                    isLoadingLyrics -> {
                        CircularProgressIndicator(
                            color = AccentCyan,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    currentLyric == null -> {
                        Text(
                            text = "Lirik belum ditemukan. Coba ubah kata kunci pencarian di atas.",
                            color = TextSecondary,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    syncedLines.isNotEmpty() -> {
                        LazyColumn(
                            state = lyricsListState,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(syncedLines.size) { idx ->
                                val line = syncedLines[idx]
                                val isActive = idx == activeLineIdx
                                Text(
                                    text = line.text,
                                    color = if (isActive) AccentCyan else TextSecondary,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = if (isActive) 17.sp else 15.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { controller.seekTo(line.timeMs + 50L) },
                                )
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = currentLyric.plainLyrics,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }

            HorizontalDivider(color = SurfaceElevated, modifier = Modifier.padding(vertical = 8.dp))

            // Bottom: Compact Player Controls
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                TrackArtwork(track = track, sizeDp = 44)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AssistChipBadge(track.formatBadge)
                    if (state.effectParams.isModified) {
                        val badgeText = if (state.effectParams.linkPitchAndTempo) {
                            "Laju ${(state.effectParams.effectiveTempo * 100f).roundToInt()}%"
                        } else {
                            "${formatSemitones(state.effectParams.pitchSemitones)} • ${
                                String.format("%.2fx", state.effectParams.effectiveTempo)
                            }"
                        }
                        AssistChipBadge(badgeText)
                    }
                }
            }

            val duration = state.durationMs.coerceAtLeast(1L)
            Slider(
                value = state.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                onValueChange = { controller.seekTo(it.toLong()) },
                valueRange = 0f..duration.toFloat(),
                colors = SliderDefaults.colors(thumbColor = AccentCyan, activeTrackColor = AccentCyan),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatDuration(state.positionMs), fontSize = 11.sp, color = TextSecondary)
                Text(formatDuration(state.durationMs), fontSize = 11.sp, color = TextSecondary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { controller.toggleShuffle() }) {
                    Icon(
                        AppIcons.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (state.shuffleEnabled) AccentCyan else TextSecondary,
                    )
                }
                IconButton(onClick = { controller.previous() }) {
                    Icon(AppIcons.SkipPrevious, contentDescription = "Prev", tint = TextPrimary)
                }
                FilledIconButton(
                    onClick = { controller.togglePlayPause() },
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AccentCyan,
                        contentColor = BgObsidian,
                    ),
                ) {
                    Icon(
                        if (state.isPlaying) AppIcons.Pause else AppIcons.Play,
                        contentDescription = "Play/Pause",
                    )
                }
                IconButton(onClick = { controller.next() }) {
                    Icon(AppIcons.SkipNext, contentDescription = "Next", tint = TextPrimary)
                }
                IconButton(onClick = { controller.cycleRepeat() }) {
                    Icon(
                        AppIcons.Repeat,
                        contentDescription = "Repeat",
                        tint = if (state.repeatMode != RepeatMode.OFF) AccentCyan else TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioEditorScreen(
    state: PlaybackState,
    controller: WellAudioController,
    onExportSuccess: (String) -> Unit,
    onExportError: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val track = state.currentTrack

    if (track == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Putar lagu terlebih dahulu untuk mengedit audio", color = TextSecondary)
        }
        return
    }

    val effects = state.effectParams
    var trimRange by remember(track.id) { mutableStateOf(0f..track.durationMs.toFloat().coerceAtLeast(1000f)) }
    var exportFormat by remember { mutableStateOf(ExportFormat.M4A) }
    var outputName by remember(track.id) { mutableStateOf("${track.title}_edited") }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Editor Suara",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
        Text(
            text = "${track.title} • ${track.artist}",
            style = MaterialTheme.typography.bodySmall,
            color = AccentCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        // Presets
        Text("Preset Cepat", fontWeight = FontWeight.SemiBold, color = TextPrimary, fontSize = 13.sp)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val presets = listOf(
                Triple("Normal", 0f, 1.0f),
                Triple("Nightcore", 3.5f, 1.22f),
                Triple("Slowed", -2.5f, 0.85f),
                Triple("Sped Up", 0f, 1.25f),
                Triple("Deep", -4.0f, 1.0f),
                Triple("High", 4.0f, 1.0f),
            )
            presets.forEach { (name, pitch, tempo) ->
                FilterChip(
                    selected = false,
                    onClick = {
                        controller.updateEffectParams(
                            effects.copy(pitchSemitones = pitch, tempo = tempo),
                        )
                    },
                    label = { Text(name) },
                )
            }
        }

        // Link toggle
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Gabungkan Pitch & Tempo", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text(
                        "Gabung menjadi satu kontrol Laju (pitch & tempo berubah bersamaan)",
                        fontSize = 12.sp,
                        color = TextSecondary,
                    )
                }
                Switch(
                    checked = effects.linkPitchAndTempo,
                    onCheckedChange = { linked ->
                        if (linked) {
                            val syncedPitch = (12.0 * (ln(effects.effectiveTempo.toDouble()) / ln(2.0)))
                                .toFloat()
                                .coerceIn(-12f, 12f)
                            controller.updateEffectParams(
                                effects.copy(linkPitchAndTempo = true, pitchSemitones = syncedPitch),
                            )
                        } else {
                            controller.updateEffectParams(effects.copy(linkPitchAndTempo = false))
                        }
                    },
                )
            }
        }

        if (effects.linkPitchAndTempo) {
            // Unified Laju Slider (Pitch + Tempo combined)
            Surface(color = SurfaceCard, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Laju", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            "${(effects.effectiveTempo * 100f).roundToInt()}%",
                            color = AccentCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                        IconButton(
                            onClick = {
                                controller.updateEffectParams(
                                    effects.copy(pitchSemitones = 0f, tempo = 1.0f),
                                )
                            },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                AppIcons.Refresh,
                                contentDescription = "Reset Laju",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Slider(
                        value = effects.effectiveTempo,
                        onValueChange = { newRate ->
                            val st = (12.0 * (ln(newRate.toDouble()) / ln(2.0)))
                                .toFloat()
                                .coerceIn(-12f, 12f)
                            controller.updateEffectParams(
                                effects.copy(tempo = newRate, pitchSemitones = st),
                            )
                        },
                        valueRange = 0.5f..2.0f,
                    )
                }
            }
        } else {
            // Pitch Slider
            Surface(color = SurfaceCard, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pitch (Nada)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            "${formatSemitones(effects.pitchSemitones)} (${String.format("%.2fx", effects.pitchRatio)})",
                            color = AccentCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = effects.pitchSemitones,
                        onValueChange = { newPitch ->
                            controller.updateEffectParams(effects.copy(pitchSemitones = newPitch))
                        },
                        valueRange = -12f..12f,
                    )
                }
            }

            // Tempo Slider
            Surface(color = SurfaceCard, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Tempo (Kecepatan)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            String.format("%.2fx", effects.effectiveTempo),
                            color = AccentCyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Slider(
                        value = effects.effectiveTempo,
                        onValueChange = { newTempo ->
                            controller.updateEffectParams(effects.copy(tempo = newTempo))
                        },
                        valueRange = 0.5f..2.0f,
                    )
                }
            }
        }

        // Preview & Reset
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { controller.togglePlayPause() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = BgObsidian),
            ) {
                Icon(if (state.isPlaying) AppIcons.Pause else AppIcons.Play, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (state.isPlaying) "Jeda Preview" else "Putar Preview")
            }
            OutlinedButton(
                onClick = { controller.resetEffects() },
                modifier = Modifier.weight(1f),
            ) {
                Text("Reset")
            }
        }

        // Trim Range
        val maxMs = track.durationMs.toFloat().coerceAtLeast(1000f)
        Surface(color = SurfaceCard, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Potong (Trim)", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text(
                        "${formatDuration(trimRange.start.toLong())} - ${formatDuration(trimRange.endInclusive.toLong())}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                RangeSlider(
                    value = trimRange,
                    onValueChange = { trimRange = it },
                    valueRange = 0f..maxMs,
                )
            }
        }

        // Export Settings
        OutlinedTextField(
            value = outputName,
            onValueChange = { outputName = it },
            label = { Text("Nama File Output") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExportFormat.entries.forEach { fmt ->
                FilterChip(
                    selected = exportFormat == fmt,
                    onClick = { exportFormat = fmt },
                    label = { Text(fmt.label) },
                )
            }
        }

        if (isExporting) {
            LinearProgressIndicator(
                progress = { exportProgress },
                modifier = Modifier.fillMaxWidth(),
                color = AccentCyan,
            )
            Text(
                text = "Memproses & mengekspor... ${(exportProgress * 100).roundToInt()}%",
                color = AccentCyan,
                fontSize = 12.sp,
            )
        }

        Button(
            onClick = {
                if (isExporting) return@Button
                isExporting = true
                exportProgress = 0f
                scope.launch {
                    val result = AudioExportEngine.exportEditedAudio(
                        context = context,
                        sourceUri = track.uri,
                        outputName = outputName,
                        pitchRatio = effects.pitchRatio,
                        tempoRatio = effects.effectiveTempo,
                        trimStartMs = trimRange.start.toLong(),
                        trimEndMs = trimRange.endInclusive.toLong(),
                        format = exportFormat,
                        onProgress = { exportProgress = it },
                    )
                    isExporting = false
                    result.onSuccess {
                        onExportSuccess("Berhasil disimpan ke Music/WellMusic/$outputName.${exportFormat.extension}")
                    }.onFailure { err ->
                        onExportError("Gagal ekspor: ${err.message ?: "Unknown error"}")
                    }
                }
            },
            enabled = !isExporting,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = BgObsidian),
        ) {
            Icon(AppIcons.Save, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Simpan Hasil Edit", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TrackArtwork(track: AudioTrack, sizeDp: Int) {
    val context = LocalContext.current
    var bitmap by remember(track.albumId) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(track.albumId) {
        bitmap = AlbumArtCache.load(context, track)
    }

    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.linearGradient(listOf(SurfaceElevated, SurfaceCard)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = track.album,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = AppIcons.MusicNote,
                contentDescription = null,
                tint = AccentCyan.copy(alpha = 0.7f),
                modifier = Modifier.size((sizeDp * 0.5f).dp),
            )
        }
    }
}

@Composable
private fun AssistChipBadge(text: String) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            color = AccentCyan,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%d:%02d", min, sec)
}

private fun formatSemitones(st: Float): String {
    val rounded = (st * 10f).roundToInt() / 10f
    return if (rounded > 0f) "+$rounded st" else "$rounded st"
}
