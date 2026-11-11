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
import androidx.compose.runtime.remember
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
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyClockFace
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

private val CLOCK_LOOKS = listOf(
    "Cam" to LoxyClockFace.GLASS,
    "Düz" to LoxyClockFace.SOLID,
    "Kontur" to LoxyClockFace.OUTLINE,
)

private val CLOCK_LAYOUTS = listOf("Tek satır" to "line", "Üst üste" to "stacked")

/** props.hour24: absent = the system setting. */
private val HOUR_MODES = listOf("Sistem" to "", "24 saat" to "24", "12 saat" to "12")

private val LED_SCALES = listOf(
    "LED sayısı sabit" to LoxyCanvasRenderer.SCALE_LED_GROWS,
    "LED boyutu sabit" to LoxyCanvasRenderer.SCALE_COUNT_GROWS,
)

private val LED_LOOPS = listOf("Döngü" to "loop", "Bir kez" to LoxyCanvasRenderer.LOOP_ONCE)

private val LED_BLOOMS = listOf("Kapalı" to "off", "Hafif" to "soft")

private const val FROM_WALLPAPER = "wallpaper"

private val WIDGET_BACKGROUNDS = listOf("Cam" to "glass", "Yok" to "none")

@Composable
internal fun LoxyElementSheet(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    maxHeight: Dp,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
    onPickWidget: (String) -> Unit,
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
                    LoxyCanvasLayout.WIDGET -> WidgetRows(model, e, onPickWidget)
                }
                CommonRows(model, e)
            }
        }
    }
}

