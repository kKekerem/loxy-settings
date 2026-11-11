/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import kotlinx.coroutines.delay

/**
 * Editor layout (§4): segmented "Kilit ekranı | AOD", undo / redo and "Bitti" on top, the phone
 * in the middle, the sheet (catalog or the selected element's settings) and the toolbar at the
 * bottom, where the thumb is (the top third stays for looking).
 */
@Composable
internal fun LoxyCanvasEditorScreen(model: LoxyCanvasEditorModel, onDone: () -> Unit) {
    val context = LocalContext.current
    val controller = remember(model) { CanvasController(model) }
    val wallpaper = rememberLockWallpaper()
    var catalog by remember { mutableStateOf(false) }
    var ledEditor by remember { mutableStateOf<String?>(null) }
    var previewing by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val aod = model.canvas == LoxyCanvasLayout.AOD
    val selected = model.selected
    val cropping = controller.cropId != null
    val maxSheet = (LocalConfiguration.current.screenHeightDp * 0.38f).dp

    SideEffect {
        controller.onSelect = { catalog = false }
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
                LoxyCanvasView(model, controller, wallpaper, Modifier.fillMaxSize())
                if (cropping) {
                    LoxyPill(
                        "Kırpmayı bitir",
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        primary = true,
                    ) { controller.cropId = null }
                }
                MessageBubble(model, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(SheetColor, SheetShape)
                    .animateContentSize(loxySpring())
                    .navigationBarsPadding(),
            ) {
                when {
                    catalog -> Catalog(model, maxSheet, onClose = { catalog = false })
                    selected != null -> LoxyElementSheet(
                        model,
                        selected,
                        maxSheet,
                        onDraw = { id -> ledEditor = id },
                        onCrop = { id ->
                            controller.cropId = id
                            model.say("Kenarları çekerek kırp")
                        },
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
        if (previewing) PreviewOverlay(model, wallpaper) { previewing = false }
        val led = ledEditor
        if (led != null) LoxyLedEditor(model, led, onClose = { ledEditor = null })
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

/** "+ Öğe ekle" (§5): the phase 1 types this canvas allows; a tap puts one in the first room. */
@Composable
private fun Catalog(model: LoxyCanvasEditorModel, maxHeight: Dp, onClose: () -> Unit) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val canvasName = model.canvas
    val types = LoxyCanvasLayout.TYPES.values.filter { it.available && it.allowedOn(canvasName) }
    Column(Modifier.fillMaxWidth()) {
        LoxySheetHeader("Öğe ekle", "Dokun, ilk boş yere yerleşsin", onClose)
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
                        CatalogCard(t, count, Modifier.weight(1f)) {
                            if (model.add(t.name)) onClose()
                        }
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
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val full = count >= t.maxCount
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Column(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (full) 0.4f else 1f
            }
            .background(Color(0x14FFFFFF), CardShape)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = !full,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(typeIcon(t.name), contentDescription = null, tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text(typeName(t.name), color = Color.White, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text("$count / ${t.maxCount}", color = TextDim, fontSize = 12.sp)
    }
}

/** Lock screen preview (§5): the canvas at the phone's real size; a tap returns. */
@Composable
private fun PreviewOverlay(model: LoxyCanvasEditorModel, wallpaper: Bitmap?, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black).tap(role = null, onClick = onClose)) {
        LoxyCanvasView(model, null, wallpaper, Modifier.fillMaxSize(), preview = true)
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
