package az.pdr.wallaudition.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.CropMath
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.ui.theme.decisionPalette
import kotlin.math.roundToInt

@Composable
internal fun EditPanel(
    edit: EditState,
    isInherited: Boolean = false,
    onEditChange: (EditState) -> Unit,
    onEditCommit: () -> Unit,
    onReset: () -> Unit,
) {
    val palette = MaterialTheme.decisionPalette
    val dimPercent = (edit.dim * 100f).roundToInt().coerceIn(0, 80)
    val blurPercent = ((edit.blur / CropMath.MAX_BLUR) * 100f).roundToInt()
    val isSoftwareBlur = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val zoomed = edit.scale > 1.01f
    val maxOffset = CropMath.maxOffsetFraction(edit.scale).coerceAtLeast(0.001f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.overlayPanel)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.editor_hint),
                color = palette.onOverlay,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (isInherited) {
                Text(
                    text = stringResource(R.string.target_inherited_badge),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.editor_dim), color = palette.onOverlay, style = MaterialTheme.typography.labelMedium)
            Text(
                stringResource(R.string.editor_percent, dimPercent),
                color = palette.onOverlay.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(
            value = edit.dim,
            onValueChange = { onEditChange(edit.copy(dim = it)) },
            onValueChangeFinished = onEditCommit,
            valueRange = 0f..CropMath.MAX_DIM,
            modifier = Modifier.testTag("editor_dim_slider"),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.editor_blur), color = palette.onOverlay, style = MaterialTheme.typography.labelMedium)
            Text(
                stringResource(R.string.editor_percent, blurPercent),
                color = palette.onOverlay.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (isSoftwareBlur) {
            Text(
                text = stringResource(R.string.editor_blur_compat_note),
                color = palette.onOverlay.copy(alpha = 0.72f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Slider(
            value = edit.blur,
            onValueChange = { onEditChange(edit.copy(blur = it)) },
            onValueChangeFinished = onEditCommit,
            valueRange = 0f..CropMath.MAX_BLUR,
            modifier = Modifier.testTag("editor_blur_slider"),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.editor_zoom), color = palette.onOverlay, style = MaterialTheme.typography.labelMedium)
            Text(
                text = "${"%.1f".format(edit.scale)}×",
                color = palette.onOverlay.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(
            value = edit.scale.coerceIn(1f, 3f),
            onValueChange = { onEditChange(CropMath.clamp(edit.copy(scale = it))) },
            onValueChangeFinished = onEditCommit,
            valueRange = 1f..3f,
            modifier = Modifier.testTag("editor_zoom_slider"),
        )
        if (zoomed) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.editor_pan_x), color = palette.onOverlay, style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = edit.offsetX.coerceIn(-maxOffset, maxOffset),
                    onValueChange = { onEditChange(CropMath.clamp(edit.copy(offsetX = it))) },
                    onValueChangeFinished = onEditCommit,
                    valueRange = -maxOffset..maxOffset,
                    modifier = Modifier.weight(1f).testTag("editor_pan_x_slider"),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.editor_pan_y), color = palette.onOverlay, style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = edit.offsetY.coerceIn(-maxOffset, maxOffset),
                    onValueChange = { onEditChange(CropMath.clamp(edit.copy(offsetY = it))) },
                    onValueChangeFinished = onEditCommit,
                    valueRange = -maxOffset..maxOffset,
                    modifier = Modifier.weight(1f).testTag("editor_pan_y_slider"),
                )
            }
        }
        TextButton(
            onClick = onReset,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("editor_reset_button"),
        ) {
            Text(
                text = stringResource(R.string.editor_reset),
                color = palette.onOverlay,
            )
        }
    }
}
