package io.github.lin8x.fluidcamera.ui

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FilterFrames
import androidx.compose.material.icons.filled.HdrOff
import androidx.compose.material.icons.filled.HdrOn
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer10
import androidx.compose.material.icons.filled.Timer3
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.lin8x.fluidcamera.BackgroundCaptureService
import io.github.lin8x.fluidcamera.BgCamera
import io.github.lin8x.fluidcamera.BgKind
import io.github.lin8x.fluidcamera.BgState
import io.github.lin8x.fluidcamera.CameraController
import io.github.lin8x.fluidcamera.Category
import io.github.lin8x.fluidcamera.DocScan
import io.github.lin8x.fluidcamera.Light
import io.github.lin8x.fluidcamera.Mode
import io.github.lin8x.fluidcamera.Prefs
import io.github.lin8x.fluidcamera.R
import io.github.lin8x.fluidcamera.Ratio
import io.github.lin8x.fluidcamera.Surfaces
import io.github.lin8x.fluidcamera.Zoom
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Haptics that respect the user's setting. */
fun View.tick(strong: Boolean = false) {
    if (!Prefs.get(context).haptics) return
    performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
}

@Composable
fun CameraScreen(
    c: CameraController,
    onSettings: () -> Unit,
    onReview: () -> Unit,
    onBgSettings: (BgKind) -> Unit,
    onBgCaptures: () -> Unit,
    onAllowCamera: () -> Unit,
    onNeedMic: () -> Unit,
    onNeedNotifications: () -> Unit,
    onDocImport: () -> Unit = {},
    onDocPages: () -> Unit = {},
) {
    val view = LocalView.current
    val bg by BgState.status.collectAsState()
    // Icons turn with the phone, like the built-in camera, while the layout stays upright.
    val displayRot = view.display?.rotation ?: 0
    val turn = when ((c.deviceRotation - displayRot + 4) % 4) { 1 -> 90f; 2 -> 180f; 3 -> -90f; else -> 0f }
    val iconRot by animateFloatAsState(turn, spring(stiffness = 300f), label = "iconRot")
    var moreTop by remember { mutableStateOf(false) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Height of the bottom controls, measured, so the Background preview can sit fully above them.
    var bottomH by remember { mutableStateOf(260.dp) }

    if (c.showFrames) FramesSheet(c) { c.showFrames = false }
    // Apple-style framing: the preview is exactly what's captured (4:3 or 1:1 photos under the top bar, 16:9
    // photos and 9:16 video as large as fits), never cropped or stretched; the controls sit over the black bands.
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val sw = maxWidth; val sh = maxHeight
        // Wider than tall (sideways phone, tablet, wide window): actions on the left, picture in the middle, controls on the right.
        if (Breakpoints.sideways(sw, sh)) {
            SidewaysCamera(c, iconRot, sw, sh, bg != null, onSettings, onReview, onBgSettings, onBgCaptures, onAllowCamera, onNeedMic, onNeedNotifications, onDocImport, onDocPages)
            return@BoxWithConstraints
        }
        // Small phones, split screen and big text: fewer icons up top, tighter spacing below.
        val narrow = sw < 400.dp
        val short = sh < 600.dp
        val r = if (c.video) 9f / 16f else if (c.mode == Mode.DOCUMENT) 3f / 4f else c.ratio.w.toFloat() / c.ratio.h
        var fw = sw; var fh = sw / r
        if (fh > sh) { fh = sh; fw = sh * r }
        val photoTop = 56.dp + if (moreTop && hasMore(c, narrow)) 52.dp else 0.dp
        var top = if (!c.video && r >= 0.7f && fh + photoTop <= sh) photoTop else (sh - fh) / 2
        // Background mode: the preview fits between the top bar and the controls (measured), never under them,
        // because its pills and the start button live in the controls area.
        if (c.background) {
            val avail = (sh - photoTop - bottomH).coerceAtLeast(120.dp)
            fw = sw; fh = sw / r
            if (fh > avail) { fh = avail; fw = avail * r }
            top = photoTop + (avail - fh) / 2
        }
        val spec = spring<androidx.compose.ui.unit.Dp>(stiffness = 500f)
        // The animated frame size and position are read only in layout and placement, so the frame animating on a
        // mode switch re-lays-out the frame instead of recomposing the whole camera screen on every animation frame.
        val awS = animateDpAsState(fw, spec, label = "fw")
        val ahS = animateDpAsState(fh, spec, label = "fh")
        val atS = animateDpAsState(top, spec, label = "ft")
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(((sw - awS.value) / 2).roundToPx(), atS.value.roundToPx()) }
            .fixedAnimatedSize(awS, ahS).clipToBounds()) {
            if (c.hasCameraPermission) Viewfinder(c, bgRunning = bg != null, onBgSettings = { onBgSettings(c.bgKind) })
        }
        // Over the frame only where the frame reaches into the controls (tall video, or any photo on a short screen),
        // a soft shade keeps them readable.
        val overlaps = top + fh > sh - bottomH || top < 56.dp
        val shade = if (c.video || overlaps) Color.Black.copy(alpha = .35f) else Color.Transparent
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.background(shade)) {
                TopBar(c, iconRot, moreTop, narrow, onSettings = onSettings, onMore = { moreTop = !moreTop })
                AnimatedVisibility(moreTop && hasMore(c, narrow)) { MoreBar(c, iconRot, narrow) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (!c.hasCameraPermission) PermissionPanel(onAllowCamera)
                else if (bg != null) BackgroundRunningPanel(c, onBgCaptures)
                else if (c.mode == Mode.QR) Box(Modifier.align(Alignment.BottomCenter)) { QrCard(c) }
                // Photo > Normal: the card only appears when a code is found.
                else if (c.mode == Mode.NORMAL && !c.video && c.qrInPhoto && c.qr.result != null)
                    Box(Modifier.align(Alignment.BottomCenter)) { if (c.qrExpanded) QrCard(c) else QrPill(c) }
            }
            Column(Modifier.background(shade).onSizeChanged { bottomH = with(density) { it.height.toDp() } }) {
                // Background mode's quick settings sit here, above the start button, never over the preview.
                if (c.background && bg == null && c.hasCameraPermission) BackgroundPills(c, { onBgSettings(c.bgKind) }, Modifier.fillMaxWidth().padding(vertical = 6.dp))
                if (c.mode == Mode.PRO && c.bound && bg == null && c.hasCameraPermission) ProPanel(c)
                if (c.mode == Mode.TIMELAPSE && c.video && bg == null && c.hasCameraPermission) TimelapsePanel(c)
                if (c.mode == Mode.SLOWMO && c.video && c.bound && bg == null) SlowMoLabel(c)
                // Zoom
                // Very short windows (split screen) drop the zoom buttons; pinching still zooms.
                if (sh >= 480.dp) Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                    if (c.hasCameraPermission && bg == null && c.bound) ZoomBar(c, iconRot)
                }
                // Sub-modes
                ModeStrip(c)
                // Photo / Video switch
                CategorySwitch(c)
                // Shutter row
                Row(Modifier.fillMaxWidth().padding(top = if (short) 4.dp else 12.dp, bottom = if (short) 8.dp else 20.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Thumb(c, iconRot) { if (c.background) onBgCaptures() else if (c.mode == Mode.DOCUMENT && DocScan.pages.isNotEmpty()) onDocPages() else onReview() }
                    Shutter(c, bg != null) { view.tick(strong = true); c.shutter(onNeedMic, onNeedNotifications) }
                    if (c.video && !c.background) SnapButton(c) { view.tick(); c.takePhoto() }
                    else if (c.mode == Mode.DOCUMENT) RoundIcon(Icons.Filled.PhotoLibrary, stringResource(R.string.doc_import), Modifier.rotate(iconRot), enabled = !c.docBusy) { view.tick(); onDocImport() }
                    else RoundIcon(Icons.Filled.Cameraswitch, stringResource(R.string.switch_camera), Modifier.rotate(iconRot), enabled = c.hasFront && !c.recording && bg == null && !c.background) {
                        view.tick(); c.flip()
                    }
                }
            }
        }
    }
}

