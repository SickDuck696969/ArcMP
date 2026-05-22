package com.example.plainmusicplayer

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

// --- ARCUEID BRUNESTUD REMAKE THEME COLORS ---
private val ArcueidSweaterWhite = Color(0xFFFDFDFD)
private val ArcueidSkirtBlue = Color(0xFF0033A0)
private val ArcueidSoftBlue = Color(0xFFD6E4FF)
private val ArcueidTightsBlack = Color(0xFF1E1E24)
private val ArcueidHairGold = Color(0xFFE5B022)
private val ArcueidEyesRed = Color(0xFFD32F2F)
private val ArcueidCardGray = Color(0xFFF3F4F6)

private val ArcueidRemakeTheme = lightColorScheme(
    primary = ArcueidSkirtBlue,
    onPrimary = Color.White,
    primaryContainer = ArcueidSoftBlue,
    onPrimaryContainer = ArcueidTightsBlack,
    secondary = ArcueidSkirtBlue,
    tertiary = ArcueidHairGold,
    surface = ArcueidSweaterWhite,
    onSurface = ArcueidTightsBlack,
    surfaceVariant = ArcueidCardGray,
    onSurfaceVariant = ArcueidTightsBlack,
    error = ArcueidEyesRed,
    onError = Color.White,
    background = ArcueidSweaterWhite,
    onBackground = ArcueidTightsBlack
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = ArcueidRemakeTheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MusicApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicApp(viewModel: MusicViewModel = viewModel()) {
    val context = LocalContext.current

    val prefs = remember { context.getSharedPreferences("MusicAppPrefs", Context.MODE_PRIVATE) }
    val initialRealPage = remember { prefs.getInt("lastPageIndex", 0) }

    LaunchedEffect(Unit) { viewModel.loadSavedData(context) }

    val searchQuery by viewModel.searchQuery.collectAsState()
    val rawSongs by viewModel.allSongs.collectAsState()
    val playlists by viewModel.playlists.collectAsState()

    val currentSong by viewModel.currentSong.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val progress by viewModel.progress.collectAsState()
    val duration by viewModel.duration.collectAsState()
    val isShuffle by viewModel.isShuffle.collectAsState()
    val repeatMode by viewModel.repeatMode.collectAsState()
    val bgUri by viewModel.backgroundUri.collectAsState()

    var isDragging by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(0f) }

    var isSearchActive by remember { mutableStateOf(false) }
    var showPlaylistManager by remember { mutableStateOf(false) }
    var showPlaylistCreator by remember { mutableStateOf(false) }

    val totalRealPages = maxOf(1, playlists.size + 1)

    val startPage = remember(totalRealPages) {
        val base = Int.MAX_VALUE / 2
        base - (base % totalRealPages) + initialRealPage
    }

    val pagerState = rememberPagerState(initialPage = startPage, pageCount = { Int.MAX_VALUE })
    val coroutineScope = rememberCoroutineScope()

    var hasUserSwiped by remember { mutableStateOf(false) }
    var previousSettledPage by remember { mutableStateOf(initialRealPage) }

    if (pagerState.isScrollInProgress) {
        hasUserSwiped = true
    }

    LaunchedEffect(pagerState.settledPage) {
        val realPage = pagerState.settledPage % totalRealPages

        prefs.edit().putInt("lastPageIndex", realPage).apply()

        if (hasUserSwiped && realPage != previousSettledPage) {
            previousSettledPage = realPage

            val pageSongs = if (realPage == 0) rawSongs else {
                val playlist = playlists.getOrNull(realPage - 1)
                if (playlist != null) rawSongs.filter { it.uri.toString() in playlist.songUris } else emptyList()
            }

            if (pageSongs.isNotEmpty()) {
                viewModel.playSong(context, pageSongs.first(), pageSongs)
            }
            hasUserSwiped = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { viewModel.saveAndScanFolder(context, it) }
    }

    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.saveBackground(context, it) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(bgUri) {
                detectTapGestures(
                    onLongPress = {
                        if (bgUri != null) viewModel.clearBackground(context)
                        else backgroundPicker.launch(arrayOf("image/*"))
                    }
                )
            }
    ) {
        // --- MAIN SCREEN BACKGROUND ---
        if (bgUri != null) {
            AsyncImage(
                model = bgUri,
                contentDescription = "Background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Built-in fallback image
            Image(
                painter = painterResource(id = R.drawable.default_bg), // Change 'default_bg' to your file name
                contentDescription = "Default Background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // REDUCED: Darkened overlay opacity lowered from 0.6f to 0.35f
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                val currentRealPage = pagerState.currentPage % totalRealPages

                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.tertiary,
                        actionIconContentColor = Color.White
                    ),
                    title = {
                        if (isSearchActive) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { viewModel.searchQuery.value = it },
                                modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                                placeholder = { Text("Search (** for JP/CN)") },
                                singleLine = true,
                                // REDUCED: Search bar opacity lowered to let background show through
                                colors = OutlinedTextFieldDefaults.colors(
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            )
                        } else {
                            val titleText = if (currentRealPage == 0) "Root Folder" else playlists.getOrNull(currentRealPage - 1)?.name ?: "Unknown"
                            Text(titleText, fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            isSearchActive = !isSearchActive
                            if (!isSearchActive) viewModel.searchQuery.value = ""
                        }) {
                            Icon(if (isSearchActive) Icons.Rounded.Close else Icons.Rounded.Search, "Search")
                        }
                        IconButton(
                            onClick = { showPlaylistManager = true },
                            enabled = rawSongs.isNotEmpty()
                        ) {
                            Icon(Icons.Rounded.QueueMusic, "Playlists", tint = if (rawSongs.isNotEmpty()) Color.White else Color.Gray)
                        }
                        IconButton(onClick = { folderPicker.launch(null) }) { Icon(Icons.Rounded.Folder, "Open Folder") }
                    }
                )
            }
        ) { paddingValues ->
            Column(modifier = Modifier.fillMaxSize().padding(paddingValues).padding(horizontal = 16.dp)) {

                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                    val realPage = page % totalRealPages

                    val baseSongs = if (realPage == 0) rawSongs else {
                        val playlist = playlists.getOrNull(realPage - 1)
                        if (playlist != null) rawSongs.filter { it.uri.toString() in playlist.songUris } else emptyList()
                    }

                    val displaySongs = if (isSearchActive && searchQuery.isNotEmpty()) {
                        if (searchQuery == "**") baseSongs.filter { viewModel.cjkRegex.containsMatchIn(it.name) }
                        else baseSongs.filter { it.name.contains(searchQuery, true) }
                    } else baseSongs

                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(displaySongs) { song ->
                            val isCurrent = (song == currentSong)
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable { viewModel.playSong(context, song, baseSongs) },
                                // REDUCED: Song list card opacities lowered significantly
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                                )
                            ) {
                                Text(
                                    text = song.name.removeSuffix(".mp3"),
                                    modifier = Modifier.padding(16.dp),
                                    color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (currentSong != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                        elevation = CardDefaults.cardElevation(8.dp),
                        // REDUCED: Bottom player card opacity lowered to 0.65f
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = currentSong!!.name.removeSuffix(".mp3"), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(modifier = Modifier.height(8.dp))
                            val displayProgress = if (isDragging) sliderValue else progress.toFloat()
                            val maxDuration = duration.toFloat().coerceAtLeast(1f)
                            val safeProgress = displayProgress.coerceIn(0f, maxDuration)

                            Slider(
                                value = safeProgress,
                                onValueChange = { isDragging = true; sliderValue = it },
                                onValueChangeFinished = { isDragging = false; viewModel.seekTo(context, sliderValue.toInt()) },
                                valueRange = 0f..maxDuration,
                                modifier = Modifier.fillMaxWidth(),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.tertiary,
                                    activeTrackColor = MaterialTheme.colorScheme.tertiary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                                )
                            )

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(text = viewModel.formatTime(displayProgress.toInt()), style = MaterialTheme.typography.bodySmall)
                                Text(text = viewModel.formatTime(duration), style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {

                                IconButton(onClick = { viewModel.toggleShuffle() }) {
                                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (isShuffle) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { viewModel.playPrevious(context) }) { Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(36.dp)) }

                                FloatingActionButton(
                                    onClick = { viewModel.togglePlayPause(context) },
                                    modifier = Modifier.size(56.dp),
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ) {
                                    Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", modifier = Modifier.size(32.dp))
                                }

                                IconButton(onClick = { viewModel.playNext(context) }) { Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(36.dp)) }
                                IconButton(onClick = { viewModel.toggleRepeat() }) {
                                    val repeatIcon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
                                    Icon(repeatIcon, "Repeat", tint = if (repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPlaylistManager) {
        val currentRealPage = pagerState.currentPage % totalRealPages

        AlertDialog(
            onDismissRequest = { showPlaylistManager = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Playlists", modifier = Modifier.weight(1f))
                    IconButton(onClick = { showPlaylistCreator = true }) { Icon(Icons.Rounded.Add, "New Playlist") }
                }
            },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {

                    item {
                        val isRootSelected = currentRealPage == 0
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isRootSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable {
                                    coroutineScope.launch {
                                        hasUserSwiped = true
                                        val targetPage = pagerState.currentPage - (pagerState.currentPage % totalRealPages)
                                        pagerState.animateScrollToPage(targetPage)
                                        showPlaylistManager = false
                                    }
                                }
                                .padding(vertical = 12.dp, horizontal = 12.dp)
                        ) {
                            Text(
                                text = "Root Folder",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isRootSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (isRootSelected) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Active", tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    }

                    itemsIndexed(playlists) { index, playlist ->
                        var showDeleteConfirm by remember { mutableStateOf(false) }
                        val isPlaylistSelected = currentRealPage == (index + 1)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isPlaylistSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = {
                                            coroutineScope.launch {
                                                hasUserSwiped = true
                                                val targetPage = pagerState.currentPage - (pagerState.currentPage % totalRealPages) + (index + 1)
                                                pagerState.animateScrollToPage(targetPage)
                                                showPlaylistManager = false
                                            }
                                        },
                                        onLongPress = { showDeleteConfirm = true }
                                    )
                                }
                                .padding(vertical = 12.dp, horizontal = 12.dp)
                        ) {
                            Text(
                                text = playlist.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isPlaylistSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            if (isPlaylistSelected) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Active", tint = MaterialTheme.colorScheme.tertiary)
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))

                        if (showDeleteConfirm) {
                            AlertDialog(
                                onDismissRequest = { showDeleteConfirm = false },
                                title = { Text("Delete Playlist") },
                                text = { Text("Are you sure you want to delete '${playlist.name}'?") },
                                confirmButton = {
                                    TextButton(onClick = {
                                        viewModel.deletePlaylist(context, playlist.id)
                                        showDeleteConfirm = false
                                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                                },
                                dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPlaylistManager = false }) { Text("Close") } }
        )
    }

    if (showPlaylistCreator) {
        Dialog(
            onDismissRequest = { showPlaylistCreator = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 1. Draw the background image directly inside the Dialog!
                // --- DIALOG BACKGROUND ---
                if (bgUri != null) {
                    AsyncImage(
                        model = bgUri,
                        contentDescription = "Background",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Built-in fallback image
                    Image(
                        painter = painterResource(id = R.drawable.default_bg), // Change 'default_bg' to your file name
                        contentDescription = "Default Background",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // 2. Same frosted dimming layer as the main screen
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))

                // 3. The Creator UI with a Transparent Surface
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Transparent // Transparent so the image shines through
                ) {
                    var creatorName by remember { mutableStateOf("") }
                    var creatorSearch by remember { mutableStateOf("") }
                    var selectedUris by remember { mutableStateOf(setOf<String>()) }

                    val creatorFiltered = remember(creatorSearch, rawSongs) {
                        if (creatorSearch.isEmpty()) rawSongs
                        else if (creatorSearch == "**") rawSongs.filter { viewModel.cjkRegex.containsMatchIn(it.name) }
                        else rawSongs.filter { it.name.contains(creatorSearch, true) }
                    }

                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { showPlaylistCreator = false }) { Icon(Icons.Rounded.Close, "Cancel", tint = Color.White) }
                            Text("New Playlist", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.weight(1f).padding(start = 8.dp))

                            Button(
                                onClick = {
                                    viewModel.createPlaylist(context, creatorName, selectedUris)
                                    showPlaylistCreator = false
                                },
                                enabled = creatorName.isNotBlank() && selectedUris.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                )
                            ) { Text("Save") }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        OutlinedTextField(
                            value = creatorName,
                            onValueChange = { creatorName = it },
                            label = { Text("Playlist Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                                focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                            )
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedTextField(
                            value = creatorSearch,
                            onValueChange = { creatorSearch = it },
                            label = { Text("Search Songs") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                                focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(creatorFiltered) { song ->
                                val isSelected = song.uri.toString() in selectedUris
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clickable {
                                            selectedUris = if (isSelected) selectedUris - song.uri.toString()
                                            else selectedUris + song.uri.toString()
                                        },
                                    colors = CardDefaults.cardColors(
                                        // MATCHING MAIN SCREEN: Deep blue when selected, frosted white when not
                                        containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            song.name.removeSuffix(".mp3"),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            // MATCHING MAIN SCREEN: White text on blue background
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (isSelected) {
                                            // Keeps the gold checkmark!
                                            Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.tertiary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}