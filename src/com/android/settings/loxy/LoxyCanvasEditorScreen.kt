/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** A catalog sample being dragged towards the canvas (window coordinates). */
private class CatalogDrag(val type: String, val x: Float, val y: Float)

/** A widget pick in progress: the temporary id and where the widget goes. */
private class PendingPick(val tempId: Int, val cell: IntArray?, val replaceId: String?)

/** Settings' own host for the picker's temporary id ("LXPK"); SystemUI binds the real one. */
private const val PICK_HOST_ID = 0x4C58504B

/**
 * Editor layout (§4): segmented "Kilit ekranı | AOD", undo / redo and "Bitti" on top, the phone
 * in the middle, the sheet (catalog or the selected element's settings) and the toolbar at the
 * bottom, where the thumb is (the top third stays for looking).
 */
@Composable
internal fun LoxyCanvasEditorScreen(
    model: LoxyCanvasEditorModel,
    onDone: () -> Unit,
    startLed: String? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val controller = remember(model) { CanvasController(model) }
    val wallpaper = rememberLockWallpaper()
    val backdrop = rememberClockBackdrop(wallpaper)
    var catalog by remember { mutableStateOf(false) }
    var ledEditor by remember { mutableStateOf<String?>(null) }
    // Opened from "Matris kodla" (item 115): that matrix's LED editor once the document is in.
    LaunchedEffect(model.loaded) {
        if (model.loaded && startLed != null && model.element(startLed) != null) {
            ledEditor = startLed
        }
    }
    var previewing by remember { mutableStateOf(false) }
    var drag by remember { mutableStateOf<CatalogDrag?>(null) }
    var pending by remember { mutableStateOf<PendingPick?>(null) }
    val pickHost = remember(context) { AppWidgetHost(context, PICK_HOST_ID) }
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val aod = model.canvas == LoxyCanvasLayout.AOD
    val selected = model.selected
    val cropping = controller.cropId != null
    val maxSheet = (LocalConfiguration.current.screenHeightDp * 0.38f).dp

    // The system widget picker (Settings' AppWidgetPickActivity) binds the chosen provider to a
    // temporary id of our own host; we keep only the provider and give the id back.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val p = pending
        pending = null
        if (p != null) {
            val info = if (result.resultCode == Activity.RESULT_OK) {
                try {
                    AppWidgetManager.getInstance(context).getAppWidgetInfo(p.tempId)
                } catch (e: RuntimeException) {
                    null
                }
            } else {
                null
            }
            try {
                pickHost.deleteAppWidgetId(p.tempId)
            } catch (e: RuntimeException) {
                // Already gone.
            }
            if (info != null) {
                val provider = info.provider.flattenToShortString()
                val replace = p.replaceId
                if (replace != null) {
                    model.setWidgetProvider(replace, provider)
                } else {
                    val cells = widgetCells(context, info)
                    if (model.addWidget(provider, cells[0], cells[1], p.cell)) catalog = false
                }
            }
        }
    }
    val pickWidget: (IntArray?, String?) -> Unit = { cell, replaceId ->
        val id = try {
            pickHost.allocateAppWidgetId()
        } catch (e: RuntimeException) {
            -1
        }
        if (id < 0) {
            model.say("Widget seçici açılamadı")
        } else {
            pending = PendingPick(id, cell, replaceId)
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                .setPackage(context.packageName)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            try {
                picker.launch(intent)
            } catch (e: ActivityNotFoundException) {
                pending = null
                try {
                    pickHost.deleteAppWidgetId(id)
                } catch (ex: RuntimeException) {
                    // nothing to give back
                }
                model.say("Widget seçici bulunamadı")
            }
        }
    }
    // Adds from the catalog: at the drop cell, or (a tap) in the first free place.
    val addType: (String, IntArray?) -> Unit = { type, cell ->
        if (type == LoxyCanvasLayout.WIDGET) {
            pickWidget(cell, null)
        } else if (cell != null) {
            if (model.addAt(type, cell[0], cell[1])) catalog = false
        } else {
            if (model.add(type)) catalog = false
        }
    }

    SideEffect {
        controller.onSelect = { catalog = false }
        with(density) {
            // The trash at the top of the canvas (§5 "Silme"), centred.
            controller.trashSize(TRASH_WIDTH.toPx(), TRASH_HEIGHT.toPx(), TRASH_TOP.toPx())
        }
    }
    BackHandler(
        enabled = ledEditor != null || previewing || cropping || catalog ||
            model.selectedId != null,
    ) {
        when {
            ledEditor != null -> ledEditor = null
            previewing -> previewing = false
            controller.cropId != null -> controller.cropId = null
            catalog -> catalog = false
            else -> model.selectedId = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            TopBar(model, onSwitch = { name ->
                controller.reset()
                catalog = false
                model.switchCanvas(name)
            }, onDone = onDone)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LoxyCanvasView(model, controller, wallpaper, backdrop, Modifier.fillMaxSize())
                TrashArea(model, controller, Modifier.align(Alignment.TopCenter))
                if (cropping) {
                    LoxyPill(
                        "Kırpmayı bitir",
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        primary = true,
                    ) { controller.cropId = null }
                }
                MessageBubble(model, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(SheetColor, SheetShape)
                    .animateContentSize(loxySpring())
                    .navigationBarsPadding(),
            ) {
                when {
                    catalog -> Catalog(
                        model,
                        backdrop,
                        maxSheet,
                        onClose = { catalog = false },
                        onTap = { type -> addType(type, null) },
                        onDragStart = { type, x, y ->
                            drag = CatalogDrag(type, x, y)
                            controller.dragIncoming(type, x, y)
                        },
                        onDrag = { dx, dy ->
                            val d = drag
                            if (d != null) {
                                val next = CatalogDrag(d.type, d.x + dx, d.y + dy)
                                drag = next
                                controller.dragIncoming(next.type, next.x, next.y)
                            }
                        },
                        onDrop = {
                            val d = drag
                            drag = null
                            if (d != null) {
                                val cells = controller.dropIncoming(d.type, d.x, d.y)
                                if (cells != null) addType(d.type, cells)
                            }
                        },
                        onCancel = {
                            drag = null
                            controller.cancelIncoming()
                        },
                    )
                    selected != null -> LoxyElementSheet(
                        model,
                        selected,
                        maxSheet,
                        onDraw = { id -> ledEditor = id },
                        onCrop = { id ->
                            controller.cropId = id
                            model.say("Kenarları çekerek kırp")
                        },
                        onPickWidget = { id -> pickWidget(null, id) },
                        onClose = { model.selectedId = null },
                    )
                    aod -> AodRow(model)
                }
                Toolbar(
                    model,
                    selected,
                    onAdd = {
                        catalog = !catalog
                        if (catalog) {
                            model.selectedId = null
                            controller.cropId = null
                        }
                    },
                    onPreview = {
                        if (!aod) {
                            previewing = true
                        } else if (model.aodEnabled()) {
                            // The real AOD: the screen goes off as with the power key (§5).
                            LoxyRealTests.screenOff(context)
                        } else {
                            model.say("Her zaman açık ekran kapalı")
                        }
                    },
                )
            }
        }
        val d = drag
        if (d != null) DraggedSample(d, backdrop)
        if (previewing) PreviewOverlay(model, wallpaper, backdrop) { previewing = false }
        val led = ledEditor
        if (led != null) LoxyLedEditor(model, led, onClose = { ledEditor = null })
    }
}