/** Clock (LOXY_SAAT_TASARIMI.md): the props LoxyClockFace.Style.fromProps reads. */
@Composable
private fun ClockRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    val style = LoxyClockFace.Style.fromProps(p)
    LoxySectionLabel("Saat yüzü")
    LoxyChips(CLOCK_FACES, p.optString("face", FACE_GLASS), { model.setClockFace(id, it) })
    LoxySectionLabel("Görünüm")
    LoxyChips(CLOCK_LOOKS, style.face, { model.setProp(id, "look", it) })
    LoxySectionLabel("Düzen")
    LoxyChips(CLOCK_LAYOUTS, if (style.stacked) "stacked" else "line",
        { model.setProp(id, "layout", it) })
    LoxySliderRow(
        "Kalınlık", style.weight, 100, 1000, 10,
        onChange = { model.setProp(id, "weight", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    LoxySliderRow(
        "Genişlik", style.width, 25, 151, 1,
        onChange = { model.setProp(id, "width", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    LoxySliderRow(
        "Yükseklik", style.figureHeight, 560, 788, 4,
        onChange = { model.setProp(id, "figureHeight", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    when (style.face) {
        LoxyClockFace.GLASS -> {
            val veil = (style.veil * 100f).roundToInt()
            LoxySliderRow(
                "Tül", veil, 20, 70, 1, valueText = "%$veil",
                onChange = { model.setProp(id, "veil", it / 100.0, coalesce = true) },
                onDone = { model.endGesture() },
            )
        }
        LoxyClockFace.OUTLINE -> {
            val halves = (style.outlineDp * 2f).roundToInt()
            LoxySliderRow(
                "Kontur kalınlığı", halves, 2, 8, 1,
                valueText = String.format(Locale.getDefault(), "%.1f dp", halves / 2f),
                onChange = { model.setProp(id, "outline", it / 2.0, coalesce = true) },
                onDone = { model.endGesture() },
            )
        }
        else -> {
            LoxySectionLabel("Renk")
            LoxyChips(
                listOf("Otomatik" to 0) + PALETTE,
                p.optInt("color", 0),
                { model.setProp(id, "color", it) },
                swatch = { c -> if (c == 0) null else Color(c) },
            )
        }
    }
    LoxySectionLabel("Saat biçimi")
    val hour = if (!p.has("hour24")) "" else if (p.optBoolean("hour24", true)) "24" else "12"
    LoxyChips(HOUR_MODES, hour, { model.setHour24(id, it) })
    if (model.canvas == LoxyCanvasLayout.LOCK) {
        LoxySwitchRow("Saniye", "Yalnız kilit ekranında", p.optBoolean("seconds", false)) {
            model.setProp(id, "seconds", it)
        }
    }
    LoxySectionLabel("Saat dilimi")
    LoxyChips(TIME_ZONES, p.optString("tz", ""), { model.setProp(id, "tz", it) })
    LoxySwitchRow(
        "Derinlik", "Saat, fotoğraftaki nesnelerin arkasına geçer",
        p.optBoolean("depth", true),
    ) { model.setClockDepth(id, it) }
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
    val scale = p.optString("scale", LoxyCanvasRenderer.SCALE_LED_GROWS)
    LoxySectionLabel("Ölçek")
    LoxyChips(LED_SCALES, scale, { model.setLedScale(id, it) })
    if (scale == LoxyCanvasRenderer.SCALE_COUNT_GROWS) {
        // LED size fixed: the count follows the element's cells.
        val per = p.optInt(LoxyCanvasEditorModel.PER_CELL, LoxyCanvasRenderer.LEDS_PER_CELL)
            .coerceIn(1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL)
        LoxySliderRow(
            "Kare başına LED", per, 1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL, 1,
            valueText = "$per · $cols × $rows",
            onChange = { model.setLedPerCell(id, it) },
            onDone = { model.endGesture() },
        )
    } else {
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
    }
    LoxySectionLabel("LED şekli")
    LoxyChips(LED_SHAPES, p.optString("shape", "round"), { model.setProp(id, "shape", it) })
    LoxySectionLabel("Renk")
    val color = p.optString("color", "#FFFFFF").uppercase()
    val fromWallpaper = p.optString(LoxyCanvasEditorModel.COLOR_FROM, "") == FROM_WALLPAPER
    LoxyChips(
        listOf("Duvar kağıdından" to FROM_WALLPAPER) + HEX_PALETTE,
        if (fromWallpaper) FROM_WALLPAPER else color,
        { v ->
            if (v == FROM_WALLPAPER) model.setLedWallpaperColor(id) else model.setLedColor(id, v)
        },
        swatch = { v -> if (v == FROM_WALLPAPER) parseHex(color).takeIf { fromWallpaper } else parseHex(v) },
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
    LoxySectionLabel("Oynatma")
    LoxyChips(LED_LOOPS, p.optString("loop", "loop"), { model.setProp(id, "loop", it) })
    LoxySectionLabel("Parıltı")
    LoxyChips(LED_BLOOMS, p.optString("bloom", "off"), { model.setProp(id, "bloom", it) })
    LoxySwitchRow("Elektrik dalgalanması", "Ara sıra gidip gelen eski LED sönmeleri",
        p.optBoolean("flicker", true)) {
        model.setProp(id, "flicker", it)
    }
}

/** App widget (§7): which provider and the background; SystemUI hosts the widget itself. */
@Composable
private fun WidgetRows(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    onPick: (String) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val context = LocalContext.current
    val id = e.id
    val provider = e.props.optString(LoxyCanvasEditorModel.PROVIDER, "")
    val look = remember(provider) {
        if (provider.isEmpty()) null else loadWidgetLook(context, provider)
    }
    LoxySectionLabel("Widget")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawableIcon(look?.icon, Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Text(look?.label ?: "Seçilmedi", color = Color.White, fontSize = 15.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        LoxyPill(if (provider.isEmpty()) "Seç" else "Değiştir") { onPick(id) }
    }
    LoxySectionLabel("Arka plan")
    LoxyChips(WIDGET_BACKGROUNDS, e.props.optString("background", "glass"),
        { model.setProp(id, "background", it) })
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
    if (model.canShowOnBoth(e.type)) {
        // §7 "Gösterim": the canvases are separate documents, so this copies or moves the
        // element (a linked copy for "İkisi").
        val options = ArrayList<Pair<String, String>>()
        options.add("Kilit ekranı" to LoxyCanvasLayout.LOCK)
        if (model.canvas != LoxyCanvasLayout.LOCK || model.canRemove(e)) {
            options.add("AOD" to LoxyCanvasLayout.AOD)
        }
        options.add("İkisi" to LoxyCanvasEditorModel.BOTH)
        LoxySectionLabel("Gösterim")
        LoxyChips(options, model.shownOn(id), { model.showOn(id, it) })
    }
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