/**
 * The top bar. On narrow screens (under 400 dp: small and mid-size phones, split screen) it keeps only Settings, flash and the
 * expand arrow, and everything else moves into the expand row, which scrolls sideways, so nothing is ever clipped.
 */
@Composable
private fun TopBar(c: CameraController, rot: Float, moreOpen: Boolean, narrow: Boolean, onSettings: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        TopIcon(Icons.Filled.Settings, stringResource(R.string.settings), rot, onClick = onSettings)
        if (!c.video && !c.background && c.info.hasFlash) {
            val (icon, label) = when (c.flash) { 1 -> Icons.Filled.FlashAuto to R.string.flash_auto; 2 -> Icons.Filled.FlashOn to R.string.flash_on; else -> Icons.Filled.FlashOff to R.string.flash_off }
            TopIcon(icon, stringResource(label), rot, on = c.flash != 0) { c.cycleFlash() }
        }
        if (!narrow) QuickToggles(c, rot)
        if (hasMore(c, narrow)) {
            TopIcon(if (moreOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, stringResource(R.string.more_options), rot, on = moreOpen, onClick = onMore)
        }
    }
}

/** Whether the expand row has anything to show. */
private fun hasMore(c: CameraController, narrow: Boolean) = !c.background && (!c.video || narrow)

/** HDR, torch, dual, and (video) microphone and quality: in the top bar, or in the expand row on narrow screens. */
@Composable
private fun QuickToggles(c: CameraController, rot: Float) {
    val bgRunning = BgState.running
    if (c.frameAllowed) {
        TopIcon(Icons.Filled.FilterFrames, stringResource(R.string.frame_button, if (c.frame.isEmpty()) stringResource(R.string.frame_none) else ""), rot, on = c.frame.isNotEmpty()) { c.showFrames = true }
    }
    if (!c.video && !c.background && c.mode == Mode.NORMAL) {
        TopIcon(Icons.Filled.QrCodeScanner, stringResource(if (c.qrInPhoto) R.string.qr_in_photo_on else R.string.qr_in_photo_off), rot, on = c.qrInPhoto) { c.toggleQrInPhoto() }
    }
    if (!c.video && !c.background && c.mode == Mode.NORMAL && c.hasHdr) {
        TopIcon(if (c.hdr) Icons.Filled.HdrOn else Icons.Filled.HdrOff, stringResource(if (c.hdr) R.string.hdr_on else R.string.hdr_off), rot, on = c.hdr) { c.toggleHdr() }
    }
    if (!c.background && c.info.hasFlash && !bgRunning) {
        TopIcon(if (c.torch) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
            stringResource(if (c.torch) R.string.torch_on else R.string.torch_off), rot, on = c.torch) { c.toggleTorch() }
    }
    if (c.mode == Mode.NORMAL && !c.background && !bgRunning) {
        TopIcon(Icons.Filled.PictureInPicture, stringResource(if (c.dual) R.string.dual_on else R.string.dual_off), rot, on = c.dual, enabled = !c.recording) { c.toggleDual() }
    }
    if (c.video && !c.background) {
        TopIcon(if (c.mic) Icons.Filled.Mic else Icons.Filled.MicOff, stringResource(if (c.mic) R.string.mic_on else R.string.mic_off), rot, on = c.mic, enabled = !c.recording) { c.toggleMic() }
        Chip(io.github.lin8x.fluidcamera.Surfaces.qualityLabel(androidx.compose.ui.platform.LocalContext.current, c.quality), enabled = !c.recording) { c.cycleQuality() }
    }
}

