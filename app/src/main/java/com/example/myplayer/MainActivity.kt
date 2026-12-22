package com.example.myplayer

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { RoyalTheme { App() } }
    }
}

private val permissions = if (Build.VERSION.SDK_INT >= 33)
    arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

@Composable
private fun App() {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    fun allowed() = permissions.all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
    var granted by remember { mutableStateOf(allowed()) }
    val ask = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = allowed() }
    LaunchedEffect(Unit) { if (!granted) ask.launch(permissions) }

    var controller by remember { mutableStateOf<MediaController?>(null) }
    var nowPlaying by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            if (!future.isCancelled) {
                val c = future.get()
                fun sync() {
                    nowPlaying = c.mediaMetadata.title?.toString() ?: ""
                    playing = c.isPlaying
                }
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = sync()
                })
                sync()
                controller = c
            }
        }, context.mainExecutor)
        onDispose { MediaController.releaseFuture(future) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = { RoyalHeader() },
        bottomBar = {
            Column {
                if (nowPlaying.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(nowPlaying, Modifier.weight(1f), maxLines = 1)
                        TextButton(onClick = { controller?.seekToPrevious() }) { Text("السابق") }
                        TextButton(onClick = {
                            controller?.let { if (it.isPlaying) it.pause() else it.play() }
                        }) { Text(if (playing) "إيقاف" else "تشغيل") }
                        TextButton(onClick = { controller?.seekToNext() }) { Text("التالي") }
                    }
                }
                NavigationBar {
                    listOf("🎬" to "الفيديو", "🎵" to "الموسيقى", "💾" to "الحالات")
                        .forEachIndexed { i, (icon, label) ->
                            NavigationBarItem(
                                selected = tab == i,
                                onClick = { tab = i },
                                icon = { Text(icon) },
                                label = { Text(label) }
                            )
                        }
                }
            }
        }
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when {
            tab == 2 -> StatusScreen(modifier)
            !granted -> Column(modifier.padding(16.dp)) {
                Text("يحتاج التطبيق إذن الوصول إلى الفيديو والصوت.")
                Button(onClick = { ask.launch(permissions) }) { Text("منح الإذن") }
            }
            tab == 0 -> VideoScreen(modifier)
            else -> MusicScreen(modifier) { list, index ->
                controller?.run {
                    setMediaItems(list.map {
                        MediaItem.Builder()
                            .setUri(it.uri)
                            .setMediaId(it.uri.toString())
                            .setMediaMetadata(MediaMetadata.Builder().setTitle(it.title).build())
                            .build()
                    }, index, 0L)
                    prepare()
                    play()
                }
            }
        }
    }
}

@Composable
private fun rememberMedia(video: Boolean, refreshSignal: Int): List<Media> {
    val context = LocalContext.current
    var list by remember(video) { mutableStateOf(emptyList<Media>()) }
    LaunchedEffect(video, refreshSignal) {
        list = withContext(Dispatchers.IO) { loadMedia(context, video) }
    }
    return list
}

@Composable
private fun VideoScreen(modifier: Modifier) {
    val context = LocalContext.current
    MediaLibraryScreen(modifier, isVideo = true) { list, index ->
        VideoQueue.items = list
        context.startActivity(
            Intent(context, PlayerActivity::class.java).setData(list[index].uri)
        )
    }
}

@Composable
private fun MusicScreen(modifier: Modifier, onPlay: (List<Media>, Int) -> Unit) {
    MediaLibraryScreen(modifier, isVideo = false, onPlay = onPlay)
}

