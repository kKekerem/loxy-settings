/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxySquircle
import java.util.Locale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asAndroidBitmap

// Building blocks of the lock screen / AOD editor: Madde 24 springs, G2 squircle shapes
// (Madde 19) and the few controls the editor needs, all on the AMOLED black editor theme.

/** Madde 24 baseline spring (damping 0.85, stiffness 900): every move in the editor. */
internal fun <T> loxySpring(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 900f)

/** Press feedback (LoxySprings.PRESS). */
internal fun <T> loxyPressSpring(): SpringSpec<T> = spring(dampingRatio = 0.88f, stiffness = 2800f)

/** A Compose shape from [LoxySquircle]: superellipse corners, straight edges. */
internal class SquircleShape(
    private val radius: Dp,
    private val exponent: Float = LoxySquircle.N_CARD,
    private val corners: Int = LoxySquircle.CORNER_ALL,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = android.graphics.Path()
        val r = with(density) { radius.toPx() }
        LoxySquircle.addRect(path, RectF(0f, 0f, size.width, size.height), r, exponent, corners)
        return Outline.Generic(path.asComposePath())
    }
}

internal val PillShape: Shape = SquircleShape(999.dp, LoxySquircle.N_TILE)
internal val CardShape: Shape = SquircleShape(LoxyDesign.RADIUS_S.dp)
internal val SheetShape: Shape =
    SquircleShape(LoxyDesign.RADIUS_XL.dp, LoxySquircle.N_CARD, LoxySquircle.CORNER_TOP)

internal val TextDim = Color(0x99FFFFFF)
internal val TextSoft = Color(0xB3FFFFFF)
internal val ControlFill = Color(0x1FFFFFFF)
internal val SheetColor = Color(0xFF0E0E10)

/** AMOLED black with the user's accent (decisions 23 Oct); the editor is always dark. */
@Composable
internal fun LoxyEditorTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val accent = remember(context) { Color(LoxyDesign.accent(context)) }
    val scheme = remember(accent) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFF2C2C30),
            onSecondaryContainer = Color.White,
            background = Color.Black,
            onBackground = Color.White,
            surface = SheetColor,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF2C2C30),
            onSurfaceVariant = TextSoft,
            outline = Color(0x52FFFFFF),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Spring swell while pressed, instead of a ripple. */
@Composable
internal fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        // Stüdyo's parts swell when pressed and spring back past their size ("biraz daha fazla genişlesin sonra geri
        // sönsün"): +8.5 % on the button press spring (k 700, ζ 0.56), the same as the system button
        targetValue = if (pressed) 1.085f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 700f),
        label = "press",
    )
    return scale
}

/** clickable() without the ripple (its fade is time based). */
@Composable
internal fun Modifier.tap(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClick: () -> Unit,
): Modifier = this.clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    enabled = enabled,
    role = role,
    onClick = onClick,
)

/** item 263 (17 Dec): LoxyPill is THE system button (LoxySystemButton), no longer a drawn Row. */
@Composable
internal fun LoxyPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    LoxySystemButton(text, modifier, icon = icon, primary = primary, enabled = enabled, onClick = onClick)
}

/** A round icon button: THE system button as a glass circle of [boxSize]; [description] is read by TalkBack. */
@Composable
internal fun LoxyRoundIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    boxSize: Dp = 44.dp,
    onClick: () -> Unit,
) {
    LoxySystemButton(
        "",
        modifier.size(boxSize),
        icon = icon,
        enabled = enabled,
        circle = true,
        description = description,
        onClick = onClick,
    )
}

/**
 * Two or three segments (§4 "Kilit ekranı | AOD"): THE system segmented control (LoxySegment — the approved Stüdyo
 * segment v7: glass well, a travelling glass piece that swells and stretches on springs) inside an AndroidView, so
 * Compose screens use the same control as the rest of the system (item 263). [segmentWidth] sizes each segment; the
 * view adds its own room around the well for the swell. The editor is dark: labels come from a dark theme.
 */
