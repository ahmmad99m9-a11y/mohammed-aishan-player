package com.example.myplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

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
                folder = c.getString(2) ?: "أخرى",
                durationMs = c.getLong(3)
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
