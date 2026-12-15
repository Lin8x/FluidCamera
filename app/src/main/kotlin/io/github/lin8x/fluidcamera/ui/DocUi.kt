package io.github.lin8x.fluidcamera.ui

import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.CameraController
import io.github.lin8x.fluidcamera.DocFilter
import io.github.lin8x.fluidcamera.DocPage
import io.github.lin8x.fluidcamera.DocScan
import io.github.lin8x.fluidcamera.DocType
import io.github.lin8x.fluidcamera.Quad
import io.github.lin8x.fluidcamera.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

private val Accent = Color(0xFF5FD4D0)

@Composable
private fun typeName(t: DocType) = stringResource(when (t) {
    DocType.DOCUMENT -> R.string.doc_type_doc; DocType.ID_CARD -> R.string.doc_type_id; DocType.PASSPORT -> R.string.doc_type_passport
    DocType.BOOK -> R.string.doc_type_book; DocType.WHITEBOARD -> R.string.doc_type_board
})

@Composable
private fun filterName(f: DocFilter) = stringResource(when (f) {
    DocFilter.ORIGINAL -> R.string.doc_f_original; DocFilter.AUTO -> R.string.doc_f_auto; DocFilter.VIVID -> R.string.doc_f_vivid
    DocFilter.GREY -> R.string.doc_f_grey; DocFilter.BW -> R.string.doc_f_bw; DocFilter.LIGHTEN -> R.string.doc_f_lighten
    DocFilter.NO_SHADOWS -> R.string.doc_f_noshadow
})

/** Over the camera in Document mode: type chips, the live page outline (or the card guide), status and Auto. */
@Composable
fun DocCameraOverlay(c: CameraController) {
    val q = c.doc.quad
    val t = DocScan.type
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            if (t == DocType.ID_CARD || t == DocType.PASSPORT) {
                // A fixed-shape guide: the card or passport page should fill it.
                val gw = w * 0.85f; val gh = gw * if (t == DocType.ID_CARD) 54f / 85.6f else 88f / 125f
                drawRoundRect(Color.White.copy(alpha = .9f), Offset((w - gw) / 2, (h - gh) / 2), Size(gw, gh),
                    androidx.compose.ui.geometry.CornerRadius(gw * 0.04f), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))))
            }
            if (q != null) drawQuad(q, w, h, dim = true)
        }
        Column(Modifier.align(Alignment.TopCenter).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (type in DocType.entries) {
                    val on = type == t
                    Text(typeName(type), color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(if (on) Accent else Color.Black.copy(alpha = .5f))
                            .clickable(enabled = DocScan.awaitingBack == null) { DocScan.type = type; c.docReady() }.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(when {
                    DocScan.awaitingBack != null -> R.string.doc_flip_card
                    q == null -> R.string.doc_looking
                    t == DocType.BOOK -> R.string.doc_found_book
                    t == DocType.ID_CARD || t == DocType.PASSPORT -> R.string.doc_found_card
                    else -> R.string.doc_found_page
                }), color = Color.White, fontSize = 12.sp)
            }
        }
        // Auto: shoots by itself once the page holds still for about a second.
        Row(Modifier.align(Alignment.BottomEnd).padding(8.dp).minimumInteractiveComponentSize().clip(RoundedCornerShape(50))
            .background(if (DocScan.auto) Accent else Color.Black.copy(alpha = .55f)).clickable { DocScan.auto = !DocScan.auto }
            .padding(horizontal = 10.dp, vertical = 6.dp).semantics { role = Role.Switch }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CenterFocusStrong, null, tint = if (DocScan.auto) Color.Black else Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.doc_auto), color = if (DocScan.auto) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        if (DocScan.pages.isNotEmpty()) Text(pluralPages(DocScan.pages.size), color = Color.White, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .55f)).padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

@Composable
private fun pluralPages(n: Int) = androidx.compose.ui.res.pluralStringResource(R.plurals.doc_pages, n, n)

/** Draws the page outline (and darkens outside it) for a quad in 0..1 coordinates over a w×h area. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawQuad(q: Quad, w: Float, h: Float, dim: Boolean) {
    val path = Path().apply { moveTo(q[0].x * w, q[0].y * h); for (i in 1..3) lineTo(q[i].x * w, q[i].y * h); close() }
    if (dim) {
        val outside = Path().apply { fillType = PathFillType.EvenOdd; addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h)); addPath(path) }
        drawPath(outside, Color.Black.copy(alpha = .35f))
    }
    drawPath(path, Accent.copy(alpha = .25f))
    drawPath(path, Accent, style = Stroke(2.5.dp.toPx()))
}

/**
 * Adjust corners: drag a corner (or an edge, which moves both its corners). A loupe shows the spot under your
 * finger, and corners snap to the edges that were found. Auto, Whole photo, Rotate, Retake, Next/Done.
 */
