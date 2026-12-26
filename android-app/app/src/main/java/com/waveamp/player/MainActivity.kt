package com.waveamp.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton

class MainActivity : AppCompatActivity(), PlayerEngine.Listener {

    private enum class Tab(val label: String) {
        LIBRARY("Library"), FOLDERS("Folders"), ALBUMS("Albums"), ARTISTS("Artists"),
        PLAYLISTS("Playlists"), LIKED("Liked"), QUEUE("Queue")
    }

    private lateinit var store: Store
    private lateinit var engine: PlayerEngine
    private lateinit var palette: Palette

    private val allTracks = mutableListOf<Track>()
    private var currentTab = Tab.LIBRARY
    private var openFolder: String? = null
    private var openAlbum: String? = null
    private var openArtist: String? = null
    private var openPlaylist: Int? = null
    private var query = ""
    private var railTargets: List<Char> = emptyList()
    private var sleepRunnable: Runnable? = null

    private lateinit var adapter: RowAdapter
    private lateinit var rv: RecyclerView
    private lateinit var rail: AlphabetRail
    private val tabViews = mutableMapOf<Tab, TextView>()

    private lateinit var searchRow: LinearLayout
    private lateinit var searchEdit: EditText
    private lateinit var emptyView: TextView
    private lateinit var fabAdd: FloatingActionButton
    private lateinit var moreBtn: ImageButton

    private lateinit var mini: LinearLayout
    private lateinit var miniArt: ArtworkView
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var miniPlay: ImageButton
    private lateinit var progLine: ProgressLineView

    private val PERM_CODE = 42

    // ---------- Lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        palette = Skins.byName(store.skin)
        // Dialogs / popups follow the skin's light/dark mode.
        AppCompatDelegate.setDefaultNightMode(
            if (palette.isLight) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        )

        engine = Player.get(this)
        engine.eqOn = store.eqEnabled
        engine.applyBandGainsDb(store.eqBands)
        engine.bassPercent = store.bass
        engine.shuffle = store.shuffle
        engine.repeatMode = store.repeatMode

        window.statusBarColor = palette.bg
        window.navigationBarColor = palette.bg
        val insets = WindowInsetsControllerCompat(window, window.decorView)
        insets.isAppearanceLightStatusBars = palette.isLight
        insets.isAppearanceLightNavigationBars = palette.isLight

