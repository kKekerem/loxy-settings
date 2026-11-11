/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixOff
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyLedFrames
import com.loxy.common.LoxySquircle
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

// LED matrix drawing screen (LOXY_KILIT_AOD_DUZENLEYICI.md §6): five glow levels and an eraser,
// paint by dragging, fill, mirror, shift, frames with onion skin, 1-12 frames per second.
// Frames are stored with LoxyLedFrames.encode in props.frames; each stroke is one undo step.

private val LedSwatchShape = SquircleShape(12.dp)

/** Pen (long press then drag: straight line), fill, brightness brush (§6). */
private const val TOOL_PEN = 0
private const val TOOL_FILL = 1
private const val TOOL_BRIGHTNESS = 2

private fun readFrames(e: LoxyCanvasLayout.Element, cols: Int, rows: Int): MutableList<ByteArray> {
    val out = ArrayList<ByteArray>()
    val arr = e.props.optJSONArray("frames")
    if (arr != null) {
        for (i in 0 until min(arr.length(), LoxyLedFrames.MAX_FRAMES)) {
            out.add(LoxyLedFrames.decode(arr.optString(i), cols * rows))
        }
    }
    if (out.isEmpty()) out.add(LoxyLedFrames.empty(cols, rows))
    return out
}

private fun ledColor(e: LoxyCanvasLayout.Element): Int = try {
    android.graphics.Color.parseColor(e.props.optString("color", "#FFFFFF"))
} catch (ex: IllegalArgumentException) {
    android.graphics.Color.WHITE
}

/** Same level and touching (4 neighbours) becomes [level] (§6 "Doldurma"). */
private fun floodFill(frame: ByteArray, cols: Int, rows: Int, x: Int, y: Int, level: Int) {
    val start = y * cols + x
    val target = frame[start].toInt()
    if (target == level) return
    val stack = ArrayDeque<Int>()
    stack.addLast(start)
    while (stack.isNotEmpty()) {
        val i = stack.removeLast()
        if (frame[i].toInt() != target) continue
        frame[i] = level.toByte()
        val cx = i % cols
        val cy = i / cols
        if (cx > 0) stack.addLast(i - 1)
        if (cx < cols - 1) stack.addLast(i + 1)
        if (cy > 0) stack.addLast(i - cols)
        if (cy < rows - 1) stack.addLast(i + cols)
    }
}

/** Every cell of the straight line between two cells (no gaps on fast strokes). */
private fun line(x0: Int, y0: Int, x1: Int, y1: Int, plot: (Int, Int) -> Unit) {
    var x = x0
    var y = y0
    val dx = abs(x1 - x0)
    val dy = -abs(y1 - y0)
    val sx = if (x0 < x1) 1 else -1
    val sy = if (y0 < y1) 1 else -1
    var err = dx + dy
    while (true) {
        plot(x, y)
        if (x == x1 && y == y1) break
        val e2 = 2 * err
        if (e2 >= dy) {
            err += dy
            x += sx
        }
        if (e2 <= dx) {
            err += dx
            y += sy
        }
    }
}

private fun mirrorH(f: ByteArray, cols: Int, rows: Int) {
    for (y in 0 until rows) {
        for (x in 0 until cols / 2) {
            val a = y * cols + x
            val b = y * cols + cols - 1 - x
            val t = f[a]
            f[a] = f[b]
            f[b] = t
        }
    }
}

private fun mirrorV(f: ByteArray, cols: Int, rows: Int) {
    for (y in 0 until rows / 2) {
        for (x in 0 until cols) {
            val a = y * cols + x
            val b = (rows - 1 - y) * cols + x
            val t = f[a]
            f[a] = f[b]
            f[b] = t
        }
    }
}

/** Moves the drawing by one LED; what leaves one side comes back on the other. */
private fun shift(f: ByteArray, cols: Int, rows: Int, dx: Int, dy: Int) {
    val src = f.copyOf()
    for (y in 0 until rows) {
        for (x in 0 until cols) {
            f[(y + dy).mod(rows) * cols + (x + dx).mod(cols)] = src[y * cols + x]
        }
    }
}

/** Draws LEDs like LoxyCanvasRenderer (level alpha, shape), plus the grid and onion skin. */
private class LedPainter {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    val path = Path()
    val rect = RectF()