@Composable
private fun MoreBar(c: CameraController, rot: Float, narrow: Boolean) {
    // Scrolls sideways when it doesn't fit (small screens, large text).
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (narrow) QuickToggles(c, rot)
        MoreItems(c, rot)
    }
}

/** Timer, aspect ratio, photo size and RAW: in the expand row, or the side column when sideways. */
@Composable
private fun MoreItems(c: CameraController, rot: Float) {
    run {
        if (!c.video && !c.background) {
            val (ti, tl) = when (c.timer) { 3 -> Icons.Filled.Timer3 to R.string.timer_3; 10 -> Icons.Filled.Timer10 to R.string.timer_10; else -> Icons.Filled.TimerOff to R.string.timer_off }
            TopIcon(ti, stringResource(tl), rot, on = c.timer > 0) { c.cycleTimer() }
            val rl = when (c.ratio) { Ratio.R4_3 -> "4:3"; Ratio.R16_9 -> "16:9"; Ratio.R1_1 -> "1:1" }
            Column(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(CircleShape).clickable { c.cycleRatio() }.padding(horizontal = 8.dp, vertical = 4.dp)
                .semantics { role = Role.Button }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.AspectRatio, stringResource(R.string.aspect_ratio, rl), tint = Color.White, modifier = Modifier.rotate(rot))
                Text(rl, color = Color.White, fontSize = 10.sp)
            }
            // Photo size, and RAW (a DNG next to each JPEG) where the camera offers it.
            Chip(stringResource(if (c.smallPhotos) R.string.size_small else R.string.size_full)) { c.toggleSize() }
            if (c.proCaps.raw && !c.hdr && c.mode == Mode.NORMAL) Chip(stringResource(R.string.pro_raw) + if (c.raw) " ✓" else "") { c.toggleRaw() }
        }
    }
}

@Composable
private fun TopIcon(icon: ImageVector, label: String, rot: Float, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    val tint by animateColorAsState(if (!enabled) Color.White.copy(alpha = .35f) else if (on) Brand.accentOnDark else Color.White, label = "tint")
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled) { view.tick(); onClick() }.semantics { role = Role.Button },
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.rotate(rot))
    }
}

