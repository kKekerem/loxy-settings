/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyLedFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Settings sheet of the selected element (§7): the type's own rows, then the rows every
// element has (fine offset, alignment, opacity). Every change is stored at once.

private val CLOCK_FACES = listOf(
    "Cam" to FACE_GLASS,
    "Sans" to "LOXY_SANS",
    "Serif" to "LOXY_SERIF",
    "İnce" to "LOXY_HAIRLINE",
    "Nokta" to "LOXY_DOTS",
    "Siber" to "LOXY_CYBER",
    "El yazısı" to "LOXY_CURSIVE",
)

private val TIME_ZONES = listOf(
    "Yerel" to "",
    "İstanbul" to "Europe/Istanbul",
    "Londra" to "Europe/London",
    "Berlin" to "Europe/Berlin",
    "Dubai" to "Asia/Dubai",
    "Tokyo" to "Asia/Tokyo",
    "New York" to "America/New_York",
    "Los Angeles" to "America/Los_Angeles",
)

private val DATE_FORMATS = listOf("d MMMM EEEE", "EEEE, d MMMM", "EEE d", "dd.MM.yyyy")

private val NOTIF_MODES = listOf(
    "Liste" to "list",
    "Yığın" to "stack",
    "Yalnız sayı" to "count",
    "Yalnız simgeler" to "icons",
)

private val SHORTCUT_ACTIONS = listOf(
    "Fener" to "flashlight",
    "Kamera" to "camera",
    "Sessiz" to "silent",
    "Uygulama" to "app",
)

private val LED_SHAPES = listOf("Yuvarlak" to "round", "Kare" to "square", "Squircle" to "squircle")

private val ALIGNMENTS = listOf("Başa" to "start", "Ortaya" to "center", "Sona" to "end")

/** Weights the face's font really has (LoxyClockView.weightRange): min, max, step; null = one. */
private fun weightRange(face: String): IntArray? = when (face) {
    FACE_GLASS, "LOXY_SANS", "LOXY_HAIRLINE" -> intArrayOf(100, 900, 50)
    "LOXY_CURSIVE" -> intArrayOf(400, 700, 50)
    "LOXY_SERIF" -> intArrayOf(400, 700, 300)
    else -> null
}

@Composable
internal fun LoxyElementSheet(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    maxHeight: Dp,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
    onClose: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val subtitle = "Sütun ${e.col + 1}, satır ${e.row + 1} · ${e.w} × ${e.h} kare"
    Column(Modifier.fillMaxWidth()) {
        LoxySheetHeader(typeName(e.type), subtitle, onClose)
        key(e.id) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                when (e.type) {
                    LoxyCanvasLayout.CLOCK -> ClockRows(model, e)
                    LoxyCanvasLayout.DATE -> DateRows(model, e)
                    LoxyCanvasLayout.LED -> LedRows(model, e, onDraw, onCrop)
                    LoxyCanvasLayout.NOTIFICATIONS -> NotificationRows(model, e)
                    LoxyCanvasLayout.SHORTCUT -> ShortcutRows(model, e)
                }
                CommonRows(model, e)
            }
        }
    }
}

