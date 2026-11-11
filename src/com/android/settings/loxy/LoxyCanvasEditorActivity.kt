/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.Application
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
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyLedFrames
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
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
        setContent {
            LoxyEditorTheme {
                LoxyCanvasEditorScreen(model, onDone = { finish() })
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
            copy = l.duplicate(canvas, id)
            copy != null
        }
        if (ok) selectedId = copy?.id else say("Yer yok")
    }

    /** The lock screen's notification area can only be moved (§3). */
    fun canRemove(e: LoxyCanvasLayout.Element): Boolean =
        !(e.type == LoxyCanvasLayout.NOTIFICATIONS && canvas == LoxyCanvasLayout.LOCK)

    fun remove(id: String) {
        val e = layout.find(canvas, id) ?: return
        if (!canRemove(e)) {
            say("Bildirim alanı silinemez, yalnız taşınır")
            return
        }
        if (edit { l -> l.remove(canvas, id) } && selectedId == id) selectedId = null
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

    fun place(id: String, col: Int, row: Int, w: Int, h: Int): Boolean =
        edit { l -> l.place(canvas, id, col, row, w, h) }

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
        val e = layout.find(canvas, id) ?: return
        val key = "$id/ledsize"
        if (lastCoalesce != key || ledResizeBase == null) {
            ledResizeBase = try {
                JSONObject(e.props.toString())
            } catch (ex: JSONException) {
                null
            }
        }
        val base = ledResizeBase ?: return
        val oldCols = base.optInt("cols", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val oldRows = base.optInt("rows", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val c = cols.coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        val r = rows.coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)
        edit(key) { l ->
            val el = l.find(canvas, id) ?: return@edit false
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
            true
        }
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
        val face = clock?.props?.optString("face", "")?.takeIf { it.isNotEmpty() }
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

    private companion object {
        const val TAG = "LoxyCanvasEditor"
        const val MAX_UNDO = 50
        const val CLOCK_FACE_KEY = "lock_screen_custom_clock_face"

        fun limitText(max: Int) = "Bu öğeden en fazla $max tane olabilir"

        /** Natural weight of each face (LoxyLockPage.defaultWeight); 0 = one weight only. */
        fun defaultWeight(face: String): Int = when (face) {
            "LOXY_HAIRLINE" -> 100
            "LOXY_SERIF" -> 400
            "LOXY_SANS" -> 700
            "LOXY_GLASS", "LOXY_CURSIVE" -> 500
            else -> 0
        }
    }
}