@Composable
fun DocAdjustScreen(onRetake: () -> Unit, onNext: () -> Unit) {
    val page = DocScan.pending ?: return
    var quad by remember(page) { mutableStateOf(page.quad.map { PointF(it.x, it.y) }) }
    var rot by remember(page) { mutableIntStateOf(page.rot) }
    val bmp by produceState<Bitmap?>(null, page.file) { value = withContext(Dispatchers.IO) { DocScan.decode(page.file, 1600) } }
    var drag by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    FluidTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRetake) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.doc_retake), tint = Color.White) }
                Column {
                    Text(stringResource(R.string.doc_adjust), color = Color.White, fontWeight = FontWeight.SemiBold)
                    val n = DocScan.editing?.let { it + 1 } ?: (DocScan.pages.size + 1)
                    Text(stringResource(if (DocScan.pendingIsBack) R.string.doc_back_of_card else R.string.doc_page_n, n) + " · " + typeName(page.type),
                        color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                val b = bmp
                if (b == null) CircularProgressIndicator(color = Accent)
                else {
                    val ar = b.width.toFloat() / b.height
                    val boxW = if (maxWidth / maxHeight > ar) maxHeight * ar else maxWidth
                    val boxH = boxW / ar
                    Box(Modifier.size(boxW, boxH)) {
                        Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        val wPx = with(density) { boxW.toPx() }; val hPx = with(density) { boxH.toPx() }
                        val grab = with(density) { 36.dp.toPx() }; val snap = with(density) { 20.dp.toPx() }
                        Canvas(Modifier.fillMaxSize().pointerInput(page) {
                            var which = -1
                            detectDragGestures(
                                onDragStart = { o ->
                                    // Corners 0..3 first, then edge middles 4..7.
                                    val pts = quad.map { Offset(it.x * wPx, it.y * hPx) } +
                                        (0..3).map { i -> val a = quad[i]; val n = quad[(i + 1) % 4]; Offset((a.x + n.x) / 2 * wPx, (a.y + n.y) / 2 * hPx) }
                                    which = pts.indices.minBy { (pts[it] - o).getDistance() }.takeIf { (pts[it] - o).getDistance() < grab } ?: -1
                                    drag = o
                                },
                                onDrag = { ch, d ->
                                    ch.consume()
                                    if (which < 0) return@detectDragGestures
                                    val dx = d.x / wPx; val dy = d.y / hPx
                                    val q = quad.map { PointF(it.x, it.y) }.toMutableList()
                                    if (which < 4) {
                                        var nx = (q[which].x + dx).coerceIn(0f, 1f); var ny = (q[which].y + dy).coerceIn(0f, 1f)
                                        page.found?.get(which)?.let { f -> if (hypot((f.x - nx) * wPx, (f.y - ny) * hPx) < snap) { nx = f.x; ny = f.y } }
                                        q[which] = PointF(nx, ny)
                                        drag = Offset(nx * wPx, ny * hPx)
                                    } else {
                                        val i = which - 4; val j = (i + 1) % 4
                                        q[i] = PointF((q[i].x + dx).coerceIn(0f, 1f), (q[i].y + dy).coerceIn(0f, 1f))
                                        q[j] = PointF((q[j].x + dx).coerceIn(0f, 1f), (q[j].y + dy).coerceIn(0f, 1f))
                                        drag = Offset((q[i].x + q[j].x) / 2 * wPx, (q[i].y + q[j].y) / 2 * hPx)
                                    }
                                    quad = q
                                },
                                onDragEnd = { drag = null; which = -1 },
                                onDragCancel = { drag = null; which = -1 },
                            )
                        }) {
                            drawQuad(quad, size.width, size.height, dim = true)
                            for (i in 0..3) {
                                val a = quad[i]; val n = quad[(i + 1) % 4]
                                drawCircle(Color.White, 9.dp.toPx(), Offset(a.x * size.width, a.y * size.height))
                                drawCircle(Accent, 9.dp.toPx(), Offset(a.x * size.width, a.y * size.height), style = Stroke(2.dp.toPx()))
                                drawRoundRect(Color.White, Offset((a.x + n.x) / 2 * size.width - 7.dp.toPx(), (a.y + n.y) / 2 * size.height - 7.dp.toPx()),
                                    Size(14.dp.toPx(), 14.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()))
                            }
                        }
                        // The loupe: 2.5× around the finger, on the far side so the finger doesn't cover it.
                        drag?.let { at ->
                            val img = b.asImageBitmap()
                            val r = with(density) { 56.dp.toPx() }
                            val left = at.x > wPx / 2
                            Canvas(Modifier.offset { IntOffset(if (left) 8 else (wPx - 2 * r - 8).toInt(), 8) }.size(112.dp)) {
                                val sx = at.x / wPx * b.width; val sy = at.y / hPx * b.height
                                val span = (b.width / wPx) * size.width / 2.5f
                                val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)) }
                                clipPath(circle) {
                                    drawRect(Color.Black)
                                    drawImage(img, srcOffset = IntOffset((sx - span / 2).toInt().coerceIn(0, b.width - 1), (sy - span / 2).toInt().coerceIn(0, b.height - 1)),
                                        srcSize = IntSize(span.toInt().coerceAtMost(b.width), span.toInt().coerceAtMost(b.height)), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                                }
                                drawCircle(Accent, size.width / 2, style = Stroke(2.dp.toPx()))
                                drawLine(Color.White, Offset(size.width / 2 - 10, size.height / 2), Offset(size.width / 2 + 10, size.height / 2), 1.5f)
                                drawLine(Color.White, Offset(size.width / 2, size.height / 2 - 10), Offset(size.width / 2, size.height / 2 + 10), 1.5f)
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.doc_adjust_hint), color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                ActionButton(Icons.Filled.AutoFixHigh, stringResource(R.string.doc_auto_corners)) { page.found?.let { f -> quad = f.map { PointF(it.x, it.y) } } }
                ActionButton(Icons.Filled.CropFree, stringResource(R.string.doc_whole)) { quad = DocScan.WHOLE }
                ActionButton(Icons.Filled.RotateRight, stringResource(R.string.doc_rotate)) { rot = (rot + 90) % 360 }
                ActionButton(Icons.Filled.Replay, stringResource(R.string.doc_retake), onRetake)
                Button(onClick = { page.quad = quad; page.rot = rot; onNext() }) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (DocScan.editing != null) R.string.doc_done else R.string.doc_next))
                }
            }
        }
    }
}