@Composable
private fun Chip(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val view = LocalView.current
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).border(1.dp, Color.White.copy(alpha = .5f), RoundedCornerShape(50))
        .clickable(enabled = enabled) { view.tick(); onClick() }.padding(horizontal = 10.dp, vertical = 6.dp).semantics { role = Role.Button }) {
        Text(text, color = Color.White.copy(alpha = if (enabled) 1f else .4f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PermissionPanel(onAllow: () -> Unit) {
    Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.NoPhotography, null, tint = Color.White, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.need_camera_title), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.need_camera_body), color = Color.White.copy(alpha = .75f), textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAllow) { Text(stringResource(R.string.allow_camera)) }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun Viewfinder(c: CameraController, bgRunning: Boolean, onBgSettings: () -> Unit) {
    val view = LocalView.current
    val density = LocalDensity.current
    var focus by remember { mutableStateOf<Offset?>(null) }
    var lastTap by remember { mutableLongStateOf(0L) }
    var lastTapAt by remember { mutableStateOf(Offset.Zero) }
    // The zoom value, big and clear, while you pinch or double-tap.

    var focusAt by remember { mutableLongStateOf(0L) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(c.shutterTick) { if (c.shutterTick > 0) { flash.snapTo(.85f); flash.animateTo(0f, tween(220)) } }
    val swipeEnabled = Prefs.get(view.context).swipeModes
    // Photos: full screen width at the chosen ratio (what you see is what you get). Video and Background: fill the
    // whole viewfinder area, cropped at the edges, instead of shrinking to a narrow 9:16 strip.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    // The frame already has the capture's shape, so FIT shows all of it with nothing cut off.
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    c.previewView = this
                    c.rebind()
                }
            },
            onRelease = { if (c.previewView === it) c.previewView = null },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                // Zoom past the camera's own maximum: FluidCamera crops the photo, so the preview scales the same.
                scaleX = c.extraCrop; scaleY = c.extraCrop
            }.pointerInput(c.recording, swipeEnabled) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var pinch = false
                    var dx = 0f
                    do {
                        val ev = awaitPointerEvent()
                        if (ev.changes.size >= 2) {
                            pinch = true
                            val z = ev.calculateZoom()
                            if (z != 1f) {
                                val before = c.zoom
                                c.zoomTo(Zoom.snap(c.zoom * z, Zoom.stops(c.info.minZoom, c.lensFront)), gesture = true)
                                c.zoomHud++
                                if (Zoom.notch(Zoom.toDial(before, c.info.minZoom, c.zoomMax())) != Zoom.notch(Zoom.toDial(c.zoom, c.info.minZoom, c.zoomMax()))) view.tick()
                            }
                            ev.changes.forEach { it.consume() }
                        } else if (!pinch) dx += ev.changes.first().positionChange().x
                    } while (ev.changes.any { it.pressed })
                    val slop = with(density) { 64.dp.toPx() }
                    if (!pinch && abs(dx) < with(density) { 12.dp.toPx() }) {
                        val pv = c.previewView ?: return@awaitEachGesture
                        val now = SystemClock.uptimeMillis()
                        // Double-tap: jump between 1× and 2×. A single tap focuses there.
                        if (now - lastTap < 300 && (down.position - lastTapAt).getDistance() < with(density) { 48.dp.toPx() }) {
                            c.zoomTo(if (c.zoom < 1.5f) 2f else 1f); c.zoomHud++; view.tick(); lastTap = 0L
                            return@awaitEachGesture
                        }
                        lastTap = now; lastTapAt = down.position
                        c.rig.focus(pv.meteringPointFactory.createPoint(down.position.x, down.position.y))
                        focus = down.position; focusAt = SystemClock.uptimeMillis(); view.tick()
                    } else if (!pinch && swipeEnabled && abs(dx) > slop) {
                        view.tick(); c.swipe(if (dx < 0) 1 else -1)
                    }
                }
            },
        )
        if (c.grid) Canvas(Modifier.fillMaxSize()) {
            val col = Color.White.copy(alpha = .35f)
            for (i in 1..2) {
                drawLine(col, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
                drawLine(col, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
            }
        }
        focus?.let { p ->
            LaunchedEffect(focusAt) { delay(900); focus = null }
            val s by animateFloatAsState(1f, label = "focus")
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((p.x - 32.dp.toPx()).toInt(), (p.y - 32.dp.toPx()).toInt()) }
                .size(64.dp).scale(s).border(1.5.dp, Color.White, CircleShape))
        }
        // The photo frame, live, exactly as it will be drawn into the photo.
        FrameOverlay(c)
        if (c.mode == Mode.DOCUMENT && !c.video && !c.background) DocCameraOverlay(c)
        if (c.extraCrop > 1.01f && !c.background) MiniMap(c)
        // Dual photo: the second camera's live view, where it will sit in the photo (top right, rounded).
        if (c.dual && !c.video && !c.background && c.mode == Mode.NORMAL) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth * 0.3f
                AndroidView(factory = { ctx ->
                    PreviewView(ctx).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        c.pipView = this; c.rebind()
                    }
                }, onRelease = { if (c.pipView === it) c.pipView = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = maxWidth * 0.04f, end = maxWidth * 0.04f)
                        .size(w, w * 4f / 3f).clip(RoundedCornerShape(w * 0.08f)).border(2.dp, Color.White, RoundedCornerShape(w * 0.08f)))
            }
        }
        // Notices: a small pill at the top, never over the controls.
        val notice = c.notice ?: c.cameraError
        if (notice != null) {
            LaunchedEffect(c.notice) { if (c.notice != null) { delay(3200); c.notice = null } }
            Pill(stringResource(notice), Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        }
        if (c.recording) RecBadge(c.recordStart, Modifier.align(Alignment.TopCenter).padding(top = 10.dp))
        ZoomHud(c, Modifier.align(Alignment.Center))
        HoldStill(c, Modifier.align(Alignment.Center))
        if (!c.dual) FrameChip(c, Modifier.align(Alignment.TopEnd).padding(8.dp))
        if (c.countdown > 0) Text(c.countdown.toString(), color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Light, modifier = Modifier.align(Alignment.Center))
        if (c.torch && c.info.torchLevels > 1 && !c.background) TorchSlider(c, Modifier.align(Alignment.CenterEnd).padding(end = 8.dp))
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash.value }.background(Color.Black))
    }
}