        currentTab = runCatching { Tab.valueOf(store.lastTab) }.getOrDefault(Tab.LIBRARY)
        buildUi()
        engine.addListener(this)
        maybeRequestPermissions()
        refreshLibrary()
        render()
        updateMini()
    }

    override fun onDestroy() {
        engine.removeListener(this)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
        if (::mini.isInitialized) updateMini()
    }

    // ---------- Permissions & library ----------

    private fun maybeRequestPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.READ_MEDIA_AUDIO)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
                needed.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (needed.isNotEmpty()) ActivityCompat.requestPermissions(this, needed.toTypedArray(), PERM_CODE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshLibrary()
        render()
    }

    private fun refreshLibrary() {
        val device = MusicScanner.scanDeviceAudio(this)
        allTracks.clear()
        allTracks.addAll(device)
        allTracks.addAll(MusicScanner.demoTracks())
        if (!::adapter.isInitialized) return
        // If the queue is empty (first launch), seed it with the library so "Next" works immediately.
        if (engine.queue.isEmpty() && allTracks.isNotEmpty()) {
            engine.queue = MusicScanner.sortTracks(allTracks, store.sortMode)
        }
    }

    // ---------- UI construction ----------

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            fitsSystemWindows = true
        }

        // Top bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(6f), dp(4f), dp(6f))
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.ic_disc)
            setColorFilter(palette.accent, android.graphics.PorterDuff.Mode.SRC_IN)
        }
        top.addView(mark, LinearLayout.LayoutParams(dp(26f), dp(26f)))
        top.addView(TextView(this).apply {
            text = "WaveAmp"; style(20f, palette.text, bold = true)
            setPadding(dp(8f), 0, 0, 0)
        })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(iconBtn(R.drawable.ic_search, "Search") { toggleSearch() }, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        top.addView(iconBtn(R.drawable.ic_sort, "Sort") { showSortDialog() }, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        moreBtn = iconBtn(R.drawable.ic_more, "More options") { showMoreMenu() }
        top.addView(moreBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        root.addView(top)

        // Search row (revealed from the top bar)
        searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), 0, dp(10f), dp(8f))
            visibility = View.GONE
        }
        searchEdit = EditText(this).apply {
            hint = "Search title, artist, album, folder…"
            style(14f, palette.text)
            setHintTextColor(palette.subtext)
            background = rounded(palette.surface, dp(24f).toFloat(), palette.surfaceHigh, dp(1f))
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    render()
                }
            })
        }
        searchRow.addView(searchEdit, LinearLayout.LayoutParams(0, -2, 1f))
        searchRow.addView(iconBtn(R.drawable.ic_close, "Close search") {
            searchEdit.setText("")
            hideSearch()
        }, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        root.addView(searchRow)

        // Tab strip
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8f), 0, dp(8f), 0)
        }
        Tab.values().forEach { tab ->
            val tv = TextView(this).apply {
                text = tab.label
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                setOnClickListener { selectTab(tab) }
            }
            tabRow.addView(tv)
            tabViews[tab] = tv
        }
        tabScroll.addView(tabRow)
        root.addView(tabScroll)

        // Content area
        val frame = FrameLayout(this)
        rv = RecyclerView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipToPadding = false
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        adapter = RowAdapter(
            palette = palette,
            likedIds = { store.liked },
            currentId = { engine.current?.id },
            onTrackClick = { line -> playLine(line) },
            onTrackMenu = { line, anchor -> showTrackMenu(line, anchor) },
            onCardClick = { card -> openCard(card) },
            onFolderClick = { f -> openFolderLine(f) },
            onBack = { goBack() }
        )
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        frame.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        emptyView = TextView(this).apply {
            style(14f, palette.subtext)
            gravity = Gravity.CENTER
            setPadding(dp(32f), dp(32f), dp(32f), dp(32f))
            visibility = View.GONE
        }
        frame.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        rail = AlphabetRail(this).apply {
            accent = palette.accent
            letterColor = palette.subtext
            onLetter = { ch -> jumpToLetter(ch) }
            visibility = View.GONE
        }
        frame.addView(rail, FrameLayout.LayoutParams(dp(24f), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END).apply {
            topMargin = dp(8f); bottomMargin = dp(8f); marginEnd = dp(2f)
        })

        fabAdd = FloatingActionButton(this).apply {
            setImageResource(R.drawable.ic_add)
            backgroundTintList = ColorStateList.valueOf(palette.accent)
            imageTintList = ColorStateList.valueOf(palette.bg)
            contentDescription = "New playlist"
            visibility = View.GONE
            setOnClickListener { createPlaylistDialog() }
        }
        frame.addView(fabAdd, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = dp(16f); marginEnd = dp(16f)
        })

        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Mini player
        mini = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.surface)
            elevation = dp(10f).toFloat()
            visibility = View.GONE
        }
        progLine = ProgressLineView(this).apply {
            accent = palette.accent
            trackColor = palette.surfaceHigh
        }
        mini.addView(progLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2f)))
        val miniRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(6f), dp(8f))
            applyRipple(false)
            setOnClickListener { openNowPlaying() }
        }
        miniArt = ArtworkView(this).apply {
            setCornerRadiusFraction(0.18f)
            setGlyphScale(0.46f)
        }
        miniRow.addView(miniArt, LinearLayout.LayoutParams(dp(46f), dp(46f)))
        val meta = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), 0, dp(8f), 0)
        }
        miniTitle = TextView(this).apply {
            style(14.5f, palette.text, medium = true)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        miniSub = TextView(this).apply {
            style(12f, palette.subtext)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        meta.addView(miniTitle); meta.addView(miniSub)
        miniRow.addView(meta, LinearLayout.LayoutParams(0, -2, 1f))
        miniPlay = ImageButton(this).apply {
            tintIcon(R.drawable.ic_play, palette.text)
            applyRipple(true); contentDescription = "Play or pause"
            setOnClickListener { engine.togglePlayPause(); syncService() }
        }
        miniRow.addView(miniPlay, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        val miniNext = ImageButton(this).apply {
            tintIcon(R.drawable.ic_next, palette.text)
            applyRipple(true); contentDescription = "Next"
            setOnClickListener { engine.next(); syncService() }
        }
        miniRow.addView(miniNext, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        mini.addView(miniRow)
        root.addView(mini, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    private fun iconBtn(res: Int, desc: String, onClick: () -> Unit): ImageButton = ImageButton(this).apply {
        tintIcon(res, palette.text)
        applyRipple(true)
        contentDescription = desc
        setOnClickListener { onClick() }
    }

    // ---------- Rendering ----------

    private fun railChar(text: String): Char {
        val c = text.trim().firstOrNull()?.uppercaseChar() ?: '#'
        return if (c in 'A'..'Z') c else '#'
    }

    private fun railEnabled(): Boolean {
        if (query.isNotBlank()) return true
        return when (currentTab) {
            Tab.LIBRARY, Tab.LIKED -> store.sortMode == SortMode.TITLE
            Tab.FOLDERS -> openFolder == null
            else -> false // albums / artists are grids; playlists and queue keep their own order
        }
    }

    private fun buildRows(): List<Row> {
        val rows = mutableListOf<Row>()
        val chars = mutableListOf<Char>()
        val q = query.trim()

        if (q.isNotEmpty()) {
            val list = MusicScanner.sortTracks(
                allTracks.filter {
                    it.title.contains(q, true) || it.artist.contains(q, true) ||
                        it.album.contains(q, true) || it.folder.contains(q, true)
                },
                SortMode.TITLE
            )
            list.forEach { rows.add(Row.TrackLine(it, list)); chars.add(railChar(it.title)) }
            railTargets = chars
            return rows
        }

        when (currentTab) {
            Tab.LIBRARY -> {
                val list = MusicScanner.sortTracks(allTracks, store.sortMode)
                list.forEach { rows.add(Row.TrackLine(it, list)); chars.add(railChar(it.title)) }
            }
            Tab.LIKED -> {
                val list = MusicScanner.sortTracks(allTracks.filter { store.liked.contains(it.id) }, store.sortMode)
                list.forEach { rows.add(Row.TrackLine(it, list)); chars.add(railChar(it.title)) }
            }
            Tab.QUEUE -> {
                val list = engine.queue
                list.forEachIndexed { i, t -> rows.add(Row.TrackLine(t, list, i)) }
            }
            Tab.FOLDERS -> {
                val f = openFolder
                if (f != null) {
                    val list = MusicScanner.sortTracks(allTracks.filter { it.folder == f }, SortMode.TITLE)
                    rows.add(Row.Header(folderDisplayName(f), "${list.size} ${if (list.size == 1) "track" else "tracks"}", back = true))
                    list.forEach { rows.add(Row.TrackLine(it, list)); chars.add(railChar(it.title)) }
                } else {
                    allTracks.groupBy { it.folder }
                        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                        .forEach { (folder, tracks) ->
                            rows.add(Row.FolderLine(folder, folderDisplayName(folder), tracks.size))
                            chars.add(railChar(folderDisplayName(folder)))
                        }
                }
            }
            Tab.ALBUMS -> {
                val a = openAlbum
                if (a != null) {
                    val list = MusicScanner.sortTracks(allTracks.filter { it.album == a }, SortMode.ALBUM)
                    rows.add(Row.Header(a, "${list.firstOrNull()?.artist ?: "Unknown artist"} • ${list.size} tracks", back = true))
                    list.forEach { rows.add(Row.TrackLine(it, list)) }
                } else {
                    allTracks.groupBy { it.album }
                        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                        .forEach { (album, tracks) ->
                            rows.add(Row.Card(album, "${tracks.first().artist} • ${tracks.size} tracks", hueFor(album + tracks.first().artist), tracks.first()))
                            chars.add(railChar(album))
                        }
                }
            }
            Tab.ARTISTS -> {
                val a = openArtist
                if (a != null) {
                    val list = MusicScanner.sortTracks(allTracks.filter { it.artist == a }, SortMode.ALBUM)
                    rows.add(Row.Header(a, "${list.size} tracks", back = true))
                    list.forEach { rows.add(Row.TrackLine(it, list)) }
                } else {
                    allTracks.groupBy { it.artist }
                        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                        .forEach { (artist, tracks) ->
                            rows.add(Row.Card(artist, "${tracks.size} tracks • ${tracks.map { it.album }.distinct().size} albums", hueFor(artist), null))
                            chars.add(railChar(artist))
                        }
                }
            }
            Tab.PLAYLISTS -> {
                val idx = openPlaylist
                val pls = store.playlists
                if (idx != null && idx in pls.indices) {
                    val (name, ids) = pls[idx]
                    val list = ids.mapNotNull { id -> allTracks.find { it.id == id } }
                    rows.add(Row.Header(name, "${list.size} ${if (list.size == 1) "track" else "tracks"}", back = true))
                    list.forEach { rows.add(Row.TrackLine(it, list)) }
                } else {
                    pls.forEachIndexed { i, (name, ids) ->
                        rows.add(Row.FolderLine("pl:$i", name, ids.size))
                    }
                }
            }
        }
        railTargets = chars
        return rows
    }

    private fun render() {
        adapter.items = buildRows()
        val showRail = railEnabled() && adapter.items.isNotEmpty()
        rail.visibility = if (showRail) View.VISIBLE else View.GONE
        rv.setPadding(0, dp(4f), if (showRail) dp(18f) else 0, dp(8f))

        // Albums / artists use a two-column grid, everything else a list.
        val grid = query.isBlank() && ((currentTab == Tab.ALBUMS && openAlbum == null) || (currentTab == Tab.ARTISTS && openArtist == null))
        val lm = rv.layoutManager
        if (grid && lm !is GridLayoutManager) rv.layoutManager = GridLayoutManager(this, 2)
        else if (!grid && lm is GridLayoutManager) rv.layoutManager = LinearLayoutManager(this)

        val empty = adapter.items.isEmpty()
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        if (empty) emptyView.text = when (currentTab) {
            Tab.LIKED -> "No liked songs yet.\nTap ⋮ on a track and choose “Add to Liked”."
            Tab.PLAYLISTS -> if (openPlaylist != null) "This playlist is empty.\nAdd tracks from any song's ⋮ menu." else "No playlists yet.\nTap + to create your first playlist."
            Tab.QUEUE -> "Nothing in the queue.\nPlay a song to start listening."
            else -> if (query.isNotBlank()) "No matches for “${query.trim()}”." else "No music found."
        }

        fabAdd.visibility = if (currentTab == Tab.PLAYLISTS && openPlaylist == null && query.isBlank()) View.VISIBLE else View.GONE

        tabViews.forEach { (tab, tv) ->
            val on = tab == currentTab
            tv.style(14f, if (on) palette.accent else palette.subtext, bold = on, medium = !on)
            tv.paintFlags = if (on) tv.paintFlags or Paint.UNDERLINE_TEXT_FLAG else tv.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        }
    }

    private fun selectTab(tab: Tab) {
        currentTab = tab
        store.lastTab = tab.name
        openFolder = null; openAlbum = null; openArtist = null; openPlaylist = null
        if (query.isNotBlank()) { searchEdit.setText(""); query = "" }
        render()
        (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
    }

    private fun goBack() {
        when (currentTab) {
            Tab.FOLDERS -> openFolder = null
            Tab.ALBUMS -> openAlbum = null
            Tab.ARTISTS -> openArtist = null
            Tab.PLAYLISTS -> openPlaylist = null
            else -> return
        }
        render()
    }

    private fun openCard(card: Row.Card) {
        when (currentTab) {
            Tab.ALBUMS -> openAlbum = card.title
            Tab.ARTISTS -> openArtist = card.title
            else -> return
        }
        render()
        (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
    }

    private fun openFolderLine(f: Row.FolderLine) {
        if (f.path.startsWith("pl:")) {
            openPlaylist = f.path.removePrefix("pl:").toIntOrNull()
        } else {
            openFolder = f.path
        }
        render()
        (rv.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
    }

    private fun folderDisplayName(folder: String): String =
        folder.substringAfterLast('/').ifBlank { folder.ifBlank { "Storage" } }

    private fun jumpToLetter(ch: Char) {
        val idx = railTargets.indexOfFirst { it == ch }
        if (idx < 0) return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        lm.scrollToPositionWithOffset(idx, 0)
    }

    // ---------- Track actions ----------

    private fun playLine(line: Row.TrackLine) {
        if (line.queueIndex >= 0 && currentTab == Tab.QUEUE && query.isBlank()) {
            engine.playAt(line.queueIndex)
        } else {
            engine.play(line.track, line.list)
        }
        syncService()
        startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_UPDATE))
    }

    private fun showTrackMenu(line: Row.TrackLine, anchor: View) {
        val t = line.track
        val popup = PopupMenu(this, anchor)
        val liked = store.liked.contains(t.id)
        popup.menu.add(0, 1, 0, "Play")
        popup.menu.add(0, 2, 1, if (liked) "Remove from Liked" else "Add to Liked")
        popup.menu.add(0, 3, 2, "Add to playlist…")
        popup.menu.add(0, 4, 3, "Play next")
        if (line.queueIndex >= 0 && currentTab == Tab.QUEUE) popup.menu.add(0, 5, 4, "Remove from queue")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> playLine(line)
                2 -> toggleLike(t)
                3 -> addToPlaylistDialog(t)
                4 -> {
                    val cur = engine.current
                    if (cur == null) playLine(line) else {
                        val q = engine.queue.toMutableList()
                        val insertAt = (engine.index + 1).coerceIn(0, q.size)
                        q.add(insertAt, t)
                        engine.queue = q
                        toast("“${t.title}” will play next")
                    }
                }
                5 -> {
                    val q = engine.queue.toMutableList()
                    if (line.queueIndex in q.indices) q.removeAt(line.queueIndex)
                    engine.queue = q
                    engine.index = engine.index.coerceAtMost((q.size - 1).coerceAtLeast(0))
                    render()
                }
            }
            true
        }
        popup.show()
    }

    private fun toggleLike(t: Track) {
        val liked = store.liked
        if (liked.contains(t.id)) liked.remove(t.id) else liked.add(t.id)
        store.liked = liked
        adapter.notifyDataSetChanged()
        updateMini()
        if (engine.current?.id == t.id) syncService()
    }

    private fun addToPlaylistDialog(t: Track) {
        val pls = store.playlists
        val names = pls.map { it.first } + "＋ New playlist…"
        AlertDialog.Builder(this)
            .setTitle("Add “${t.title}” to")
            .setItems(names.toTypedArray()) { _, which ->
                if (which == pls.size) {
                    newPlaylistDialog { name -> addTrackToPlaylistByName(name, t) }
                } else {
                    val (name, ids) = pls[which]
                    if (!ids.contains(t.id)) ids.add(t.id)
                    pls[which] = name to ids
                    store.playlists = pls
                    toast("Added to “$name”")
                    render()
                }
            }
            .show()
    }

    private fun addTrackToPlaylistByName(name: String, t: Track) {
        val pls = store.playlists
        val idx = pls.indexOfFirst { it.first == name }
        if (idx < 0) return
        val (n, ids) = pls[idx]
        if (!ids.contains(t.id)) ids.add(t.id)
        pls[idx] = n to ids
        store.playlists = pls
        toast("Added to “$n”")
        render()
    }

    private fun newPlaylistDialog(onCreated: (String) -> Unit) {
        val input = EditText(this).apply { hint = "Playlist name" }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(24f), dp(8f), dp(24f), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("New playlist")
            .setView(wrap)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    val pls = store.playlists
                    pls.add(name to mutableListOf())
                    store.playlists = pls
                    onCreated(name)
                    render()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun createPlaylistDialog() {
        newPlaylistDialog { name -> toast("Created “$name” — add songs from any track's ⋮ menu") }
    }

    private fun confirmDeletePlaylist() {
        val idx = openPlaylist ?: return
        val pls = store.playlists
        if (idx !in pls.indices) return
        AlertDialog.Builder(this)
            .setTitle("Delete playlist?")
            .setMessage("“${pls[idx].first}” will be removed. Your music files are not affected.")
            .setPositiveButton("Delete") { _, _ ->
                val list = store.playlists
                if (idx in list.indices) list.removeAt(idx)
                store.playlists = list
                openPlaylist = null
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Menus & dialogs ----------

    private fun toggleSearch() {
        if (searchRow.visibility == View.VISIBLE) hideSearch() else {
            searchRow.visibility = View.VISIBLE
            searchEdit.requestFocus()
        }
    }

    private fun hideSearch() {
        searchRow.visibility = View.GONE
        query = ""
        render()
    }

    private fun showSortDialog() {
        val modes = SortMode.values()
        val labels = modes.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Sort by")
            .setSingleChoiceItems(labels, modes.indexOf(store.sortMode)) { dialog, which ->
                store.sortMode = modes[which]
                dialog.dismiss()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMoreMenu() {
        val popup = PopupMenu(this, moreBtn)
        popup.menu.add(0, 1, 0, "Skins & themes")
        popup.menu.add(0, 2, 1, "Visualizer")
        popup.menu.add(0, 3, 2, "Equalizer")
        popup.menu.add(0, 4, 3, "Sleep timer")
        popup.menu.add(0, 5, 4, "Rescan library")
        if (openPlaylist != null) popup.menu.add(0, 6, 5, "Delete this playlist")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showSkinDialog()
                2 -> { startActivity(Intent(this, VisualizerActivity::class.java)); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
                3 -> { startActivity(Intent(this, EqActivity::class.java)); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
                4 -> showSleepTimerDialog()
                5 -> { refreshLibrary(); render(); toast("Library refreshed: ${allTracks.size} tracks") }
                6 -> confirmDeletePlaylist()
            }
            true
        }
        popup.show()
    }

    private fun showSkinDialog() {
        val names = Skins.all.map { it.name }.toTypedArray()
        val current = Skins.all.indexOfFirst { it.name == store.skin }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Skin")
            .setSingleChoiceItems(names, current) { dialog, which ->
                dialog.dismiss()
                val chosen = Skins.all[which]
                if (chosen.name != store.skin) {
                    store.skin = chosen.name
                    recreate()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSleepTimerDialog() {
        val options = arrayOf("Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes")
        AlertDialog.Builder(this)
            .setTitle("Sleep timer")
            .setItems(options) { _, which ->
                sleepRunnable?.let { rv.removeCallbacks(it) }
                sleepRunnable = null
                if (which == 0) {
                    toast("Sleep timer off")
                } else {
                    val minutes = when (which) { 1 -> 15; 2 -> 30; 3 -> 45; else -> 60 }
                    val r = Runnable {
                        engine.pause(); syncService(); toast("Sleep timer: playback paused")
                    }
                    sleepRunnable = r
                    rv.postDelayed(r, minutes * 60_000L)
                    toast("Sleep timer set for $minutes minutes")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Mini player & engine callbacks ----------

    private fun updateMini() {
        val t = engine.current
        if (t == null) { mini.visibility = View.GONE; return }
        mini.visibility = View.VISIBLE
        miniArt.setTrack(t)
        miniTitle.text = t.title
        miniSub.text = "${t.artist} • ${t.album}"
        miniPlay.tintIcon(if (engine.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, palette.text)
        val d = engine.duration()
        progLine.fraction = if (d > 0) engine.currentPosition().toFloat() / d else 0f
    }

    private fun openNowPlaying() {
        startActivity(Intent(this, NowPlayingActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun syncService() {
        try {
            startService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.ACTION_UPDATE))
        } catch (e: Exception) { /* background start restrictions — notification just won't refresh */ }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onTrackChanged(track: Track) {
        adapter.notifyDataSetChanged()
        updateMini()
        syncService()
        if (currentTab == Tab.QUEUE) render()
    }

    override fun onPlayingChanged(playing: Boolean) {
        if (::mini.isInitialized) updateMini()
        syncService()
    }

    override fun onProgress(positionMs: Long, durationMs: Long) {
        if (::progLine.isInitialized) progLine.fraction = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
    }
}