@Composable
private fun ActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp)
        .semantics { role = Role.Button }, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Color.White); Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
}

/** A page, straightened and filtered, rendered off the main thread (re-rendered when it changes). */
@Composable
private fun PagePreview(page: DocPage, maxLong: Int, modifier: Modifier, filter: DocFilter = page.filter) {
    val v = page.version
    val bmp by produceState<Bitmap?>(null, page, v, filter, page.rot) {
        value = withContext(Dispatchers.Default) { DocScan.render(page, maxLong, filter) }
    }
    Box(modifier.background(Color(0xFF1C2224)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b == null) CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
        else Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/**
 * Pages: the current page large, the strip of pages (tap, move left/right), filters with "Use on all pages",
 * and tools: Crop, Rotate, Add page, Delete. The name is editable; Save opens the save sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocPagesScreen(onClose: () -> Unit, onAddPage: () -> Unit, onCrop: (Int) -> Unit, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    var cur by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf(true) }
    var naming by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val pages = DocScan.pages
    if (pages.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    if (cur > pages.lastIndex) cur = pages.lastIndex
    val page = pages[cur]
    FluidTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { discard = true }) { Icon(Icons.Filled.Close, stringResource(R.string.doc_close)) }
                Row(Modifier.weight(1f).minimumInteractiveComponentSize().clickable { naming = true }, verticalAlignment = Alignment.CenterVertically) {
                    Text(DocScan.name, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Edit, stringResource(R.string.doc_rename), Modifier.size(16.dp))
                }
                Button(onClick = { saving = true }, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.save)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                PagePreview(page, 1400, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
                if (cur > 0) IconButton(onClick = { cur-- }, modifier = Modifier.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.doc_prev)) }
                if (cur < pages.lastIndex) IconButton(onClick = { cur++ }, modifier = Modifier.align(Alignment.CenterEnd)) { Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.doc_next_page)) }
            }
            // Page strip, with moving a page left or right.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                pages.forEachIndexed { i, p ->
                    Box(Modifier.size(52.dp, 68.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, if (i == cur) Accent else Color.Transparent, RoundedCornerShape(6.dp))
                        .clickable { cur = i }) {
                        PagePreview(p, 200, Modifier.fillMaxSize())
                        Text("${i + 1}", fontSize = 11.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 4.dp))
                    }
                }
                if (pages.size > 1) {
                    IconButton(onClick = { if (cur > 0) { val p = pages.removeAt(cur); pages.add(cur - 1, p); cur-- } }, enabled = cur > 0) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.doc_move_left))
                    }
                    IconButton(onClick = { if (cur < pages.lastIndex) { val p = pages.removeAt(cur); pages.add(cur + 1, p); cur++ } }, enabled = cur < pages.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.doc_move_right))
                    }
                }
            }
            // Filters.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (f in DocFilter.entries) FilterChip(selected = page.filter == f, onClick = {
                    if (all) pages.forEach { it.filter = f; it.version++ } else { page.filter = f; page.version++ }
                }, label = { Text(filterName(f)) })
            }
            Row(Modifier.minimumInteractiveComponentSize().clickable { all = !all }.padding(horizontal = 16.dp).semantics { role = Role.Checkbox }, verticalAlignment = Alignment.CenterVertically) {
                Icon(if (all) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.doc_all_pages), fontSize = 14.sp)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                ActionButton(Icons.Filled.Crop, stringResource(R.string.doc_crop)) { onCrop(cur) }
                ActionButton(Icons.Filled.RotateRight, stringResource(R.string.doc_rotate)) { page.rot = (page.rot + 90) % 360; page.version++ }
                ActionButton(Icons.Filled.AddAPhoto, stringResource(R.string.doc_add_page), onAddPage)
                ActionButton(Icons.Filled.Delete, stringResource(R.string.doc_delete)) { pages.removeAt(cur); if (cur > 0) cur-- }
            }
        }
        if (naming) {
            var v by remember { mutableStateOf(DocScan.name) }
            AlertDialog(onDismissRequest = { naming = false }, title = { Text(stringResource(R.string.doc_rename)) },
                text = { OutlinedTextField(v, { if (it.length <= 80) v = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
                confirmButton = { TextButton(onClick = { DocScan.name = v.trim().ifEmpty { DocScan.defaultName() }; naming = false }) { Text(stringResource(R.string.save)) } },
                dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(android.R.string.cancel)) } })
        }
        if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text(stringResource(R.string.doc_discard_title)) },
            text = { Text(stringResource(R.string.doc_discard_text)) },
            confirmButton = { TextButton(onClick = { discard = false; DocScan.clear(ctx); onClose() }) { Text(stringResource(R.string.doc_discard)) } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(android.R.string.cancel)) } })
        if (saving) DocSaveSheet(onDismiss = { saving = false }, onSaved = { saving = false; onSaved() })
    }
}

/** Save: PDF, images or both; page size; Documents/FluidCamera or a folder you pick. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocSaveSheet(onDismiss: () -> Unit, onSaved: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var fmt by remember { mutableStateOf(DocScan.Format.PDF) }
    var size by remember { mutableStateOf(DocScan.PageSize.FIT) }
    var folder by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf<Int?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }; folder = uri }
    }
    val n = DocScan.pages.size
    ModalBottomSheet(onDismissRequest = { if (busy == null) onDismiss() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.doc_save_title, n, n), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.doc_format), style = MaterialTheme.typography.titleSmall)
            Seg(listOf(DocScan.Format.PDF to stringResource(R.string.doc_pdf), DocScan.Format.IMAGES to stringResource(R.string.doc_images), DocScan.Format.BOTH to stringResource(R.string.doc_both)), fmt) { fmt = it }
            if (fmt != DocScan.Format.IMAGES) {
                Text(stringResource(R.string.doc_page_size), style = MaterialTheme.typography.titleSmall)
                Seg(listOf(DocScan.PageSize.FIT to stringResource(R.string.doc_fit), DocScan.PageSize.A4 to "A4", DocScan.PageSize.LETTER to stringResource(R.string.doc_letter)), size) { size = it }
            }
            Text(stringResource(R.string.doc_save_to), style = MaterialTheme.typography.titleSmall)
            Seg(listOf(false to stringResource(R.string.doc_documents), true to stringResource(R.string.doc_pick_folder)), folder != null) { if (it) pick.launch(null) else folder = null }
            Text(if (folder == null) "Documents/FluidCamera" else (folder?.lastPathSegment?.substringAfter(':') ?: ""), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val b = busy
            Button(onClick = {
                busy = 0
                scope.launch {
                    val written = withContext(Dispatchers.Default) { DocScan.save(ctx, fmt, size, folder) { i -> scope.launch { busy = i + 1 } } }
                    busy = null
                    Toast.makeText(ctx, if (written > 0) ctx.getString(R.string.doc_saved, if (folder == null) "Documents/FluidCamera" else ctx.getString(R.string.doc_your_folder)) else ctx.getString(R.string.doc_save_failed), Toast.LENGTH_LONG).show()
                    if (written > 0) { DocScan.clear(ctx); onSaved() }
                }
            }, enabled = b == null, modifier = Modifier.fillMaxWidth()) {
                if (b != null) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.doc_saving, b, n)) }
                else Text(stringResource(R.string.save))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Seg(options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (v, label) ->
            SegmentedButton(selected = v == value, onClick = { onPick(v) }, shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(label, maxLines = 1) }
        }
    }
}