@Composable
private fun MediaLibraryScreen(
    modifier: Modifier,
    isVideo: Boolean,
    onPlay: (List<Media>, Int) -> Unit
) {
    val context = LocalContext.current
    var refreshSignal by remember(isVideo) { mutableIntStateOf(0) }
    val all = rememberMedia(video = isVideo, refreshSignal = refreshSignal)
    var query by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("library") }
    var folder by remember { mutableStateOf<String?>(null) }
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    var playlists by remember(isVideo) { mutableStateOf(PlaylistStore.load(context, isVideo)) }
    var pendingMedia by remember { mutableStateOf<Media?>(null) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var streamUrl by remember { mutableStateOf("") }

    BackHandler(folder != null || selectedPlaylistId != null) {
        if (selectedPlaylistId != null) selectedPlaylistId = null else folder = null
    }

    val filtered = all.filter { media ->
        (folder == null || media.folder == folder) &&
            (media.title.contains(query.trim(), ignoreCase = true) ||
                media.folder.contains(query.trim(), ignoreCase = true))
    }
    val mediaByUri = all.associateBy { it.uri.toString() }
    val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }
    val playlistMedia = selectedPlaylist?.mediaUris.orEmpty().mapNotNull { uri ->
        mediaByUri[uri]
    }.filter { it.title.contains(query.trim(), ignoreCase = true) }

    fun createPlaylist(addMedia: Media? = null) {
        val created = PlaylistStore.create(context, isVideo, playlistName)
        if (created == null) {
            message = if (playlistName.isBlank()) "أدخل اسمًا للقائمة."
            else "توجد قائمة بهذا الاسم بالفعل."
            return
        }
        playlists = PlaylistStore.load(context, isVideo)
        if (addMedia != null) {
            playlists = PlaylistStore.add(context, created.id, addMedia, isVideo)
        }
        playlistName = ""
        showCreateDialog = false
        showPlaylistDialog = false
        pendingMedia = null
    }

    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            label = { Text("بحث في ${if (isVideo) "الفيديوهات" else "الموسيقى"}") },
            singleLine = true
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            FilterChip(
                selected = section == "library",
                onClick = { section = "library"; folder = null; selectedPlaylistId = null },
                label = { Text("الملفات (${all.size})") }
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = section == "folders",
                onClick = { section = "folders"; folder = null; selectedPlaylistId = null },
                label = { Text("المجلدات") }
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = section == "playlists",
                onClick = { section = "playlists"; folder = null; selectedPlaylistId = null },
                label = { Text("قوائم التشغيل (${playlists.size})") }
            )
        }
        TextButton(
            onClick = { refreshSignal++ },
            modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)
        ) { Text("تحديث المكتبة") }
        if (isVideo) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = streamUrl,
                    onValueChange = { streamUrl = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("رابط بث مباشر") },
                    singleLine = true
                )
                TextButton(
                    enabled = streamUrl.trim().startsWith("http"),
                    onClick = { onPlay(listOf(Media(Uri.parse(streamUrl.trim()), streamUrl.trim(), "", 0)), 0) }
                ) { Text("تشغيل") }
            }
        }
        if (section == "playlists" && selectedPlaylistId == null) {
            TextButton(
                onClick = { playlistName = ""; showCreateDialog = true },
                modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)
            ) { Text("+ قائمة تشغيل") }
        }
        LazyColumn(Modifier.weight(1f)) {
            when {
                section == "folders" && folder == null && query.isBlank() -> {
                    val folders = all.groupBy { it.folder }.toList()
                    if (folders.isEmpty()) {
                        item { Text("لا توجد ملفات وسائط.", Modifier.padding(24.dp)) }
                    } else {
                        items(folders, key = { it.first }) { (name, media) ->
                            ListItem(
                                headlineContent = { Text("📁 $name") },
                                supportingContent = {
                                    Text("${media.size} ${if (isVideo) "فيديو" else "مقطع صوتي"}")
                                },
                                modifier = Modifier.clickable { folder = name }
                            )
                        }
                    }
                }
                section == "playlists" && selectedPlaylistId == null -> {
                    if (playlists.isEmpty()) {
                        item { Text("أنشئ قائمة تشغيل لإضافة ملفاتك إليها.", Modifier.padding(24.dp)) }
                    }
                    items(playlists, key = { it.id }) { playlist ->
                        ListItem(
                            headlineContent = { Text("♫ ${playlist.name}") },
                            supportingContent = {
                                val availableCount = playlist.mediaUris.count { it in mediaByUri }
                                Text("$availableCount عنصر")
                            },
                            modifier = Modifier.clickable { selectedPlaylistId = playlist.id },
                            trailingContent = {
                                if (playlist.mediaUris.any { it in mediaByUri }) {
                                    TextButton(
                                        onClick = {
                                            val items = playlist.mediaUris.mapNotNull(mediaByUri::get)
                                            if (items.isNotEmpty()) onPlay(items, 0)
                                        }
                                    ) { Text("تشغيل") }
                                }
                            }
                        )
                    }
                }
                else -> {
                    val shown = if (section == "playlists") playlistMedia else filtered
                    if (selectedPlaylistId != null) {
                        item {
                            TextButton(
                                onClick = { selectedPlaylistId = null },
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) { Text("‹ قوائم التشغيل") }
                        }
                    } else if (folder != null) {
                        item {
                            TextButton(
                                onClick = { folder = null },
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) { Text("‹ المجلدات") }
                        }
                    }
                    if (shown.isEmpty()) {
                        item {
                            Text(
                                when {
                                    section == "playlists" && selectedPlaylistId == null ->
                                        "لا توجد قوائم تشغيل بعد."
                                    selectedPlaylistId != null -> "لا توجد ملفات متاحة في هذه القائمة."
                                    query.isNotBlank() -> "لا توجد نتائج مطابقة."
                                    else -> "لا توجد ملفات وسائط."
                                },
                                Modifier.fillMaxWidth().padding(24.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(shown, key = { it.uri.toString() }) { media ->
                        ListItem(
                            headlineContent = { Text(media.title, maxLines = 1) },
                            supportingContent = {
                                Text("${media.folder} • ${formatTime(media.durationMs)}")
                            },
                            modifier = Modifier.clickable {
                                onPlay(shown, shown.indexOf(media))
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (selectedPlaylistId != null) {
                                        TextButton(
                                            onClick = {
                                                selectedPlaylistId?.let { playlistId ->
                                                    playlists = PlaylistStore.remove(
                                                        context, playlistId, media.uri.toString()
                                                    ).filter { it.isVideo == isVideo }
                                                }
                                            }
                                        ) { Text("إزالة") }
                                    }
                                    TextButton(
                                        onClick = {
                                            pendingMedia = media
                                            showPlaylistDialog = true
                                        }
                                    ) { Text(if (selectedPlaylistId != null) "إضافة" else "+ قائمة") }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false; pendingMedia = null },
            title = { Text("إضافة إلى قائمة تشغيل") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    playlists.forEach { playlist ->
                        TextButton(
                            onClick = {
                                pendingMedia?.let {
                                    playlists = PlaylistStore.add(context, playlist.id, it, isVideo)
                                }
                                showPlaylistDialog = false
                                pendingMedia = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(playlist.name) }
                    }
                    OutlinedTextField(
                        value = playlistName,
                        onValueChange = { playlistName = it },
                        label = { Text("اسم قائمة جديدة") },
                        singleLine = true
                    )
                    TextButton(onClick = { createPlaylist(pendingMedia) }) {
                        Text("إنشاء وإضافة")
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showPlaylistDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("قائمة تشغيل جديدة") },
            text = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text("اسم القائمة") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { createPlaylist() }) { Text("إنشاء") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("إلغاء") }
            }
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("حسنًا") } }
        )
    }
}
