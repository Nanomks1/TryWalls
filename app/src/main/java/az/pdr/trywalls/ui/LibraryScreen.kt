package az.pdr.trywalls.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.trywalls.R
import az.pdr.trywalls.library.LibraryRepository
import az.pdr.trywalls.library.Wallpaper
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

private sealed interface LibraryState {
    data object NoFolder : LibraryState
    data object Scanning : LibraryState
    data class Ready(val wallpapers: List<Wallpaper>) : LibraryState
    data object Empty : LibraryState
}

/**
 * Phase 1: pick the wallpaper folder once, browse a fast grid, open any
 * image full-screen and swipe through the library.
 */
@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val repository = remember { LibraryRepository(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<LibraryState>(LibraryState.Scanning) }
    var openIndex by remember { mutableStateOf<Int?>(null) }

    fun scan() {
        val folder = repository.savedFolder()
        if (folder == null) {
            state = LibraryState.NoFolder
            return
        }
        state = LibraryState.Scanning
        scope.launch {
            val wallpapers = runCatching { repository.scan(folder) }
                .getOrDefault(emptyList())
            state = if (wallpapers.isEmpty()) {
                LibraryState.Empty
            } else {
                LibraryState.Ready(wallpapers)
            }
        }
    }

    LaunchedEffect(Unit) { scan() }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            repository.saveFolder(uri)
            scan()
        }
    }

    val current = state
    val opened = openIndex
    if (current is LibraryState.Ready && opened != null) {
        FullScreenPager(
            wallpapers = current.wallpapers,
            startIndex = opened,
            onClose = { openIndex = null },
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp),
        )
        when (current) {
            LibraryState.NoFolder -> CenteredMessage(
                text = stringResource(R.string.library_no_folder),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
            )

            LibraryState.Scanning -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        text = stringResource(R.string.library_scanning),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }

            LibraryState.Empty -> CenteredMessage(
                text = stringResource(R.string.library_empty),
                buttonText = stringResource(R.string.library_pick_folder),
                onButton = { picker.launch(null) },
            )

            is LibraryState.Ready -> {
                Text(
                    text = stringResource(
                        R.string.library_count,
                        current.wallpapers.size,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 110.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    itemsIndexed(
                        items = current.wallpapers,
                        key = { _, wallpaper -> wallpaper.uri.toString() },
                    ) { index, wallpaper ->
                        AsyncImage(
                            model = wallpaper.uri,
                            contentDescription = wallpaper.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(0.6f)
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable { openIndex = index },
                        )
                    }
                }
                TextButton(
                    onClick = { picker.launch(null) },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 8.dp),
                ) {
                    Text(stringResource(R.string.library_change_folder))
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(
    text: String,
    buttonText: String,
    onButton: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
            Button(
                onClick = onButton,
                modifier = Modifier.padding(top = 20.dp),
            ) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun FullScreenPager(
    wallpapers: List<Wallpaper>,
    startIndex: Int,
    onClose: () -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = startIndex,
        pageCount = { wallpapers.size },
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            AsyncImage(
                model = wallpapers[page].uri,
                contentDescription = wallpapers[page].name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        TextButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
                .padding(8.dp),
        ) {
            Text(stringResource(R.string.library_back))
        }
        Text(
            text = stringResource(
                R.string.library_position,
                pagerState.currentPage + 1,
                wallpapers.size,
            ),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 16.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
