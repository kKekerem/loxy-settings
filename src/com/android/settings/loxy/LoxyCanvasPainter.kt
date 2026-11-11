/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowManager
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyLedFrames
import com.loxy.common.LoxySquircle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the phone and its 6 x 12 canvas sit in the editor (px). The canvas is the screen
 * between the status bar and the navigation bar, as on the lock screen (LoxyClockView).
 */
internal class CanvasGeometry(val phone: RectF, val area: Rect, val scale: Float) {
    val cellW: Float get() = area.width() / LoxyCanvasLayout.COLS.toFloat()
    val cellH: Float get() = area.height() / LoxyCanvasLayout.ROWS.toFloat()

    companion object {
        fun compute(
            width: Float,
            height: Float,
            screen: IntArray,
            statusTop: Int,
            navBottom: Int,
            fill: Float,
        ): CanvasGeometry {
            val sw = screen[0].toFloat()
            val sh = screen[1].toFloat()
            val s = max(0.01f, min(width * fill / sw, height * fill / sh))
            val pw = sw * s
            val ph = sh * s
            val left = (width - pw) / 2f
            val top = (height - ph) / 2f
            val area = Rect(
                left.roundToInt(),
                (top + statusTop * s).roundToInt(),
                (left + pw).roundToInt(),
                (top + (sh - navBottom) * s).roundToInt(),
            )
            return CanvasGeometry(RectF(left, top, left + pw, top + ph), area, s)
        }
    }
}

/** What a finger is doing right now; drawn, never stored. */
internal class DisplayState {
    var dragId: String? = null
    /** Move offset of [dragId] in cells. */
    var moveDx = 0f
    var moveDy = 0f
    /** Resize candidate of [dragId]: col, row, w, h. */
    var resize: IntArray? = null
    /** Target cells of the drag: col, row, w, h. */
    var ghost: IntArray? = null
    var ghostOk = true
    var cropId: String? = null
    /** Crop of [cropId] being shown: left, top, right, bottom in LEDs. */
    var cropRect: IntArray? = null
    /** Spring back offsets (cells) at progress 1. */
    var settle: Map<String, FloatArray> = emptyMap()
    var settleProgress = 0f

    fun clear() {
        dragId = null
        moveDx = 0f
        moveDy = 0f
        resize = null
        ghost = null
        ghostOk = true
        cropId = null
        cropRect = null
        settle = emptyMap()
        settleProgress = 0f
    }
}

/** A shortcut whose icon is a vector (flashlight, camera, silent, app without icon). */
internal class IconSpot(val action: String, val rect: RectF, val alpha: Float)

internal const val FACE_GLASS = "LOXY_GLASS"

internal const val EDGE_LEFT = 1
internal const val EDGE_TOP = 2
internal const val EDGE_RIGHT = 4
internal const val EDGE_BOTTOM = 8

internal fun clampI(v: Int, lo: Int, hi: Int): Int = max(lo, min(hi, v))

internal fun ledCols(e: LoxyCanvasLayout.Element): Int =
    e.props.optInt("cols", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)

internal fun ledRows(e: LoxyCanvasLayout.Element): Int =
    e.props.optInt("rows", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)

/** The crop of an LED element, clamped as LoxyCanvasRenderer clamps it; full when none. */
internal fun currentCrop(e: LoxyCanvasLayout.Element): IntArray {
    val cols = ledCols(e)
    val rows = ledRows(e)
    val c = e.crop
    if (c == null || c.size != 4) return intArrayOf(0, 0, cols, rows)
    val l = clampI(c[0], 0, cols - 1)
    val t = clampI(c[1], 0, rows - 1)
    return intArrayOf(l, t, clampI(c[2], l + 1, cols), clampI(c[3], t + 1, rows))
}

/** The whole (uncropped) matrix inside [r]: {left, top, pitch}. */
internal fun ledGrid(e: LoxyCanvasLayout.Element, r: RectF): FloatArray {
    val cols = ledCols(e)
    val rows = ledRows(e)
    val pitch = min(r.width() / cols, r.height() / rows)
    return floatArrayOf(r.centerX() - pitch * cols / 2f, r.centerY() - pitch * rows / 2f, pitch)
}

