package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.LibraryFilter
import az.pdr.wallaudition.ui.theme.decisionPalette

internal fun LibraryFilter.labelRes(): Int = when (this) {
    LibraryFilter.ALL -> R.string.filter_all
    LibraryFilter.UNDECIDED -> R.string.filter_undecided
    LibraryFilter.KEEP -> R.string.decision_keep
    LibraryFilter.MAYBE -> R.string.decision_maybe
    LibraryFilter.REJECT -> R.string.decision_reject
}

internal fun Decision.labelRes(): Int = when (this) {
    Decision.KEEP -> R.string.decision_keep
    Decision.MAYBE -> R.string.decision_maybe
    Decision.REJECT -> R.string.decision_reject
}

@Composable
internal fun Decision.containerColor(): Color {
    val palette = MaterialTheme.decisionPalette
    return when (this) {
        Decision.KEEP -> palette.keep
        Decision.MAYBE -> palette.maybe
        Decision.REJECT -> palette.reject
    }
}

@Composable
internal fun Decision.contentColor(): Color {
    val palette = MaterialTheme.decisionPalette
    return when (this) {
        Decision.KEEP -> palette.onKeep
        Decision.MAYBE -> palette.onMaybe
        Decision.REJECT -> palette.onReject
    }
}

@Composable
internal fun CenteredMessage(
    text: String,
    buttonText: String? = null,
    onButton: (() -> Unit)? = null,
    buttonTestTag: String = "centered_action_button",
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (buttonText != null && onButton != null) {
                Button(
                    onClick = onButton,
                    modifier = Modifier
                        .padding(top = 20.dp)
                        .heightIn(min = 48.dp)
                        .testTag(buttonTestTag),
                ) {
                    Text(buttonText)
                }
            }
        }
    }
}

@Composable
internal fun ControlButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.decisionPalette
    TextButton(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(palette.overlayScrim),
    ) {
        Text(text = text, color = palette.onOverlay)
    }
}

@Composable
internal fun DecisionButton(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Text(text)
    }
}