/** Where the crop is, once you zoom past the lenses: a tiny map of the whole frame. */
@Composable
private fun MiniMap(c: CameraController) {
    Box(Modifier.padding(10.dp).size(64.dp, 86.dp).border(1.dp, Color.White.copy(alpha = .7f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
        val f = (1f / c.extraCrop).coerceIn(0.04f, 1f)
        Box(Modifier.size(64.dp * f, 86.dp * f).border(1.dp, Brand.accentOnDark))
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier, color: Color = Brand.pill) {
    Text(text, color = Color.White, fontSize = 13.sp, modifier = modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun RecBadge(start: Long, modifier: Modifier) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(start) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
    Row(modifier.clip(RoundedCornerShape(50)).background(Brand.rec).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
        Spacer(Modifier.width(6.dp))
        Text(clock((now - start) / 1000), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

fun clock(s: Long): String = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)

@Composable
private fun TorchSlider(c: CameraController, modifier: Modifier) {
    val label = stringResource(R.string.torch_brightness)
    var v by remember { mutableFloatStateOf(if (c.torchLevel <= 0) c.info.torchLevels.toFloat() else c.torchLevel.toFloat()) }
    Box(modifier.size(44.dp, 200.dp).clip(RoundedCornerShape(22.dp)).background(Brand.pill), contentAlignment = Alignment.Center) {
        Slider(value = v, onValueChange = { v = it; c.changeTorchLevel(it.toInt().coerceAtLeast(1)) }, valueRange = 1f..c.info.torchLevels.toFloat(),
            modifier = Modifier.width(180.dp).rotate(-90f).semantics { contentDescription = label })
    }
}

@Composable
private fun BackgroundPills(c: CameraController, onBgSettings: () -> Unit, modifier: Modifier) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = Prefs.get(ctx)
    val d = remember(c.bgKind, c.bgVersion) { prefs.bg(c.bgKind) }
    val view = LocalView.current
    fun save(n: io.github.lin8x.fluidcamera.BgDefaults) {
        // A pinch may still be waiting to save: save it first, and build on the latest zoom (unless this pill
        // changes the camera, which brings its own zoom).
        c.flushBgZoom()
        val fresh = prefs.bg(c.bgKind)
        val merged = if (n.camera == d.camera) n.copy(zoom = fresh.zoom) else n
        prefs.setBg(merged); view.tick()
        c.bgDefaultsChanged(cameraChanged = merged.camera != d.camera)
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.bg_hint), color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BgPill(Surfaces.cameraLabel(ctx, d)) {
                val choices = Surfaces.cameraChoices(ctx, c.bgKind)
                val cur = choices.indexOfFirst { it.first == d.camera && (it.first == BgCamera.AUDIO_ONLY || abs(it.second - d.zoom) < 0.05f) }
                val n = choices[(cur + 1).mod(choices.size)]
                save(d.copy(camera = n.first, zoom = n.second))
            }
            if (c.bgKind == BgKind.VIDEO) {
                BgPill(Surfaces.qualityLabel(ctx, d.quality)) { save(d.copy(quality = Surfaces.next(listOf(io.github.lin8x.fluidcamera.VideoQuality.FHD, io.github.lin8x.fluidcamera.VideoQuality.UHD, io.github.lin8x.fluidcamera.VideoQuality.HD), d.quality))) }
                BgPill(Surfaces.micLabel(ctx, d.mic)) { save(d.copy(mic = !d.mic)) }
            } else {
                BgPill(Surfaces.intervalLabel(ctx, d.intervalSeconds)) { save(d.copy(intervalSeconds = Surfaces.next(listOf(0, 5, 10, 30, 60), d.intervalSeconds))) }
                BgPill(Surfaces.lightLabel(ctx, d.light)) { save(d.copy(light = Surfaces.next(Light.entries, d.light))) }
            }
            Box(Modifier.size(48.dp).clip(CircleShape).background(Brand.pill).clickable(onClick = onBgSettings), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Tune, stringResource(R.string.bg_all_settings), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun BgPill(text: String, onClick: () -> Unit) {
    Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(Brand.pill).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp).semantics { role = Role.Button })
}

/** While background capture runs it has the camera, so the viewfinder shows its status instead. */
@Composable
private fun BackgroundRunningPanel(c: CameraController, onCaptures: () -> Unit) {
    val st = BgState.status.collectAsState().value ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(st.startedAt) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }
    Box(Modifier.fillMaxSize().background(Color(0xFF0C1112)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Brand.rec).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White)); Spacer(Modifier.width(6.dp))
                Text(stringResource(if (st.kind == BgKind.PHOTO) R.string.bg_photos_running else if (st.audioOnly) R.string.bg_audio_running else R.string.bg_video_running), color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            Text(clock((now - st.startedAt) / 1000), color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light)
            val parts = buildList {
                if (st.kind == BgKind.VIDEO) add(android.text.format.Formatter.formatShortFileSize(ctx, st.bytes))
                if (st.photos > 0 || st.kind == BgKind.PHOTO) add(pluralStringResource(R.plurals.photos_taken, st.photos, st.photos))
            }
            Text(parts.joinToString(" · "), color = Color.White.copy(alpha = .75f))
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.bg_running_hint), color = Color.White.copy(alpha = .6f), fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (st.canSnap) OutlinedButton(onClick = { BackgroundCaptureService.send(ctx, BackgroundCaptureService.ACTION_SNAP) }) {
                    Icon(Icons.Filled.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.take_photo))
                }
                OutlinedButton(onClick = onCaptures) {
                    Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.captures))
                }
            }
        }
    }
}

/**
 * Lens buttons (.5, 1, 2, 5). Drag sideways on them for the zoom dial: any value from the camera's minimum to
 * 200×, on a log scale, with a haptic tick per notch and a stronger one at each lens.
 */
@Composable
private fun ZoomBar(c: CameraController, rot: Float) {
    val view = LocalView.current
    val density = LocalDensity.current
    val stops = Zoom.stops(c.info.minZoom, c.lensFront)
    val min = c.info.minZoom; val max = c.zoomMax()
    var dialing by remember { mutableStateOf(false) }
    val near = stops.minBy { abs(kotlin.math.ln(it / c.zoom)) }
    val scope = rememberCoroutineScope()
    var hideJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var raw by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth().height(56.dp).pointerInput(min, max) {
        detectHorizontalDragGestures(
            onDragStart = { hideJob?.cancel(); dialing = true; raw = Zoom.toDial(c.zoom, min, max) },
            onDragEnd = { hideJob = scope.launch { delay(900); dialing = false } },
            onDragCancel = { dialing = false },
        ) { ch, dx ->
            ch.consume()
            // The finger moves a raw dial position; the zoom snaps to lenses near it, so a stop never traps the dial.
            // One screen width covers 40 % of the dial: fine control, two or three swipes from .5× to 200×.
            val before = c.zoom
            val t0 = raw
            raw = (raw - dx / (size.width * 2.5f)).coerceIn(0f, 1f)
            c.zoomTo(Zoom.snap(Zoom.fromDial(raw, min, max), stops), gesture = true)
            val hitStop = stops.any { it == c.zoom } && before != c.zoom
            if (hitStop) view.tick(strong = true)
            else if (Zoom.notch(t0) != Zoom.notch(raw)) view.tick()
        }
    }, contentAlignment = Alignment.Center) {
        if (dialing) Dial(c.zoom, min, max, stops)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (s in stops) {
                val on = s == near
                val sz by animateDpAsState(if (on) 44.dp else 38.dp, label = "z")
                Box(Modifier.size(sz).clip(CircleShape).background(if (on) Color.White.copy(alpha = .22f) else Color.White.copy(alpha = .1f))
                    .clickable { view.tick(); c.zoomTo(s) }.semantics { contentDescription = "Zoom ${Zoom.label(s)}"; role = Role.Button },
                    contentAlignment = Alignment.Center) {
                    Text(if (on) Zoom.label(c.zoom) else Zoom.label(s, withX = false), color = if (on) Brand.accentOnDark else Color.White,
                        fontSize = if (on) 13.sp else 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.rotate(rot))
                }
            }
        }
    }
}

