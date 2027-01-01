package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.pdr.wallaudition.sorting.OverlayMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Calm default home/lock overlay (widget area, icon grid, dock / clock,
 * shortcuts) for judging a wallpaper inside the app. Uses available-height
 * budgeting so 4x5, 5x6, and lock overlays never collide with controls.
 */
@Composable
fun DefaultOverlay(
    mode: OverlayMode,
    gridColumns: Int,
    bottomReserveDp: Float = OverlayLayoutMath.BOTTOM_RESERVE_DP,
) {
    when (mode) {
        OverlayMode.NONE -> Unit
        OverlayMode.HOME -> HomeOverlay(gridColumns, bottomReserveDp)
        OverlayMode.LOCK -> LockOverlay(bottomReserveDp)
    }
}

private val OverlayWhite = Color.White
private val OverlayScrim = Color.Black.copy(alpha = 0.28f)
private val IconFill = Color.White.copy(alpha = 0.30f)
private val IconBorder = Color.White.copy(alpha = 0.52f)

@Composable
private fun HomeOverlay(columns: Int, bottomReserveDp: Float) {
    val rows = columns + 1
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp),
    ) {
        val metrics = remember(maxHeight, columns, bottomReserveDp) {
            OverlayLayoutMath.homeMetrics(
                availableHeightDp = maxHeight.value,
                columns = columns,
                bottomReserveDp = bottomReserveDp,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = metrics.topReserveDp.dp,
                    bottom = metrics.bottomReserveDp.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Widget area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.widgetHeightDp.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(OverlayScrim)
                    .border(1.dp, IconBorder, RoundedCornerShape(22.dp)),
            )
            Spacer(Modifier.height(metrics.widgetGapDp.dp))
            Column(verticalArrangement = Arrangement.spacedBy(metrics.rowSpacingDp.dp)) {
                repeat(rows) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        repeat(columns) {
                            FakeIcon(
                                iconSize = metrics.iconSizeDp.dp,
                                labelGap = metrics.labelGapDp.dp,
                                labelHeight = metrics.labelHeightDp.dp,
                                withLabel = true,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(metrics.dockGapDp.dp))
            // Dock
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(OverlayScrim)
                    .padding(vertical = metrics.dockPaddingVerticalDp.dp),
            ) {
                repeat(4) {
                    FakeIcon(
                        iconSize = metrics.dockIconSizeDp.dp,
                        labelGap = 0.dp,
                        labelHeight = 0.dp,
                        withLabel = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun FakeIcon(
    iconSize: Dp,
    labelGap: Dp,
    labelHeight: Dp,
    withLabel: Boolean,
) {
    val corner = (iconSize.value * 0.27f).dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(iconSize)
                .clip(RoundedCornerShape(corner))
                .background(IconFill)
                .border(1.dp, IconBorder, RoundedCornerShape(corner)),
        )
        if (withLabel) {
            Spacer(Modifier.height(labelGap))
            Box(
                modifier = Modifier
                    .size(width = (iconSize.value * 0.72f).dp, height = labelHeight)
                    .clip(RoundedCornerShape(3.dp))
                    .background(OverlayWhite.copy(alpha = 0.75f)),
            )
        }
    }
}

@Composable
private fun LockOverlay(bottomReserveDp: Float) {
    val now = remember { Date() }
    val time = remember {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
    }
    val date = remember {
        SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp),
    ) {
        val topSpace = (maxHeight * 0.14f).coerceIn(72.dp, 120.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomReserveDp.coerceAtLeast(OverlayLayoutMath.BOTTOM_RESERVE_DP).dp),
        ) {
            Spacer(Modifier.height(topSpace))
            Text(
                text = date,
                color = OverlayWhite,
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = time,
                color = OverlayWhite,
                fontSize = 72.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 12.dp),
            ) {
                repeat(2) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(OverlayScrim)
                            .border(1.dp, IconBorder, CircleShape),
                    )
                }
            }
        }
    }
}