internal fun cropFrame(e: LoxyCanvasLayout.Element, r: RectF, crop: IntArray, out: RectF): RectF {
    val g = ledGrid(e, r)
    out.set(g[0] + crop[0] * g[2], g[1] + crop[1] * g[2], g[0] + crop[2] * g[2],
        g[1] + crop[3] * g[2])
    return out
}

internal fun realScreenSize(context: Context): IntArray {
    var w = 0
    var h = 0
    try {
        val b = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
        if (b != null) {
            w = b.width()
            h = b.height()
        }
    } catch (e: RuntimeException) {
        // the display metrics below
    }
    if (w <= 0 || h <= 0) {
        w = context.resources.displayMetrics.widthPixels
        h = context.resources.displayMetrics.heightPixels
    }
    return intArrayOf(max(1, min(w, h)), max(1, max(w, h)))
}

/**
 * The lock screen wallpaper (or a live wallpaper's thumbnail), centre-cropped to the screen as
 * the lock screen shows it; null when there is none.
 */
internal fun loadLockWallpaper(context: Context): Bitmap? {
    val d: Drawable = try {
        val wm = WallpaperManager.getInstance(context)
        val which = if (wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
            WallpaperManager.FLAG_LOCK
        } else {
            WallpaperManager.FLAG_SYSTEM
        }
        val live = wm.getWallpaperInfo(which)
        val pic = if (live != null) live.loadThumbnail(context.packageManager) else wm.getDrawable(which)
        pic ?: return null
    } catch (e: RuntimeException) {
        Log.w("LoxyCanvasEditor", "Lock wallpaper unavailable", e)
        return null
    }
    val screen = realScreenSize(context)
    val s = min(1f, 1080f / screen[0])
    val w = max(1, (screen[0] * s).roundToInt())
    val h = max(1, (screen[1] * s).roundToInt())
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val iw = max(1, d.intrinsicWidth)
    val ih = max(1, d.intrinsicHeight)
    val k = max(w / iw.toFloat(), h / ih.toFloat())
    val dw = (iw * k).roundToInt()
    val dh = (ih * k).roundToInt()
    val left = (w - dw) / 2
    val top = (h - dh) / 2
    d.setBounds(left, top, left + dw, top + dh)
    d.draw(c)
    return out
}

/**
 * Draws the editor's phone: frame, wallpaper, safe areas, then the elements with
 * [LoxyCanvasRenderer] (the lock screen's own drawing code, §9.2) and the editor marks on top.
 */
internal class CanvasPainter(context: Context) {
    private val appContext = context.applicationContext
    private val density = context.resources.displayMetrics.density
    private val renderer = LoxyCanvasRenderer()
    private val state = LoxyCanvasRenderer.State()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val path = Path()
    private val mark = Path()
    private val rect = RectF()
    private val frame = RectF()
    private val matrix = Matrix()
    private val dash = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    private var shader: BitmapShader? = null
    private var shaderBitmap: Bitmap? = null
    private val saved = ArrayList<Saved>()
    var accent: Int = LoxyDesign.ACCENT_DEFAULT

    private class Saved(
        val e: LoxyCanvasLayout.Element,
        val col: Int,
        val row: Int,
        val w: Int,
        val h: Int,
        val nx: Float,
        val ny: Float,
        val crop: IntArray?,
    )

    init {
        stroke.style = Paint.Style.STROKE
    }