@Composable
private fun Dial(z: Float, min: Float, max: Float, stops: List<Float>) {
    val t = Zoom.toDial(z, min, max)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(Zoom.label(z), color = Brand.accentOnDark, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val span = size.width * 2.5f // the whole dial; the screen shows 40 % of it
            val cx = size.width / 2
            val n = 160
            for (i in 0..n) {
                val ti = i / n.toFloat()
                val x = cx + (ti - t) * span
                if (x < -4 || x > size.width + 4) continue
                val major = i % 8 == 0
                val fade = 1f - (abs(x - cx) / cx).coerceIn(0f, 1f) * .8f
                drawLine(Color.White.copy(alpha = fade * if (major) .9f else .45f), Offset(x, if (major) 4f else 10f), Offset(x, size.height - 4f), if (major) 2f else 1.2f)
            }
            for (s in stops) {
                val x = cx + (Zoom.toDial(s, min, max) - t) * span
                if (x in 0f..size.width) drawCircle(Brand.accentOnDark, 3.dp.toPx(), Offset(x, size.height - 2f))
            }
            drawLine(Brand.accentOnDark, Offset(cx, 0f), Offset(cx, size.height), 3f)
        }
    }
}

@Composable
private fun ModeStrip(c: CameraController) {
    val bgLabel = Prefs.get(androidx.compose.ui.platform.LocalContext.current).bgName.ifBlank { null }
    val view = LocalView.current
    val modes = c.modes
    val state = rememberLazyListState()
    LaunchedEffect(c.mode, modes.size) { val i = modes.indexOf(c.mode); if (i >= 0) state.animateScrollToItem(i, -300) }
    LazyRow(Modifier.fillMaxWidth().heightIn(min = 48.dp), state = state, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(modes) { _, m ->
            val on = m == c.mode
            val label = stringResource(when (m) { Mode.NIGHT -> R.string.mode_night; Mode.PORTRAIT -> R.string.mode_portrait; Mode.NORMAL -> R.string.mode_normal; Mode.BACKGROUND -> R.string.mode_background; Mode.PRO -> R.string.mode_pro; Mode.QR -> R.string.mode_qr; Mode.SLOWMO -> R.string.mode_slowmo; Mode.TIMELAPSE -> R.string.mode_timelapse; Mode.DOCUMENT -> R.string.mode_document }).let { if (m == Mode.BACKGROUND) bgLabel ?: it else it }
            Text(label, color = if (on) Brand.accentOnDark else Color.White.copy(alpha = if (c.recording) .35f else .85f),
                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp,
                modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(if (on && m == Mode.BACKGROUND) Color.White.copy(alpha = .12f) else Color.Transparent)
                    .clickable(enabled = !c.recording) { view.tick(); c.selectMode(m) }.padding(horizontal = 12.dp, vertical = 6.dp)
                    .semantics { selected = on; role = Role.Tab })
        }
        // More: the tools that aren't everyday modes (QR codes).
        if (c.category == Category.PHOTO && !c.recording) item {
            var open by remember { mutableStateOf(false) }
            Box {
                Text(stringResource(R.string.mode_more), color = Color.White.copy(alpha = .85f), fontWeight = FontWeight.Medium, fontSize = 14.sp,
                    modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).clickable { view.tick(); open = true }.padding(horizontal = 12.dp, vertical = 6.dp)
                        .semantics { role = Role.Button })
                androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.mode_qr)) },
                        leadingIcon = { Icon(Icons.Filled.QrCodeScanner, null) },
                        onClick = { open = false; c.selectMode(Mode.QR) })
                }
            }
        }
    }
}

@Composable
private fun CategorySwitch(c: CameraController) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .08f)).padding(3.dp)) {
            for (cat in Category.entries) {
                val on = c.category == cat
                val bgc by animateColorAsState(if (on) Color.White else Color.Transparent, label = "cat")
                Text(stringResource(if (cat == Category.PHOTO) R.string.photo else R.string.video),
                    color = if (on) Color.Black else Color.White.copy(alpha = .75f), fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                    modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(50)).background(bgc).pointerInput(c.recording) {
                        // Tap: switch. Hold for a second: open Background mode when it's hidden.
                        if (c.recording) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown()
                            val up = withTimeoutOrNull(1000) { waitForUpOrCancellation() }
                            // Same feedback for every tap, so nothing gives the secret away.
                            if (up == null) { c.switchHeld(); waitForUpOrCancellation() }
                            else { view.tick(); c.switchTapped(cat) }
                        }
                    }
                        .padding(horizontal = 22.dp, vertical = 8.dp).semantics { selected = on; role = Role.Tab; onClick { c.switchTapped(cat); true } })
            }
        }
    }
}

