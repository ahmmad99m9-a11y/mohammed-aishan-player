package com.example.myplayer

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var topBar: LinearLayout
    private lateinit var hint: TextView
    private lateinit var unlockButton: Button
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val positions by lazy { getSharedPreferences("positions", MODE_PRIVATE) }
    private var locked = false

    private val pickSubtitle =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) addSubtitle(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        // الانتقال إلى مفكك ترميز بديل إذا فشل الأول
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(attributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()

        buildUi()
        hideSystemBars()

        val external = intent.data
        val queue = VideoQueue.items
        val items: List<MediaItem>
        var start = 0
        if (external != null && queue.none { it.uri == external }) {
            items = listOf(MediaItem.fromUri(external))
        } else {
            items = queue.map { MediaItem.Builder().setUri(it.uri).setMediaId(it.uri.toString()).build() }
            start = queue.indexOfFirst { it.uri == external }.coerceAtLeast(0)
        }
        if (items.isEmpty()) { finish(); return }

        // استئناف من آخر موضع، سواء بعد إعادة إنشاء الشاشة أو فتح الفيديو من جديد
        start = savedInstanceState?.getInt("index", start)?.coerceIn(0, items.lastIndex) ?: start
        player.setMediaItems(items, start, positions.getLong(key(items[start]), 0L))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    val saved = item?.let { positions.getLong(key(it), 0L) } ?: 0L
                    if (saved > 0) player.seekTo(saved)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
            ) {
                val old = oldPosition.mediaItem ?: return
                if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                    val ended = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                    positions.edit().putLong(key(old), if (ended) 0L else oldPosition.positionMs).apply()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                showHint("تعذّر تشغيل الملف: ${error.errorCodeName}")
            }
        })
        player.prepare()
        player.play()
    }

    private fun key(item: MediaItem) = item.localConfiguration?.uri.toString()

    private fun savePosition() {
        val item = player.currentMediaItem ?: return
        val done = player.duration > 0 && player.currentPosition > player.duration - 3000
        positions.edit().putLong(key(item), if (done) 0L else player.currentPosition).apply()
    }

    private fun button(label: String, action: (Button) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        setOnClickListener { action(this) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        view = PlayerView(this).apply {
            player = this@PlayerActivity.player
            setShowSubtitleButton(true)
            setBackgroundColor(Color.BLACK)
        }

        var mode = 0
        val modes = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "ملاءمة",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "قص",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "تمديد"
        )
        topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(button("قفل") { setLocked(true) })
            addView(button("ملاءمة") {
                mode = (mode + 1) % modes.size
                view.resizeMode = modes[mode].first
                it.text = modes[mode].second
            })
            addView(button("تدوير") {
                requestedOrientation =
                    if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            })
            addView(button("ترجمة") { pickSubtitle.launch(arrayOf("*/*")) })
            addView(button("نافذة") {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            })
        }
        hint = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(32, 16, 32, 16)
            visibility = View.GONE
        }
        unlockButton = button("فتح القفل") { setLocked(false) }.apply { visibility = View.GONE }

        val root = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(view, FrameLayout.LayoutParams(-1, -1))
            addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(unlockButton, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
        }
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
            topBar.visibility = if (locked) View.GONE else it
        })
        setContentView(root)
        setupGestures()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        var direction = 0 // 0 لم يتحدد، 1 أفقي، 2 عمودي
        var startPosition = 0L
        var startVolume = 0
        var startBrightness = 0.5f
        var target = -1L

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                direction = 0
                target = -1L
                startPosition = player.currentPosition
                startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                startBrightness = window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!locked) {
                    if (view.isControllerFullyVisible) view.hideController() else view.showController()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (locked) return true
                when {
                    e.x < view.width / 3f -> { player.seekBack(); showHint("-10 ث") }
                    e.x > view.width * 2 / 3f -> { player.seekForward(); showHint("+10 ث") }
                    else -> if (player.isPlaying) player.pause() else player.play()
                }
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (locked || e1 == null || e2.pointerCount > 1) return true
                val moveX = e2.x - e1.x
                val moveY = e1.y - e2.y
                if (direction == 0) direction = if (abs(moveX) > abs(moveY)) 1 else 2
                if (direction == 1) {
                    if (player.duration <= 0) return true
                    // عرض الشاشة كاملاً = دقيقتان
                    target = (startPosition + (moveX / view.width * 120_000).toLong())
                        .coerceIn(0L, player.duration)
                    showHint("${formatTime(target)} / ${formatTime(player.duration)}")
                } else {
                    val change = moveY / view.height
                    if (e1.x < view.width / 2f) {
                        val level = (startBrightness + change).coerceIn(0.01f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = level }
                        showHint("السطوع ${(level * 100).toInt()}%")
                    } else {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val level = (startVolume + change * max).toInt().coerceIn(0, max)
                        audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
                        showHint("الصوت ${level * 100 / max}%")
                    }
                }
                return true
            }
        })

        view.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && target >= 0) {
                player.seekTo(target)
                target = -1L
            }
            true
        }
    }

    private val hideHint = Runnable { hint.visibility = View.GONE }

    private fun showHint(text: String) {
        hint.text = text
        hint.visibility = View.VISIBLE
        hint.removeCallbacks(hideHint)
        hint.postDelayed(hideHint, 900)
    }

    private fun setLocked(value: Boolean) {
        locked = value
        view.useController = !value
        topBar.visibility = if (value) View.GONE else View.VISIBLE
        unlockButton.visibility = if (value) View.VISIBLE else View.GONE
        if (!value) view.showController()
    }

    /** يحوّل ملفات الترجمة العربية القديمة (Windows-1256) إلى UTF-8 */
    private fun toUtf8(uri: Uri, extension: String): Uri? {
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val utf16 = bytes.size > 1 &&
            ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
             (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()))
        val text = if (utf16) String(bytes, Charsets.UTF_16) else try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            String(bytes, Charset.forName("windows-1256"))
        }
        val file = File(cacheDir, "subtitle_${System.currentTimeMillis()}.$extension")
        file.writeText(text)
        return Uri.fromFile(file)
    }

    private fun addSubtitle(uri: Uri) {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: ""
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = when (extension) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> { showHint("اختر ملف srt أو vtt أو ass"); return }
        }
        val local = toUtf8(uri, extension) ?: return
        val item = player.currentMediaItem ?: return
        val subtitle = MediaItem.SubtitleConfiguration.Builder(local)
            .setMimeType(mime)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        player.replaceMediaItem(index, item.buildUpon().setSubtitleConfigurations(listOf(subtitle)).build())
        player.seekTo(index, position)
        player.prepare()
        player.play()
    }

    private fun hideSystemBars() {
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        view.useController = !inPip && !locked
        if (inPip) {
            topBar.visibility = View.GONE
            unlockButton.visibility = View.GONE
        } else {
            unlockButton.visibility = if (locked) View.VISIBLE else View.GONE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", player.currentMediaItemIndex)
    }

    override fun onStop() {
        super.onStop()
        savePosition()
        player.pause()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}
