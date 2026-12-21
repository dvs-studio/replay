package com.dvstudio.replay

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileCategory
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.storage.MimeSupport
import com.dvstudio.replay.storage.StorageRepository
import com.dvstudio.replay.util.ReplayLaunchExtras
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

/**
 * Native Media3 ExoPlayer Video & Audio Viewer.
 * Plays standard videos centered with hardware decoding and offers an explicit 360° Sphere mode switch.
 */
class NativeMediaActivity : AppCompatActivity() {

    private lateinit var repository: StorageRepository
    private lateinit var entry: FileEntry
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var speedButton: MaterialButton
    private val speeds = floatArrayOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f)
    private var speedIndex = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = StorageRepository(this)

        val backend = ReplayLaunchExtras.backendFromIntent(intent)
        val relPath = intent.getStringExtra(ReplayLaunchExtras.EXTRA_RELATIVE_PATH).orEmpty()
        val volumeId = intent.getStringExtra(ReplayLaunchExtras.EXTRA_VOLUME_ID) ?: "primary"
        val absOrUri = intent.getStringExtra(ReplayLaunchExtras.EXTRA_ABS_OR_URI).orEmpty()
        val name = intent.getStringExtra(ReplayLaunchExtras.EXTRA_NAME) ?: "Media"
        val mime = intent.getStringExtra(ReplayLaunchExtras.EXTRA_MIME) ?: "*/*"
        val size = intent.getLongExtra(ReplayLaunchExtras.EXTRA_SIZE, 0L)
        val modified = intent.getLongExtra(ReplayLaunchExtras.EXTRA_MODIFIED, 0L)

        entry = FileEntry(
            id = absOrUri,
            backend = backend,
            relativePath = relPath,
            absolutePathOrUri = absOrUri,
            name = name,
            extension = MimeSupport.extensionOf(name),
            mimeType = mime,
            isDirectory = false,
            sizeBytes = size,
            lastModifiedMillis = modified,
            category = MimeSupport.classify(name, false, mime),
            capabilities = FileCapabilities(true, false, false, false, false),
            volumeId = volumeId
        )

        buildUi()
        initPlayer()
    }

    private fun buildUi() {
        val isAudio = entry.category == FileCategory.AUDIO
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_bg))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val backBtn = iconButton(R.drawable.ic_arrow_back, "Back to files") { finish() }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        }
        val titleView = TextView(this).apply {
            text = entry.name
            textSize = 15f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        val subView = TextView(this).apply {
            text = listOf(
                if (isAudio) "Audio" else "Video",
                entry.extension.uppercase(),
                MimeSupport.formatSize(entry.sizeBytes)
            ).filter { it.isNotEmpty() }.joinToString(" · ")
            textSize = 12f
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_secondary))
        }
        titleCol.addView(titleView)
        titleCol.addView(subView)

        speedButton = MaterialButton(this).apply {
            text = "1.0×"
            isAllCaps = false
            textSize = 12.5f
            minHeight = dp(48)
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
            setOnClickListener {
                speedIndex = (speedIndex + 1) % speeds.size
                val rate = speeds[speedIndex]
                text = "${rate}×"
                player?.playbackParameters = PlaybackParameters(rate)
            }
        }

        val infoBtn = iconButton(R.drawable.ic_info, "Media info") { showInfoSheet() }
        val shareBtn = iconButton(R.drawable.ic_share, "Share") {
            val shareIntent = repository.buildExternalIntent(entry, true)
            if (shareIntent != null) startActivity(Intent.createChooser(shareIntent, "Share media"))
        }

        topBar.addView(backBtn)
        topBar.addView(titleCol)
        topBar.addView(speedButton)
        topBar.addView(infoBtn)
        topBar.addView(shareBtn)
        root.addView(topBar)

        val stage = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(0xFF000000.toInt())
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            useController = true
            controllerShowTimeoutMs = if (isAudio) 0 else 3500
            controllerHideOnTouch = !isAudio
        }
        stage.addView(playerView)

        if (isAudio) {
            val audioBadge = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
                setPadding(dp(24), dp(24), dp(24), dp(80))
            }
            val artIcon = ImageView(this).apply {
                val sz = dp(96)
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                setImageResource(R.drawable.ic_audio)
                setColorFilter(ContextCompat.getColor(context, R.color.replay_accent))
                setPadding(dp(22), dp(22), dp(22), dp(22))
                background = GradientDrawable().apply {
                    cornerRadius = dp(24).toFloat()
                    setColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
                    setStroke(dp(1), ContextCompat.getColor(context, R.color.replay_border))
                }
            }
            val trackName = TextView(this).apply {
                text = entry.name
                textSize = 17f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(4))
            }
            audioBadge.addView(artIcon)
            audioBadge.addView(trackName)
            stage.addView(audioBadge)
        }

        root.addView(stage)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface))
            setPadding(dp(12), dp(8), dp(12), dp(10))
        }

        if (!isAudio) {
            val panoBtn = MaterialButton(this).apply {
                text = "360° Sphere View"
                isAllCaps = false
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) }
                setTextColor(ContextCompat.getColor(context, R.color.replay_bg))
                setBackgroundColor(ContextCompat.getColor(context, R.color.replay_accent))
                setOnClickListener {
                    player?.pause()
                    val webIntent = Intent(this@NativeMediaActivity, WebViewerActivity::class.java).apply {
                        ReplayLaunchExtras.putEntry(this, entry)
                        putExtra(ReplayLaunchExtras.EXTRA_MODE, ReplayLaunchExtras.WEB_MODE_PANO_VIDEO)
                        putExtra(ReplayLaunchExtras.EXTRA_PANO_DEFAULT, true)
                    }
                    startActivity(webIntent)
                }
            }
            bottomBar.addView(panoBtn)
        }

        val openWithBtn = MaterialButton(this).apply {
            text = "Open with…"
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
            setOnClickListener {
                val extIntent = repository.buildExternalIntent(entry, false)
                if (extIntent != null) startActivity(Intent.createChooser(extIntent, "Open media with"))
            }
        }
        bottomBar.addView(openWithBtn)

        root.addView(bottomBar)
        setContentView(root)
    }

    private fun initPlayer() {
        val uri = repository.shareableUriFor(entry)
        if (uri == null) {
            Toast.makeText(this, "Could not open media URI.", Toast.LENGTH_LONG).show()
            return
        }
        val exo = ExoPlayer.Builder(this).build()
        player = exo
        playerView.player = exo
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(
                    this@NativeMediaActivity,
                    "Playback error: ${error.localizedMessage ?: "Unsupported codec"}. Try Open with…",
                    Toast.LENGTH_LONG
                ).show()
            }
        })
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun showInfoSheet() {
        val dialog = BottomSheetDialog(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
        }
        fun row(label: String, value: String) {
            wrap.addView(TextView(this).apply {
                text = "$label: $value"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
                setPadding(0, dp(6), 0, dp(6))
            })
        }
        row("File", entry.name)
        row("Size", MimeSupport.formatSize(entry.sizeBytes))
        row("MIME", entry.mimeType)
        row("Location", entry.relativePath.ifEmpty { entry.absolutePathOrUri })
        row("Engine", "Media3 ExoPlayer")
        row("Delete Protection", "Permanently disabled")
        dialog.setContentView(wrap)
        dialog.show()
    }

    private fun iconButton(resId: Int, desc: String, onClick: () -> Unit): ImageButton =
        ImageButton(this).apply {
            val sz = dp(48)
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            setImageResource(resId)
            setColorFilter(ContextCompat.getColor(context, R.color.replay_text_primary))
            setBackgroundColor(0x00000000)
            contentDescription = desc
            setOnClickListener { onClick() }
        }

    override fun onPause() {
        super.onPause()
        player?.pause()
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