    fun draw(
        c: Canvas,
        layout: LoxyCanvasLayout,
        canvasName: String,
        g: CanvasGeometry,
        wallpaper: Bitmap?,
        aodWallpaper: Boolean,
        preview: Boolean,
        d: DisplayState,
        selectedId: String?,
        now: Long,
        ledTimeMs: Long,
        icons: Map<String, Drawable>,
        spots: MutableList<IconSpot>,
    ) {
        val aod = LoxyCanvasLayout.AOD == canvasName
        val radius = if (preview) 0f else g.phone.width() * 0.11f
        if (!preview) {
            // Thin squircle frame around the screen (§4).
            val bezel = max(2f, g.phone.width() * 0.016f)
            rect.set(g.phone.left - bezel, g.phone.top - bezel, g.phone.right + bezel,
                g.phone.bottom + bezel)
            path.reset()
            LoxySquircle.addRect(path, rect, radius + bezel, LoxySquircle.N_ICON)
            fill.color = 0xFF2A2A2E.toInt()
            c.drawPath(path, fill)
        }
        path.reset()
        LoxySquircle.addRect(path, g.phone, radius, LoxySquircle.N_ICON)
        fill.color = Color.BLACK
        c.drawPath(path, fill)
        if (wallpaper != null && (!aod || aodWallpaper)) {
            val sh = shaderFor(wallpaper)
            matrix.setScale(g.phone.width() / wallpaper.width, g.phone.height() / wallpaper.height)
            matrix.postTranslate(g.phone.left, g.phone.top)
            sh.setLocalMatrix(matrix)
            wallPaint.setShader(sh)
            c.drawPath(path, wallPaint)
            if (aod) {
                // AOD: the dimmed wallpaper.
                fill.color = 0xB3000000.toInt()
                c.drawPath(path, fill)
            }
        }
        val save = c.save()
        c.clipRect(g.phone)
        val list = layout.canvas(canvasName)
        apply(list, d)
        try {
            if (!preview) drawSafeAreas(c, g, aod, layout, canvasName, d)
            if (!preview && d.dragId != null && d.cropId == null) drawGrid(c, g)
            if (!preview) d.ghost?.let { drawGhost(c, g, it, d.ghostOk) }
            state.now = now
            state.ledTimeMs = ledTimeMs
            state.editor = !preview
            state.density = density * g.scale
            state.doze = if (aod) 1f else 0f
            state.shortcutIcons = icons
            renderer.draw(c, layout, canvasName, g.area, state)
            for (e in list) {
                when (e.type) {
                    LoxyCanvasLayout.CLOCK -> {
                        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                        drawClock(c, e, rect, aod, now)
                    }
                    LoxyCanvasLayout.SHORTCUT -> {
                        val action = e.props.optString("action", "flashlight")
                        if (action != "app" || icons[e.id] == null) {
                            LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                            spots.add(IconSpot(action, RectF(rect),
                                e.alpha * (if (aod) 0.85f else 1f)))
                        }
                    }
                }
            }
            if (!preview) {
                val cropId = d.cropId
                if (selectedId != null && selectedId != cropId) {
                    layout.find(canvasName, selectedId)?.let { drawSelection(c, it, g, canvasName) }
                }
                if (cropId != null) {
                    layout.find(canvasName, cropId)?.let { drawCrop(c, it, g, canvasName, d) }
                }
            }
        } finally {
            restore()
            c.restoreToCount(save)
        }
    }

    private fun shaderFor(b: Bitmap): BitmapShader {
        val s = shader
        if (s != null && shaderBitmap === b) return s
        val n = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader = n
        shaderBitmap = b
        return n
    }

    /** Shows the moving / springing elements where the finger has them, then puts them back. */
    private fun apply(list: List<LoxyCanvasLayout.Element>, d: DisplayState) {
        saved.clear()
        for (e in list) {
            val settle = d.settle[e.id]
            val dragged = e.id == d.dragId
            val cropping = e.id == d.cropId
            if (!dragged && settle == null && !cropping) continue
            saved.add(Saved(e, e.col, e.row, e.w, e.h, e.nudgeX, e.nudgeY, e.crop))
            if (dragged) {
                val r = d.resize
                if (r != null) {
                    e.col = r[0]
                    e.row = r[1]
                    e.w = r[2]
                    e.h = r[3]
                }
                e.nudgeX += d.moveDx
                e.nudgeY += d.moveDy
            }
            if (settle != null) {
                e.nudgeX += settle[0] * d.settleProgress
                e.nudgeY += settle[1] * d.settleProgress
            }
            // Crop mode shows the whole matrix; the frame marks what stays.
            if (cropping) e.crop = null
        }
    }

    private fun restore() {
        for (s in saved) {
            s.e.col = s.col
            s.e.row = s.row
            s.e.w = s.w
            s.e.h = s.h
            s.e.nudgeX = s.nx
            s.e.nudgeY = s.ny
            s.e.crop = s.crop
        }
        saved.clear()
    }