    fun draw(
        c: android.graphics.Canvas,
        frame: ByteArray,
        onion: ByteArray?,
        cols: Int,
        rows: Int,
        ox: Float,
        oy: Float,
        pitch: Float,
        color: Int,
        shape: String,
    ) {
        val rgb = color and 0x00FFFFFF
        val r = pitch * 0.4f
        ring.strokeWidth = maxOf(1f, pitch * 0.06f)
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                val i = y * cols + x
                val cx = ox + (x + 0.5f) * pitch
                val cy = oy + (y + 0.5f) * pitch
                val level = frame[i].toInt()
                if (level == LoxyLedFrames.OFF) {
                    fill.color = 0x1AFFFFFF
                    shapeAt(c, cx, cy, r * 0.9f, shape, fill)
                    val prev = onion?.get(i)?.toInt() ?: 0
                    if (prev != LoxyLedFrames.OFF) {
                        ring.color = rgb or (Math.round(255 * 0.45f * LoxyLedFrames.alpha(prev)) shl 24)
                        shapeAt(c, cx, cy, r * 0.8f, shape, ring)
                    }
                } else {
                    fill.color = rgb or (Math.round(255 * LoxyLedFrames.alpha(level)) shl 24)
                    shapeAt(c, cx, cy, r, shape, fill)
                }
            }
        }
    }

    private fun shapeAt(c: android.graphics.Canvas, cx: Float, cy: Float, r: Float, shape: String,
            p: Paint) {
        when (shape) {
            "square" -> c.drawRect(cx - r, cy - r, cx + r, cy + r, p)
            "squircle" -> {
                rect.set(cx - r, cy - r, cx + r, cy + r)
                path.reset()
                LoxySquircle.addRect(path, rect, r * 0.9f, LoxySquircle.N_ICON)
                c.drawPath(path, p)
            }
            else -> c.drawCircle(cx, cy, r, p)
        }
    }
}

