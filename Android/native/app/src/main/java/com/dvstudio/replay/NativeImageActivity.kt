package com.dvstudio.replay

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.dvstudio.replay.model.FileCapabilities
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.storage.MimeSupport
import com.dvstudio.replay.storage.StorageRepository
import com.dvstudio.replay.ui.ZoomableImageView
import com.dvstudio.replay.util.ReplayLaunchExtras
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Centered-by-default Native Android Image Viewer with EXIF correction, zoom/pan/rotate,
 * info sheet, and explicit handoff into 360° panorama WebGL mode.
 */
class NativeImageActivity : AppCompatActivity() {

    private lateinit var repository: StorageRepository
    private lateinit var entry: FileEntry
    private lateinit var imageView: ZoomableImageView
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var subTitleView: TextView

    private var bitmapDimensions = ""
    private var chromeVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = StorageRepository(this)

        val backend = ReplayLaunchExtras.backendFromIntent(intent)
        val relPath = intent.getStringExtra(ReplayLaunchExtras.EXTRA_RELATIVE_PATH).orEmpty()
        val volumeId = intent.getStringExtra(ReplayLaunchExtras.EXTRA_VOLUME_ID) ?: "primary"
        val absOrUri = intent.getStringExtra(ReplayLaunchExtras.EXTRA_ABS_OR_URI).orEmpty()
        val name = intent.getStringExtra(ReplayLaunchExtras.EXTRA_NAME) ?: "Image"
        val mime = intent.getStringExtra(ReplayLaunchExtras.EXTRA_MIME) ?: "image/*"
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
        loadImage()
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.replay_bg))
        }

        imageView = ZoomableImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onZoomChanged = { zoom ->
                val zoomPct = (zoom * 100).toInt()
                subTitleView.text = listOf(bitmapDimensions, "$zoomPct%")
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
            }
            onSingleTap = {
                chromeVisible = !chromeVisible
                topBar.visibility = if (chromeVisible) View.VISIBLE else View.GONE
                bottomBar.visibility = if (chromeVisible) View.VISIBLE else View.GONE
            }
        }
        root.addView(imageView)

        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xD80B0E14.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        val backBtn = iconButton(R.drawable.ic_arrow_back, "Back to files") {
            finish()
        }

        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
        }
        val titleView = TextView(this).apply {
            text = entry.name
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        subTitleView = TextView(this).apply {
            text = "Loading…"
            textSize = 12f
            fontFeatureSettings = "tnum"
            setTextColor(ContextCompat.getColor(context, R.color.replay_text_secondary))
        }
        titleBox.addView(titleView)
        titleBox.addView(subTitleView)

        val infoBtn = iconButton(R.drawable.ic_info, "Image info") { showInfoSheet() }
        val shareBtn = iconButton(R.drawable.ic_share, "Share") {
            val intent = repository.buildExternalIntent(entry, true)
            if (intent != null) startActivity(Intent.createChooser(intent, "Share image"))
            else Toast.makeText(this, "Could not prepare share URI.", Toast.LENGTH_SHORT).show()
        }

        topBar.addView(backBtn)
        topBar.addView(titleBox)
        topBar.addView(infoBtn)
        topBar.addView(shareBtn)
        root.addView(topBar)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xD8141923.toInt())
            setPadding(dp(12), dp(8), dp(12), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        val fitBtn = actionButton("Fit") { imageView.resetFit() }
        val rotateBtn = actionButton("Rotate") { imageView.rotate90Clockwise() }
        val panoBtn = actionButton("360° View", accented = true) { launchPanoViewer() }
        val openWithBtn = actionButton("Open with") {
            val extIntent = repository.buildExternalIntent(entry, false)
            if (extIntent != null) startActivity(Intent.createChooser(extIntent, "Open image with"))
        }

        bottomBar.addView(fitBtn)
        bottomBar.addView(rotateBtn)
        bottomBar.addView(panoBtn)
        bottomBar.addView(openWithBtn)
        root.addView(bottomBar)

        setContentView(root)
    }

    private fun loadImage() {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { decodeCenteredBitmap() }
            if (result == null) {
                Toast.makeText(this@NativeImageActivity, "Unable to decode this image format.", Toast.LENGTH_LONG).show()
                subTitleView.text = "Decode failed"
                return@launch
            }
            bitmapDimensions = "${result.width}×${result.height}"
            subTitleView.text = "$bitmapDimensions · 100%"
            imageView.setImageBitmapCentered(result)
        }
    }

    private suspend fun decodeCenteredBitmap(): Bitmap? {
        val backend = repository.backendFor(entry.backend)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        backend.openInputStream(entry)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val maxDim = 4096
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = backend.openInputStream(entry)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null

        val exifOrientation = runCatching {
            backend.openInputStream(entry)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return decoded
        val matrix = Matrix().apply { postRotate(degrees) }
        return runCatching {
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated != decoded) decoded.recycle()
            rotated
        }.getOrDefault(decoded)
    }

    private fun launchPanoViewer() {
        val intent = Intent(this, WebViewerActivity::class.java).apply {
            ReplayLaunchExtras.putEntry(this, entry)
            putExtra(ReplayLaunchExtras.EXTRA_MODE, ReplayLaunchExtras.WEB_MODE_PANO_IMAGE)
            putExtra(ReplayLaunchExtras.EXTRA_PANO_DEFAULT, true)
        }
        startActivity(intent)
    }

    private fun showInfoSheet() {
        val dialog = BottomSheetDialog(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.replay_surface_elevated))
            }
        }
        fun row(label: String, value: String) {
            val t = TextView(this).apply {
                text = "$label: $value"
                textSize = 14f
                setTextColor(ContextCompat.getColor(context, R.color.replay_text_primary))
                setPadding(0, dp(6), 0, dp(6))
            }
            wrap.addView(t)
        }
        row("File", entry.name)
        row("Dimensions", bitmapDimensions.ifEmpty { "Unknown" })
        row("Size", MimeSupport.formatSize(entry.sizeBytes))
        row("MIME", entry.mimeType)
        row("Location", entry.relativePath.ifEmpty { entry.absolutePathOrUri })
        row("Storage Mode", entry.backend.displayLabel)
        row("Delete Protection", "Permanently disabled (read-safe preview)")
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

    private fun actionButton(label: String, accented: Boolean = false, onClick: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            setTextColor(
                ContextCompat.getColor(
                    context,
                    if (accented) R.color.replay_bg else R.color.replay_text_primary
                )
            )
            setBackgroundColor(
                ContextCompat.getColor(
                    context,
                    if (accented) R.color.replay_accent else R.color.replay_surface_elevated
                )
            )
            setOnClickListener { onClick() }
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
