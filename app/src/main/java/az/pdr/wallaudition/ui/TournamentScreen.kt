package az.pdr.wallaudition.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.editor.EditState
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.OverlayMode
import az.pdr.wallaudition.tournament.TournamentEngine
import az.pdr.wallaudition.tournament.TournamentState
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * Side-by-side single-elimination Tournament screen to pick one winning
 * wallpaper from the currently visible list (Keep, filtered, or full library).
 */
@Composable
internal fun TournamentScreen(
    contestants: List<Wallpaper>,
    editOf: (Wallpaper) -> EditState,
    gridColumns: Int,
    onOpenWinnerTools: (Wallpaper) -> Unit,
    onSetAsDay: (Wallpaper) -> Unit,
    onSetAsNight: (Wallpaper) -> Unit,
    onSaveEditedCopy: (Wallpaper) -> Unit,
    onShare: (Wallpaper) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    var shuffle by remember { mutableStateOf(true) }
    var showOverlay by remember { mutableStateOf(false) }
    var state by remember(contestants, shuffle) {
        mutableStateOf<TournamentState<Wallpaper>?>(
            TournamentEngine.start(contestants, shuffle = shuffle),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tournament_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tournament_back_button"),
            ) {
                Text(stringResource(R.string.library_back))
            }
        }

        val current = state
        if (current == null) {
            CenteredMessage(text = stringResource(R.string.tournament_need_two))
            return@Column
        }

        // Options row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = shuffle,
                onClick = { shuffle = !shuffle },
                label = { Text(stringResource(R.string.tournament_shuffle)) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tournament_shuffle_chip"),
            )
            FilterChip(
                selected = showOverlay,
                onClick = { showOverlay = !showOverlay },
                label = {
                    Text(
                        stringResource(
                            if (showOverlay) R.string.overlay_home else R.string.overlay_none,
                        ),
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tournament_overlay_chip"),
            )
        }

        val champion = current.champion
        if (champion != null) {
            ChampionCard(
                winner = champion,
                edit = editOf(champion),
                onApplyTools = { onOpenWinnerTools(champion) },
                onSetAsDay = { onSetAsDay(champion) },
                onSetAsNight = { onSetAsNight(champion) },
                onSaveCopy = { onSaveEditedCopy(champion) },
                onShare = { onShare(champion) },
                onRestart = { state = TournamentEngine.start(contestants, shuffle = shuffle) },
                onUndo = if (current.canUndo) {
                    { state = TournamentEngine.undo(current) }
                } else {
                    null
                },
                modifier = Modifier.weight(1f),
            )
            return@Column
        }

        val progressText = stringResource(
            R.string.tournament_round_progress,
            current.roundNumber,
            current.completedInRound + 1,
            current.totalMatchesInRound,
        )
        Text(
            text = progressText,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (current.currentQueue.size % 2 == 1) {
            Text(
                text = stringResource(R.string.tournament_bye_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val leftItem = current.left
        val rightItem = current.right
        if (leftItem != null && rightItem != null) {
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val wideEnough = maxWidth >= 340.dp
                if (wideEnough) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ContenderCard(
                            wallpaper = leftItem,
                            edit = editOf(leftItem),
                            showOverlay = showOverlay,
                            gridColumns = gridColumns,
                            onClick = { state = TournamentEngine.pickWinner(current, winnerIsLeft = true) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .testTag("tournament_left_card"),
                        )
                        ContenderCard(
                            wallpaper = rightItem,
                            edit = editOf(rightItem),
                            showOverlay = showOverlay,
                            gridColumns = gridColumns,
                            onClick = { state = TournamentEngine.pickWinner(current, winnerIsLeft = false) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .testTag("tournament_right_card"),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ContenderCard(
                            wallpaper = leftItem,
                            edit = editOf(leftItem),
                            showOverlay = showOverlay,
                            gridColumns = gridColumns,
                            onClick = { state = TournamentEngine.pickWinner(current, winnerIsLeft = true) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("tournament_left_card"),
                        )
                        ContenderCard(
                            wallpaper = rightItem,
                            edit = editOf(rightItem),
                            showOverlay = showOverlay,
                            gridColumns = gridColumns,
                            onClick = { state = TournamentEngine.pickWinner(current, winnerIsLeft = false) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("tournament_right_card"),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { state = TournamentEngine.undo(current) },
                enabled = current.canUndo,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tournament_undo_button"),
            ) {
                Text(stringResource(R.string.sorting_undo))
            }
            OutlinedButton(
                onClick = { state = TournamentEngine.skipCurrent(current) },
                enabled = current.currentQueue.size >= 3,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("tournament_skip_button"),
            ) {
                Text(stringResource(R.string.tournament_skip))
            }
        }
    }
}

@Composable
private fun ContenderCard(
    wallpaper: Wallpaper,
    edit: EditState,
    showOverlay: Boolean,
    gridColumns: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)),
        ) {
            AsyncImage(
                model = remember(wallpaper.uri) {
                    ImageRequest.Builder(context).data(wallpaper.uri).size(720).build()
                },
                contentDescription = wallpaper.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = edit.scale
                        scaleY = edit.scale
                        translationX = edit.offsetX * size.width
                        translationY = edit.offsetY * size.height
                    },
            )
            if (edit.dim > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = edit.dim)),
                )
            }
            if (showOverlay) {
                DefaultOverlay(
                    mode = OverlayMode.HOME,
                    gridColumns = gridColumns,
                    bottomReserveDp = 16f,
                )
            }
        }
        Text(
            text = wallpaper.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ChampionCard(
    winner: Wallpaper,
    edit: EditState,
    onApplyTools: () -> Unit,
    onSetAsDay: () -> Unit,
    onSetAsNight: () -> Unit,
    onSaveCopy: () -> Unit,
    onShare: () -> Unit,
    onRestart: () -> Unit,
    onUndo: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.tournament_champion_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)),
            ) {
                AsyncImage(
                    model = remember(winner.uri) {
                        ImageRequest.Builder(context).data(winner.uri).size(900).build()
                    },
                    contentDescription = winner.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = edit.scale
                            scaleY = edit.scale
                            translationX = edit.offsetX * size.width
                            translationY = edit.offsetY * size.height
                        },
                )
                if (edit.dim > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = edit.dim)),
                    )
                }
            }
            Text(
                text = winner.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Button(
                onClick = onApplyTools,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("tournament_winner_tools_button"),
            ) {
                Text(stringResource(R.string.winner_tools_open))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSetAsDay,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.day_night_set_day), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSetAsNight,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.day_night_set_night), maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSaveCopy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.winner_save_copy), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.winner_share), maxLines = 1)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (onUndo != null) {
                    TextButton(
                        onClick = onUndo,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.sorting_undo))
                    }
                } else {
                    Box(Modifier)
                }
                TextButton(
                    onClick = onRestart,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.tournament_restart))
                }
            }
        }
    }
}