@Composable
internal fun LoxySegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    segmentWidth: Dp = 96.dp,
) {
    val latest by rememberUpdatedState(onSelect)
    AndroidView(
        factory = { ctx ->
            com.android.internal.loxy.LoxySegment(
                android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
            ).apply {
                setItems(*options.toTypedArray<CharSequence>())
                setSelectedIndex(selectedIndex, false)
                setOnSelectedListener { _, i -> latest(i) }
                tag = options
            }
        },
        update = { v ->
            if (v.tag != options) {
                v.setItems(*options.toTypedArray<CharSequence>())
                v.tag = options
            }
            if (v.selectedIndex != selectedIndex) v.setSelectedIndex(selectedIndex, true)
        },
        // segments + the well's 3 dp inset + 15 dp swell room on each side; 36 dp well + 9 dp room above and below
        modifier = modifier.width(segmentWidth * options.size + 36.dp).height(54.dp),
    )
}

/**
 * One choice out of a few, as a scrolling row of system buttons: the chosen one has the accent inside its glass;
 * [swatch] adds a colour dot in front of the label.
 */
@Composable
internal fun <T> LoxyChips(
    options: List<Pair<String, T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    swatch: ((T) -> Color?)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((label, value) in options) {
            LoxySystemButton(
                label,
                primary = value == selected,
                dot = swatch?.invoke(value),
                onClick = { onSelect(value) },
            )
        }
    }
}

/** A titled slider that snaps to [step]; [onDone] ends the drag (one undo step). */
@Composable
internal fun LoxySliderRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int = 1,
    valueText: String = value.toString(),
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = TextSoft, fontSize = 14.sp)
        }
        // THE system slider (LoxySeekBar, approved Stüdyo slider v3) on the step grid
        val steps = ((max - min) / step).coerceAtLeast(1)
        val latestChange by rememberUpdatedState(onChange)
        val latestDone by rememberUpdatedState(onDone)
        AndroidView(
            factory = { ctx ->
                android.widget.SeekBar(
                    android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
                ).apply {
                    this.min = 0
                    this.max = steps
                    progress = ((value.coerceIn(min, max) - min) / step)
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                            if (fromUser) latestChange((min + p * step).coerceIn(min, max))
                        }
                        override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
                        override fun onStopTrackingTouch(sb: android.widget.SeekBar) = latestDone()
                    })
                }
            },
            update = { sb ->
                if (sb.max != steps) sb.max = steps
                val p = (value.coerceIn(min, max) - min) / step
                if (sb.progress != p) sb.progress = p
                sb.isEnabled = enabled
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun LoxySwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .tap(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            if (summary != null) Text(summary, color = TextDim, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        // THE system switch (LoxySwitch, approved Stüdyo switch v3); the row takes the tap
        AndroidView(
            factory = { ctx ->
                android.widget.Switch(
                    android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
                ).apply {
                    isClickable = false
                    isFocusable = false
                    background = null
                    isChecked = checked
                }
            },
            update = { sw ->
                if (sw.isChecked != checked) sw.isChecked = checked
                sw.isEnabled = enabled
            },
        )
    }
}

@Composable
internal fun LoxySectionLabel(text: String) {
    Text(
        text,
        color = TextDim,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
internal fun LoxySheetHeader(
    title: String,
    subtitle: String?,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, color = TextDim, fontSize = 13.sp)
        }
        actions()
        Spacer(Modifier.width(6.dp))
        LoxyRoundIcon(Icons.Filled.Close, "Kapat", boxSize = 40.dp, onClick = onClose)
    }
}

// ---------------------------------------------------------------------- names and values

internal fun typeName(type: String): String = when (type) {
    LoxyCanvasLayout.CLOCK -> "Saat"
    LoxyCanvasLayout.DATE -> "Tarih"
    LoxyCanvasLayout.LED -> "LED matris"
    LoxyCanvasLayout.NOTIFICATIONS -> "Bildirim alanı"
    LoxyCanvasLayout.SHORTCUT -> "Kısayol"
    LoxyCanvasLayout.WIDGET -> "Widget"
    LoxyCanvasLayout.BATTERY -> "Pil ve şarj"
    LoxyCanvasLayout.MEDIA -> "Medya"
    LoxyCanvasLayout.WEATHER -> "Hava durumu"
    LoxyCanvasLayout.TEXT -> "Metin"
    else -> type
}

internal fun typeIcon(type: String): ImageVector = when (type) {
    LoxyCanvasLayout.CLOCK -> Icons.Filled.Schedule
    LoxyCanvasLayout.DATE -> Icons.Filled.CalendarToday
    LoxyCanvasLayout.LED -> Icons.Filled.GridOn
    LoxyCanvasLayout.NOTIFICATIONS -> Icons.Filled.Notifications
    LoxyCanvasLayout.SHORTCUT -> Icons.Filled.TouchApp
    else -> Icons.Filled.Apps
}

