package com.dvstudio.replay.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.dvstudio.replay.R
import com.dvstudio.replay.model.FileCategory
import com.dvstudio.replay.model.FileEntry
import com.dvstudio.replay.storage.MimeSupport

class FileManagerAdapter(
    private val onItemClick: (FileEntry) -> Unit,
    private val onItemLongClick: (FileEntry) -> Unit,
    private val onMoreClick: (FileEntry) -> Unit
) : RecyclerView.Adapter<FileManagerAdapter.FileVH>() {

    private var items: List<FileEntry> = emptyList()
    private var isGrid: Boolean = false
    private var selectedIds: Set<String> = emptySet()
    private var selectionMode: Boolean = false

    fun submit(
        newItems: List<FileEntry>,
        gridMode: Boolean,
        selected: Set<String>,
        multiSelect: Boolean
    ) {
        items = newItems
        isGrid = gridMode
        selectedIds = selected
        selectionMode = multiSelect
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = if (isGrid) 1 else 0

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileVH {
        val ctx = parent.context
        val grid = viewType == 1
        val card = LinearLayout(ctx).apply {
            orientation = if (grid) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (grid) Gravity.START else Gravity.CENTER_VERTICAL
            val padH = dp(ctx, 12)
            val padV = dp(ctx, 10)
            setPadding(padH, padV, dp(ctx, 6), padV)
            layoutParams = ViewGroup.MarginLayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = if (grid) dp(ctx, 4) else dp(ctx, 2)
                setMargins(m, m, m, m)
            }
            minimumHeight = dp(ctx, 64)
        }

        val iconFrame = ImageView(ctx).apply {
            val size = dp(ctx, 42)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                if (!grid) marginEnd = dp(ctx, 12) else bottomMargin = dp(ctx, 8)
            }
            setPadding(dp(ctx, 9), dp(ctx, 9), dp(ctx, 9), dp(ctx, 9))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (grid) {
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        }

        val titleView = TextView(ctx).apply {
            textSize = 14.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.replay_text_primary))
            maxLines = if (grid) 2 else 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }

        val metaView = TextView(ctx).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(ctx, R.color.replay_text_secondary))
            fontFeatureSettings = "tnum"
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(ctx, 2)
            }
        }

        textCol.addView(titleView)
        textCol.addView(metaView)

        val moreBtn = ImageButton(ctx).apply {
            val btnSize = dp(ctx, 48)
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize)
            setImageResource(R.drawable.ic_more_vert)
            setColorFilter(ContextCompat.getColor(ctx, R.color.replay_text_secondary))
            background = selectableBorderless(ctx)
            contentDescription = "File options"
        }

        if (grid) {
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val spacer = View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            }
            topRow.addView(iconFrame)
            topRow.addView(spacer)
            topRow.addView(moreBtn)
            card.addView(topRow)
            card.addView(textCol)
        } else {
            card.addView(iconFrame)
            card.addView(textCol)
            card.addView(moreBtn)
        }

        return FileVH(card, iconFrame, titleView, metaView, moreBtn)
    }

    override fun onBindViewHolder(holder: FileVH, position: Int) {
        val entry = items[position]
        val ctx = holder.root.context
        val isSelected = entry.id in selectedIds

        holder.root.background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 12).toFloat()
            setColor(
                ContextCompat.getColor(
                    ctx,
                    if (isSelected) R.color.replay_accent_soft else R.color.replay_surface
                )
            )
            setStroke(
                dp(ctx, 1),
                ContextCompat.getColor(
                    ctx,
                    if (isSelected) R.color.replay_accent else R.color.replay_border
                )
            )
        }

        holder.titleView.text = entry.name
        holder.metaView.text = buildMetaLine(entry, isSelected)

        val (iconRes, tintColor, bgColor) = styleForCategory(ctx, entry.category)
        holder.iconView.setImageResource(iconRes)
        holder.iconView.setColorFilter(tintColor)
        holder.iconView.background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 10).toFloat()
            setColor(bgColor)
        }

        holder.moreBtn.visibility = if (selectionMode) View.GONE else View.VISIBLE

        holder.root.setOnClickListener { onItemClick(entry) }
        holder.root.setOnLongClickListener {
            onItemLongClick(entry)
            true
        }
        holder.moreBtn.setOnClickListener { onMoreClick(entry) }
    }

    private fun buildMetaLine(entry: FileEntry, isSelected: Boolean): String {
        val parts = mutableListOf<String>()
        if (isSelected) parts += "Selected"
        if (entry.isDirectory) {
            parts += "Folder"
        } else {
            parts += MimeSupport.formatSize(entry.sizeBytes)
            if (entry.extension.isNotEmpty()) {
                parts += entry.extension.uppercase()
            }
        }
        val date = MimeSupport.formatDate(entry.lastModifiedMillis)
        if (date.isNotEmpty()) parts += date
        return parts.joinToString(" · ")
    }

    private fun styleForCategory(ctx: Context, category: FileCategory): Triple<Int, Int, Int> {
        return when (category) {
            FileCategory.FOLDER -> Triple(
                R.drawable.ic_folder,
                ContextCompat.getColor(ctx, R.color.replay_accent),
                0x1A38BDF8
            )
            FileCategory.IMAGE -> Triple(
                R.drawable.ic_image,
                ContextCompat.getColor(ctx, R.color.replay_success),
                0x1A34D399
            )
            FileCategory.VIDEO -> Triple(
                R.drawable.ic_video,
                0xFF60A5FA.toInt(),
                0x1A60A5FA
            )
            FileCategory.AUDIO -> Triple(
                R.drawable.ic_audio,
                0xFFC084FC.toInt(),
                0x1AC084FC
            )
            FileCategory.MODEL_3D -> Triple(
                R.drawable.ic_model_3d,
                0xFF22D3EE.toInt(),
                0x1A22D3EE
            )
            FileCategory.HTML -> Triple(
                R.drawable.ic_html_code,
                ContextCompat.getColor(ctx, R.color.replay_warning),
                0x1AFBBF24
            )
            FileCategory.OTHER -> Triple(
                R.drawable.ic_file_generic,
                ContextCompat.getColor(ctx, R.color.replay_text_secondary),
                0x1A9AA6B8
            )
        }
    }

    private fun selectableBorderless(ctx: Context) = run {
        val out = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
        ContextCompat.getDrawable(ctx, out.resourceId)
    }

    private fun dp(ctx: Context, value: Int): Int =
        (value * ctx.resources.displayMetrics.density).toInt()

    class FileVH(
        val root: LinearLayout,
        val iconView: ImageView,
        val titleView: TextView,
        val metaView: TextView,
        val moreBtn: ImageButton
    ) : RecyclerView.ViewHolder(root)
}
