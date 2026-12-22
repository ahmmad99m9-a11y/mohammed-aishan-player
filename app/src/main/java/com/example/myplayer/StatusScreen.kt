package com.example.myplayer

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Status(val uri: Uri, val name: String, val mime: String)

private val whatsappFolders = listOf(
    "واتساب" to "primary:Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
    "واتساب للأعمال" to "primary:Android/media/com.whatsapp.w4b/WhatsApp Business/Media/.Statuses"
)

private fun listStatuses(context: Context, tree: Uri): List<Status> =
    DocumentFile.fromTreeUri(context, tree)?.listFiles().orEmpty()
        .sortedByDescending { it.lastModified() }
        .mapNotNull { file ->
            val mime = file.type ?: return@mapNotNull null
            if (!mime.startsWith("video/") && !mime.startsWith("image/")) null
            else Status(file.uri, file.name ?: "status", mime)
        }

private fun save(context: Context, status: Status): Boolean {
    val video = status.mime.startsWith("video/")
    val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, status.name)
        put(MediaStore.MediaColumns.MIME_TYPE, status.mime)
        put(
            MediaStore.MediaColumns.RELATIVE_PATH,
            (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/SavedStatus"
        )
    }
    val resolver = context.contentResolver
    var target: Uri? = null
    return try {
        target = resolver.insert(collection, values) ?: return false
        resolver.openInputStream(status.uri)!!.use { input ->
            resolver.openOutputStream(target)!!.use { input.copyTo(it) }
        }
        true
    } catch (e: Exception) {
        target?.let { resolver.delete(it, null, null) }
        false
    }
}

@Composable
fun StatusScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("status", Context.MODE_PRIVATE) }
    var tree by remember { mutableStateOf(prefs.getString("tree", null)?.let(Uri::parse)) }
    var statuses by remember { mutableStateOf(emptyList<Status>()) }
    var refresh by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString("tree", uri.toString()).apply()
            tree = uri
            refresh++
        }
    }

    LaunchedEffect(tree, refresh) {
        statuses = withContext(Dispatchers.IO) {
            tree?.let { runCatching { listStatuses(context, it) }.getOrNull() }.orEmpty()
        }
    }

    Column(modifier.fillMaxSize().padding(8.dp)) {
        Text("شاهد الحالة في واتساب أولاً، ثم اختر المجلد واضغط «استخدام هذا المجلد».")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            whatsappFolders.forEach { (label, path) ->
                Button(onClick = {
                    picker.launch(
                        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", path)
                    )
                }) { Text(label) }
            }
            TextButton(onClick = { refresh++ }) { Text("تحديث") }
        }
        LazyColumn {
            items(statuses, key = { it.uri.toString() }) { status ->
                val video = status.mime.startsWith("video/")
                ListItem(
                    headlineContent = { Text(if (video) "🎬 حالة فيديو" else "🖼 حالة صورة") },
                    supportingContent = { Text(status.name) },
                    modifier = Modifier.clickable {
                        if (video) {
                            VideoQueue.items = emptyList()
                        }
                        val intent = Intent(Intent.ACTION_VIEW)
                            .setDataAndType(status.uri, status.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (video) intent.setClass(context, PlayerActivity::class.java)
                        runCatching { context.startActivity(intent) }
                    },
                    trailingContent = {
                        Button(onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { save(context, status) }
                                Toast.makeText(
                                    context, if (ok) "تم الحفظ" else "فشل الحفظ", Toast.LENGTH_SHORT
                                ).show()
                            }
                        }) { Text("حفظ") }
                    }
                )
            }
        }
    }
}
