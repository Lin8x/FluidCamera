package io.github.lin8x.fluidcamera.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.CameraController
import io.github.lin8x.fluidcamera.FrameArt
import io.github.lin8x.fluidcamera.Prefs
import io.github.lin8x.fluidcamera.R

/** The chosen frame, drawn live over the viewfinder with the same code that draws it into the photo. */
@Composable
fun FrameOverlay(c: CameraController) {
    val id = c.frame
    if (id.isEmpty() || !c.frameAllowed) return
    val ctx = LocalContext.current
    Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { FrameArt.draw(ctx, it.nativeCanvas, size.width, size.height, id) } }
}

/** A small chip on the viewfinder: which frame is on, with a quick way to take it off. */
@Composable
fun FrameChip(c: CameraController, modifier: Modifier) {
    if (c.frame.isEmpty() || !c.frameAllowed) return
    Row(modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .55f)).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(frameName(c.frame), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.minimumInteractiveComponentSize().clickable { c.pickFrame("") }.semantics { role = Role.Button }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Close, stringResource(R.string.frame_remove), tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun frameName(id: String): String {
    val ctx = LocalContext.current
    FrameArt.BUILT_IN.firstOrNull { it.first == id }?.let { return stringResource(it.second) }
    val i = FrameArt.mine(ctx).indexOf(id)
    return stringResource(R.string.frame_mine, i + 1)
}

/** The Frames sheet from the mockup: built-in frames, your own, blank templates, and keep-without-frame. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FramesSheet(c: CameraController, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val p = remember { Prefs.get(ctx) }
    var mine by remember { mutableStateOf(FrameArt.mine(ctx)) }
    var keepPlain by remember { mutableStateOf(p.frameKeepPlain) }
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") tick
    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val id = FrameArt.add(ctx, uri)
        if (id == null) toast(res.getString(R.string.frame_add_failed)) else { mine = FrameArt.mine(ctx); c.pickFrame(id); onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.frames), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.frames_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val tiles: List<@Composable (Modifier) -> Unit> = buildList {
                add { m -> Tile(m, "", stringResource(R.string.frame_none), null, c.frame.isEmpty()) { c.pickFrame(""); onDismiss() } }
                FrameArt.BUILT_IN.forEach { (id, name, sub) ->
                    add { m -> Tile(m, id, stringResource(name), stringResource(sub), c.frame == id) { c.pickFrame(id); onDismiss() } }
                }
            }
            Grid(tiles)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.frames_yours), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            val yours: List<@Composable (Modifier) -> Unit> = buildList {
                mine.forEachIndexed { i, id ->
                    add { m ->
                        Box(m) {
                            Tile(Modifier.fillMaxWidth(), id, stringResource(R.string.frame_mine, i + 1), null, c.frame == id) { c.pickFrame(id); onDismiss() }
                            val label = stringResource(R.string.frame_delete, stringResource(R.string.frame_mine, i + 1))
                            Box(Modifier.align(Alignment.TopEnd).minimumInteractiveComponentSize().clickable {
                                FrameArt.delete(ctx, id); if (c.frame == id) c.pickFrame(""); mine = FrameArt.mine(ctx)
                            }.semantics { role = Role.Button }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Close, label, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                add { m ->
                    Column(m.clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.semantics { role = Role.Button }) {
                        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp))
                            .border(BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.AddPhotoAlternate, null, Modifier.size(28.dp))
                        }
                        Text(stringResource(R.string.frame_add), fontSize = 13.sp, maxLines = 2)
                        Text(stringResource(R.string.frame_add_sub), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
            Grid(yours)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.frames_templates), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in listOf("4:3", "16:9", "1:1", "9:16")) AssistChip(onClick = {
                    val ok = FrameArt.saveTemplate(ctx, r)
                    toast(if (ok) res.getString(R.string.frame_saved, "FluidCamera-frame-${r.replace(':', 'x')}.png") else res.getString(R.string.frame_save_failed))
                }, label = { Text(r) }, leadingIcon = { Icon(Icons.Filled.Download, null, Modifier.size(18.dp)) })
            }
            if (FrameArt.isBuiltIn(c.frame)) {
                val name = frameName(c.frame)
                Row2(Icons.Filled.ContentCopy, stringResource(R.string.frame_save_as, name), stringResource(R.string.frame_save_as_sub), onClick = {
                    val ok = FrameArt.saveBuiltIn(ctx, c.frame)
                    toast(if (ok) res.getString(R.string.frame_saved, "FluidCamera-frame-${c.frame}.png") else res.getString(R.string.frame_save_failed))
                })
            }
            SwitchRow(Icons.Filled.PhotoLibrary, stringResource(R.string.frame_keep_plain), null, keepPlain) { keepPlain = it; p.frameKeepPlain = it }
        }
    }
}

/** Three tiles to a row (no nested scrolling list inside the sheet). */
@Composable
private fun Grid(tiles: List<@Composable (Modifier) -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A frame tile: a sample scene with the frame drawn on it, its name and a line about it. */
@Composable
private fun Tile(modifier: Modifier, id: String, name: String, sub: String?, on: Boolean, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier.clickable(onClick = onClick).semantics { selected = on; role = Role.RadioButton }) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp))
            .border(BorderStroke(2.dp, if (on) accent else Color.Transparent), RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF78B2E6), Color(0xFFF4D6B4), Color(0xFF5B7B45)))), contentAlignment = Alignment.Center) {
            if (id.isEmpty()) Icon(Icons.Filled.Block, null, Modifier.size(28.dp), tint = Color.White.copy(alpha = .8f))
            else Canvas(Modifier.fillMaxSize()) { drawIntoCanvas { FrameArt.draw(ctx, it.nativeCanvas, size.width, size.height, id) } }
        }
        Text(name, fontSize = 13.sp, color = if (on) accent else MaterialTheme.colorScheme.onSurface, maxLines = 2)
        if (sub != null) Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}