    /** Status bar, navigation bar and the AOD's last row: no element goes there (§2). */
    private fun drawSafeAreas(
        c: Canvas,
        g: CanvasGeometry,
        aod: Boolean,
        layout: LoxyCanvasLayout,
        canvasName: String,
        d: DisplayState,
    ) {
        var hitTop = false
        var hitBottom = false
        val id = d.dragId
        val bottomLimit = if (aod) g.area.top + g.cellH * LoxyCanvasLayout.AOD_ROWS
        else g.area.bottom.toFloat()
        if (id != null) {
            layout.find(canvasName, id)?.let { e ->
                LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                hitTop = rect.top < g.area.top - 1f
                hitBottom = rect.bottom > bottomLimit + 1f
            }
        }
        fill.color = if (hitTop) 0x59FF453A else 0x59000000
        c.drawRect(g.phone.left, g.phone.top, g.phone.right, g.area.top.toFloat(), fill)
        fill.color = if (hitBottom) 0x59FF453A else 0x59000000
        c.drawRect(g.phone.left, bottomLimit, g.phone.right, g.phone.bottom, fill)
    }

    /** Grid points, only while dragging (§4). */
    private fun drawGrid(c: Canvas, g: CanvasGeometry) {
        fill.color = 0x8CFFFFFF.toInt()
        val r = 1.6f * density
        for (row in 0..LoxyCanvasLayout.ROWS) {
            for (col in 0..LoxyCanvasLayout.COLS) {
                c.drawCircle(g.area.left + col * g.cellW, g.area.top + row * g.cellH, r, fill)
            }
        }
    }

    /** The cells the element will take (§5 "hayalet kutu"); red when nothing can make room. */
    private fun drawGhost(c: Canvas, g: CanvasGeometry, cells: IntArray, ok: Boolean) {
        rect.set(
            g.area.left + cells[0] * g.cellW,
            g.area.top + cells[1] * g.cellH,
            g.area.left + (cells[0] + cells[2]) * g.cellW,
            g.area.top + (cells[1] + cells[3]) * g.cellH,
        )
        rect.inset(2f * density, 2f * density)
        mark.reset()
        LoxySquircle.addRect(mark, rect, 14f * density, LoxySquircle.N_CARD)
        fill.color = if (ok) 0x26FFFFFF else 0x40FF453A
        c.drawPath(mark, fill)
        stroke.setPathEffect(dash)
        stroke.strokeWidth = 1.5f * density
        stroke.color = if (ok) 0xB3FFFFFF.toInt() else 0xE6FF453A.toInt()
        c.drawPath(mark, stroke)
        stroke.setPathEffect(null)
    }

    /** Squircle frame with handles at the corners and edge middles (§5). */
    private fun drawSelection(
        c: Canvas,
        e: LoxyCanvasLayout.Element,
        g: CanvasGeometry,
        canvasName: String,
    ) {
        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
        rect.inset(-3f * density, -3f * density)
        mark.reset()
        LoxySquircle.addRect(mark, rect, 16f * density, LoxySquircle.N_CARD)
        stroke.setPathEffect(null)
        stroke.strokeWidth = 2f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
        val corner = 5f * density
        val long = 9f * density
        val short = 3f * density
        handle(c, rect.left, rect.top, corner, corner)
        handle(c, rect.right, rect.top, corner, corner)
        handle(c, rect.left, rect.bottom, corner, corner)
        handle(c, rect.right, rect.bottom, corner, corner)
        handle(c, rect.centerX(), rect.top, long, short)
        handle(c, rect.centerX(), rect.bottom, long, short)
        handle(c, rect.left, rect.centerY(), short, long)
        handle(c, rect.right, rect.centerY(), short, long)
    }

    private fun handle(c: Canvas, cx: Float, cy: Float, hw: Float, hh: Float) {
        frame.set(cx - hw, cy - hh, cx + hw, cy + hh)
        mark.reset()
        LoxySquircle.addRect(mark, frame, min(hw, hh), LoxySquircle.N_ICON)
        fill.color = Color.WHITE
        c.drawPath(mark, fill)
        stroke.strokeWidth = 1.5f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
    }

