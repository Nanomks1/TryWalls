package az.pdr.wallaudition.ui

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.livewallpaper.DayNightStore
import az.pdr.wallaudition.livewallpaper.DayNightWallpaperService
import az.pdr.wallaudition.livewallpaper.Slot
import az.pdr.wallaudition.livewallpaper.TextColorMode
import coil3.compose.AsyncImage

/**
 * Phase 5: build the day/night pair (home/lock x day/night), force text
 * color per slot, preview day vs night, then set the live wallpaper.
 */
@Composable
fun DayNightScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { DayNightStore(context) }
    val images = remember {
        mutableStateMapOf<Slot, Uri?>().apply {
            Slot.entries.forEach { put(it, store.image(it)) }
        }
    }
    val textModes = remember {
        mutableStateMapOf<Slot, TextColorMode>().apply {
            Slot.entries.forEach { put(it, store.textColor(it)) }
        }
    }
    var pickingSlot by remember { mutableStateOf<Slot?>(null) }
    var previewNight by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val slot = pickingSlot
        if (uri != null && slot != null) {
            store.setImage(slot, uri)
            images[slot] = uri
        }
        pickingSlot = null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.day_night_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.library_back))
            }
        }
        Text(
            text = stringResource(R.string.day_night_intro),
            style = MaterialTheme.typography.bodyMedium,
        )

        Slot.entries.forEach { slot ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(slot.labelRes()),
                    style = MaterialTheme.typography.titleMedium,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.2f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    val uri = images[slot]
                    if (uri != null) {
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Forced text color, shown honestly on the image.
                        val mode = textModes[slot] ?: TextColorMode.AUTO
                        if (mode != TextColorMode.AUTO) {
                            Text(
                                text = "09:41",
                                fontSize = 30.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (mode == TextColorMode.DARK) {
                                    Color.Black
                                } else {
                                    Color.White
                                },
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.day_night_no_image),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            pickingSlot = slot
                            picker.launch(arrayOf("image/*"))
                        },
                    ) {
                        Text(stringResource(R.string.day_night_pick))
                    }
                    Text(
                        text = stringResource(R.string.day_night_text),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    TextColorMode.entries.forEach { mode ->
                        FilterChip(
                            selected = textModes[slot] == mode,
                            onClick = {
                                textModes[slot] = mode
                                store.setTextColor(slot, mode)
                            },
                            label = { Text(stringResource(mode.labelRes())) },
                        )
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !previewNight,
                onClick = { previewNight = false },
                label = { Text(stringResource(R.string.day_night_day)) },
            )
            FilterChip(
                selected = previewNight,
                onClick = { previewNight = true },
                label = { Text(stringResource(R.string.day_night_night)) },
            )
        }
        val previewSlot = store.slotFor(isLock = false, isNight = previewNight)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.55f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.DarkGray),
            contentAlignment = Alignment.Center,
        ) {
            images[previewSlot]?.let { uri ->
                AsyncImage(
                    model = uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val mode = textModes[previewSlot] ?: TextColorMode.AUTO
            Text(
                text = stringResource(
                    if (previewNight) {
                        R.string.day_night_night
                    } else {
                        R.string.day_night_day
                    },
                ),
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = when (mode) {
                    TextColorMode.DARK -> Color.Black
                    TextColorMode.LIGHT -> Color.White
                    TextColorMode.AUTO -> Color.White
                },
            )
        }

        Button(
            onClick = {
                val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(context, DayNightWallpaperService::class.java),
                    )
                runCatching { context.startActivity(intent) }
            },
            enabled = images.values.any { it != null },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.day_night_set_live))
        }
        Text(
            text = stringResource(R.string.day_night_note),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun Slot.labelRes(): Int = when (this) {
    Slot.HOME_DAY -> R.string.slot_home_day
    Slot.HOME_NIGHT -> R.string.slot_home_night
    Slot.LOCK_DAY -> R.string.slot_lock_day
    Slot.LOCK_NIGHT -> R.string.slot_lock_night
}

private fun TextColorMode.labelRes(): Int = when (this) {
    TextColorMode.AUTO -> R.string.text_auto
    TextColorMode.DARK -> R.string.text_dark
    TextColorMode.LIGHT -> R.string.text_light
}