@Composable
private fun ClockRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    val face = p.optString("face", FACE_GLASS)
    LoxySectionLabel("Saat yüzü")
    LoxyChips(CLOCK_FACES, face, { model.setClockFace(id, it) })
    LoxySectionLabel("Saat dilimi")
    LoxyChips(TIME_ZONES, p.optString("tz", ""), { model.setProp(id, "tz", it) })
    val range = weightRange(face)
    if (range != null) {
        LoxySliderRow(
            "Kalınlık", p.optInt("weight", 650), range[0], range[1], range[2],
            onChange = { model.setProp(id, "weight", it, coalesce = true) },
            onDone = { model.endGesture() },
        )
    }
    val height = p.optInt("height", 100)
    LoxySliderRow(
        "Yükseklik", height, 100, 200, 5, valueText = "%$height",
        onChange = { model.setProp(id, "height", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    LoxySliderRow(
        "Rakam genişliği", p.optInt("width", 75), 62, 100, 1,
        onChange = { model.setProp(id, "width", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    if (face == FACE_GLASS) {
        val glass = p.optBoolean("glass", true)
        LoxySwitchRow("Sıvı cam rakamlar", "Rakamlar duvar kağıdını kıran gerçek cam", glass) {
            model.setProp(id, "glass", it)
        }
        val frost = p.optInt("frost", 18)
        LoxySliderRow(
            "Cam buzluluğu", frost, 0, 100, 1, valueText = "%$frost", enabled = glass,
            onChange = { model.setProp(id, "frost", it, coalesce = true) },
            onDone = { model.endGesture() },
        )
        LoxySwitchRow(
            "Derinlik", "Saat, fotoğraftaki nesnelerin arkasına geçer",
            p.optBoolean("depth", true), enabled = glass,
        ) { model.setClockDepth(id, it) }
    }
    LoxySectionLabel("Renk")
    LoxyChips(
        listOf("Duvar kağıdından" to 0) + PALETTE,
        p.optInt("color", 0),
        { model.setProp(id, "color", it) },
        swatch = { c -> if (c == 0) null else Color(c) },
    )
}

@Composable
private fun DateRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    val now = Date()
    val formats = DATE_FORMATS.map { f -> SimpleDateFormat(f, Locale.getDefault()).format(now) to f }
    LoxySectionLabel("Biçim")
    LoxyChips(formats, p.optString("format", DATE_FORMATS[0]), { model.setProp(id, "format", it) })
    LoxySectionLabel("Renk")
    LoxyChips(
        HEX_PALETTE,
        p.optString("color", "#FFFFFF").uppercase(),
        { model.setProp(id, "color", it) },
        swatch = { parseHex(it) },
    )
    LoxySliderRow(
        "Kalınlık", p.optInt("weight", 500), 100, 900, 100,
        onChange = { model.setProp(id, "weight", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
}

@Composable
private fun LedRows(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LoxyPill("Çiz", icon = Icons.Filled.Brush, primary = true) { onDraw(id) }
        LoxyPill("Kırp", icon = Icons.Filled.Crop) { onCrop(id) }
    }
    val cols = ledCols(e)
    val rows = ledRows(e)
    LoxySectionLabel("Çözünürlük")
    LoxySliderRow(
        "Sütun", cols, LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE, 1,
        valueText = "$cols LED",
        onChange = { model.setLedSize(id, it, rows) },
        onDone = { model.endGesture() },
    )
    LoxySliderRow(
        "Satır", rows, LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE, 1,
        valueText = "$rows LED",
        onChange = { model.setLedSize(id, cols, it) },
        onDone = { model.endGesture() },
    )
    LoxySectionLabel("LED şekli")
    LoxyChips(LED_SHAPES, p.optString("shape", "round"), { model.setProp(id, "shape", it) })
    LoxySectionLabel("Renk")
    LoxyChips(
        HEX_PALETTE,
        p.optString("color", "#FFFFFF").uppercase(),
        { model.setProp(id, "color", it) },
        swatch = { parseHex(it) },
    )
    LoxySwitchRow("Sönük LED'ler", "Kapalı LED'ler hafifçe görünür",
        p.optDouble("ghost", 0.04) > 0.0) {
        model.setProp(id, "ghost", if (it) 0.04 else 0.0)
    }
    val fps = p.optInt("fps", 4).coerceIn(1, 12)
    LoxySliderRow(
        "Hız", fps, 1, 12, 1, valueText = "$fps kare/sn",
        onChange = { model.setProp(id, "fps", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    LoxySwitchRow("Elektrik dalgalanması", "Ara sıra gidip gelen eski LED sönmeleri",
        p.optBoolean("flicker", true)) {
        model.setProp(id, "flicker", it)
    }
}

@Composable
private fun NotificationRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val context = LocalContext.current
    val id = e.id
    LoxySectionLabel("Görünüm")
    LoxyChips(NOTIF_MODES, e.props.optString("mode", "list"), { model.setNotifMode(id, it) })
    // Sensitive content is Android's own setting: a link only (one place for each setting).
    LoxyPill(
        "Hassas içerik: Android ayarı",
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        icon = Icons.Filled.Notifications,
    ) { openLockScreenSettings(context) }
}

private fun openLockScreenSettings(context: Context) {
    try {
        context.startActivity(Intent("android.settings.LOCK_SCREEN_SETTINGS"))
    } catch (e: ActivityNotFoundException) {
        // Nothing to open on this build.
    }
}

@Composable
private fun ShortcutRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val action = e.props.optString("action", "flashlight")
    LoxySectionLabel("Eylem")
    LoxyChips(SHORTCUT_ACTIONS, action, { model.setProp(id, "action", it) })
    if (action == "app") AppPicker(model, id, e.props.optString("target", ""))
}

private class AppEntry(val label: String, val component: String, val icon: Drawable?)

private fun loadLaunchableApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val out = ArrayList<AppEntry>()
    for (ri in pm.queryIntentActivities(intent, 0)) {
        val ai = ri.activityInfo ?: continue
        out.add(AppEntry(ri.loadLabel(pm).toString(),
            ComponentName(ai.packageName, ai.name).flattenToShortString(), ri.loadIcon(pm)))
    }
    val collator = Collator.getInstance()
    out.sortWith(Comparator { a, b -> collator.compare(a.label, b.label) })
    return out
}

@Composable
private fun AppPicker(model: LoxyCanvasEditorModel, id: String, target: String) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val apps by produceState<List<AppEntry>>(emptyList(), context) {
        value = withContext(Dispatchers.IO) { loadLaunchableApps(context) }
    }
    LoxySectionLabel("Uygulama")
    for (app in apps) {
        val on = app.component == target
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .background(if (on) accent.copy(alpha = 0.18f) else Color.Transparent, CardShape)
                .tap { model.setProp(id, "target", app.component) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DrawableIcon(app.icon, Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Text(app.label, color = if (on) accent else Color.White, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = accent)
        }
    }
}

@Composable
internal fun DrawableIcon(d: Drawable?, modifier: Modifier) {
    Canvas(modifier) {
        if (d != null) {
            drawIntoCanvas { c ->
                d.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                d.draw(c.nativeCanvas)
            }
        }
    }
}

@Composable
private fun CommonRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    LoxySectionLabel("Konum ince ayarı")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LoxyRoundIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Sola", boxSize = 40.dp) {
            model.nudge(id, -0.1f, 0f)
        }
        LoxyRoundIcon(Icons.Filled.KeyboardArrowUp, "Yukarı", boxSize = 40.dp) {
            model.nudge(id, 0f, -0.1f)
        }
        LoxyRoundIcon(Icons.Filled.KeyboardArrowDown, "Aşağı", boxSize = 40.dp) {
            model.nudge(id, 0f, 0.1f)
        }
        LoxyRoundIcon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sağa", boxSize = 40.dp) {
            model.nudge(id, 0.1f, 0f)
        }
        Spacer(Modifier.weight(1f))
        Text(
            String.format(Locale.getDefault(), "x %+.1f   y %+.1f", e.nudgeX, e.nudgeY),
            color = TextSoft,
            fontSize = 13.sp,
        )
    }
    LoxySectionLabel("Hizalama")
    LoxyChips(ALIGNMENTS, e.align ?: "center", { a -> model.editElement(id) { it.align = a } })
    val alpha = (e.alpha * 100f).roundToInt()
    LoxySliderRow(
        "Saydamlık", alpha, 10, 100, 5, valueText = "%$alpha",
        onChange = { v -> model.editElement(id, "alpha") { it.alpha = v / 100f } },
        onDone = { model.endGesture() },
    )
    Spacer(Modifier.size(8.dp))
}