@Composable
private fun Thumb(c: CameraController, rot: Float, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).rotate(rot).clip(CircleShape).border(2.dp, Color.White.copy(alpha = .85f), CircleShape).background(Color.White.copy(alpha = .1f))
        .clickable(onClick = onClick).semantics { role = Role.Button }, contentAlignment = Alignment.Center) {
        val t = c.lastThumb
        val mode = Prefs.get(androidx.compose.ui.platform.LocalContext.current).thumbMain
        if (t != null && !c.background && mode.draws()) Image(t.asImageBitmap(), stringResource(R.string.last_capture), Modifier.fillMaxSize().thumbBlur(mode), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.PhotoLibrary, stringResource(if (c.background) R.string.captures else R.string.last_capture), tint = Color.White)
    }
}

@Composable
private fun Shutter(c: CameraController, bgRunning: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .9f else 1f, spring(stiffness = 900f), label = "press")
    val videoish = c.video || c.background
    val active = c.recording || (c.background && bgRunning)
    val inner by animateDpAsState(if (active) 28.dp else 62.dp, spring(stiffness = 600f), label = "inner")
    val corner by animateDpAsState(if (active) 6.dp else 31.dp, label = "corner")
    val color = if (videoish) Brand.rec else Color.White
    val label = stringResource(when {
        c.background && bgRunning -> R.string.stop
        c.background -> if (c.bgKind == BgKind.VIDEO) R.string.start_bg_video else R.string.start_bg_photo
        c.video -> if (c.recording) R.string.stop_recording else R.string.record
        else -> R.string.take_photo
    })
    val view = LocalView.current
    var held by remember { mutableStateOf(false) }
    val s2 = if (held) .9f else s
    Box(Modifier.size(76.dp).scale(s2).border(4.dp, Color.White, CircleShape).padding(7.dp)
        .pointerInput(c.video, c.background, c.mode) {
            // Tap: the shutter. Hold (photo, Normal or Pro): a burst until you let go.
            awaitEachGesture {
                awaitFirstDown(); held = true
                // Photos fire the moment your finger touches, not when it lifts: no lag, no shake from letting go.
                // Night, Portrait and HDR gather frames for a moment after the press, so they fire on release instead,
                // when the finger has stopped pushing the phone.
                val photoNow = !c.video && !c.background && c.timer == 0 && c.countdown == 0 && !c.slowCapture
                if (photoNow) onClick()
                val up = withTimeoutOrNull(350) { waitForUpOrCancellation() }
                if (up != null) { held = false; if (!photoNow) onClick(); return@awaitEachGesture }
                if (c.canBurst) { view.tick(strong = true); c.startBurst() }
                waitForUpOrCancellation()
                held = false
                if (c.bursting) c.stopBurst() else if (!c.canBurst && !photoNow) onClick()
            }
        }
        .semantics { contentDescription = label; role = Role.Button; onClick { onClick(); true } },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(inner).clip(RoundedCornerShape(corner)).background(color), contentAlignment = Alignment.Center) {
            if (c.background && !bgRunning) Icon(if (c.bgKind == BgKind.VIDEO) Icons.Filled.RadioButtonChecked else Icons.Filled.PhotoCamera, null, tint = Color.White, modifier = Modifier.size(24.dp))
            if (c.mode == Mode.NIGHT && !c.video) Icon(Icons.Filled.Bedtime, null, tint = Color.Black, modifier = Modifier.size(24.dp))
            if (c.bursting || (c.burstCount > 0 && c.busyShots > 0)) Text("${c.burstCount}", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        if (c.busyShots > 0 && !videoish) androidx.compose.material3.CircularProgressIndicator(Modifier.size(76.dp), color = Brand.accentOnDark, strokeWidth = 2.dp)
    }
}

/** The small white button beside the shutter in video: a photo before or during recording. */
@Composable
private fun SnapButton(c: CameraController, onClick: () -> Unit) {
    val enabled = c.bound && c.rig.canTakePhoto
    val label = stringResource(R.string.photo_while_recording)
    Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = .1f)).clickable(enabled = enabled, onClick = onClick)
        .semantics { contentDescription = label; role = Role.Button }, contentAlignment = Alignment.Center) {
        if (enabled) Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White))
        else Icon(Icons.Filled.VideocamOff, null, tint = Color.White.copy(alpha = .3f))
    }
}

@Composable
fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = .1f)).clickable(enabled = enabled, onClick = onClick).semantics { role = Role.Button },
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White.copy(alpha = if (enabled) 1f else .3f), modifier = modifier)
    }
}


/**
 * The camera when the window is wider than tall: a column of actions on the left, the picture in the middle at the
 * photo's true shape using the full height, and zoom, modes, the Photo/Video switch and the shutter on the right.
 */