    /** LED crop mode (§5): the whole matrix, dimmed outside the frame that stays visible. */
    private fun drawCrop(
        c: Canvas,
        e: LoxyCanvasLayout.Element,
        g: CanvasGeometry,
        canvasName: String,
        d: DisplayState,
    ) {
        val crop = d.cropRect ?: currentCrop(e)
        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
        val grid = ledGrid(e, rect)
        val m = RectF(grid[0], grid[1], grid[0] + grid[2] * ledCols(e),
            grid[1] + grid[2] * ledRows(e))
        cropFrame(e, rect, crop, frame)
        fill.color = 0xA6000000.toInt()
        c.drawRect(m.left, m.top, m.right, frame.top, fill)
        c.drawRect(m.left, frame.bottom, m.right, m.bottom, fill)
        c.drawRect(m.left, frame.top, frame.left, frame.bottom, fill)
        c.drawRect(frame.right, frame.top, m.right, frame.bottom, fill)
        val f = RectF(frame)
        mark.reset()
        LoxySquircle.addRect(mark, f, 4f * density, LoxySquircle.N_CARD)
        stroke.setPathEffect(null)
        stroke.strokeWidth = 2f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
        val long = 9f * density
        val short = 3f * density
        handle(c, f.centerX(), f.top, long, short)
        handle(c, f.centerX(), f.bottom, long, short)
        handle(c, f.left, f.centerY(), short, long)
        handle(c, f.right, f.centerY(), short, long)
    }

    /**
     * Phase 1 stand-in for the clock (the glass numerals are SystemUI's LoxyClockView): the
     * time in the element's cells with its face, weight, height, digit width, colour and zone.
     */
    private fun drawClock(c: Canvas, e: LoxyCanvasLayout.Element, r: RectF, aod: Boolean,
            now: Long) {
        val p = e.props
        val fmt = SimpleDateFormat(if (DateFormat.is24HourFormat(appContext)) "HH:mm" else "h:mm",
            Locale.getDefault())
        val tz = p.optString("tz", "")
        if (tz.isNotEmpty()) fmt.timeZone = TimeZone.getTimeZone(tz)
        val time = fmt.format(Date(now))
        val face = p.optString("face", FACE_GLASS)
        val weight = p.optInt("weight", 650).coerceIn(100, 900)
        val base = when (face) {
            "LOXY_SERIF" -> Typeface.SERIF
            "LOXY_CYBER", "LOXY_DOTS" -> Typeface.MONOSPACE
            else -> Typeface.create(LoxyDesign.FONT_FAMILY, Typeface.NORMAL)
        }
        text.setTypeface(Typeface.create(base, weight, false))
        val variable = face == FACE_GLASS || face == "LOXY_SANS" || face == "LOXY_HAIRLINE"
        val width = p.optInt("width", 75).coerceIn(62, 100)
        try {
            text.setFontVariationSettings(if (variable) "'wdth' $width, 'wght' $weight" else null)
        } catch (ex: IllegalArgumentException) {
            text.setFontVariationSettings(null)
        }
        val heightScale = p.optInt("height", 100).coerceIn(100, 200) / 100f
        val userColor = p.optInt("color", 0)
        var argb = if (userColor == 0) Color.WHITE else userColor or 0xFF000000.toInt()
        if (aod) argb = (argb and 0x00FFFFFF) or 0xD9000000.toInt()
        val glass = face == FACE_GLASS && p.optBoolean("glass", true) && !aod
        val alpha = e.alpha.coerceIn(0.1f, 1f) * (if (aod) 0.85f else 1f) *
            (if (glass) 0.55f else 1f) * ((argb ushr 24) / 255f)
        text.style = Paint.Style.FILL
        text.color = argb
        text.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        var size = r.height() * 0.8f / heightScale
        text.textSize = size
        val maxW = r.width() * 0.96f
        val w = text.measureText(time)
        if (w > maxW && w > 0f) {
            size *= maxW / w
            text.textSize = size
        }
        val x = when (e.align) {
            "start" -> {
                text.textAlign = Paint.Align.LEFT
                r.left + r.width() * 0.02f
            }
            "end" -> {
                text.textAlign = Paint.Align.RIGHT
                r.right - r.width() * 0.02f
            }
            else -> {
                text.textAlign = Paint.Align.CENTER
                r.centerX()
            }
        }
        val fm = text.fontMetrics
        val y = r.centerY() - (fm.ascent + fm.descent) / 2f
        val s = c.save()
        c.scale(1f, heightScale, r.centerX(), r.centerY())
        c.drawText(time, x, y, text)
        if (glass) {
            // Glass numerals: a light edge over the frosted fill.
            text.style = Paint.Style.STROKE
            text.strokeWidth = max(1f, size * 0.012f)
            text.color = 0xFFFFFFFF.toInt()
            text.alpha = (e.alpha.coerceIn(0.1f, 1f) * 200f).roundToInt()
            c.drawText(time, x, y, text)
            text.style = Paint.Style.FILL
        }
        c.restoreToCount(s)
    }
}
