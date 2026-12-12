package io.github.lin8x.fluidcamera.ui

import android.app.Activity
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.R
import io.github.lin8x.fluidcamera.UpdateFlow
import io.github.lin8x.fluidcamera.UpdateFlow.Phase

/** The update dialog: what's new, Update or Later; then the download's progress, the check, and Android's installer. */
@Composable
fun UpdateDialog() {
    val r = UpdateFlow.release ?: return
    if (!UpdateFlow.showDialog) return
    val ctx = LocalContext.current
    val phase = UpdateFlow.phase
    FluidTheme(dark = true) {
        AlertDialog(
            onDismissRequest = { UpdateFlow.later() },
            title = { Text(stringResource(if (phase is Phase.Downloading || phase == Phase.Verifying || phase == Phase.Ready) R.string.upd_title_getting else R.string.upd_title, r.version)) },
            text = {
                Column {
                    when (phase) {
                        is Phase.Downloading -> {
                            LinearProgressIndicator(progress = { phase.done.toFloat() / phase.total }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.upd_progress, Formatter.formatShortFileSize(ctx, phase.done), Formatter.formatShortFileSize(ctx, phase.total)))
                        }
                        Phase.Verifying -> Text(stringResource(R.string.upd_verifying))
                        Phase.Ready -> Text(stringResource(R.string.upd_ready))
                        is Phase.Failed -> Text(stringResource(phase.msg), color = MaterialTheme.colorScheme.error)
                        else -> {
                            Text(stringResource(R.string.upd_body, r.version))
                            val notes = r.notes.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("**Verify") && !it.startsWith("**Which APK") }
                            if (notes.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.whats_new), fontWeight = FontWeight.SemiBold)
                                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                                    Text(notes.filter { !it.startsWith("**") }.joinToString("\n").replace("`", ""), fontSize = 14.sp)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.upd_confirm_note), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                when (phase) {
                    is Phase.Downloading, Phase.Verifying -> {}
                    Phase.Ready -> Button(onClick = { (ctx as? Activity)?.let { UpdateFlow.install(it) } }) { Text(stringResource(R.string.upd_install)) }
                    is Phase.Failed -> Button(onClick = { (ctx as? Activity)?.let { UpdateFlow.update(it) } }) { Text(stringResource(R.string.upd_try_again)) }
                    else -> Button(onClick = { (ctx as? Activity)?.let { UpdateFlow.update(it) } }) { Text(stringResource(R.string.upd_update)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { UpdateFlow.later() }) {
                    Text(stringResource(if (phase is Phase.Downloading) R.string.upd_hide else R.string.upd_later))
                }
            },
        )
    }
}
