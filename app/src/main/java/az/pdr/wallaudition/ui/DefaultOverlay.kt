package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.pdr.wallaudition.overlay.RealOverlay
import az.pdr.wallaudition.sorting.OverlayMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Phase 2 default overlay: a calm, editable stand-in for a real home/lock
 * screen (widget area, icon grid, dock / clock, shortcuts) so a wallpaper
 * can be judged under icons before committing. The real screenshot overlay
 * arrives in phase 3; both stay equal choices.
 */
@Composable
fun DefaultOverlay(mode: OverlayMode, gridColumns: Int) {
    when (mode) {
        OverlayMode.NONE -> Unit
        OverlayMode.HOME -> HomeOverlay(gridColumns)
        OverlayMode.LOCK -> LockOverlay()
        OverlayMode.REAL_HOME -> RealOverlayImage(home = true)
        OverlayMode.REAL_LOCK -> RealOverlayImage(home = false)
    }
}

private val OverlayWhite = Color.White
private val OverlayScrim = Color.Black.copy(alpha = 0.28f)
private val IconFill = Color.White.copy(alpha = 0.32f)
private val IconBorder = Color.White.copy(alpha = 0.55f)

@Composable
private fun HomeOverlay(columns: Int) {
    val rows = columns + 1
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(56.dp))
        // Widget area
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(OverlayScrim)
                .border(1.dp, IconBorder, RoundedCornerShape(24.dp)),
        )
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            repeat(rows) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    repeat(columns) { FakeIcon() }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        // Dock
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 96.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(OverlayScrim)
                .padding(vertical = 12.dp),
        ) {
            repeat(4) { FakeIcon(withLabel = false) }
        }
    }
}

@Composable
private fun FakeIcon(withLabel: Boolean = true) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(IconFill)
                .border(1.dp, IconBorder, RoundedCornerShape(14.dp)),
        )
        if (withLabel) {
            Spacer(Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .size(width = 36.dp, height = 7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(OverlayWhite.copy(alpha = 0.75f)),
            )
        }
    }
}

@Composable
private fun LockOverlay() {
    val now = remember { Date() }
    val time = remember {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
    }
    val date = remember {
        SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(72.dp))
        Text(
            text = date,
            color = OverlayWhite,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            text = time,
            color = OverlayWhite,
            fontSize = 76.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .padding(bottom = 110.dp),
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

@Composable
private fun RealOverlayImage(home: Boolean) {
    val context = LocalContext.current
    val file = if (home) RealOverlay.homeFile(context) else RealOverlay.lockFile(context)
    if (file.exists()) {
        AsyncImage(
            model = file,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
