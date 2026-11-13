/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.Application
import android.app.WallpaperManager
import android.content.ContentResolver
import android.hardware.display.AmbientDisplayConfiguration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyLedFrames
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * The lock screen and AOD layout editor (LOXY_KILIT_AOD_DUZENLEYICI.md §4-§7, phase 1):
 * Ekran > Kilit ekranı > "Kilit ekranını ve AOD'u düzenle". One place for every layout setting
 * of both screens (user, 11 Nov: "bir ayar tek yerde"); every change is stored at once, there is
 * no apply button.
 */
class LoxyCanvasEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this).get(LoxyCanvasEditorModel::class.java)
        // "Matris kodla" (item 115): straight into one matrix's drawing.
        val startLed = if (savedInstanceState == null) intent.getStringExtra(EXTRA_LED) else null
        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_CANVAS)?.let { model.switchCanvas(it) }
        }
        setContent {
            LoxyEditorTheme {
                LoxyCanvasEditorScreen(model, onDone = { finish() }, startLed = startLed)
            }
        }
    }
}

/**
 * The document being edited, its undo history (50 steps of [LoxyCanvasLayout.toJson]) and the
 * store: each change goes to LoxyServices' LayoutProvider right away (latest wins on a single
 * background thread, so a slider drag does not queue a write per frame).
 */
class LoxyCanvasEditorModel(app: Application) : AndroidViewModel(app) {
    private val cr: ContentResolver = app.contentResolver
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val pending = AtomicReference<String?>(null)
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var lastCoalesce: String? = null
    private var ledResizeBase: JSONObject? = null

    /** The document; mutated in place by [edit], replaced by undo / redo. Watch [revision]. */
    var layout: LoxyCanvasLayout = LoxyCanvasLayout.defaults()
        private set
    var loaded by mutableStateOf(false)
        private set
    var canvas by mutableStateOf(LoxyCanvasLayout.LOCK)
        private set
    var selectedId by mutableStateOf<String?>(null)
    /** Bumped on every change of [layout]; read it to redraw or recompose. */
    var revision by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var messageSeq by mutableIntStateOf(0)
        private set
    /** AOD canvas background: dimmed wallpaper (true) or black (§10, loxy_aod_style). */
    var aodWallpaper by mutableStateOf(true)
        private set

    init {
        aodWallpaper = readAodWallpaper()
        io.execute {
            val l = LoxyCanvasStore.read(cr)
            main.post {
                layout = l
                loaded = true
                revision++
            }
        }
    }

    override fun onCleared() {
        // Queued writes still run.
        io.shutdown()
    }

    val selected: LoxyCanvasLayout.Element?
        get() {
            val id = selectedId ?: return null
            return layout.find(canvas, id)
        }

    fun element(id: String?): LoxyCanvasLayout.Element? =
        if (id == null) null else layout.find(canvas, id)

    fun switchCanvas(name: String) {
        if (name == canvas) return
        canvas = name
        selectedId = null
        endGesture()
    }

    fun say(text: String) {
        message = text
        messageSeq++
    }

    // ------------------------------------------------------------------ history

    /**
     * Applies [change] to the document. On success the state before it becomes one undo step
     * (unless [coalesce] repeats the previous key, e.g. one slider drag) and the document is
     * stored. A change that returns false is rolled back.
     */
    fun edit(coalesce: String? = null, change: (LoxyCanvasLayout) -> Boolean): Boolean {
        if (!loaded) return false
        val before = layout.toJson()
        val ok = try {
            change(layout)
        } catch (e: JSONException) {
            Log.w(TAG, "Edit failed", e)
            false
        } catch (e: RuntimeException) {
            Log.w(TAG, "Edit failed", e)
            false
        }
        if (!ok) {
            if (layout.toJson() != before) layout = LoxyCanvasLayout.parse(before)
            revision++
            return false
        }
        val after = layout.toJson()
        if (after != before) {
            if (coalesce == null || coalesce != lastCoalesce) {
                undoStack.addLast(before)
                while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
            }
            redoStack.clear()
            save(after)
        }
        lastCoalesce = coalesce
        updateHistory()
        revision++
        return true
    }

