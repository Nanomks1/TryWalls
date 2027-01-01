package az.pdr.wallaudition.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.overlay.RealOverlay
import kotlinx.coroutines.launch

/**
 * Phase 3 wizard: save a solid key-color image, set it as wallpaper,
 * screenshot home and lock, pick the screenshots, tune sensitivity,
 * and keep the extracted real overlay.
 */
@Composable
fun RealOverlayWizard(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keyColor by remember { mutableIntStateOf(RealOverlay.KEY_COLORS[0]) }
    var saved by remember { mutableStateOf(false) }
    var homeShot by remember { mutableStateOf<Uri?>(null) }
    var lockShot by remember { mutableStateOf<Uri?>(null) }
    var threshold by remember { mutableFloatStateOf(90f) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var done by remember { mutableStateOf(false) }

    val homePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) homeShot = uri }
    val lockPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) lockShot = uri }

    fun extractAll() {
        busy = true
        done = false
        scope.launch {
            var last: Bitmap? = null
            homeShot?.let { uri ->
                last = RealOverlay.extract(
                    context, uri, keyColor, threshold, RealOverlay.homeFile(context),
                ) ?: last
            }
            lockShot?.let { uri ->
                last = RealOverlay.extract(
                    context, uri, keyColor, threshold, RealOverlay.lockFile(context),
                ) ?: last
            }
            preview = last
            busy = false
            done = last != null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.real_overlay_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.library_back))
            }
        }
        Text(
            text = stringResource(R.string.real_overlay_intro),
            style = MaterialTheme.typography.bodyMedium,
        )

        Text(
            text = stringResource(R.string.real_overlay_step_color),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RealOverlay.KEY_COLORS.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(
                            width = if (color == keyColor) 3.dp else 1.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .clickable { keyColor = color; saved = false },
                )
            }
        }
        Button(
            onClick = {
                scope.launch {
                    saved = RealOverlay.saveSolidImage(context, keyColor)
                }
            },
        ) {
            Text(stringResource(R.string.real_overlay_save_color))
        }
        if (saved) {
            Text(
                text = stringResource(R.string.real_overlay_saved),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Text(
            text = stringResource(R.string.real_overlay_step_shots),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { homePicker.launch(arrayOf("image/*")) },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    stringResource(
                        if (homeShot == null) {
                            R.string.real_overlay_pick_home
                        } else {
                            R.string.real_overlay_home_picked
                        },
                    ),
                )
            }
            Button(
                onClick = { lockPicker.launch(arrayOf("image/*")) },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    stringResource(
                        if (lockShot == null) {
                            R.string.real_overlay_pick_lock
                        } else {
                            R.string.real_overlay_lock_picked
                        },
                    ),
                )
            }
        }

        Text(
            text = stringResource(R.string.real_overlay_sensitivity),
            style = MaterialTheme.typography.titleMedium,
        )
        Slider(
            value = threshold,
            onValueChange = { threshold = it },
            valueRange = 30f..180f,
        )

        Button(
            onClick = { extractAll() },
            enabled = !busy && (homeShot != null || lockShot != null),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.real_overlay_extract))
        }
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
        preview?.let { bitmap ->
            Text(
                text = stringResource(R.string.real_overlay_preview),
                style = MaterialTheme.typography.titleMedium,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.5f)
                    .background(Color(0xFF555555)),
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (done) {
            Text(
                text = stringResource(R.string.real_overlay_done),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.real_overlay_use))
            }
        }
    }
}
