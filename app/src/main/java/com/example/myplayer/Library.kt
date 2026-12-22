package com.example.myplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Media(
    val uri: Uri,
    val title: String,
    val folder: String,
    val durationMs: Long
)

fun loadMedia(context: Context, video: Boolean): List<Media> {
    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.DURATION
    )
    val result = mutableListOf<Media>()
    context.contentResolver.query(
        base, columns, null, null, "${MediaStore.MediaColumns.DISPLAY_NAME} COLLATE NOCASE"
    )?.use { c ->
        while (c.moveToNext()) {
            result += Media(
                uri = ContentUris.withAppendedId(base, c.getLong(0)),
                title = c.getString(1) ?: "بدون اسم",
                folder = c.getString(3)?.trimEnd('/')?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() } ?: c.getString(2) ?: "أخرى",
                durationMs = c.getLong(4)
            )
        }
    }
    return result
}

fun formatTime(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    else "%d:%02d".format(s / 60, s % 60)
}

/** قائمة التشغيل الحالية للفيديو (تنتقل من الشاشة الرئيسية إلى المشغّل) */
object VideoQueue {
    var items: List<Media> = emptyList()
}

data class MediaPlaylist(
    val id: String,
    val name: String,
    val isVideo: Boolean,
    val mediaUris: List<String>
)

object PlaylistStore {
    private const val PREFERENCES = "media_playlists"
    private const val PLAYLISTS = "items"

    fun load(context: Context, isVideo: Boolean): List<MediaPlaylist> {
        return loadAll(context)
            .filter { it.isVideo == isVideo }
            .sortedBy { it.name.lowercase() }
    }

    fun create(context: Context, isVideo: Boolean, name: String): MediaPlaylist? {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return null
        val all = loadAll(context).toMutableList()
        if (all.any { it.isVideo == isVideo && it.name.equals(cleanName, ignoreCase = true) }) {
            return null
        }
        val playlist = MediaPlaylist(UUID.randomUUID().toString(), cleanName, isVideo, emptyList())
        all += playlist
        save(context, all)
        return playlist
    }

    fun add(context: Context, playlistId: String, media: Media, isVideo: Boolean): List<MediaPlaylist> {
        val all = loadAll(context).map { playlist ->
            if (playlist.id == playlistId && playlist.isVideo == isVideo &&
                media.uri.toString() !in playlist.mediaUris
            ) {
                playlist.copy(mediaUris = playlist.mediaUris + media.uri.toString())
            } else {
                playlist
            }
        }
        save(context, all)
        return load(context, isVideo)
    }

    fun remove(context: Context, playlistId: String, mediaUri: String): List<MediaPlaylist> {
        val all = loadAll(context).map { playlist ->
            if (playlist.id == playlistId) {
                playlist.copy(mediaUris = playlist.mediaUris - mediaUri)
            } else {
                playlist
            }
        }
        save(context, all)
        return all
    }

    private fun loadAll(context: Context): List<MediaPlaylist> {
        val json = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(PLAYLISTS, "[]") ?: "[]"
        val array = JSONArray(json)
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val uris = item.optJSONArray("mediaUris") ?: JSONArray()
            MediaPlaylist(
                id = item.optString("id"),
                name = item.optString("name"),
                isVideo = item.optBoolean("isVideo"),
                mediaUris = (0 until uris.length()).mapNotNull { uris.optString(it) }
            )
        }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    private fun save(context: Context, playlists: List<MediaPlaylist>) {
        val array = JSONArray()
        playlists.forEach { playlist ->
            val uris = JSONArray()
            playlist.mediaUris.forEach(uris::put)
            array.put(
                JSONObject()
                    .put("id", playlist.id)
                    .put("name", playlist.name)
                    .put("isVideo", playlist.isVideo)
                    .put("mediaUris", uris)
            )
        }
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(PLAYLISTS, array.toString())
            .apply()
    }
}
