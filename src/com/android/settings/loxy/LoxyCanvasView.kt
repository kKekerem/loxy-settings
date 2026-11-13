/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyGlassShader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Touch handling of the canvas (§5): tap selects, drag moves (cells, ghost box, spring settle,
 * elements in the way move aside), the selected element's whole edges and corners resize
 * (at least 36 dp touch band), double tap on an LED matrix opens crop mode.
 */
internal class CanvasController(private val model: LoxyCanvasEditorModel) {
    /** Set on every draw; gestures map fingers through it. */
    var geom: CanvasGeometry? = null
    var scope: CoroutineScope? = null
    var view: View? = null
    /** Half of the edge touch band, px (each side of the edge). */
    var bandPx = 60f
    var onSelect: () -> Unit = {}

    private enum class Mode { NONE, MOVE, RESIZE, CROP }

    private var mode = Mode.NONE
    private var targetId: String? = null
    private var mask = 0
    private var lastTapId: String? = null
    private var lastTapTime = 0L
    private val tmp = RectF()
    private val tmp2 = RectF()

    var dragId by mutableStateOf<String?>(null)
        private set
    var moveDx by mutableFloatStateOf(0f)
        private set
    var moveDy by mutableFloatStateOf(0f)
        private set
    var resize by mutableStateOf<IntArray?>(null)
        private set
    var ghost by mutableStateOf<IntArray?>(null)
        private set
    var ghostOk by mutableStateOf(true)
        private set
    var cropId by mutableStateOf<String?>(null)
    var cropCandidate by mutableStateOf<IntArray?>(null)
        private set
    var settle by mutableStateOf<Map<String, FloatArray>>(emptyMap())
        private set
    val settleProgress = Animatable(0f)
    /** An element is being moved: the trash shows at the top (§5 "Silme"). */
    var moving by mutableStateOf(false)
        private set
    var overTrash by mutableStateOf(false)
        private set
    /** The trash area in the canvas view's coordinates (centred, from [trashSize]). */
    private val trashRect = RectF()
    private var trashW = 0f
    private var trashH = 0f
    private var trashTop = 0f
    /** Width of the canvas view, set on every draw. */
    var viewWidth = 0f
    /** Where the canvas view is in the window (for drags that start in the catalog). */
    var originX = 0f
    var originY = 0f
    /** Type being dragged in from the catalog, null otherwise. */
    var incoming by mutableStateOf<String?>(null)
        private set
    private var startX = 0f
    private var startY = 0f

    /** Forget any gesture state (canvas switch). */
    fun reset() {
        cropId = null
        clearDrag()
        settle = emptyMap()
        mode = Mode.NONE
        targetId = null
        incoming = null
    }

    fun trashSize(width: Float, height: Float, top: Float) {
        trashW = width
        trashH = height
        trashTop = top
    }

    // ------------------------------------------------------------------ catalog drag

