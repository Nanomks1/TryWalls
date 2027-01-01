package az.pdr.wallaudition.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import az.pdr.wallaudition.R
import az.pdr.wallaudition.live.LivePermissions
import az.pdr.wallaudition.sorting.ScreenTarget

/**
 * Calm themed setup flow shown before a live wallpaper session:
 * lets the user choose the session target (SHARED / HOME / LOCK),
 * reminds them about Home+Lock in the system picker when needed,
 * explains permissions honestly, and previews the current filter.
 */
@Composable
internal fun LiveSessionSetupScreen(
    itemCount: Int,
    filterSummary: String,
    selectedTarget: ScreenTarget,
    onSelectTarget: (ScreenTarget) -> Unit,
    onPreparePreview: (ScreenTarget) -> Unit,
    onBeforeWallpaperChooser: (ScreenTarget) -> Unit,
    onStartSession: (ScreenTarget) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(LivePermissions.status(context)) }

    // Push the active filter image into the engine immediately so the system
    // wallpaper preview displays a real photo instead of a blank screen.
    LaunchedEffect(selectedTarget) {
        onPreparePreview(selectedTarget)
    }

    // Refresh granted states whenever returning from system Settings or chooser.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = LivePermissions.status(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        status = LivePermissions.status(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.live_setup_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("live_setup_close_button"),
            ) {
                Text(stringResource(R.string.library_back))
            }
        }

        // Session target selector card
        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.live_target_card_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TargetSelectorRow(
                    selected = selectedTarget,
                    onSelect = onSelectTarget,
                )
                Text(
                    text = stringResource(R.string.live_setup_intro_summary, itemCount, filterSummary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (selectedTarget != ScreenTarget.HOME) {
                    Text(
                        text = stringResource(R.string.live_lock_picker_reminder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        SetupStepCard(
            title = stringResource(R.string.live_step_overlay_title),
            description = stringResource(R.string.live_step_overlay_desc),
            granted = status.overlayGranted,
            actionLabel = stringResource(R.string.live_step_enable),
            grantedLabel = stringResource(R.string.live_step_ready),
            testTag = "live_step_overlay_button",
            onAction = { LivePermissions.openOverlaySettings(context) },
            extraContent = if (!status.overlayGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.live_restricted_settings_tip),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = { LivePermissions.openAppBatterySettings(context) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("live_open_app_info_button"),
                        ) {
                            Text(stringResource(R.string.live_open_app_info))
                        }
                    }
                }
            } else {
                null
            },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            SetupStepCard(
                title = stringResource(R.string.live_step_notif_title),
                description = stringResource(R.string.live_step_notif_desc),
                granted = status.notificationsGranted,
                actionLabel = stringResource(R.string.live_step_enable),
                grantedLabel = stringResource(R.string.live_step_ready),
                testTag = "live_step_notif_button",
                onAction = {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
            )
        }

        SetupStepCard(
            title = stringResource(R.string.live_step_wallpaper_title),
            description = stringResource(R.string.live_step_wallpaper_desc),
            granted = status.liveWallpaperActive,
            actionLabel = stringResource(R.string.live_step_set_wallpaper),
            grantedLabel = stringResource(R.string.live_step_ready),
            testTag = "live_step_wallpaper_button",
            onAction = {
                onBeforeWallpaperChooser(selectedTarget)
                LivePermissions.openLiveWallpaperChooser(context)
            },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.live_android14_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.live_battery_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { LivePermissions.openAppBatterySettings(context) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("live_battery_settings_button"),
                ) {
                    Text(stringResource(R.string.live_battery_open_settings))
                }
            }
        }

        if (!status.overlayGranted && status.liveWallpaperActive) {
            Text(
                text = stringResource(R.string.live_notif_only_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Button(
            onClick = { onStartSession(selectedTarget) },
            enabled = status.canStartLiveSession,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("live_start_confirm_button"),
        ) {
            Text(stringResource(R.string.live_start_button))
        }
    }
}

@Composable
private fun SetupStepCard(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    grantedLabel: String,
    testTag: String,
    onAction: () -> Unit,
    extraContent: (@Composable () -> Unit)? = null,
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (granted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (granted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = if (granted) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (granted) {
                Text(
                    text = grantedLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(testTag),
                ) {
                    Text(actionLabel)
                }
            }
            extraContent?.invoke()
        }
    }
}