    /** Ends a coalesced gesture (slider released): the next change is a new undo step. */
    fun endGesture() {
        lastCoalesce = null
        ledResizeBase = null
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(layout.toJson())
        restore(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(layout.toJson())
        restore(next)
    }

    private fun restore(json: String) {
        layout = LoxyCanvasLayout.parse(json)
        endGesture()
        val id = selectedId
        if (id != null && layout.find(canvas, id) == null) selectedId = null
        updateHistory()
        revision++
        save(layout.toJson())
        mirrorLegacy()
    }

    private fun updateHistory() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun save(json: String) {
        pending.set(json)
        io.execute {
            val j = pending.getAndSet(null) ?: return@execute
            if (!LoxyCanvasStore.write(cr, LoxyCanvasLayout.parse(j))) {
                main.post { say("Değişiklik kaydedilemedi") }
            }
        }
    }

    // ------------------------------------------------------------------ elements

    fun add(type: String): Boolean {
        val t = LoxyCanvasLayout.TYPES[type] ?: return false
        if (layout.count(canvas, type) >= t.maxCount) {
            say(limitText(t.maxCount))
            return false
        }
        var added: LoxyCanvasLayout.Element? = null
        val ok = edit { l ->
            added = l.add(canvas, type)
            added != null
        }
        if (ok) selectedId = added?.id else say("Yer yok")
        return ok
    }

    fun duplicate(id: String) {
        val e = layout.find(canvas, id) ?: return
        val t = LoxyCanvasLayout.TYPES[e.type] ?: return
        if (layout.count(canvas, e.type) >= t.maxCount) {
            say(limitText(t.maxCount))
            return
        }
        var copy: LoxyCanvasLayout.Element? = null
        val ok = edit { l ->
            val c = l.duplicate(canvas, id) ?: return@edit false
            // A duplicate is not linked to the other canvas.
            c.props.remove(TWIN)
            copy = c
            true
        }
        if (ok) selectedId = copy?.id else say("Yer yok")
    }

    /** The lock screen's notification area can only be moved (§3). */
    fun canRemove(e: LoxyCanvasLayout.Element): Boolean =
        !(e.type == LoxyCanvasLayout.NOTIFICATIONS && canvas == LoxyCanvasLayout.LOCK)

    fun remove(id: String): Boolean {
        val e = layout.find(canvas, id) ?: return false
        if (!canRemove(e)) {
            say("Bildirim alanı silinemez, yalnız taşınır")
            return false
        }
        val ok = edit { l ->
            val twin = twinOf(l, canvas, id)
            if (!l.remove(canvas, id)) return@edit false
            twin?.props?.remove(TWIN)
            true
        }
        if (ok && selectedId == id) selectedId = null
        return ok
    }

    /**
     * Adds [type] with its top left near ([col], [row]) (dropped from the catalog, §5); when
     * that place cannot be made, the element stays in the first free place.
     */
    fun addAt(type: String, col: Int, row: Int): Boolean {
        val t = LoxyCanvasLayout.TYPES[type] ?: return false
        if (layout.count(canvas, type) >= t.maxCount) {
            say(limitText(t.maxCount))
            return false
        }
        var added: LoxyCanvasLayout.Element? = null
        val ok = edit { l ->
            val e = l.add(canvas, type) ?: return@edit false
            added = e
            l.place(canvas, e.id, col, row, e.w, e.h)
            true
        }
        if (ok) selectedId = added?.id else say("Yer yok")
        return ok
    }

    /**
     * Adds an app widget of [provider] (flattened component) at [w] x [h] cells, near [at]
     * (col, row) or in the first free place. SystemUI allocates and binds the widget id.
     */
    fun addWidget(provider: String, w: Int, h: Int, at: IntArray?): Boolean {
        val t = LoxyCanvasLayout.TYPES[LoxyCanvasLayout.WIDGET] ?: return false
        if (layout.count(canvas, LoxyCanvasLayout.WIDGET) >= t.maxCount) {
            say(limitText(t.maxCount))
            return false
        }
        var added: LoxyCanvasLayout.Element? = null
        val ok = edit { l ->
            val e = l.add(canvas, LoxyCanvasLayout.WIDGET) ?: return@edit false
            added = e
            e.props.put(PROVIDER, provider)
            e.props.put("background", "glass")
            val col = at?.getOrNull(0) ?: e.col
            val row = at?.getOrNull(1) ?: e.row
            if (!l.place(canvas, e.id, col, row, w, h)) l.place(canvas, e.id, col, row, e.w, e.h)
            true
        }
        if (ok) selectedId = added?.id else say("Yer yok")
        return ok
    }

    fun setWidgetProvider(id: String, provider: String) {
        editElement(id) { it.props.put(PROVIDER, provider) }
    }

    // ------------------------------------------------------------------ lock / AOD

    /** "lock", "aod" or "both": where this element is shown (§7 "Gösterim"). */
    fun shownOn(id: String): String {
        val here = canvas
        return if (twinOf(layout, here, id) != null) BOTH else here
    }

    /** Whether [type] can be on both canvases. */
    fun canShowOnBoth(type: String): Boolean {
        val t = LoxyCanvasLayout.TYPES[type] ?: return false
        return t.onLock && t.onAod
    }

    /**
     * Shows the element on the lock screen, on the AOD or on both. The document keeps the two
     * canvases apart, so "both" is a linked copy on the other canvas (props.twin on each) and a
     * move to the other canvas is a copy there and a removal here; the editor follows it.
     */
    fun showOn(id: String, target: String): Boolean {
        val here = canvas
        val other = otherCanvas(here)
        if (target == shownOn(id)) return true
        var movedTo: String? = null
        val ok = edit { l ->
            val el = l.find(here, id) ?: return@edit false
            val twin = twinOf(l, here, id)
            when (target) {
                BOTH -> {
                    val copy = copyTo(l, el, other) ?: return@edit false
                    el.props.put(TWIN, copy.id)
                    copy.props.put(TWIN, el.id)
                }
                here -> {
                    if (twin != null) l.remove(other, twin.id)
                    el.props.remove(TWIN)
                }
                else -> {
                    val dest = twin ?: copyTo(l, el, other) ?: return@edit false
                    dest.props.remove(TWIN)
                    if (!l.remove(here, el.id)) return@edit false
                    movedTo = dest.id
                }
            }
            true
        }
        if (!ok) {
            say(if (target == here) "Değiştirilemedi" else "Diğer ekranda yer yok")
            return false
        }
        val dest = movedTo
        if (dest != null) {
            canvas = other
            selectedId = dest
        }
        return true
    }

    private fun otherCanvas(name: String): String =
        if (name == LoxyCanvasLayout.LOCK) LoxyCanvasLayout.AOD else LoxyCanvasLayout.LOCK

    /** The linked copy of [id] on the other canvas (both point at each other), or null. */
    private fun twinOf(l: LoxyCanvasLayout, here: String, id: String): LoxyCanvasLayout.Element? {
        val el = l.find(here, id) ?: return null
        val twinId = el.props.optString(TWIN, "")
        if (twinId.isEmpty()) return null
        val twin = l.find(otherCanvas(here), twinId) ?: return null
        return if (twin.props.optString(TWIN, "") == id) twin else null
    }

    /**
     * A copy of [src] on canvas [dest] with a new id (LoxyCanvasLayout.add allocates it), at
     * the same cells if they are free, otherwise the nearest free ones; null if there is no
     * room or the type is not allowed there.
     */
    private fun copyTo(
        l: LoxyCanvasLayout,
        src: LoxyCanvasLayout.Element,
        dest: String,
    ): LoxyCanvasLayout.Element? {
        val c = l.add(dest, src.type) ?: return null
        c.col = src.col
        c.row = src.row
        c.w = src.w
        c.h = src.h
        c.nudgeX = src.nudgeX
        c.nudgeY = src.nudgeY
        c.align = src.align
        c.alpha = src.alpha
        c.crop = src.crop?.copyOf()
        c.props = JSONObject(src.props.toString())
        c.props.remove(TWIN)
        if (dest == LoxyCanvasLayout.AOD) c.props.remove("seconds")
        l.validate(dest)
        return l.find(dest, c.id)
    }

    /** "Öne/Arkaya": to the front, or to the back when it already is in front. */
    fun toggleOrder(id: String) {
        val e = layout.find(canvas, id) ?: return
        val front = layout.canvas(canvas).all { it === e || it.z < e.z }
        val ok = edit { l ->
            l.order(canvas, id, !front)
            l.validate(canvas)
            true
        }
        if (ok) say(if (front) "Arkaya alındı" else "Öne alındı")
    }

    /** Moves / resizes; an LED matrix with a fixed LED size gets the LED count of its cells. */
    fun place(id: String, col: Int, row: Int, w: Int, h: Int): Boolean =
        edit { l ->
            if (!l.place(canvas, id, col, row, w, h)) return@edit false
            l.find(canvas, id)?.let { syncLedCount(it) }
            true
        }

    /** Whether [place] would succeed, tried on a copy (for the drag ghost). */
    fun canPlace(id: String, col: Int, row: Int, w: Int, h: Int): Boolean =
        LoxyCanvasLayout.parse(layout.toJson()).place(canvas, id, col, row, w, h)

    fun copyLockToAod() {
        var n = 0
        val ok = edit { l ->
            n = l.copyLockToAod()
            true
        }
        if (!ok) return
        selectedId = null
        say(if (n == 0) "Kopyalanacak öğe yok" else "$n öğe kopyalandı")
    }

    fun setProp(id: String, key: String, value: Any, coalesce: Boolean = false): Boolean =
        edit(if (coalesce) "$id/$key" else null) { l ->
            val e = l.find(canvas, id) ?: return@edit false
            e.props.put(key, value)
            true
        }

    fun editElement(
        id: String,
        coalesce: String? = null,
        block: (LoxyCanvasLayout.Element) -> Unit,
    ): Boolean = edit(if (coalesce == null) null else "$id/$coalesce") { l ->
        val e = l.find(canvas, id) ?: return@edit false
        block(e)
        true
    }

    /** Fine offset inside the cell, 0.1 steps, ±0.5 (§2, §7). */
    fun nudge(id: String, dx: Float, dy: Float) {
        editElement(id) { e ->
            e.nudgeX = ((e.nudgeX + dx) * 10f).roundToInt().coerceIn(-5, 5) / 10f
            e.nudgeY = ((e.nudgeY + dy) * 10f).roundToInt().coerceIn(-5, 5) / 10f
        }
    }

    /** A new face starts at the weight it was drawn for (as the old clock page did). */
    fun setClockFace(id: String, face: String) {
        val w = defaultWeight(face)
        editElement(id) { e ->
            e.props.put("face", face)
            if (w > 0) e.props.put("weight", w)
        }
        mirrorLegacy()
    }

    /** "24" / "12", or "" for the system setting (props.hour24 absent). */
    fun setHour24(id: String, mode: String) {
        editElement(id) { e ->
            if (mode.isEmpty()) e.props.remove("hour24") else e.props.put("hour24", mode == "24")
        }
    }

    fun setClockDepth(id: String, on: Boolean) {
        setProp(id, "depth", on)
        mirrorLegacy()
    }

    fun setNotifMode(id: String, mode: String) {
        setProp(id, "mode", mode)
        mirrorLegacy()
    }

    /**
     * Changes the LED resolution; the drawing keeps its top left part (or gains off LEDs).
     * During one slider drag the frames are always cut from the state before the drag, so
     * shrinking and growing back loses nothing.
     */
    fun setLedSize(id: String, cols: Int, rows: Int) {
        val base = ledGestureBase(id) ?: return
        edit("$id/ledsize") { l ->
            val el = l.find(canvas, id) ?: return@edit false
            remapLed(el, base, cols, rows)
            true
        }
    }

    /** "LED sayısı sabit" (led_grows) or "LED boyutu sabit" (count_grows), §6. */
    fun setLedScale(id: String, scale: String) {
        editElement(id) { e ->
            e.props.put("scale", scale)
            if (scale == LoxyCanvasRenderer.SCALE_COUNT_GROWS) {
                if (!e.props.has(PER_CELL)) e.props.put(PER_CELL, LoxyCanvasRenderer.LEDS_PER_CELL)
                syncLedCount(e)
            }
        }
    }

    /** LEDs per cell with a fixed LED size; the count follows (one undo step per drag). */
    fun setLedPerCell(id: String, perCell: Int) {
        val base = ledGestureBase(id) ?: return
        val n = perCell.coerceIn(1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL)
        edit("$id/ledsize") { l ->
            val el = l.find(canvas, id) ?: return@edit false
            el.props.put(PER_CELL, n)
            remapLed(el, base, el.w * n, el.h * n)
            true
        }
    }

    /** A palette colour ("#RRGGBB"); ends "duvar kağıdından". */
    fun setLedColor(id: String, hex: String) {
        editElement(id) { e ->
            e.props.put("color", hex)
            e.props.remove(COLOR_FROM)
        }
    }

    /**
     * "Duvar kağıdından": the lock wallpaper's primary colour (WallpaperColors), resolved here
     * into "#RRGGBB" so the lock screen needs nothing else.
     */
    fun setLedWallpaperColor(id: String) {
        val app = getApplication<Application>()
        io.execute {
            val hex = wallpaperHex(app)
            main.post {
                if (hex == null) {
                    say("Duvar kağıdının rengi alınamadı")
                } else {
                    editElement(id) { e ->
                        e.props.put("color", hex)
                        e.props.put(COLOR_FROM, "wallpaper")
                    }
                }
            }
        }
    }

    private fun wallpaperHex(app: Application): String? = try {
        val wm = WallpaperManager.getInstance(app)
        val which = if (wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
            WallpaperManager.FLAG_LOCK
        } else {
            WallpaperManager.FLAG_SYSTEM
        }
        val colors = wm.getWallpaperColors(which)
        if (colors == null) null
        else String.format(Locale.ROOT, "#%06X", colors.primaryColor.toArgb() and 0xFFFFFF)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Wallpaper colours unavailable", e)
        null
    }

    /** The props before the current LED size drag (frames are always cut from them). */
    private fun ledGestureBase(id: String): JSONObject? {
        val e = layout.find(canvas, id) ?: return null
        if (lastCoalesce != "$id/ledsize" || ledResizeBase == null) {
            ledResizeBase = try {
                JSONObject(e.props.toString())
            } catch (ex: JSONException) {
                null
            }
        }
        return ledResizeBase
    }

    /** New LED count: the drawing keeps its top left part (or gains off LEDs); no crop. */
    private fun remapLed(el: LoxyCanvasLayout.Element, base: JSONObject, cols: Int, rows: Int) {
        val oldCols = base.optInt("cols", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val oldRows = base.optInt("rows", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val c = cols.coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val r = rows.coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val src = base.optJSONArray("frames")
        if (src != null) {
            val frames = JSONArray()
            for (i in 0 until src.length()) {
                val f = LoxyLedFrames.decode(src.optString(i), oldCols * oldRows)
                frames.put(LoxyLedFrames.encode(LoxyLedFrames.crop(f, oldCols, oldRows, 0, 0, c, r)))
            }
            el.props.put("frames", frames)
        }
        el.props.put("cols", c)
        el.props.put("rows", r)
        el.crop = null
    }

    /** count_grows: cols / rows = cells x LEDs per cell (LoxyCanvasRenderer draws that pitch). */
    private fun syncLedCount(e: LoxyCanvasLayout.Element) {
        if (e.type != LoxyCanvasLayout.LED) return
        if (e.props.optString("scale", "") != LoxyCanvasRenderer.SCALE_COUNT_GROWS) return
        val per = e.props.optInt(PER_CELL, LoxyCanvasRenderer.LEDS_PER_CELL)
            .coerceIn(1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL)
        val c = (e.w * per).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val r = (e.h * per).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        if (c == ledCols(e) && r == ledRows(e)) return
        remapLed(e, JSONObject(e.props.toString()), c, r)
    }

    /** A lock screen clock shows seconds (the stand-in then ticks every second). */
    fun hasSeconds(): Boolean = canvas == LoxyCanvasLayout.LOCK &&
        layout.canvas(canvas).any {
            it.type == LoxyCanvasLayout.CLOCK && it.props.optBoolean("seconds", false)
        }

    fun setLedFrames(id: String, frames: List<ByteArray>) {
        val arr = JSONArray()
        for (f in frames) arr.put(LoxyLedFrames.encode(f))
        setProp(id, "frames", arr)
    }

    fun hasAnimatedLed(): Boolean = layout.canvas(canvas).any {
        it.type == LoxyCanvasLayout.LED && (it.props.optJSONArray("frames")?.length() ?: 0) > 1
    }

    // ------------------------------------------------------------------ system keys

    fun useAodWallpaper(on: Boolean) {
        aodWallpaper = on
        io.execute {
            // Only "dim_wallpaper" keeps the wallpaper on in AOD (SystemUI WallpaperRepository).
            Settings.Secure.putString(cr, LoxyKeys.AOD_STYLE, if (on) "dim_wallpaper" else "lock")
        }
    }

    fun aodEnabled(): Boolean = try {
        AmbientDisplayConfiguration(getApplication<Application>())
                .alwaysOnEnabled(UserHandle.myUserId())
    } catch (e: RuntimeException) {
        true
    }

    private fun readAodWallpaper(): Boolean {
        val style = Settings.Secure.getString(cr, LoxyKeys.AOD_STYLE)
        return if (!style.isNullOrEmpty()) {
            style == "dim_wallpaper"
        } else {
            Settings.Secure.getInt(cr, "doze_always_on_wallpaper_enabled", 0) == 1
        }
    }

    /**
     * SystemUI still takes the clock face, the depth effect and the notification look from the
     * old keys: the first lock screen clock and the notification area write them too, so what
     * the editor shows is what the phone does.
     */
    private fun mirrorLegacy() {
        val lock = layout.canvas(LoxyCanvasLayout.LOCK)
        val clock = lock.firstOrNull { it.type == LoxyCanvasLayout.CLOCK }
        val notif = lock.firstOrNull { it.type == LoxyCanvasLayout.NOTIFICATIONS }
        // Item 116: the system's clock record is always the Loxy clock; its look is the
        // document's ("Görünüm"), so no other face may be chosen from anywhere.
        val face = clock?.let { FACE_GLASS }
        val depth = clock?.props?.takeIf { it.has("depth") }?.optBoolean("depth", true)
        val mode = notif?.props?.optString("mode", "")?.takeIf { it.isNotEmpty() }
        io.execute {
            try {
                if (face != null && face != Settings.Secure.getString(cr, LoxyKeys.CLOCK_STYLE)) {
                    Settings.Secure.putString(cr, LoxyKeys.CLOCK_STYLE, face)
                    val json = JSONObject()
                    json.put("clockId", face)
                    json.put("_applied_timestamp", System.currentTimeMillis())
                    Settings.Secure.putString(cr, CLOCK_FACE_KEY, json.toString())
                }
                if (depth != null) {
                    Settings.Secure.putInt(cr, LoxyKeys.CLOCK_DEPTH, if (depth) 1 else 0)
                }
                if (mode != null) {
                    Settings.Secure.putString(cr, LoxyKeys.LOCK_NOTIF_MODE,
                            if (mode == "icons") "compact" else mode)
                }
            } catch (e: JSONException) {
                Log.w(TAG, "Old keys not written", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Old keys not written", e)
            }
        }
    }

    companion object {
        /** "Gösterim": shown on both canvases. */
        const val BOTH = "both"
        /** props.twin: id of the linked copy on the other canvas. */
        const val TWIN = "twin"
        /** Widget props.provider: flattened AppWidgetProviderInfo component. */
        const val PROVIDER = "provider"
        const val PER_CELL = "perCell"
        const val COLOR_FROM = "colorFrom"

        private const val TAG = "LoxyCanvasEditor"
        private const val MAX_UNDO = 50
        private const val CLOCK_FACE_KEY = "lock_screen_custom_clock_face"

        private fun limitText(max: Int) = "Bu öğeden en fazla $max tane olabilir"

        /** Natural weight of each face (LoxyLockPage.defaultWeight); 0 = one weight only. */
        private fun defaultWeight(face: String): Int = when (face) {
            "LOXY_HAIRLINE" -> 100
            "LOXY_SERIF" -> 400
            "LOXY_SANS" -> 700
            "LOXY_GLASS", "LOXY_CURSIVE" -> 500
            else -> 0
        }
    }
}
