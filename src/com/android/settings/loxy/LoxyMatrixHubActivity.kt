/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyLedFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Opens the lock screen / AOD editor on [EXTRA_CANVAS] straight into [EXTRA_LED]'s drawing. */
internal const val EXTRA_CANVAS = "loxy_canvas"
internal const val EXTRA_LED = "loxy_led"

/**
 * "Matris kodla" (LOXY_YAPILACAKLAR_1111.md item 115, user 13 Nov): every LED dot matrix of the
 * system in one list, named by where it is and in screen order ("AOD 1", "Kilit ekranı 1"), and
 * what it shows: a drawing (the editor's LED editor), a photo or an animated GIF, a ready
 * animation or scrolling text. The matrices are the LED elements of the lock screen / AOD
 * document; everything written here is that document's (LoxyCanvasStore), so the editor, the
 * lock screen and the AOD show the same thing.
 */
class LoxyMatrixHubActivity : ComponentActivity() {
    private val resumes = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent {
            LoxyEditorTheme {
                LoxyMatrixHubScreen(resumes.intValue, onDone = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the LED editor: read the document again.
        resumes.intValue++
    }
}

private const val TAG = "LoxyMatrixHub"

/** One LED matrix of the document. */
private class HubMatrix(
    val canvas: String,
    val id: String,
    val name: String,
    val cols: Int,
    val rows: Int,
    val frames: List<ByteArray>,
    val fps: Int,
    val color: Int,
    val shape: String,
)

private val READY = listOf(
    "Kalp" to "heart",
    "Dalga" to "wave",
    "Yağmur" to "rain",
    "Döngü" to "spin",
    "Ekolayzer" to "eq",
    "Nabız" to "pulse",
    "Yıldızlar" to "stars",
)

/** Every LED element, AOD first then the lock screen, each in screen order (row, column). */
private fun collectMatrices(l: LoxyCanvasLayout): List<HubMatrix> {
    val out = ArrayList<HubMatrix>()
    for ((canvas, label) in listOf(LoxyCanvasLayout.AOD to "AOD",
            LoxyCanvasLayout.LOCK to "Kilit ekranı")) {
        val leds = l.canvas(canvas).filter { it.type == LoxyCanvasLayout.LED }
            .sortedWith(compareBy({ it.row }, { it.col }))
        leds.forEachIndexed { i, e ->
            val cols = ledCols(e)
            val rows = ledRows(e)
            val frames = ArrayList<ByteArray>()
            val arr = e.props.optJSONArray("frames")
            if (arr != null) {
                for (k in 0 until min(arr.length(), LoxyLedFrames.MAX_FRAMES)) {
                    frames.add(LoxyLedFrames.decode(arr.optString(k), cols * rows))
                }
            }
            if (frames.isEmpty()) frames.add(LoxyLedFrames.empty(cols, rows))
            val color = try {
                android.graphics.Color.parseColor(e.props.optString("color", "#FFFFFF"))
            } catch (ex: IllegalArgumentException) {
                android.graphics.Color.WHITE
            }
            out.add(HubMatrix(canvas, e.id, "$label ${i + 1}", cols, rows, frames,
                e.props.optInt("fps", 4).coerceIn(1, 12), color,
                e.props.optString("shape", "round")))
        }
    }
    return out
}

@Composable
internal fun LoxyMatrixHubScreen(resumeTick: Int, onDone: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    val scope = rememberCoroutineScope()
    var layout by remember { mutableStateOf<LoxyCanvasLayout?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var textDialog by remember { mutableStateOf(false) }

    LaunchedEffect(resumeTick) {
        val l = withContext(Dispatchers.IO) { LoxyCanvasStore.read(cr) }
        layout = l
        revision++
    }
    val matrices = remember(layout, revision) { layout?.let { collectMatrices(it) } ?: emptyList() }
    val selected = matrices.firstOrNull { "${it.canvas}/${it.id}" == selectedKey }
        ?: matrices.firstOrNull()

    fun store(m: HubMatrix, frames: List<ByteArray>, fps: Int?, what: String) {
        val l = layout ?: return
        val e = l.find(m.canvas, m.id) ?: return
        val arr = JSONArray()
        frames.take(LoxyLedFrames.MAX_FRAMES).forEach { arr.put(LoxyLedFrames.encode(it)) }
        e.props.put("frames", arr)
        if (fps != null) e.props.put("fps", fps.coerceIn(1, 12))
        if (frames.size > 1) e.props.put("loop", "loop")
        revision++
        val copy = LoxyCanvasLayout.parse(l.toJson())
        scope.launch {
            val ok = withContext(Dispatchers.IO) { LoxyCanvasStore.write(cr, copy) }
            status = if (ok) "${m.name}: $what" else "${m.name}: kaydedilemedi"
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val m = selected
        if (uri == null || m == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { imageFrames(context, uri, m.cols, m.rows) }
            busy = false
            if (r == null) {
                status = "Görsel okunamadı"
            } else {
                store(m, r.first, r.second, if (r.first.size > 1) "hareketli görsel" else "fotoğraf")
            }
        }
    }

    val screenH = LocalConfiguration.current.screenHeightDp
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Matris kodla", color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            LoxyPill("Bitti", primary = true) { onDone() }
        }
        // Top third: only looking (the selected matrix, live).
        Box(
            Modifier.fillMaxWidth().height((screenH * 0.30f).dp).padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (selected != null) {
                LedPreview(selected, Modifier.fillMaxSize())
            } else if (layout != null) {
                Text(
                    "Kilit ekranında ve AOD'da LED matris yok. Kilit ekranı düzenleyicisinden " +
                        "bir LED matris ekleyince burada listelenir.",
                    color = TextSoft, fontSize = 15.sp,
                )
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            if (selected != null) {
                Text(
                    "${selected.name} · ${selected.cols} × ${selected.rows} LED · " +
                        "${selected.frames.size} kare",
                    color = TextSoft, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                status?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LoxyPill("Çiz", icon = Icons.Filled.Brush, primary = true) {
                        context.startActivity(
                            Intent(context, LoxyCanvasEditorActivity::class.java)
                                .putExtra(EXTRA_CANVAS, selected.canvas)
                                .putExtra(EXTRA_LED, selected.id),
                        )
                    }
                    LoxyPill(if (busy) "Hazırlanıyor" else "Fotoğraf / GIF",
                        icon = Icons.Filled.Image, enabled = !busy) { pick.launch("image/*") }
                    LoxyPill("Yazı", icon = Icons.Filled.TextFields) { textDialog = true }
                    LoxyPill("Temizle", icon = Icons.Filled.Delete) {
                        store(selected, listOf(LoxyLedFrames.empty(selected.cols, selected.rows)),
                            null, "temizlendi")
                    }
                }
                LoxySectionLabel("Hazır animasyonlar")
                LoxyChips(READY, null as String?, { kind ->
                    val r = readyFrames(kind, selected.cols, selected.rows)
                    store(selected, r.first, r.second,
                        READY.first { it.second == kind }.first.lowercase())
                })
            }
            if (matrices.isNotEmpty()) LoxySectionLabel("Matrisler")
            for (m in matrices) {
                val key = "${m.canvas}/${m.id}"
                val on = selected?.let { "${it.canvas}/${it.id}" } == key
                val edge by animateColorAsState(
                    if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                    animationSpec = loxySpring(), label = "matrixEdge",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp)
                        .background(ControlFill, CardShape)
                        .border(1.5.dp, edge, CardShape)
                        .tap { selectedKey = key; status = null }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LedPreview(m, Modifier.size(56.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.name, color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Medium)
                        Text("${m.cols} × ${m.rows} LED · ${m.frames.size} kare · ${m.fps} kare/sn",
                            color = TextDim, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (textDialog && selected != null) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { textDialog = false },
            title = { Text("Kayan yazı") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it.take(40) },
                    singleLine = true, label = { Text("${selected.name} için yazı") })
            },
            confirmButton = {
                TextButton(onClick = {
                    textDialog = false
                    if (text.isNotBlank()) {
                        val r = textFrames(text.trim(), selected.cols, selected.rows)
                        store(selected, r.first, r.second, "kayan yazı")
                    }
                }) { Text("Uygula") }
            },
            dismissButton = { TextButton(onClick = { textDialog = false }) { Text("Vazgeç") } },
        )
    }
}

/** The matrix as the lock screen draws it (levels, colour, shape), playing at its speed. */
@Composable
private fun LedPreview(m: HubMatrix, modifier: Modifier) {
    var tick by remember(m) { mutableIntStateOf(0) }
    LaunchedEffect(m) {
        if (m.frames.size > 1) {
            while (true) {
                delay(1000L / m.fps)
                tick++
            }
        }
    }
    val base = Color(m.color)
    androidx.compose.foundation.Canvas(modifier) {
        val f = m.frames[tick % m.frames.size]
        val cell = min(size.width / m.cols, size.height / m.rows)
        val ox = (size.width - cell * m.cols) / 2f
        val oy = (size.height - cell * m.rows) / 2f
        val r = cell * 0.42f
        for (y in 0 until m.rows) {
            for (x in 0 until m.cols) {
                val lv = f[y * m.cols + x].toInt()
                val a = if (lv == 0) 0.07f else LoxyLedFrames.alpha(lv)
                val c = base.copy(alpha = a)
                val cx = ox + (x + 0.5f) * cell
                val cy = oy + (y + 0.5f) * cell
                if (m.shape == "square") {
                    drawRect(c, Offset(cx - r, cy - r), Size(2 * r, 2 * r))
                } else {
                    drawCircle(c, r, Offset(cx, cy))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ pictures -> LED levels

private val BAYER4 = floatArrayOf(0f, 8f, 2f, 10f, 12f, 4f, 14f, 6f, 3f, 11f, 1f, 9f, 15f, 7f,
    13f, 5f)

/** The level whose glow is closest to [v] (0..1). */
private fun nearestLevel(v: Float): Int {
    var best = 0
    var d = Float.MAX_VALUE
    for (l in 0..LoxyLedFrames.LEVELS) {
        val e = abs(LoxyLedFrames.alpha(l) - v)
        if (e < d) {
            d = e
            best = l
        }
    }
    return best
}

/** [src] centre-cropped to the matrix, as luminance 0..1 per LED. */
private fun luminance(src: Bitmap, cols: Int, rows: Int): FloatArray {
    val target = cols.toFloat() / rows
    val sw = src.width
    val sh = src.height
    val cw: Int
    val ch: Int
    if (sw.toFloat() / sh > target) {
        ch = sh
        cw = max(1, (sh * target).roundToInt())
    } else {
        cw = sw
        ch = max(1, (sw / target).roundToInt())
    }
    val crop = Bitmap.createBitmap(src, (sw - cw) / 2, (sh - ch) / 2, cw, ch)
    val small = Bitmap.createScaledBitmap(crop, cols, rows, true)
    val px = IntArray(cols * rows)
    small.getPixels(px, 0, cols, 0, 0, cols, rows)
    return FloatArray(px.size) { i ->
        val c = px[i]
        val a = (c ushr 24) / 255f
        val r = (c shr 16 and 0xFF) / 255f
        val g = (c shr 8 and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        (0.2126f * r + 0.7152f * g + 0.0722f * b) * a
    }
}

/** Luminance frames -> LED frames: one contrast stretch for all, ordered dithering. */
private fun toLevels(lums: List<FloatArray>, cols: Int, rows: Int): List<ByteArray> {
    val all = lums.flatMap { it.asList() }.sorted()
    val lo = all[(all.size * 0.02f).toInt().coerceIn(0, all.size - 1)]
    val hi = all[(all.size * 0.98f).toInt().coerceIn(0, all.size - 1)]
    val span = max(0.05f, hi - lo)
    return lums.map { lum ->
        ByteArray(lum.size) { i ->
            val x = i % cols
            val y = i / cols
            val t = (BAYER4[(y % 4) * 4 + x % 4] + 0.5f) / 16f - 0.5f
            val v = ((lum[i] - lo) / span + t * 0.16f).coerceIn(0f, 1f)
            nearestLevel(v).toByte()
        }
    }
}

/** A photo (one frame) or an animated GIF (its frames) for a cols x rows matrix, and its fps. */
@Suppress("DEPRECATION")
private fun imageFrames(context: Context, uri: Uri, cols: Int, rows: Int): Pair<List<ByteArray>, Int>? {
    return try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null
        if (bytes.size > 24 * 1024 * 1024) return null
        val isGif = bytes.size > 6 && bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
        if (isGif) {
            val movie = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
            if (movie != null && movie.duration() > 0 && movie.width() > 0) {
                val dur = movie.duration()
                var fps = 10
                var n = ceil(dur / 1000f * fps).toInt().coerceAtLeast(1)
                if (n > LoxyLedFrames.MAX_FRAMES) {
                    n = LoxyLedFrames.MAX_FRAMES
                    fps = max(1, (n * 1000f / dur).roundToInt())
                }
                val bmp = Bitmap.createBitmap(movie.width(), movie.height(), Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val lums = ArrayList<FloatArray>()
                for (i in 0 until n) {
                    c.drawColor(0, PorterDuff.Mode.CLEAR)
                    movie.setTime((i.toLong() * dur / n).toInt())
                    movie.draw(c, 0f, 0f)
                    lums.add(luminance(bmp, cols, rows))
                }
                return toLevels(lums, cols, rows) to fps.coerceIn(1, 12)
            }
        }
        val opts = BitmapFactory.Options()
        opts.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 256 && opts.outHeight / (sample * 2) >= 256) {
            sample *= 2
        }
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = sample
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2) ?: return null
        toLevels(listOf(luminance(bmp, cols, rows)), cols, rows) to 4
    } catch (e: Exception) {
        Log.w(TAG, "Picture to LED failed", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Picture too big for LED", e)
        null
    }
}

/** [text] scrolling right to left across the matrix. */
private fun textFrames(text: String, cols: Int, rows: Int): Pair<List<ByteArray>, Int> {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    p.color = android.graphics.Color.WHITE
    p.textSize = rows * 0.95f
    val fm = p.fontMetrics
    val tw = ceil(p.measureText(text)).toInt()
    val stripW = cols + tw + cols
    val strip = Bitmap.createBitmap(stripW, rows, Bitmap.Config.ARGB_8888)
    val c = Canvas(strip)
    val baseline = (rows - (fm.descent - fm.ascent)) / 2f - fm.ascent
    c.drawText(text, cols.toFloat(), baseline, p)
    val travel = stripW - cols
    val step = max(1, ceil(travel / LoxyLedFrames.MAX_FRAMES.toFloat()).toInt())
    val frames = ArrayList<ByteArray>()
    var off = 0
    val px = IntArray(cols * rows)
    while (off <= travel && frames.size < LoxyLedFrames.MAX_FRAMES) {
        strip.getPixels(px, 0, cols, off, 0, cols, rows)
        frames.add(ByteArray(px.size) { i -> nearestLevel((px[i] ushr 24) / 255f).toByte() })
        off += step
    }
    return frames to (10 / step).coerceIn(4, 12)
}

/** Ready animations drawn for any matrix size. */
private fun readyFrames(kind: String, cols: Int, rows: Int): Pair<List<ByteArray>, Int> {
    val cx = cols / 2f
    val cy = rows / 2f
    val maxR = min(cols, rows) / 2f
    fun frame(f: (Float, Float) -> Float): ByteArray = ByteArray(cols * rows) { i ->
        val x = i % cols + 0.5f
        val y = i / cols + 0.5f
        nearestLevel(f(x, y).coerceIn(0f, 1f)).toByte()
    }
    fun hash(k: Int): Float {
        var h = k * 374761393 + 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }
    return when (kind) {
        "heart" -> List(10) { i ->
            val s = 0.80f + 0.16f * max(0f, sin(2f * PI.toFloat() * i / 10f))
            frame { x, y ->
                val u = (x - cx) / (cols / 2f) / s * 1.25f
                val v = -(y - cy) / (rows / 2f) / s * 1.25f + 0.25f
                val q = (u * u + v * v - 1f).pow(3) - u * u * v * v * v
                if (q <= 0f) (if (q > -0.04f) 0.55f else 1f) else 0f
            }
        } to 8
        "wave" -> List(16) { i ->
            frame { x, y ->
                val yc = cy + (rows / 2f - 1f) * 0.85f *
                    sin(2f * PI.toFloat() * (x / cols * 1.5f + i / 16f))
                val d = abs(y - yc)
                if (d < 0.7f) 1f else if (d < 1.7f) 0.35f else 0f
            }
        } to 10
        "rain" -> List(20) { i ->
            frame { x, y ->
                val col = x.toInt()
                val speed = 0.6f + hash(col) * 0.9f
                val head = ((i * speed + hash(col + 99) * rows * 2f) % (rows * 2f)) - rows / 2f
                val d = head - y
                when {
                    d < -0.5f -> 0f
                    d < 0.5f -> 1f
                    d < 1.5f -> 0.55f
                    d < 2.5f -> 0.2f
                    else -> 0f
                }
            }
        } to 10
        "spin" -> List(12) { i ->
            val a = 2f * PI.toFloat() * i / 12f
            val ring = maxR - 1f
            frame { x, y ->
                val r = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                if (abs(r - ring) > 0.8f) 0f else {
                    var d = a - atan2(y - cy, x - cx)
                    val tau = 2f * PI.toFloat()
                    d = ((d % tau) + tau) % tau
                    val arc = tau / 3f
                    if (d > arc) 0.07f else 1f - d / arc * 0.85f
                }
            }
        } to 12
        "eq" -> List(16) { i ->
            frame { x, y ->
                val col = x.toInt()
                val h = rows * (0.2f + 0.75f *
                    abs(sin(i * 0.45f + col * 1.3f) * cos(i * 0.21f + col * 0.7f)))
                val top = rows - h
                if (y < top) 0f else if (y < top + 1f) 0.55f else 1f
            }
        } to 10
        "pulse" -> List(12) { i ->
            val rr = maxR * 1.2f * i / 12f
            frame { x, y ->
                val r = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                val ring = if (abs(r - rr) < 0.8f) 1f - i / 12f * 0.7f else 0f
                max(ring, if (r < 1.2f) 1f else 0f)
            }
        } to 10
        else -> List(16) { i ->
            frame { x, y ->
                val k = y.toInt() * cols + x.toInt()
                if (hash(k * 7 + 3) > 0.22f) 0f else {
                    val b = sin(2f * PI.toFloat() * (i / 16f + hash(k)))
                    max(0f, b).pow(3)
                }
            }
        } to 8
    }
}