private val TRASH_WIDTH = 168.dp
private val TRASH_HEIGHT = 52.dp
private val TRASH_TOP = 10.dp

/** Default cells of a picked widget from its minimum size (6 x 12 grid of the real screen). */
private fun widgetCells(context: Context, info: AppWidgetProviderInfo): IntArray {
    val screen = realScreenSize(context)
    val cellW = screen[0] / LoxyCanvasLayout.COLS.toFloat()
    val cellH = screen[1] / LoxyCanvasLayout.ROWS.toFloat()
    val w = ceil(maxOf(1, info.minWidth) / cellW).toInt().coerceIn(2, LoxyCanvasLayout.COLS)
    val h = ceil(maxOf(1, info.minHeight) / cellH).toInt().coerceIn(2, LoxyCanvasLayout.ROWS - 1)
    return intArrayOf(w, h)
}

/** The trash at the top of the canvas while an element is moved (§5). */
@Composable
private fun TrashArea(
    model: LoxyCanvasEditorModel,
    controller: CanvasController,
    modifier: Modifier,
) {
    val id = controller.dragId
    val e = if (id == null) null else model.element(id)
    val removable = e != null && model.canRemove(e)
    val over = controller.overTrash
    val scale by animateFloatAsState(
        targetValue = if (over) 1.08f else 1f,
        animationSpec = loxySpring(),
        label = "trash",
    )
    val bg by animateColorAsState(
        targetValue = when {
            !removable -> Color(0xCC2A2A2E)
            over -> Color(0xFFFF453A)
            else -> Color(0xE62A2A2E)
        },
        animationSpec = loxySpring(),
        label = "trashColor",
    )
    AnimatedVisibility(
        visible = controller.moving,
        modifier = modifier.padding(top = TRASH_TOP),
        enter = fadeIn(loxySpring()) + scaleIn(loxySpring(), initialScale = 0.85f),
        exit = fadeOut(loxySpring()),
    ) {
        Row(
            Modifier
                .size(TRASH_WIDTH, TRASH_HEIGHT)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(bg, PillShape),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Delete, contentDescription = null, tint = Color.White,
                modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (removable) "Sil" else "Silinemez", color = Color.White, fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The sample under the finger while it is dragged from the catalog. */
@Composable
private fun DraggedSample(d: CatalogDrag, backdrop: ClockBackdrop) {
    val half = with(LocalDensity.current) { 40.dp.toPx() }
    Box(
        Modifier
            .offset { IntOffset((d.x - half).roundToInt(), (d.y - half).roundToInt()) }
            .size(80.dp)
            .graphicsLayer { alpha = 0.9f }
            .background(Color(0xE62A2A2E), CardShape),
    ) {
        TypeSample(d.type, backdrop, Modifier.fillMaxSize().padding(8.dp))
    }
}

@Composable
private fun TopBar(model: LoxyCanvasEditorModel, onSwitch: (String) -> Unit, onDone: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LoxySegmented(
            listOf("Kilit ekranı", "AOD"),
            if (model.canvas == LoxyCanvasLayout.AOD) 1 else 0,
            { i -> onSwitch(if (i == 1) LoxyCanvasLayout.AOD else LoxyCanvasLayout.LOCK) },
        )
        Spacer(Modifier.weight(1f))
        LoxyRoundIcon(Icons.AutoMirrored.Filled.Undo, "Geri al", enabled = model.canUndo,
            onClick = { model.undo() })
        Spacer(Modifier.width(6.dp))
        LoxyRoundIcon(Icons.AutoMirrored.Filled.Redo, "İleri al", enabled = model.canRedo,
            onClick = { model.redo() })
        Spacer(Modifier.width(8.dp))
        LoxyPill("Bitti", primary = true, onClick = onDone)
    }
}

@Composable
private fun Toolbar(
    model: LoxyCanvasEditorModel,
    selected: LoxyCanvasLayout.Element?,
    onAdd: () -> Unit,
    onPreview: () -> Unit,
) {
    val id = selected?.id
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        ToolItem(Icons.Filled.Add, "Öğe ekle", model.loaded, Modifier.weight(1f), onAdd)
        ToolItem(Icons.Filled.ContentCopy, "Çoğalt", id != null, Modifier.weight(1f)) {
            if (id != null) model.duplicate(id)
        }
        ToolItem(Icons.Filled.FlipToFront, "Öne/Arkaya", id != null, Modifier.weight(1f)) {
            if (id != null) model.toggleOrder(id)
        }
        ToolItem(Icons.Filled.Delete, "Sil", id != null, Modifier.weight(1f)) {
            if (id != null) model.remove(id)
        }
        ToolItem(Icons.Filled.Visibility, "Önizle", model.loaded, Modifier.weight(1f), onPreview)
    }
}

@Composable
private fun ToolItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Column(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.38f
            }
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** AOD tab without a selection: canvas background and "Kilit ekranından kopyala" (§5, §10). */
@Composable
private fun AodRow(model: LoxyCanvasEditorModel) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Arka plan", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            LoxySegmented(
                listOf("Siyah", "Duvar kağıdı"),
                if (model.aodWallpaper) 1 else 0,
                { i -> model.useAodWallpaper(i == 1) },
                segmentWidth = 104.dp,
            )
        }
        Spacer(Modifier.height(10.dp))
        LoxyPill(
            "Kilit ekranından kopyala",
            Modifier.padding(horizontal = 20.dp),
            icon = Icons.Filled.ContentPaste,
            enabled = model.loaded,
        ) { model.copyLockToAod() }
    }
}

