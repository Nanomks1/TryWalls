package az.pdr.wallaudition.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun WallAuditionApp(
    deepLinkNonce: Int = 0,
    openSettingsRequest: Boolean = false,
    openTagsRequest: Boolean = false,
    onDeepLinkConsumed: () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        LibraryScreen(
            deepLinkNonce = deepLinkNonce,
            openSettingsRequest = openSettingsRequest,
            openTagsRequest = openTagsRequest,
            onDeepLinkConsumed = onDeepLinkConsumed,
        )
    }
}