/** Element colours (never the accent by default, madde 34). */
internal val PALETTE: List<Pair<String, Int>> = listOf(
    "Beyaz" to 0xFFFFFFFF.toInt(),
    "Siyan" to 0xFF38BDF8.toInt(),
    "Kobalt" to 0xFF2563EB.toInt(),
    "Ametist" to 0xFF8B5CF6.toInt(),
    "Gül" to 0xFFEC4899.toInt(),
    "Kırmızı" to 0xFFEF4444.toInt(),
    "Turuncu" to 0xFFF97316.toInt(),
    "Sarı" to 0xFFFACC15.toInt(),
    "Zümrüt" to 0xFF10B981.toInt(),
    "Turkuaz" to 0xFF14B8A6.toInt(),
)

/** The same colours as "#RRGGBB" (date, LED: LoxyCanvasRenderer reads strings). */
internal val HEX_PALETTE: List<Pair<String, String>> =
    PALETTE.map { (name, c) -> name to hex(c) }

internal fun hex(color: Int): String =
    String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

internal fun parseHex(value: String): Color? = try {
    Color(android.graphics.Color.parseColor(value))
} catch (e: IllegalArgumentException) {
    null
}

/**
 * THE system button in Compose (item 263, user 16 Dec: "artık tüm her şey bizim butonlarımızla olacak"): LoxyButton —
 * a capsule of the system's liquid glass (a circle with [circle]), the accent inside the glass for [primary], the spring
 * press of Stüdyo's button — in an AndroidView. An [icon] (in the label colour) or a colour [dot] is a character of the
 * label, so it stays centred with the text. The editors are dark: the button takes its label colours from a dark theme.
 */
@Composable
internal fun LoxySystemButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    circle: Boolean = false,
    description: String? = null,
    dot: Color? = null,
    onClick: () -> Unit,
) {
    val latest by rememberUpdatedState(onClick)
    val iconDrawable = if (icon != null) rememberIconDrawable(icon, if (circle) 22.dp else 18.dp) else null
    val density = androidx.compose.ui.platform.LocalDensity.current
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            com.android.internal.loxy.LoxyButton(
                android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
            ).apply {
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                setOnClickListener { latest() }
            }
        },
        update = { b ->
            b.setKind(
                if (primary) com.android.internal.loxy.LoxyButton.KIND_PRIMARY
                else com.android.internal.loxy.LoxyButton.KIND_GLASS
            )
            b.setCircle(circle)
            val glyph: android.graphics.drawable.Drawable? = when {
                iconDrawable != null -> iconDrawable.also { it.setTint(b.currentTextColor) }
                dot != null -> android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(dot.toArgb())
                    val px = with(density) { 14.dp.roundToPx() }
                    setSize(px, px)
                }
                else -> null
            }
            if (glyph != null) {
                glyph.setBounds(0, 0, glyph.intrinsicWidth, glyph.intrinsicHeight)
                val label = android.text.SpannableStringBuilder("\uFFFC")
                label.setSpan(
                    android.text.style.ImageSpan(glyph, android.text.style.ImageSpan.ALIGN_CENTER),
                    0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                if (text.isNotEmpty()) label.append("\u2002").append(text)
                b.text = label
            } else {
                b.text = text
            }
            b.contentDescription = description ?: text.ifEmpty { null }
            b.isEnabled = enabled
        },
    )
}

/** [icon] drawn once into a bitmap of [size] (black; the button tints it with its label colour). */
@Composable
private fun rememberIconDrawable(icon: ImageVector, size: Dp): android.graphics.drawable.Drawable {
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val resources = LocalContext.current.resources
    return remember(icon, size, density, direction) {
        val px = with(density) { size.roundToPx() }.coerceAtLeast(1)
        val bitmap = androidx.compose.ui.graphics.ImageBitmap(px, px)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            density, direction, androidx.compose.ui.graphics.Canvas(bitmap), Size(px.toFloat(), px.toFloat())
        ) {
            with(painter) { draw(this@draw.size) }
        }
        android.graphics.drawable.BitmapDrawable(resources, bitmap.asAndroidBitmap())
    }
}
