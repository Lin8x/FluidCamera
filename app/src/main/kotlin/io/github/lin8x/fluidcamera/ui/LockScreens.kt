package io.github.lin8x.fluidcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lin8x.fluidcamera.Lock
import io.github.lin8x.fluidcamera.LockArea
import io.github.lin8x.fluidcamera.LockKind
import io.github.lin8x.fluidcamera.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows [content] only once [area] is unlocked (or has no lock). */
@Composable
fun LockGate(area: LockArea, onBack: () -> Unit, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    if (Lock.isOpen(ctx, area)) content()
    else FluidTheme(dark = true) { UnlockScreen(area, onBack) }
}

private fun areaTitle(a: LockArea) = if (a == LockArea.PHOTOS) R.string.lock_title_photos else R.string.lock_title_bg

@Composable
private fun UnlockScreen(area: LockArea, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val kind = remember { Lock.kind(ctx, area) }
    val bio = remember { Lock.biometric(ctx, area) && Lock.biometricAvailable(ctx) }
    val scope = rememberCoroutineScope()
    var entry by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(Lock.waitMs(ctx, area)) }
    var fails by remember { mutableIntStateOf(Lock.fails(ctx, area)) }
    val title = stringResource(areaTitle(area))
    val cancel = stringResource(R.string.lock_use_code)
    LaunchedEffect(wait > 0) { while (wait > 0) { delay(1000); wait = Lock.waitMs(ctx, area) } }
    LaunchedEffect(Unit) { if (bio) Lock.promptBiometric(ctx, area, title, cancel) {} }
    val wrong = stringResource(R.string.lock_wrong)

    fun submit() {
        if (busy || wait > 0 || entry.isEmpty()) return
        busy = true
        val chars = entry.toCharArray()
        scope.launch {
            val ok = withContext(Dispatchers.Default) { Lock.check(ctx, area, chars) }
            busy = false
            if (!ok) {
                entry = ""; error = wrong
                fails = Lock.fails(ctx, area); wait = Lock.waitMs(ctx, area)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, fontSize = 22.sp)
            Spacer(Modifier.height(18.dp))
            val status = when {
                wait > 0 -> stringResource(R.string.lock_wait, ((wait + 999) / 1000).toInt())
                error != null && fails < Lock.FREE_TRIES -> pluralStringResource(R.plurals.lock_tries_left, Lock.FREE_TRIES - fails, Lock.FREE_TRIES - fails)
                else -> error
            }
            if (kind == LockKind.PIN) {
                PinEntry(entry, Lock.PIN_RANGE, enabled = wait == 0L && !busy, onChange = { entry = it; error = null }, onDone = ::submit)
            } else {
                PasswordEntry(entry, Lock.PASSWORD_RANGE, enabled = wait == 0L && !busy, onChange = { entry = it; error = null }, onDone = ::submit)
            }
            Spacer(Modifier.height(8.dp))
            Text(status ?: " ", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            if (bio) TextButton(onClick = { Lock.promptBiometric(ctx, area, title, cancel) {} }) {
                Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.lock_use_biometric))
            }
        }
    }
}

/** Dots, a live "n / 12 digits" counter and the number pad from the mockup. */
@Composable
private fun PinEntry(value: String, range: IntRange, enabled: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) {
    Row(Modifier.height(18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(value.length) { Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onBackground)) }
    }
    Spacer(Modifier.height(6.dp))
    val more = range.first - value.length
    Text(stringResource(R.string.lock_count_digits, value.length, range.last) +
        if (value.isNotEmpty() && more > 0) " · " + stringResource(R.string.lock_more, more) else "",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    Spacer(Modifier.height(16.dp))
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "del", "0", "ok")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { k ->
                    when (k) {
                        "del" -> IconButton(onClick = { onChange(value.dropLast(1)) }, enabled = enabled && value.isNotEmpty(), modifier = Modifier.size(68.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Backspace, stringResource(R.string.lock_delete_digit))
                        }
                        "ok" -> FilledIconButton(onClick = onDone, enabled = enabled && value.length >= range.first, modifier = Modifier.size(68.dp)) {
                            Icon(Icons.Filled.Check, stringResource(R.string.lock_ok))
                        }
                        else -> FilledIconButton(onClick = { if (value.length < range.last) onChange(value + k) }, enabled = enabled, modifier = Modifier.size(68.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface)) { Text(k, fontSize = 26.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordEntry(value: String, range: IntRange, enabled: Boolean, onChange: (String) -> Unit, onDone: () -> Unit) {
    OutlinedTextField(value, { if (it.length <= range.last) onChange(it) }, enabled = enabled, singleLine = true,
        label = { Text(stringResource(R.string.lock_password)) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }), modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    val more = range.first - value.length
    Text(stringResource(R.string.lock_count_chars, value.length, range.last) +
        if (value.isNotEmpty() && more > 0) " · " + stringResource(R.string.lock_more, more) else "",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    Spacer(Modifier.height(12.dp))
    FilledIconButton(onClick = onDone, enabled = enabled && value.length >= range.first, modifier = Modifier.size(56.dp)) {
        Icon(Icons.Filled.Check, stringResource(R.string.lock_ok))
    }
}

/** Setting a new PIN or password: type it, then type it again. [onDone] gets true once it's saved. */
@Composable
fun LockSetupScreen(area: LockArea, kind: LockKind, onDone: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<String?>(null) }
    var entry by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val range = if (kind == LockKind.PIN) Lock.PIN_RANGE else Lock.PASSWORD_RANGE
    val mismatch = stringResource(R.string.lock_mismatch)
    val weak = stringResource(R.string.lock_weak_pin)
    val rules = Lock.problem(kind, entry)?.let { stringResource(it) }

    fun next() {
        if (busy) return
        val p = Lock.problem(kind, entry)
        if (p != null) { msg = rules; return }
        val f = first
        if (f == null) { first = entry; entry = ""; msg = if (kind == LockKind.PIN && Lock.weakPin(f ?: first!!)) weak else null; return }
        if (f != entry) { first = null; entry = ""; msg = mismatch; return }
        busy = true
        val chars = entry.toCharArray()
        scope.launch {
            withContext(Dispatchers.Default) { Lock.set(ctx, area, kind, chars) }
            entry = ""; first = null; busy = false
            onDone(true)
        }
    }

    FluidTheme(dark = true) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
            IconButton(onClick = { onDone(false) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                Text(stringResource(areaTitle(area)), fontSize = 22.sp)
                Spacer(Modifier.height(4.dp))
                Text(stringResource(when {
                    first != null -> R.string.lock_again
                    kind == LockKind.PIN -> R.string.lock_new_pin
                    else -> R.string.lock_new_password
                }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(18.dp))
                if (kind == LockKind.PIN) PinEntry(entry, range, enabled = !busy, onChange = { entry = it; msg = null }, onDone = ::next)
                else PasswordEntry(entry, range, enabled = !busy, onChange = { entry = it; msg = null }, onDone = ::next)
                Spacer(Modifier.height(8.dp))
                Text(msg ?: " ", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
    }
}