@Composable
internal fun LoxyLedEditor(model: LoxyCanvasEditorModel, id: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val revision = model.revision
    val e = model.element(id)
    if (e == null || e.type != LoxyCanvasLayout.LED) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val cols = ledCols(e)
    val rows = ledRows(e)
    // Re-read after every stored change (strokes, undo); a stroke paints into this copy.
    val frames = remember(id, revision, cols, rows) { readFrames(e, cols, rows) }
    var current by remember(id) { mutableIntStateOf(0) }
    var brush by remember { mutableIntStateOf(LoxyLedFrames.LEVELS) }
    var tool by remember { mutableIntStateOf(TOOL_PEN) }
    val view = LocalView.current
    var playing by remember { mutableStateOf(false) }
    var playIndex by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    val painter = remember { LedPainter() }
    val index = current.coerceIn(0, frames.size - 1)
    val fps = e.props.optInt("fps", 4).coerceIn(1, 12)
    val color = ledColor(e)
    val shape = e.props.optString("shape", "round")
    val count = frames.size

    fun commit() {
        model.setLedFrames(id, frames)
    }

    LaunchedEffect(playing, fps, count) {
        if (playing && count > 1) {
            val start = withFrameMillis { it }
            while (true) {
                withFrameMillis { t -> playIndex = (((t - start) * fps / 1000L) % count).toInt() }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black)
            // Touches stop here, not on the editor below.
            .tap(role = null) {}
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoxyRoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", onClick = onClose)
            Spacer(Modifier.width(12.dp))
            Text("LED çizimi", color = Color.White, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            LoxyRoundIcon(Icons.AutoMirrored.Filled.Undo, "Geri al", enabled = model.canUndo,
                onClick = { model.undo() })
            Spacer(Modifier.width(6.dp))
            LoxyRoundIcon(Icons.AutoMirrored.Filled.Redo, "İleri al", enabled = model.canRedo,
                onClick = { model.redo() })
            Spacer(Modifier.width(8.dp))
            LoxyPill("Bitti", primary = true, onClick = onClose)
        }

        Canvas(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .pointerInput(id, revision, cols, rows) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (playing) return@awaitEachGesture
                        val frame = frames.getOrNull(current.coerceIn(0, frames.size - 1))
                            ?: return@awaitEachGesture
                        val pitch = min(size.width / cols.toFloat(), size.height / rows.toFloat())
                        val ox = (size.width - pitch * cols) / 2f
                        val oy = (size.height - pitch * rows) / 2f
                        fun cellX(px: Float) = floor((px - ox) / pitch).toInt()
                        fun cellY(py: Float) = floor((py - oy) / pitch).toInt()
                        fun inside(x: Int, y: Int) = x in 0 until cols && y in 0 until rows
                        val sx = cellX(down.position.x)
                        val sy = cellY(down.position.y)
                        val slop = viewConfiguration.touchSlop
                        val longPress = viewConfiguration.longPressTimeoutMillis
                        // Waits for a long press: null when the finger stayed (long press),
                        // otherwise the change that lifted or moved past the slop.
                        val early = withTimeoutOrNull(longPress) {
                            var result: PointerInputChange? = null
                            while (result == null) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id }
                                if (ch == null || !ch.pressed ||
                                    (ch.position - down.position).getDistance() > slop) {
                                    result = ch ?: down
                                }
                            }
                            result
                        }
                        when (tool) {
                            TOOL_FILL -> {
                                if (inside(sx, sy)) {
                                    floodFill(frame, cols, rows, sx, sy, brush)
                                    tick++
                                    commit()
                                }
                                return@awaitEachGesture
                            }
                            TOOL_BRIGHTNESS -> {
                                // §6 "Parlaklık fırçası": a tap raises the LED one level, a long
                                // press lowers it.
                                if (inside(sx, sy) && (early == null || !early.pressed)) {
                                    val i = sy * cols + sx
                                    val v = frame[i] + if (early == null) -1 else 1
                                    frame[i] = v.coerceIn(LoxyLedFrames.OFF, LoxyLedFrames.LEVELS)
                                        .toByte()
                                    if (early == null) {
                                        view.performHapticFeedback(
                                            HapticFeedbackConstants.LONG_PRESS)
                                    }
                                    tick++
                                    commit()
                                }
                                return@awaitEachGesture
                            }
                        }
                        val level = brush.toByte()
                        var changed = false
                        val plot: (Int, Int) -> Unit = { px, py ->
                            if (inside(px, py) && frame[py * cols + px] != level) {
                                frame[py * cols + px] = level
                                changed = true
                            }
                        }
                        if (early == null) {
                            // Long press, then drag: a straight line from the first LED.
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            val before = frame.copyOf()
                            plot(sx, sy)
                            tick++
                            while (true) {
                                val event = awaitPointerEvent()
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                ch.consume()
                                before.copyInto(frame)
                                changed = false
                                line(sx, sy, cellX(ch.position.x), cellY(ch.position.y), plot)
                                tick++
                            }
                            if (!before.contentEquals(frame)) commit()
                            return@awaitEachGesture
                        }
                        // Free hand.
                        plot(sx, sy)
                        tick++
                        var lx = sx
                        var ly = sy
                        var change: PointerInputChange? = early
                        while (change != null && change.pressed) {
                            change.consume()
                            val x = cellX(change.position.x)
                            val y = cellY(change.position.y)
                            if (x != lx || y != ly) {
                                line(lx, ly, x, y, plot)
                                lx = x
                                ly = y
                                tick++
                            }
                            val event = awaitPointerEvent()
                            change = event.changes.firstOrNull { it.id == down.id }
                        }
                        if (changed) commit()
                    }
                },
        ) {
            @Suppress("UNUSED_VARIABLE")
            val redraw = tick
            val pitch = min(size.width / cols, size.height / rows)
            val ox = (size.width - pitch * cols) / 2f
            val oy = (size.height - pitch * rows) / 2f
            val shown = if (playing && count > 1) frames[playIndex.coerceIn(0, count - 1)]
            else frames[index]
            val onion = if (!playing && index > 0) frames[index - 1] else null
            drawIntoCanvas { c ->
                painter.draw(c.nativeCanvas, shown, onion, cols, rows, ox, oy, pitch, color, shape)
            }
        }

        // Palette: five levels and the eraser.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (level in 1..LoxyLedFrames.LEVELS) {
                LevelSwatch(level, color, brush == level) { brush = level }
            }
            LevelSwatch(LoxyLedFrames.OFF, color, brush == LoxyLedFrames.OFF) {
                brush = LoxyLedFrames.OFF
            }
        }

        // Tools on the frame being drawn.
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoxySegmented(listOf("Kalem", "Doldur", "Parlaklık"), tool, { tool = it },
                segmentWidth = 84.dp)
            LoxyRoundIcon(Icons.Filled.SwapHoriz, "Yatay çevir", enabled = !playing) {
                mirrorH(frames[index], cols, rows)
                commit()
            }
            LoxyRoundIcon(Icons.Filled.SwapVert, "Dikey çevir", enabled = !playing) {
                mirrorV(frames[index], cols, rows)
                commit()
            }
            LoxyRoundIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Sola kaydır",
                enabled = !playing) {
                shift(frames[index], cols, rows, -1, 0)
                commit()
            }
            LoxyRoundIcon(Icons.Filled.KeyboardArrowUp, "Yukarı kaydır", enabled = !playing) {
                shift(frames[index], cols, rows, 0, -1)
                commit()
            }
            LoxyRoundIcon(Icons.Filled.KeyboardArrowDown, "Aşağı kaydır", enabled = !playing) {
                shift(frames[index], cols, rows, 0, 1)
                commit()
            }
            LoxyRoundIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sağa kaydır",
                enabled = !playing) {
                shift(frames[index], cols, rows, 1, 0)
                commit()
            }
            LoxyRoundIcon(Icons.Filled.Clear, "Kareyi temizle", enabled = !playing) {
                frames[index].fill(0)
                commit()
            }
        }

        // Frames: strip with the current one marked, add / duplicate / delete, playback.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (i in 0 until count) {
                    FrameThumb(frames[i], cols, rows, color, i == index,
                        if (i == index) tick else 0) {
                        current = i
                        playing = false
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            LoxyRoundIcon(Icons.Filled.Add, "Kare ekle", boxSize = 40.dp,
                enabled = count < LoxyLedFrames.MAX_FRAMES) {
                frames.add(index + 1, LoxyLedFrames.empty(cols, rows))
                current = index + 1
                commit()
            }
            Spacer(Modifier.width(6.dp))
            LoxyRoundIcon(Icons.Filled.ContentCopy, "Kareyi çoğalt", boxSize = 40.dp,
                enabled = count < LoxyLedFrames.MAX_FRAMES) {
                frames.add(index + 1, frames[index].copyOf())
                current = index + 1
                commit()
            }
            Spacer(Modifier.width(6.dp))
            LoxyRoundIcon(Icons.Filled.Delete, "Kareyi sil", boxSize = 40.dp) {
                if (frames.size > 1) {
                    frames.removeAt(index)
                    current = (index - 1).coerceAtLeast(0)
                } else {
                    frames[0].fill(0)
                }
                commit()
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Kare ${index + 1} / $count", color = TextSoft, fontSize = 13.sp,
                modifier = Modifier.weight(1f))
            LoxyPill(
                if (playing) "Durdur" else "Oynat",
                icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                enabled = count > 1,
            ) { playing = !playing }
        }
        LoxySliderRow(
            "Hız", fps, 1, 12, 1, valueText = "$fps kare/sn",
            onChange = { model.setProp(id, "fps", it, coalesce = true) },
            onDone = { model.endGesture() },
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LevelSwatch(level: Int, color: Int, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val bg by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.4f) else ControlFill,
        animationSpec = loxySpring(),
        label = "level",
    )
    Box(
        Modifier.size(40.dp).background(bg, LedSwatchShape).tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (level == LoxyLedFrames.OFF) {
            Icon(Icons.Filled.AutoFixOff, contentDescription = "Silgi", tint = Color.White,
                modifier = Modifier.size(20.dp))
        } else {
            Box(
                Modifier
                    .size(20.dp)
                    .background(Color(color).copy(alpha = LoxyLedFrames.alpha(level)), PillShape),
            )
        }
    }
}

@Composable
private fun FrameThumb(
    frame: ByteArray,
    cols: Int,
    rows: Int,
    color: Int,
    selected: Boolean,
    redraw: Int,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val ledColor = Color(color)
    Box(
        Modifier
            .size(44.dp)
            .background(if (selected) accent.copy(alpha = 0.4f) else ControlFill, LedSwatchShape)
            .tap(onClick = onClick)
            .padding(5.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val r = redraw
            val pitch = min(size.width / cols, size.height / rows)
            val ox = (size.width - pitch * cols) / 2f
            val oy = (size.height - pitch * rows) / 2f
            for (y in 0 until rows) {
                for (x in 0 until cols) {
                    val level = frame[y * cols + x].toInt()
                    if (level == LoxyLedFrames.OFF) continue
                    drawRect(
                        color = ledColor.copy(alpha = LoxyLedFrames.alpha(level)),
                        topLeft = androidx.compose.ui.geometry.Offset(ox + x * pitch, oy + y * pitch),
                        size = androidx.compose.ui.geometry.Size(pitch, pitch),
                    )
                }
            }
        }
    }
}