/**
 * "+ Öğe ekle" (§5): the phase 1 types this canvas allows, each with a live sample. A tap puts
 * one in the first free place; a drag carries it onto the canvas.
 */
@Composable
private fun Catalog(
    model: LoxyCanvasEditorModel,
    backdrop: ClockBackdrop,
    maxHeight: Dp,
    onClose: () -> Unit,
    onTap: (String) -> Unit,
    onDragStart: (String, Float, Float) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val canvasName = model.canvas
    val types = LoxyCanvasLayout.TYPES.values.filter { it.available && it.allowedOn(canvasName) }
    Column(Modifier.fillMaxWidth()) {
        LoxySheetHeader("Öğe ekle", "Dokun ya da tuvale sürükle", onClose)
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (row in types.chunked(3)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (t in row) {
                        val count = model.layout.count(canvasName, t.name)
                        CatalogCard(
                            t, count, backdrop, Modifier.weight(1f),
                            onTap = { onTap(t.name) },
                            onDragStart = { x, y -> onDragStart(t.name, x, y) },
                            onDrag = onDrag,
                            onDrop = onDrop,
                            onCancel = onCancel,
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CatalogCard(
    t: LoxyCanvasLayout.Type,
    count: Int,
    backdrop: ClockBackdrop,
    modifier: Modifier,
    onTap: () -> Unit,
    onDragStart: (Float, Float) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
) {
    val full = count >= t.maxCount
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    // Where the card is in the window: drags are reported in window coordinates.
    val origin = remember { floatArrayOf(0f, 0f) }
    val drag = if (full) {
        Modifier
    } else {
        Modifier.pointerInput(t.name) {
            detectDragGestures(
                onDragStart = { o -> onDragStart(origin[0] + o.x, origin[1] + o.y) },
                onDragEnd = { onDrop() },
                onDragCancel = { onCancel() },
                onDrag = { change, amount ->
                    change.consume()
                    onDrag(amount.x, amount.y)
                },
            )
        }
    }
    Column(
        modifier
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                origin[0] = p.x
                origin[1] = p.y
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (full) 0.4f else 1f
            }
            .background(Color(0x14FFFFFF), CardShape)
            .then(drag)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = !full,
                role = Role.Button,
                onClick = onTap,
            )
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TypeSample(t.name, backdrop, Modifier.fillMaxWidth().height(56.dp))
        Spacer(Modifier.height(6.dp))
        Text(typeName(t.name), color = Color.White, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text("$count / ${t.maxCount}", color = TextDim, fontSize = 12.sp)
    }
}

/** A live sample of [type], drawn by the lock screen's renderer (clock: LoxyClockFace). */
@Composable
private fun TypeSample(type: String, backdrop: ClockBackdrop, modifier: Modifier) {
    val context = LocalContext.current
    val painter = remember(context) { CanvasPainter(context) }
    val layout = remember(type) { sampleLayout(type) }
    val flash = rememberVectorPainter(Icons.Filled.FlashlightOn)
    val cells = remember(type) { defaultSampleCells(layout) }
    Canvas(modifier) {
        if (layout == null) return@Canvas
        // The sample keeps its cells' proportions, centred in the box.
        val cw = size.width / cells[0]
        val ch = size.height / cells[1]
        val cell = min(cw, ch * 1.1f)
        val w = cell * cells[0]
        val h = min(size.height, cell * cells[1] / 1.1f)
        val box = RectF((size.width - w) / 2f, (size.height - h) / 2f, (size.width + w) / 2f,
            (size.height + h) / 2f)
        painter.blurredWallpaper = backdrop.blurred
        painter.sharpWallpaper = backdrop.sharp
        painter.lightWallpaper = backdrop.light
        drawIntoCanvas { c ->
            painter.drawSample(c.nativeCanvas, layout, "e1", box, System.currentTimeMillis(), 0L)
        }
        if (type == LoxyCanvasLayout.SHORTCUT) {
            val side = min(box.width(), box.height()) * 0.4f
            translate(left = box.centerX() - side / 2f, top = box.centerY() - side / 2f) {
                with(flash) {
                    draw(Size(side, side), colorFilter = ColorFilter.tint(Color.White))
                }
            }
        }
    }
}

private fun defaultSampleCells(layout: LoxyCanvasLayout?): IntArray {
    val e = layout?.find(LoxyCanvasLayout.LOCK, "e1") ?: return intArrayOf(1, 1)
    return intArrayOf(maxOf(1, e.w), maxOf(1, e.h))
}

/** Lock screen preview (§5): the canvas at the phone's real size; a tap returns. */
@Composable
private fun PreviewOverlay(
    model: LoxyCanvasEditorModel,
    wallpaper: Bitmap?,
    backdrop: ClockBackdrop,
    onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black).tap(role = null, onClick = onClose)) {
        LoxyCanvasView(model, null, wallpaper, backdrop, Modifier.fillMaxSize(), preview = true)
    }
}

/** Short notes ("Yer yok", "3 öğe kopyalandı"), gone after a moment. */
@Composable
private fun MessageBubble(model: LoxyCanvasEditorModel, modifier: Modifier) {
    val text = model.message
    val last = remember { arrayOf("") }
    if (text != null) last[0] = text
    LaunchedEffect(model.messageSeq) {
        if (model.message != null) {
            delay(1800L)
            model.message = null
        }
    }
    AnimatedVisibility(
        visible = text != null,
        modifier = modifier,
        enter = fadeIn(loxySpring()) + scaleIn(loxySpring(), initialScale = 0.92f),
        exit = fadeOut(loxySpring()),
    ) {
        Text(
            last[0],
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .background(Color(0xF0222226), PillShape)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}
