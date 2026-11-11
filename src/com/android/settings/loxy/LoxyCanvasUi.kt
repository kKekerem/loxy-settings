/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.graphics.RectF
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import kotlin.math.roundToInt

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

/** Spring scale while pressed, instead of a ripple. */
@Composable
internal fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) LoxyDesign.PRESS_SCALE else 1f,
        animationSpec = loxyPressSpring(),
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

@Composable
internal fun LoxyPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    val accent = MaterialTheme.colorScheme.primary
    val bg = if (primary) accent else accent.copy(alpha = 0.18f)
    val fg = if (primary) Color.White else accent
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.38f
            }
            .background(bg, PillShape)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            color = fg,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun LoxyRoundIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    boxSize: Dp = 44.dp,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Box(
        modifier
            .size(boxSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.38f
            }
            .background(ControlFill, PillShape)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Color.White,
            modifier = Modifier.size(22.dp))
    }
}

/** Two or three segments with a spring-moved indicator (§4 "Kilit ekranı | AOD"). */
@Composable
internal fun LoxySegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    segmentWidth: Dp = 96.dp,
) {
    val accent = MaterialTheme.colorScheme.primary
    val x by animateDpAsState(
        targetValue = segmentWidth * selectedIndex,
        animationSpec = loxySpring(),
        label = "segment",
    )
    Box(modifier.background(Color(0x24FFFFFF), PillShape).padding(3.dp)) {
        Box(
            Modifier
                .offset(x = x)
                .width(segmentWidth)
                .height(36.dp)
                .background(accent, PillShape),
        )
        Row {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .width(segmentWidth)
                        .height(36.dp)
                        .tap(role = Role.Tab) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (i == selectedIndex) Color.White else TextSoft,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** One choice out of a few, as a scrolling row of pills; [swatch] adds a colour dot. */
@Composable
internal fun <T> LoxyChips(
    options: List<Pair<String, T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    swatch: ((T) -> Color?)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((label, value) in options) {
            val on = value == selected
            val bg by animateColorAsState(
                targetValue = if (on) accent else ControlFill,
                animationSpec = loxySpring(),
                label = "chip",
            )
            Row(
                Modifier
                    .background(bg, PillShape)
                    .tap { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dot = swatch?.invoke(value)
                if (dot != null) {
                    Box(Modifier.size(14.dp).background(dot, PillShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label, color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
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
        Slider(
            value = value.coerceIn(min, max).toFloat(),
            onValueChange = { v ->
                val snapped = (min + ((v - min) / step).roundToInt() * step).coerceIn(min, max)
                if (snapped != value) onChange(snapped)
            },
            valueRange = min.toFloat()..max.toFloat(),
            enabled = enabled,
            onValueChangeFinished = onDone,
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
        Switch(checked = checked, onCheckedChange = if (enabled) onChange else null,
            enabled = enabled)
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