    /**
     * A catalog sample dragged over the window at ([rootX], [rootY]): shows the cells it would
     * take (centred under the finger), or nothing when the finger is off the phone.
     */
    fun dragIncoming(type: String, rootX: Float, rootY: Float) {
        incoming = type
        val cells = incomingCells(type, rootX, rootY)
        val cur = ghost
        if (cells == null) {
            ghost = null
            return
        }
        if (cur != null && cur.contentEquals(cells)) return
        ghost = cells
        ghostOk = true
        if (cur != null) view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** The drop of a catalog sample: its cells (col, row, w, h), or null off the phone. */
    fun dropIncoming(type: String, rootX: Float, rootY: Float): IntArray? {
        val cells = incomingCells(type, rootX, rootY)
        incoming = null
        ghost = null
        return cells
    }

    fun cancelIncoming() {
        incoming = null
        ghost = null
    }

    private fun incomingCells(type: String, rootX: Float, rootY: Float): IntArray? {
        val g = geom ?: return null
        val x = rootX - originX
        val y = rootY - originY
        if (!g.phone.contains(x, y)) return null
        val size = defaultCells(type)
        val rows = LoxyCanvasLayout.rows(model.canvas)
        val col = clampI(((x - g.area.left) / g.cellW - size[0] / 2f).roundToInt(), 0,
            LoxyCanvasLayout.COLS - size[0])
        val row = clampI(((y - g.area.top) / g.cellH - size[1] / 2f).roundToInt(), 0,
            rows - size[1])
        return intArrayOf(col, row, size[0], size[1])
    }

    /** Copies what is being shown into [out] (reads Compose state: the draw follows it). */
    fun display(out: DisplayState, layout: LoxyCanvasLayout, canvasName: String) {
        out.dragId = dragId
        out.moveDx = moveDx
        out.moveDy = moveDy
        out.resize = resize
        out.ghost = ghost
        out.ghostOk = ghostOk
        val crop = cropId
        out.cropId = crop
        out.cropRect = if (crop == null) null
        else cropCandidate ?: layout.find(canvasName, crop)?.let { currentCrop(it) }
        out.settle = settle
        out.settleProgress = settleProgress.value
        out.grid = incoming != null && ghost != null
        out.overTrash = overTrash
    }

    suspend fun handle(input: PointerInputScope) {
        input.awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = down.position
            val slop = viewConfiguration.touchSlop
            begin(start.x, start.y)
            var dragging = false
            var finished = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || !change.pressed) {
                        if (dragging) end(true) else tap(start.x, start.y, down.uptimeMillis)
                        finished = true
                        break
                    }
                    val dx = change.position.x - start.x
                    val dy = change.position.y - start.y
                    if (!dragging && dx * dx + dy * dy > slop * slop) dragging = startDrag()
                    if (dragging) {
                        move(dx, dy)
                        change.consume()
                    }
                }
            } finally {
                if (!finished && dragging) end(false)
            }
        }
    }

    // ------------------------------------------------------------------ gesture steps

    private fun begin(x: Float, y: Float) {
        mode = Mode.NONE
        targetId = null
        mask = 0
        startX = x
        startY = y
        if (settle.isNotEmpty()) {
            settle = emptyMap()
            scope?.launch { settleProgress.snapTo(0f) }
        }
        val g = geom ?: return
        val canvasName = model.canvas
        val crop = cropId
        if (crop != null) {
            // Crop mode: only the crop frame's edges react; a tap elsewhere ends it.
            val e = model.layout.find(canvasName, crop) ?: return
            LoxyCanvasRenderer.cellRect(e, g.area, canvasName, tmp)
            val m = edgeMask(cropFrame(e, tmp, currentCrop(e), tmp2), x, y)
            if (m != 0) {
                mode = Mode.CROP
                targetId = crop
                mask = m
            }
            return
        }
        val sel = model.selected
        if (sel != null) {
            LoxyCanvasRenderer.cellRect(sel, g.area, canvasName, tmp)
            val m = edgeMask(tmp, x, y)
            if (m != 0) {
                mode = Mode.RESIZE
                targetId = sel.id
                mask = m
                return
            }
        }
        val hit = hit(x, y) ?: return
        mode = Mode.MOVE
        targetId = hit.id
    }

    private fun startDrag(): Boolean {
        if (mode == Mode.NONE || targetId == null) return false
        clearDrag()
        if (mode != Mode.CROP) dragId = targetId
        moving = mode == Mode.MOVE
        return true
    }

    private fun move(dx: Float, dy: Float) {
        val g = geom ?: return
        val id = targetId ?: return
        val canvasName = model.canvas
        val e = model.layout.find(canvasName, id) ?: return
        val rows = LoxyCanvasLayout.rows(canvasName)
        when (mode) {
            Mode.MOVE -> {
                moveDx = dx / g.cellW
                moveDy = dy / g.cellH
                trashRect.set(viewWidth / 2f - trashW / 2f, trashTop, viewWidth / 2f + trashW / 2f,
                    trashTop + trashH)
                val over = trashRect.contains(startX + dx, startY + dy)
                if (over != overTrash) {
                    overTrash = over
                    view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                val col = clampI((e.col + moveDx).roundToInt(), 0, LoxyCanvasLayout.COLS - e.w)
                val row = clampI((e.row + moveDy).roundToInt(), 0, rows - e.h)
                setGhost(e, col, row, e.w, e.h)
            }
            Mode.RESIZE -> {
                val t = LoxyCanvasLayout.TYPES[e.type] ?: return
                val dc = (dx / g.cellW).roundToInt()
                val dr = (dy / g.cellH).roundToInt()
                var l = e.col
                var top = e.row
                var r = e.col + e.w
                var b = e.row + e.h
                if ((mask and EDGE_LEFT) != 0) l = clampI(e.col + dc, 0, r - t.minW)
                if ((mask and EDGE_RIGHT) != 0) r = clampI(r + dc, l + t.minW, LoxyCanvasLayout.COLS)
                if ((mask and EDGE_TOP) != 0) top = clampI(e.row + dr, 0, b - t.minH)
                if ((mask and EDGE_BOTTOM) != 0) b = clampI(b + dr, top + t.minH, rows)
                val cand = intArrayOf(l, top, r - l, b - top)
                if (resize?.contentEquals(cand) != true) {
                    resize = cand
                    setGhost(e, l, top, r - l, b - top)
                }
            }
            Mode.CROP -> {
                LoxyCanvasRenderer.cellRect(e, g.area, canvasName, tmp)
                val pitch = ledGrid(e, tmp)[2]
                if (pitch <= 0f) return
                val cols = ledCols(e)
                val ledRows = ledRows(e)
                val base = currentCrop(e)
                val dh = (dx / pitch).roundToInt()
                val dv = (dy / pitch).roundToInt()
                var l = base[0]
                var t = base[1]
                var r = base[2]
                var b = base[3]
                if ((mask and EDGE_LEFT) != 0) l = clampI(base[0] + dh, 0, r - 1)
                if ((mask and EDGE_RIGHT) != 0) r = clampI(base[2] + dh, l + 1, cols)
                if ((mask and EDGE_TOP) != 0) t = clampI(base[1] + dv, 0, b - 1)
                if ((mask and EDGE_BOTTOM) != 0) b = clampI(base[3] + dv, t + 1, ledRows)
                val cand = intArrayOf(l, t, r, b)
                val prev = cropCandidate
                if (prev?.contentEquals(cand) != true) {
                    if (prev != null) view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    cropCandidate = cand
                }
            }
            Mode.NONE -> {}
        }
    }

    private fun end(commit: Boolean) {
        val id = targetId
        val e = if (id == null) null else model.layout.find(model.canvas, id)
        if (e != null) {
            when (mode) {
                Mode.MOVE -> if (commit && overTrash) {
                    // Dropped on the trash; the lock screen's notification area stays.
                    if (model.canRemove(e) && model.remove(e.id)) {
                        confirm()
                    } else {
                        view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
                        if (!model.canRemove(e)) model.say("Bildirim alanı silinemez, yalnız taşınır")
                        drop(e, false)
                    }
                } else {
                    drop(e, commit)
                }
                Mode.RESIZE -> {
                    val r = resize
                    val changed = r != null &&
                        !(r[0] == e.col && r[1] == e.row && r[2] == e.w && r[3] == e.h)
                    if (commit && r != null && changed) {
                        if (model.place(e.id, r[0], r[1], r[2], r[3])) confirm() else reject()
                    }
                }
                Mode.CROP -> {
                    val c = cropCandidate
                    if (commit && c != null) {
                        val full = c[0] == 0 && c[1] == 0 && c[2] == ledCols(e) &&
                            c[3] == ledRows(e)
                        model.editElement(e.id) { it.crop = if (full) null else c.copyOf() }
                    }
                }
                Mode.NONE -> {}
            }
        }
        clearDrag()
        mode = Mode.NONE
        targetId = null
    }

    /** Drop after a move: settle into the new cells, or spring back when there is no room. */
    private fun drop(e: LoxyCanvasLayout.Element, commit: Boolean) {
        val canvasName = model.canvas
        val before = HashMap<String, IntArray>()
        for (o in model.layout.canvas(canvasName)) before[o.id] = intArrayOf(o.col, o.row)
        val target = ghost
        val dx = moveDx
        val dy = moveDy
        if (commit && target != null && !(target[0] == e.col && target[1] == e.row)) {
            if (model.place(e.id, target[0], target[1], e.w, e.h)) confirm() else reject()
        }
        val offsets = HashMap<String, FloatArray>()
        for (o in model.layout.canvas(canvasName)) {
            val b = before[o.id] ?: continue
            var ox = (b[0] - o.col).toFloat()
            var oy = (b[1] - o.row).toFloat()
            if (o.id == e.id) {
                ox += dx
                oy += dy
            }
            if (ox != 0f || oy != 0f) offsets[o.id] = floatArrayOf(ox, oy)
        }
        startSettle(offsets)
    }

    private fun startSettle(offsets: Map<String, FloatArray>) {
        val s = scope
        if (offsets.isEmpty() || s == null) {
            settle = emptyMap()
            return
        }
        settle = offsets
        // Undispatched: progress is 1 before the next frame draws, so nothing jumps.
        s.launch(start = CoroutineStart.UNDISPATCHED) {
            settleProgress.snapTo(1f)
            settleProgress.animateTo(0f, loxySpring())
            settle = emptyMap()
        }
    }

    private fun tap(x: Float, y: Float, time: Long) {
        val g = geom ?: return
        val canvasName = model.canvas
        val crop = cropId
        if (crop != null) {
            val e = model.layout.find(canvasName, crop)
            val inside = e != null && run {
                LoxyCanvasRenderer.cellRect(e, g.area, canvasName, tmp)
                tmp.contains(x, y)
            }
            if (!inside) cropId = null
            return
        }
        val e = hit(x, y)
        if (e == null) {
            model.selectedId = null
            lastTapId = null
            return
        }
        val double = e.id == lastTapId &&
            time - lastTapTime <= android.view.ViewConfiguration.getDoubleTapTimeout()
        if (double && e.type == LoxyCanvasLayout.LED) {
            cropId = e.id
            lastTapId = null
            model.selectedId = e.id
            view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            model.say("Kenarları çekerek kırp")
            return
        }
        lastTapId = e.id
        lastTapTime = time
        model.selectedId = e.id
        onSelect()
    }

    // ------------------------------------------------------------------ helpers

    private fun clearDrag() {
        moving = false
        overTrash = false
        dragId = null
        moveDx = 0f
        moveDy = 0f
        resize = null
        ghost = null
        ghostOk = true
        cropCandidate = null
    }

    private fun setGhost(e: LoxyCanvasLayout.Element, col: Int, row: Int, w: Int, h: Int) {
        val cur = ghost
        if (cur != null && cur[0] == col && cur[1] == row && cur[2] == w && cur[3] == h) return
        ghost = intArrayOf(col, row, w, h)
        val same = col == e.col && row == e.row && w == e.w && h == e.h
        ghostOk = same || model.canPlace(e.id, col, row, w, h)
        if (cur != null) view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun hit(x: Float, y: Float): LoxyCanvasLayout.Element? {
        val g = geom ?: return null
        val canvasName = model.canvas
        val list = model.layout.canvas(canvasName)
        for (i in list.indices.reversed()) {
            val e = list[i]
            LoxyCanvasRenderer.cellRect(e, g.area, canvasName, tmp)
            if (tmp.contains(x, y)) return e
        }
        return null
    }

    /**
     * Which edges of [r] a finger at (x, y) holds: a band of [bandPx] outside each edge plus up
     * to [bandPx] inside it (a quarter of the size at most, so the middle still moves).
     */
    private fun edgeMask(r: RectF, x: Float, y: Float): Int {
        val band = bandPx
        if (x < r.left - band || x > r.right + band || y < r.top - band || y > r.bottom + band) {
            return 0
        }
        val inset = minOf(band, r.width() * 0.25f, r.height() * 0.25f)
        var m = 0
        if (x <= r.left + inset) m = m or EDGE_LEFT
        if (x >= r.right - inset) m = m or EDGE_RIGHT
        if (y <= r.top + inset) m = m or EDGE_TOP
        if (y >= r.bottom - inset) m = m or EDGE_BOTTOM
        return m
    }

    private fun confirm() {
        view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    private fun reject() {
        view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
        model.say("Yer yok")
    }
}

/** The blurred wallpaper the glass clock samples, and whether the wallpaper is light. */
internal class ClockBackdrop(
    val blurred: Bitmap?,
    val light: Boolean,
    /** The wallpaper itself: the glass body bends it (item 117). */
    val sharp: Bitmap? = null,
)

/**
 * [wallpaper] scaled down 8x and blurred with the dual Kawase blur (LoxyGlassShader), off the
 * main thread, once per wallpaper.
 */
@Composable
internal fun rememberClockBackdrop(wallpaper: Bitmap?): ClockBackdrop {
    val context = LocalContext.current
    val backdrop by produceState(ClockBackdrop(null, false), wallpaper) {
        value = withContext(Dispatchers.Default) { makeClockBackdrop(context, wallpaper) }
    }
    return backdrop
}

private fun makeClockBackdrop(context: Context, wallpaper: Bitmap?): ClockBackdrop {
    val light = try {
        val wm = WallpaperManager.getInstance(context)
        val which = if (wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
            WallpaperManager.FLAG_LOCK
        } else {
            WallpaperManager.FLAG_SYSTEM
        }
        val colors = wm.getWallpaperColors(which)
        colors != null && (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
    } catch (e: RuntimeException) {
        false
    }
    if (wallpaper == null) return ClockBackdrop(null, light)
    val blurred = try {
        val small = Bitmap.createScaledBitmap(wallpaper, maxOf(1, wallpaper.width / 8),
            maxOf(1, wallpaper.height / 8), true)
        LoxyGlassShader.kawaseBlur(small, 3, 1f)
    } catch (e: RuntimeException) {
        null
    }
    return ClockBackdrop(blurred, light, wallpaper)
}

/** The lock screen wallpaper, loaded once off the main thread. */
@Composable
internal fun rememberLockWallpaper(): Bitmap? {
    val context = LocalContext.current
    val wallpaper by produceState<Bitmap?>(null, context) {
        value = withContext(Dispatchers.IO) { loadLockWallpaper(context) }
    }
    return wallpaper
}

/**
 * The phone with the canvas being edited. With [preview] it fills its box at the real size
 * and shows no editor marks (§5 "Önizle").
 */
@Composable
internal fun LoxyCanvasView(
    model: LoxyCanvasEditorModel,
    controller: CanvasController?,
    wallpaper: Bitmap?,
    backdrop: ClockBackdrop,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Item 120: the canvas starts below the notch (+ gap), exactly as on the lock screen.
    val statusTop = LoxyCanvasRenderer.canvasTop(
        WindowInsets.statusBars.getTop(density),
        view.display?.cutout?.safeInsetTop ?: 0,
        density.density,
    )
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val screen = remember(context) { realScreenSize(context) }
    val painter = remember(context) {
        CanvasPainter(context).also { it.accent = LoxyDesign.accent(context) }
    }
    val display = remember { DisplayState() }
    val flash = rememberVectorPainter(Icons.Filled.FlashlightOn)
    val camera = rememberVectorPainter(Icons.Filled.PhotoCamera)
    val silent = rememberVectorPainter(Icons.Filled.NotificationsOff)
    val app = rememberVectorPainter(Icons.Filled.Apps)
    val iconCache = remember { HashMap<String, Drawable?>() }
    var ledTime by remember { mutableLongStateOf(0L) }
    var minute by remember { mutableIntStateOf(0) }
    val canvasName = model.canvas
    val revision = model.revision
    val animatedLed = remember(revision, canvasName) { model.hasAnimatedLed() }
    val icons = remember(revision, canvasName) { shortcutIcons(context, model, iconCache) }
    val widgetCache = remember { HashMap<String, WidgetLook>() }
    val widgets = remember(revision, canvasName) { widgetLooks(context, model, widgetCache) }
    val description = remember(revision, canvasName) { describe(model) }
    val seconds = remember(revision, canvasName) { model.hasSeconds() }
    val band = with(density) { 20.dp.toPx() }

    LaunchedEffect(animatedLed) {
        if (animatedLed) {
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { ledTime = it - start }
            }
        }
    }
    LaunchedEffect(seconds) {
        // The clock stand-in follows the minute (the second when a clock shows seconds).
        val period = if (seconds) 1_000L else 60_000L
        while (true) {
            delay(period - System.currentTimeMillis() % period + 20L)
            minute++
        }
    }
    if (controller != null) {
        SideEffect {
            controller.scope = scope
            controller.view = view
            controller.bandPx = band
        }
    }
    val input = if (controller != null && !preview) {
        Modifier
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                controller.originX = p.x
                controller.originY = p.y
            }
            .pointerInput(controller) { controller.handle(this) }
    } else {
        Modifier
    }
    Canvas(modifier.semantics { contentDescription = description }.then(input)) {
        val g = CanvasGeometry.compute(size.width, size.height, screen, statusTop, navBottom,
            if (preview) 1f else 0.94f)
        controller?.geom = g
        controller?.viewWidth = size.width
        // State read here so the canvas redraws on every change, minute and LED frame.
        @Suppress("UNUSED_VARIABLE")
        val layoutRevision = model.revision
        @Suppress("UNUSED_VARIABLE")
        val tick = minute
        val ledMs = ledTime
        if (controller != null && !preview) {
            controller.display(display, model.layout, canvasName)
        } else {
            display.clear()
        }
        val spots = ArrayList<IconSpot>()
        val now = System.currentTimeMillis()
        painter.blurredWallpaper = backdrop.blurred
        painter.sharpWallpaper = backdrop.sharp
        painter.lightWallpaper = backdrop.light
        drawIntoCanvas { c ->
            painter.draw(
                c.nativeCanvas, model.layout, canvasName, g, wallpaper, model.aodWallpaper,
                preview, display, if (preview) null else model.selectedId, now, ledMs, icons,
                widgets, spots,
            )
        }
        for (s in spots) {
            val p = when (s.action) {
                "camera" -> camera
                "silent" -> silent
                "app" -> app
                else -> flash
            }
            val side = min(s.rect.width(), s.rect.height()) * 0.4f
            translate(left = s.rect.centerX() - side / 2f, top = s.rect.centerY() - side / 2f) {
                with(p) {
                    draw(Size(side, side), alpha = s.alpha, colorFilter = ColorFilter.tint(Color.White))
                }
            }
        }
    }
}

private fun shortcutIcons(
    context: Context,
    model: LoxyCanvasEditorModel,
    cache: HashMap<String, Drawable?>,
): Map<String, Drawable> {
    val out = HashMap<String, Drawable>()
    for (e in model.layout.canvas(model.canvas)) {
        if (e.type != LoxyCanvasLayout.SHORTCUT) continue
        if (e.props.optString("action", "") != "app") continue
        val target = e.props.optString("target", "")
        if (target.isEmpty()) continue
        val d = if (cache.containsKey(target)) cache[target] else loadAppIcon(context, target)
        cache[target] = d
        if (d != null) out[e.id] = d
    }
    return out
}

private fun widgetLooks(
    context: Context,
    model: LoxyCanvasEditorModel,
    cache: HashMap<String, WidgetLook>,
): Map<String, WidgetLook> {
    val out = HashMap<String, WidgetLook>()
    for (e in model.layout.canvas(model.canvas)) {
        if (e.type != LoxyCanvasLayout.WIDGET) continue
        val provider = e.props.optString(LoxyCanvasEditorModel.PROVIDER, "")
        if (provider.isEmpty()) continue
        out[e.id] = cache.getOrPut(provider) { loadWidgetLook(context, provider) }
    }
    return out
}

/** Label and icon of an installed widget provider (flattened component). */
internal fun loadWidgetLook(context: Context, provider: String): WidgetLook {
    val cn = ComponentName.unflattenFromString(provider) ?: return WidgetLook(null, provider)
    return try {
        val info = AppWidgetManager.getInstance(context)?.installedProviders
            ?.firstOrNull { it.provider == cn }
        if (info == null) {
            WidgetLook(null, "Yüklü değil")
        } else {
            WidgetLook(
                info.loadIcon(context, context.resources.displayMetrics.densityDpi),
                info.loadLabel(context.packageManager) ?: cn.packageName,
            )
        }
    } catch (e: RuntimeException) {
        WidgetLook(null, cn.packageName)
    }
}

internal fun loadAppIcon(context: Context, target: String): Drawable? = try {
    val pm = context.packageManager
    val cn = ComponentName.unflattenFromString(target)
    if (cn != null) pm.getActivityIcon(cn) else pm.getApplicationIcon(target)
} catch (e: PackageManager.NameNotFoundException) {
    null
}

/** TalkBack: each element with its name and place (§11). */
private fun describe(model: LoxyCanvasEditorModel): String {
    val list = model.layout.canvas(model.canvas)
    val parts = ArrayList<String>()
    for (e in list) {
        parts.add("${typeName(e.type)}, ${e.row + 1}. satır, genişlik ${e.w} kare")
    }
    val name = if (model.canvas == LoxyCanvasLayout.AOD) "AOD" else "Kilit ekranı"
    return if (parts.isEmpty()) name else name + ": " + parts.joinToString("; ")
}
