package io.github.lin8x.fluidcamera.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.Prefs
import io.github.lin8x.fluidcamera.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Item(val uri: Uri, val video: Boolean, val taken: Long, val size: Long, val w: Int, val h: Int, val name: String)

/** FluidCamera's own photos and videos, newest first (no storage permission needed for an app's own files). */
fun loadOwn(context: Context): List<Item> {
    val out = mutableListOf<Item>()
    val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
    for (video in listOf(false, true)) for (vol in MediaStore.getExternalVolumeNames(context)) {
        val base = if (video) MediaStore.Video.Media.getContentUri(vol) else MediaStore.Images.Media.getContentUri(vol)
        runCatching {
            context.contentResolver.query(base, proj, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0",
                arrayOf(context.packageName), null)?.use { c ->
                while (c.moveToNext()) out += Item(ContentUris.withAppendedId(base, c.getLong(0)), video, c.getLong(1) * 1000, c.getLong(2), c.getInt(3), c.getInt(4), c.getString(5) ?: "")
            }
        }
    }
    return out.sortedByDescending { it.taken }
}

fun editors(context: Context, uri: Uri, mime: String): List<Pair<String, String>> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_EDIT).setDataAndType(uri, mime), PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
}

/** Hands the photo to an editor app. FluidCamera has no editor; the editor gets read access only, so the original stays. */
fun openEditor(context: Context, uri: Uri, mime: String, pkg: String?) {
    val i = Intent(Intent.ACTION_EDIT).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (pkg != null) i.setPackage(pkg)
    runCatching { context.startActivity(if (pkg == null) Intent.createChooser(i, null) else i) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(onBack: () -> Unit) {
    var zoomedIn by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<Item>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { items = withContext(Dispatchers.IO) { loadOwn(ctx) } }
    val list = items
    val pager = rememberPagerState { list?.size ?: 0 }
    // A new photo always starts at fit, so paging works again.
    androidx.compose.runtime.LaunchedEffect(pager.currentPage) { zoomedIn = false }
    var info by remember { mutableStateOf(false) }
    var editSheet by remember { mutableStateOf<Item?>(null) }
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf<Item?>(null) }
    val trash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { reload++ }
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        val cur = list?.getOrNull(pager.currentPage)
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                if (cur != null) {
                    Text(stringResource(if (cur.video) R.string.video else R.string.photo), color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(DateUtils.getRelativeTimeSpanString(cur.taken).toString() + " · " + stringResource(R.string.n_of_m, pager.currentPage + 1, list.size),
                        color = Color.White.copy(alpha = .6f), fontSize = 13.sp)
                }
            }
            if (cur != null) IconButton(onClick = { info = true }) { Icon(Icons.Filled.Info, stringResource(R.string.details), tint = Color.White) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                list == null -> {}
                list.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.PhotoCamera, null, tint = Color.White.copy(alpha = .7f), modifier = Modifier.size(40.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.no_photos_yet), color = Color.White.copy(alpha = .7f))
                }
                // Swiping to the next photo only at fit; while zoomed in, a drag looks around the photo instead.
                else -> HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, userScrollEnabled = !zoomedIn, key = { list[it].uri.toString() }) { page ->
                    Page(list[page]) { z -> if (page == pager.currentPage) zoomedIn = z }
                }
            }
        }
        if (cur != null) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Action(Icons.Filled.Share, stringResource(R.string.share)) {
                ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(if (cur.video) "video/mp4" else "image/jpeg")
                    .putExtra(Intent.EXTRA_STREAM, cur.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            }
            if (!cur.video) Action(Icons.Filled.Edit, stringResource(R.string.edit)) {
                val pref = Prefs.get(ctx).editor
                val eds = editors(ctx, cur.uri, "image/jpeg")
                if (pref.isNotEmpty() && eds.any { it.first == pref }) openEditor(ctx, cur.uri, "image/jpeg", pref) else editSheet = cur
            }
            Action(Icons.Filled.Delete, stringResource(R.string.delete)) {
                if (android.os.Build.VERSION.SDK_INT >= 30) scope.launch {
                    // Android asks to confirm, then keeps it in the trash for 30 days.
                    val req = MediaStore.createTrashRequest(ctx.contentResolver, listOf(cur.uri), true)
                    trash.launch(IntentSenderRequest.Builder(req.intentSender).build())
                } else confirmDelete = cur
            }
        }
    }
    // Android 10 has no trash: FluidCamera deletes its own file after asking.
    confirmDelete?.let { item ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.delete_forever_title)) },
            text = { Text(stringResource(R.string.delete_forever_text_gallery)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                scope.launch { withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.delete(item.uri, null, null) } }; confirmDelete = null; reload++ }
            }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } })
    }
    val sel = list?.getOrNull(pager.currentPage)
    if (info && sel != null) ModalBottomSheet(onDismissRequest = { info = false }) {
        val strip = Prefs.get(ctx).stripDevice
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(stringResource(R.string.details), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Row2(null, stringResource(R.string.info_location), stringResource(R.string.info_location_none))
            Row2(null, stringResource(R.string.info_model), stringResource(if (strip || sel.video) R.string.info_model_removed else R.string.info_model_kept))
            Row2(null, stringResource(R.string.info_taken), DateUtils.formatDateTime(ctx, sel.taken, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR))
            Row2(null, stringResource(R.string.info_size), "${sel.w} × ${sel.h} · ${Formatter.formatShortFileSize(ctx, sel.size)}")
            Row2(null, stringResource(R.string.info_name), sel.name)
        }
    }
    editSheet?.let { item ->
        ModalBottomSheet(onDismissRequest = { editSheet = null }) {
            var always by remember { mutableStateOf(false) }
            val eds = remember(item) { editors(ctx, item.uri, "image/jpeg") }
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(stringResource(R.string.edit_with), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                Text(stringResource(R.string.edit_with_sub), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                if (eds.isEmpty()) Row2(null, stringResource(R.string.no_editors))
                eds.forEach { (pkg, label) ->
                    Row2(Icons.Filled.Edit, label, onClick = {
                        if (always) Prefs.get(ctx).editor = pkg
                        openEditor(ctx, item.uri, "image/jpeg", pkg); editSheet = null
                    })
                }
                if (eds.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable { always = !always }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(always, { always = it })
                    Column { Text(stringResource(R.string.always_use)); Text(stringResource(R.string.always_use_sub), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun Page(item: Item, onZoomed: (Boolean) -> Unit = {}) {
    val ctx = LocalContext.current
    val px = (LocalConfiguration.current.screenWidthDp * ctx.resources.displayMetrics.density).toInt()
    val bmp by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (item.video) ctx.contentResolver.loadThumbnail(item.uri, android.util.Size(px, px * 16 / 9), null)
                else ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, item.uri)) { d, info, _ ->
                    val s = info.size
                    val f = (px.toFloat() * 1.5f / maxOf(s.width, s.height)).coerceAtMost(1f)
                    d.setTargetSize((s.width * f).toInt().coerceAtLeast(1), (s.height * f).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Pinch, drag and double-tap to zoom; a sharper copy loads once you zoom in.
        bmp?.let { b ->
            ZoomableImage(b, Modifier.fillMaxSize(), sharper = if (item.video) null else ({
                withContext(Dispatchers.IO) {
                    runCatching {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, item.uri)) { d, info, _ ->
                            val s = info.size
                            val f = (4096f / maxOf(s.width, s.height)).coerceAtMost(1f)
                            d.setTargetSize((s.width * f).toInt().coerceAtLeast(1), (s.height * f).toInt().coerceAtLeast(1))
                        }
                    }.getOrNull()
                }
            }), onZoomed = onZoomed)
        }
        if (item.video) Box(Modifier.size(72.dp).clip(CircleShape).background(Color(0x88000000)).clickable {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.play), tint = Color.White, modifier = Modifier.size(40.dp)) }
    }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Color.White)
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}
