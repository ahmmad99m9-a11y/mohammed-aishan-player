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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
private fun rememberMedia(video: Boolean): List<Media> {
    val context = LocalContext.current
    var list by remember(video) { mutableStateOf(emptyList<Media>()) }
    LaunchedEffect(video) {
        list = withContext(Dispatchers.IO) { loadMedia(context, video) }
    }
    return list
}

@Composable
private fun VideoScreen(modifier: Modifier) {
    val context = LocalContext.current
    val all = rememberMedia(video = true)
    var folder by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    BackHandler(folder != null) { folder = null }

    fun play(list: List<Media>, uri: Uri) {
        VideoQueue.items = list
        context.startActivity(Intent(context, PlayerActivity::class.java).setData(uri))
    }

    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            label = { Text("بحث") }, singleLine = true
        )
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                url, { url = it }, Modifier.weight(1f),
                label = { Text("رابط بث مباشر") }, singleLine = true
            )
            TextButton(
                enabled = url.startsWith("http"),
                onClick = { play(emptyList(), Uri.parse(url.trim())) }
            ) { Text("تشغيل") }
        }
        val shown = all.filter {
            (folder == null || it.folder == folder) && it.title.contains(query, ignoreCase = true)
        }
        LazyColumn {
            if (folder == null && query.isEmpty()) {
                items(all.groupBy { it.folder }.toList(), key = { it.first }) { (name, videos) ->
                    ListItem(
                        headlineContent = { Text("📁 $name") },
                        supportingContent = { Text("${videos.size} فيديو") },
                        modifier = Modifier.clickable { folder = name }
                    )
                }
            } else {
                items(shown, key = { it.uri.toString() }) { item ->
                    ListItem(
                        headlineContent = { Text(item.title) },
                        supportingContent = { Text(formatTime(item.durationMs)) },
                        modifier = Modifier.clickable { play(shown, item.uri) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicScreen(modifier: Modifier, onPlay: (List<Media>, Int) -> Unit) {
    val songs = rememberMedia(video = false)
    LazyColumn(modifier.fillMaxSize()) {
        items(songs.size) { i ->
            ListItem(
                headlineContent = { Text(songs[i].title) },
                supportingContent = { Text("${songs[i].folder} • ${formatTime(songs[i].durationMs)}") },
                modifier = Modifier.clickable { onPlay(songs, i) }
            )
        }
    }
}
