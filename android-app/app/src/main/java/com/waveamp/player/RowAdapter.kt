package com.waveamp.player

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView

/** One row of content in the main browsing screen. */
sealed class Row {
    data class Header(val title: String, val subtitle: String = "", val back: Boolean = false) : Row()
    data class TrackLine(val track: Track, val list: List<Track>, val queueIndex: Int = -1) : Row()
    data class Card(val title: String, val subtitle: String, val hue: Int, val cover: Track? = null) : Row()
    data class FolderLine(val path: String, val name: String, val count: Int) : Row()
}

class RowAdapter(
    private val palette: Palette,
    private val likedIds: () -> Set<String>,
    private val currentId: () -> String?,
    private val onTrackClick: (Row.TrackLine) -> Unit,
    private val onTrackMenu: (Row.TrackLine, View) -> Unit,
    private val onCardClick: (Row.Card) -> Unit,
    private val onFolderClick: (Row.FolderLine) -> Unit,
    private val onBack: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_TRACK = 1
        private const val TYPE_CARD = 2
        private const val TYPE_FOLDER = 3
        private const val TYPE_HEADER = 4
    }

    var items: List<Row> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is Row.TrackLine -> TYPE_TRACK
        is Row.Card -> TYPE_CARD
        is Row.FolderLine -> TYPE_FOLDER
        is Row.Header -> TYPE_HEADER
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val ctx = parent.context
        return when (viewType) {
            TYPE_TRACK -> object : RecyclerView.ViewHolder(TrackRowView(ctx)) {}
            TYPE_CARD -> {
                val cell = CardCellView(ctx)
                val card = MaterialCardView(ctx).apply {
                    radius = ctx.dp(16f).toFloat()
                    setCardBackgroundColor(palette.surface)
                    cardElevation = 0f
                    strokeWidth = 0
                    isCheckable = false
                    isFocusable = false
                    addView(cell)
                    layoutParams = RecyclerView.LayoutParams(-1, -2).apply {
                        setMargins(ctx.dp(6f), ctx.dp(6f), ctx.dp(6f), ctx.dp(6f))
                    }
                }
                object : RecyclerView.ViewHolder(card) {}
            }
            TYPE_FOLDER -> object : RecyclerView.ViewHolder(FolderRowView(ctx)) {}
            else -> object : RecyclerView.ViewHolder(HeaderView(ctx)) {}
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is Row.TrackLine -> (holder.itemView as TrackRowView).bind(row)
            is Row.Card -> ((holder.itemView as ViewGroup).getChildAt(0) as CardCellView).bind(row)
            is Row.FolderLine -> (holder.itemView as FolderRowView).bind(row)
            is Row.Header -> (holder.itemView as HeaderView).bind(row)
        }
    }

    // ---------- Views ----------

    private inner class TrackRowView(ctx: Context) : LinearLayout(ctx) {
        val art = ArtworkView(ctx)
        val title = TextView(ctx)
        val sub = TextView(ctx)
        val dur = TextView(ctx)
        val more = ImageButton(ctx)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(16f), ctx.dp(7f), ctx.dp(4f), ctx.dp(7f))
            applyRipple(false)

            art.setCornerRadiusFraction(0.18f)
            addView(art, LinearLayout.LayoutParams(ctx.dp(52f), ctx.dp(52f)))

            title.maxLines = 1; title.ellipsize = TextUtils.TruncateAt.END; title.style(15f, palette.text, medium = true)
            sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END; sub.style(12.5f, palette.subtext)
            val meta = LinearLayout(ctx).apply {
                orientation = VERTICAL
                setPadding(ctx.dp(14f), 0, ctx.dp(8f), 0)
            }
            meta.addView(title); meta.addView(sub)
            addView(meta, LinearLayout.LayoutParams(0, -2, 1f))

            dur.style(12f, palette.subtext)
            addView(dur)

            more.tintIcon(R.drawable.ic_more, palette.subtext)
            more.applyRipple(borderless = true)
            more.contentDescription = "Track options"
            addView(more, LinearLayout.LayoutParams(ctx.dp(40f), ctx.dp(40f)))

            setOnClickListener { pos -> rowAt(this)?.let { onTrackClick(it) } }
            more.setOnClickListener { v -> rowAt(this)?.let { onTrackMenu(it, v) } }
        }

        private fun rowAt(v: View): Row.TrackLine? {
            val pos = (v.parent as? RecyclerView)?.getChildAdapterPosition(v) ?: -1
            return items.getOrNull(pos) as? Row.TrackLine
        }

        fun bind(row: Row.TrackLine) {
            val t = row.track
            art.setTrack(t)
            title.text = t.title
            title.setTextColor(if (t.id == currentId()) palette.accent else palette.text)
            sub.text = buildString {
                append(t.artist).append(" • ").append(t.album)
                if (likedIds().contains(t.id)) append("  ♥")
            }
            dur.text = formatTime(t.durationMs)
        }
    }

    private inner class CardCellView(ctx: Context) : LinearLayout(ctx) {
        val art = ArtworkView(ctx)
        val title = TextView(ctx)
        val sub = TextView(ctx)

        init {
            orientation = VERTICAL
            setPadding(ctx.dp(8f), ctx.dp(8f), ctx.dp(8f), ctx.dp(12f))
            val imgSize = ctx.resources.displayMetrics.widthPixels / 2 - ctx.dp(28f)
            art.setCornerRadiusFraction(0.10f)
            addView(art, LinearLayout.LayoutParams(-1, imgSize))
            title.maxLines = 2; title.ellipsize = TextUtils.TruncateAt.END; title.style(13.5f, palette.text, medium = true)
            title.setPadding(ctx.dp(2f), ctx.dp(8f), ctx.dp(2f), 0)
            addView(title)
            sub.maxLines = 1; sub.ellipsize = TextUtils.TruncateAt.END; sub.style(11.5f, palette.subtext)
            sub.setPadding(ctx.dp(2f), ctx.dp(2f), ctx.dp(2f), 0)
            addView(sub)
        }

        fun bind(row: Row.Card) {
            if (row.cover != null) art.setTrack(row.cover) else art.setCoverText(row.title, row.hue)
            title.text = row.title
            sub.text = row.subtitle
            setOnClickListener { onCardClick(row) }
        }
    }

    private inner class FolderRowView(ctx: Context) : LinearLayout(ctx) {
        val art = ArtworkView(ctx)
        val title = TextView(ctx)
        val sub = TextView(ctx)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(16f), ctx.dp(7f), ctx.dp(16f), ctx.dp(7f))
            applyRipple(false)
            art.setCornerRadiusFraction(0.24f)
            addView(art, LinearLayout.LayoutParams(ctx.dp(52f), ctx.dp(52f)))
            title.maxLines = 1; title.ellipsize = TextUtils.TruncateAt.END; title.style(15f, palette.text, medium = true)
            sub.style(12.5f, palette.subtext)
            val meta = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dp(14f), 0, 0, 0) }
            meta.addView(title); meta.addView(sub)
            addView(meta, LinearLayout.LayoutParams(0, -2, 1f))
        }

        fun bind(row: Row.FolderLine) {
            val name = row.name.ifBlank { "Storage" }
            art.setCoverText(name, hueFor(name))
            title.text = name
            sub.text = "${row.count} ${if (row.count == 1) "track" else "tracks"}"
            setOnClickListener { onFolderClick(row) }
        }
    }

    private inner class HeaderView(ctx: Context) : LinearLayout(ctx) {
        val back = ImageButton(ctx)
        val title = TextView(ctx)
        val sub = TextView(ctx)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(10f), ctx.dp(10f), ctx.dp(16f), ctx.dp(6f))
            back.tintIcon(R.drawable.ic_back, palette.text)
            back.applyRipple(borderless = true)
            back.contentDescription = "Back"
            addView(back, LinearLayout.LayoutParams(ctx.dp(42f), ctx.dp(42f)))
            title.style(20f, palette.text, bold = true)
            sub.style(12.5f, palette.subtext)
            val col = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(ctx.dp(6f), 0, 0, 0) }
            col.addView(title); col.addView(sub)
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            back.setOnClickListener { onBack() }
        }

        fun bind(row: Row.Header) {
            title.text = row.title
            sub.text = row.subtitle
            sub.visibility = if (row.subtitle.isEmpty()) View.GONE else View.VISIBLE
            back.visibility = if (row.back) View.VISIBLE else View.GONE
        }
    }
}
