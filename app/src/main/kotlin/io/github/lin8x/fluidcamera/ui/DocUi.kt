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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Add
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
        // Pages so far, and the way back to the document.
        if (DocScan.pages.isNotEmpty() && DocScan.awaitingBack == null) Row(Modifier.align(Alignment.BottomStart).padding(8.dp).minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50)).background(Accent).clickable { c.onDocPages?.invoke() }.padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { role = Role.Button }, verticalAlignment = Alignment.CenterVertically) {
            Text(pluralPages(DocScan.pages.size) + " · " + stringResource(R.string.doc_done), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp))
        }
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
 * Adjust corners, CamScanner-style: drag any corner or edge exactly where you want it (no snapping), into any
 * shape at all. A loupe shows the spot under your finger. Reopening Crop starts from the corners you set, zoomed
 * to them; only Auto re-detects. Auto, Whole photo, Rotate, Retake, Next/Done.
 */
@Composable
fun DocAdjustScreen(onRetake: () -> Unit, onNext: () -> Unit) {
    val page = DocScan.pending ?: return
    var quad by remember(page) { mutableStateOf(page.quad.map { PointF(it.x, it.y) }) }
    var rot by remember(page) { mutableIntStateOf(page.rot) }
    // Crop from Pages opens zoomed to your selection; "Zoom out" shows the whole photo.
    var zoomed by remember(page) { mutableStateOf(DocScan.editing != null) }
    val bmp by produceState<Bitmap?>(null, page.file) { value = withContext(Dispatchers.IO) { DocScan.decode(page.file, 2000) } }
    var drag by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    FluidTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRetake) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.doc_retake), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.doc_adjust), color = Color.White, fontWeight = FontWeight.SemiBold)
                    val n = DocScan.editing?.let { it + 1 } ?: (DocScan.pages.size + 1)
                    Text(stringResource(if (DocScan.pendingIsBack) R.string.doc_back_of_card else R.string.doc_page_n, n) + " · " + typeName(page.type),
                        color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
                }
                TextButton(onClick = { zoomed = !zoomed }) { Text(stringResource(if (zoomed) R.string.doc_zoom_out else R.string.doc_zoom_in), color = Color.White) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                val b = bmp
                if (b == null) CircularProgressIndicator(color = Accent)
                else {
                    // The part of the photo on screen (0..1): all of it, or your selection with a margin.
                    val view = remember(zoomed, b) {
                        if (!zoomed) floatArrayOf(0f, 0f, 1f, 1f) else {
                            val xs = quad.map { it.x }; val ys = quad.map { it.y }
                            val mx = (xs.max() - xs.min()) * 0.15f + 0.03f; val my = (ys.max() - ys.min()) * 0.15f + 0.03f
                            val l = (xs.min() - mx).coerceAtLeast(0f); val t = (ys.min() - my).coerceAtLeast(0f)
                            val r = (xs.max() + mx).coerceAtMost(1f); val bt = (ys.max() + my).coerceAtMost(1f)
                            floatArrayOf(l, t, r - l, bt - t)
                        }
                    }
                    val vx = view[0]; val vy = view[1]; val vw = view[2]; val vh = view[3]
                    val ar = (vw * b.width) / (vh * b.height)
                    val boxW = if (maxWidth / maxHeight > ar) maxHeight * ar else maxWidth
                    val boxH = boxW / ar
                    val img = remember(b) { b.asImageBitmap() }
                    Box(Modifier.size(boxW, boxH)) {
                        val wPx = with(density) { boxW.toPx() }; val hPx = with(density) { boxH.toPx() }
                        fun toScreen(p: PointF) = Offset((p.x - vx) / vw * wPx, (p.y - vy) / vh * hPx)
                        val grab = with(density) { 48.dp.toPx() }
                        Canvas(Modifier.fillMaxSize().pointerInput(page, zoomed) {
                            var which = -1
                            detectDragGestures(
                                onDragStart = { o ->
                                    // Corners 0..3, then edge middles 4..7; the nearest one to the finger wins.
                                    val pts = quad.map { toScreen(it) } +
                                        (0..3).map { i -> val a = quad[i]; val n = quad[(i + 1) % 4]; toScreen(PointF((a.x + n.x) / 2, (a.y + n.y) / 2)) }
                                    which = pts.indices.minBy { (pts[it] - o).getDistance() }.takeIf { (pts[it] - o).getDistance() < grab } ?: -1
                                    drag = if (which >= 0) pts[which] else null
                                },
                                onDrag = { ch, d ->
                                    ch.consume()
                                    if (which < 0) return@detectDragGestures
                                    val dx = d.x / wPx * vw; val dy = d.y / hPx * vh
                                    val q = quad.map { PointF(it.x, it.y) }.toMutableList()
                                    if (which < 4) {
                                        // Exactly where the finger goes, kept inside the photo. No snapping, any shape.
                                        q[which] = PointF((q[which].x + dx).coerceIn(0f, 1f), (q[which].y + dy).coerceIn(0f, 1f))
                                        drag = toScreen(q[which])
                                    } else {
                                        // An edge moves both its corners together, freely.
                                        val i = which - 4; val j = (i + 1) % 4
                                        q[i] = PointF((q[i].x + dx).coerceIn(0f, 1f), (q[i].y + dy).coerceIn(0f, 1f))
                                        q[j] = PointF((q[j].x + dx).coerceIn(0f, 1f), (q[j].y + dy).coerceIn(0f, 1f))
                                        drag = toScreen(PointF((q[i].x + q[j].x) / 2, (q[i].y + q[j].y) / 2))
                                    }
                                    quad = q
                                },
                                onDragEnd = { drag = null; which = -1 },
                                onDragCancel = { drag = null; which = -1 },
                            )
                        }) {
                            drawImage(img, srcOffset = IntOffset((vx * b.width).toInt(), (vy * b.height).toInt()),
                                srcSize = IntSize((vw * b.width).toInt().coerceAtLeast(1), (vh * b.height).toInt().coerceAtLeast(1)),
                                dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                            val sq = quad.map { val o = toScreen(it); PointF(o.x / size.width, o.y / size.height) }
                            drawQuad(sq, size.width, size.height, dim = true)
                            for (i in 0..3) {
                                val a = toScreen(quad[i]); val n = toScreen(quad[(i + 1) % 4])
                                drawCircle(Color.White, 9.dp.toPx(), a)
                                drawCircle(Accent, 9.dp.toPx(), a, style = Stroke(2.dp.toPx()))
                                drawRoundRect(Color.White, Offset((a.x + n.x) / 2 - 7.dp.toPx(), (a.y + n.y) / 2 - 7.dp.toPx()),
                                    Size(14.dp.toPx(), 14.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()))
                            }
                        }
                        // The loupe: 2.5× around the finger, on the far side so the finger doesn't cover it.
                        drag?.let { at ->
                            val r = with(density) { 56.dp.toPx() }
                            val left = at.x > wPx / 2
                            Canvas(Modifier.offset { IntOffset(if (left) 8 else (wPx - 2 * r - 8).toInt(), 8) }.size(112.dp)) {
                                val sx = (vx + at.x / wPx * vw) * b.width; val sy = (vy + at.y / hPx * vh) * b.height
                                val span = (vw * b.width / wPx) * size.width / 2.5f
                                val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height)) }
                                clipPath(circle) {
                                    drawRect(Color.Black)
                                    drawImage(img, srcOffset = IntOffset((sx - span / 2).toInt().coerceIn(0, b.width - 1), (sy - span / 2).toInt().coerceIn(0, b.height - 1)),
                                        srcSize = IntSize(span.toInt().coerceIn(1, b.width), span.toInt().coerceIn(1, b.height)), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                                }
                                drawCircle(Accent, size.width / 2, style = Stroke(2.dp.toPx()))
                                drawLine(Color.White, Offset(size.width / 2 - 10, size.height / 2), Offset(size.width / 2 + 10, size.height / 2), 1.5f)
                                drawLine(Color.White, Offset(size.width / 2, size.height / 2 - 10), Offset(size.width / 2, size.height / 2 + 10), 1.5f)
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.doc_adjust_hint2), color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                // Auto is the only thing that re-detects the edges.
                ActionButton(Icons.Filled.AutoFixHigh, stringResource(R.string.doc_auto_corners)) {
                    val f = page.found ?: bmp?.let { io.github.lin8x.fluidcamera.DocDetect.inBitmap(it) }?.also { page.found = it }
                    f?.let { quad = it.map { p -> PointF(p.x, p.y) }; zoomed = false }
                }
                ActionButton(Icons.Filled.CropFree, stringResource(R.string.doc_whole)) { quad = DocScan.WHOLE; zoomed = false }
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
            // Wider than tall: the page on the left, strips, filters and tools in a column on the right.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val side = Breakpoints.sideways(maxWidth, maxHeight)
                val wide = maxWidth >= Breakpoints.EXPANDED
                @Composable fun PageArea(m: Modifier) {
                    Box(m.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        PagePreview(page, 1400, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)))
                        if (cur > 0) IconButton(onClick = { cur-- }, modifier = Modifier.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.doc_prev)) }
                        if (cur < pages.lastIndex) IconButton(onClick = { cur++ }, modifier = Modifier.align(Alignment.CenterEnd)) { Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.doc_next_page)) }
                    }
                }
                @Composable fun Controls() {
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
                        // Add another page: back to the camera, same document.
                        Box(Modifier.size(52.dp, 68.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, Accent.copy(alpha = .7f), RoundedCornerShape(6.dp))
                            .clickable(onClick = onAddPage).semantics { role = Role.Button }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Add, stringResource(R.string.doc_add_page), tint = Accent, modifier = Modifier.size(28.dp))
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
                    Row(Modifier.clickable { all = !all }.padding(horizontal = 4.dp).semantics { role = Role.Checkbox }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = all, onCheckedChange = { all = it })
                        Text(stringResource(R.string.doc_all_pages), fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).navigationBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                        ActionButton(Icons.Filled.Crop, stringResource(R.string.doc_crop)) { onCrop(cur) }
                        ActionButton(Icons.Filled.RotateRight, stringResource(R.string.doc_rotate)) { page.rot = (page.rot + 90) % 360; page.version++ }
                        ActionButton(Icons.Filled.AddAPhoto, stringResource(R.string.doc_add_page), onAddPage)
                        ActionButton(Icons.Filled.Delete, stringResource(R.string.doc_delete)) { pages.removeAt(cur); if (cur > 0) cur-- }
                    }
                }
                if (side) Row(Modifier.fillMaxSize()) {
                    PageArea(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(if (wide) 400.dp else 340.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center) { Controls() }
                } else Column(Modifier.fillMaxSize()) {
                    PageArea(Modifier.weight(1f).fillMaxWidth())
                    Controls()
                }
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
    // Strings come from the configuration-aware resources, so they follow language and screen changes.
    val res = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var fmt by remember { mutableStateOf(DocScan.Format.PDF) }
    var size by remember { mutableStateOf(DocScan.PageSize.FIT) }
    var folder by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf<List<Pair<Uri, String>>?>(null) }
    var where by remember { mutableStateOf("") }
    // Saved: say where, with Open (the PDF, or the first image) and Done.
    done?.let { files ->
        AlertDialog(onDismissRequest = {}, title = { Text(stringResource(R.string.doc_saved, where)) },
            text = { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.doc_files_saved, files.size, files.size)) },
            confirmButton = { TextButton(onClick = {
                val (u, m) = files.first()
                runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(u, m)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
                done = null; DocScan.clear(ctx); onSaved()
            }) { Text(stringResource(R.string.qr_open)) } },
            dismissButton = { TextButton(onClick = { done = null; DocScan.clear(ctx); onSaved() }) { Text(stringResource(R.string.doc_done)) } })
        return
    }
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
            // The full destination, so it's clear where the scan ends up.
            Text(when {
                folder != null -> folder?.lastPathSegment?.substringAfter(':') ?: ""
                fmt == DocScan.Format.PDF -> stringResource(R.string.doc_dest_pdf)
                fmt == DocScan.Format.IMAGES -> stringResource(R.string.doc_dest_images)
                else -> stringResource(R.string.doc_dest_pdf) + "\n" + stringResource(R.string.doc_dest_images)
            }, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val b = busy
            Button(onClick = {
                busy = 0
                scope.launch {
                    val written = withContext(Dispatchers.Default) { DocScan.save(ctx, fmt, size, folder) { i -> scope.launch { busy = i + 1 } } }
                    busy = null
                    if (written.isEmpty()) Toast.makeText(ctx, res.getString(R.string.doc_save_failed), Toast.LENGTH_LONG).show()
                    else { done = written; where = when {
                        folder != null -> res.getString(R.string.doc_your_folder)
                        written.first().second == "application/pdf" -> res.getString(R.string.doc_where_pdf)
                        else -> res.getString(R.string.doc_where_images)
                    } }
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