@Composable
private fun SidewaysCamera(
    c: CameraController, iconRot: Float, sw: androidx.compose.ui.unit.Dp, sh: androidx.compose.ui.unit.Dp, bgRunning: Boolean,
    onSettings: () -> Unit, onReview: () -> Unit, onBgSettings: (BgKind) -> Unit, onBgCaptures: () -> Unit,
    onAllowCamera: () -> Unit, onNeedMic: () -> Unit, onNeedNotifications: () -> Unit, onDocImport: () -> Unit, onDocPages: () -> Unit,
) {
    val view = LocalView.current
    val railW = if (sw >= Breakpoints.EXPANDED) 300.dp else 248.dp
    val leftW = 64.dp
    val veryShort = sh < Breakpoints.VERY_SHORT
    // The picture's shape, turned for a sideways window.
    val portraitR = if (c.video) 9f / 16f else if (c.mode == Mode.DOCUMENT) 3f / 4f else c.ratio.w.toFloat() / c.ratio.h
    val r = 1f / portraitR
    val availW = sw - railW - leftW; val availH = sh
    var fw = availW; var fh = availW / r
    if (fh > availH) { fh = availH; fw = availH * r }
    val spec = spring<androidx.compose.ui.unit.Dp>(stiffness = 500f)
    val awS = animateDpAsState(fw, spec, label = "sfw")
    val ahS = animateDpAsState(fh, spec, label = "sfh")
    Row(Modifier.fillMaxSize()) {
        // Left: every top-bar action, scrolling if the window is short.
        Column(Modifier.width(leftW).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            TopIcon(Icons.Filled.Settings, stringResource(R.string.settings), iconRot, onClick = onSettings)
            if (!c.video && !c.background && c.info.hasFlash) {
                val (icon, label) = when (c.flash) { 1 -> Icons.Filled.FlashAuto to R.string.flash_auto; 2 -> Icons.Filled.FlashOn to R.string.flash_on; else -> Icons.Filled.FlashOff to R.string.flash_off }
                TopIcon(icon, stringResource(label), iconRot, on = c.flash != 0) { c.cycleFlash() }
            }
            QuickToggles(c, iconRot)
            MoreItems(c, iconRot)
        }
        // Middle: the picture.
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.fixedAnimatedSize(awS, ahS).clipToBounds()) {
                if (c.hasCameraPermission) Viewfinder(c, bgRunning = bgRunning, onBgSettings = { onBgSettings(c.bgKind) })
            }
            if (!c.hasCameraPermission) PermissionPanel(onAllowCamera)
            else if (bgRunning) BackgroundRunningPanel(c, onBgCaptures)
            else if (c.mode == Mode.QR) Box(Modifier.align(Alignment.BottomCenter)) { QrCard(c) }
            else if (c.mode == Mode.NORMAL && !c.video && c.qrInPhoto && c.qr.result != null)
                Box(Modifier.align(Alignment.BottomCenter)) { if (c.qrExpanded) QrCard(c) else QrPill(c) }
        }
        // Right: zoom, modes, Photo/Video and the shutter.
        Column(Modifier.width(railW).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            if (c.background && !bgRunning && c.hasCameraPermission) BackgroundPills(c, { onBgSettings(c.bgKind) }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
            if (c.mode == Mode.PRO && c.bound && !bgRunning && c.hasCameraPermission) ProPanel(c)
            if (c.mode == Mode.TIMELAPSE && c.video && !bgRunning && c.hasCameraPermission) TimelapsePanel(c)
            if (c.mode == Mode.SLOWMO && c.video && c.bound && !bgRunning) SlowMoLabel(c)
            if (!veryShort) Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                if (c.hasCameraPermission && !bgRunning && c.bound) ZoomBar(c, iconRot)
            }
            ModeStrip(c)
            CategorySwitch(c)
            Row(Modifier.fillMaxWidth().padding(vertical = if (veryShort) 4.dp else 10.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Thumb(c, iconRot) { if (c.background) onBgCaptures() else if (c.mode == Mode.DOCUMENT && DocScan.pages.isNotEmpty()) onDocPages() else onReview() }
                Shutter(c, bgRunning) { view.tick(strong = true); c.shutter(onNeedMic, onNeedNotifications) }
                if (c.video && !c.background) SnapButton(c) { view.tick(); c.takePhoto() }
                else if (c.mode == Mode.DOCUMENT) RoundIcon(Icons.Filled.PhotoLibrary, stringResource(R.string.doc_import), Modifier.rotate(iconRot), enabled = !c.docBusy) { view.tick(); onDocImport() }
                else RoundIcon(Icons.Filled.Cameraswitch, stringResource(R.string.switch_camera), Modifier.rotate(iconRot), enabled = c.hasFront && !c.recording && !bgRunning && !c.background) {
                    view.tick(); c.flip()
                }
            }
        }
    }
}


/** The zoom value, big, while pinching or after a double-tap. Its own scope: zoom ticks only redraw this. */
@Composable
private fun ZoomHud(c: CameraController, modifier: Modifier) {
    var on by remember { mutableStateOf(false) }
    val tick = c.zoomHud
    LaunchedEffect(tick) { if (tick > 0) { on = true; delay(900); on = false } }
    if (on) Text(Zoom.label(c.zoom), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .5f)).padding(horizontal = 16.dp, vertical = 6.dp))
}


/** A size taken from animated values at layout time (no recomposition per animation frame). */
private fun Modifier.fixedAnimatedSize(w: androidx.compose.runtime.State<androidx.compose.ui.unit.Dp>, h: androidx.compose.runtime.State<androidx.compose.ui.unit.Dp>) =
    this.then(Modifier.layout { m, _ ->
        val pw = w.value.roundToPx().coerceAtLeast(0); val ph = h.value.roundToPx().coerceAtLeast(0)
        val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(pw, ph))
        layout(pw, ph) { p.place(0, 0) }
    })


/** Night, Portrait and HDR: "Hold still" with the camera's progress, until the photo is captured. */
@Composable
private fun HoldStill(c: CameraController, modifier: Modifier) {
    val p = c.holdProgress
    if (p < 0) return
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = .6f)).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.hold_still), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (p > 0) androidx.compose.material3.LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.width(140.dp), color = Brand.accentOnDark)
        else androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.width(140.dp), color = Brand.accentOnDark)
    }
}
