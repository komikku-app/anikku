package eu.kanade.presentation.track

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.GridCells
import androidx.compose.foundation.lazy.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import coil3.async.ImageRequest
import coil3.compose.rememberImagePainter
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.track.interactor.GetTrackerLibrary.TrackerLibraryEntry
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

object TrackerLibraryScreen : Screen() {

    private fun readResolve(): Any = TrackerLibraryScreen

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val screenModel = rememberScreenModel {
            TrackerLibraryScreenModel(
                getTrackerLibrary = Injekt.get(),
                trackerManager = Injekt.get(),
            )
        }
        val state by screenModel.state.collectAsState()

        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.isLoading) {
                CenteredLoading()
            } else if (state.error != null) {
                ErrorState(
                    message = state.error!!,
                    onRetry = { screenModel.refresh() },
                )
            } else if (state.entries.isEmpty()) {
                EmptyTrackerLibrary(
                    loggedInCount = screenModel.loggedInTrackerCount(),
                )
            } else {
                TrackerLibraryGrid(
                    entries = state.entries,
                    onAnimeClick = { entry ->
                        navigator.pop()
                        context.toast("Tapped: ${entry.title}")
                    },
                )
            }
        }
    }
}

@Composable
private fun CenteredLoading() {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.CircularProgressIndicator()
    }
}

@Composable
private fun ErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = androidx.compose.ui.text.TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        androidx.compose.material3.Button(
            onClick = onRetry,
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        ) {
            Text(text = stringResource(MR.strings.action_retry))
        }
    }
}

@Composable
private fun EmptyTrackerLibrary(
    loggedInCount: Int,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.material.icons.filled.Icon(
            imageVector = androidx.compose.material.icons.filled.Icons.Default.List,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (loggedInCount == 0) {
                stringResource(AMR.strings.tracker_library_no_trackers)
            } else {
                stringResource(AMR.strings.tracker_library_empty)
            },
            style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(AMR.strings.tracker_library_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.TextAlign.Center,
        )
    }
}

@Composable
private fun TrackerLibraryGrid(
    entries: List<TrackerLibraryEntry>,
    onAnimeClick: ((TrackerLibraryEntry) -> Unit)?,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        padding = androidx.compose.foundation.layout.PaddingValues(8.dp),
    ) {
        items(
            items = entries,
            key = { it.remoteId },
        ) { entry ->
            TrackerLibraryItem(
                entry = entry,
                onClick = { onAnimeClick?.invoke(entry) },
            )
        }
    }
}

@Composable
private fun TrackerLibraryItem(
    entry: TrackerLibraryEntry,
    onClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val trackerManager = Injekt.get<TrackerManager>()
    val statusRes = trackerManager.get(entry.trackerId)?.getStatus(entry.status)
    val statusText = statusRes?.let { context.stringResource(it) }
    val progressText = if (entry.totalEpisodes > 0) {
        "${entry.progress.toInt()} / ${entry.totalEpisodes}"
    } else {
        "${entry.progress.toInt()}"
    }

    Card(
        modifier = Modifier
            .width(100.dp)
            .height(180.dp)
            .clickable {
                onClick?.invoke()
            },
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Cover image
            entry.coverUrl?.let { url ->
                val painter = rememberImagePainter(
                    request = ImageRequest.Builder(context)
                        .data(url)
                        .build(),
                )
                Image(
                    painter = painter,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            } ?: run {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clip(RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = androidx.compose.material.icons.filled.Icons.Default.TV,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Title
            Text(
                text = entry.title,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = androidx.compose.ui.text.TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, top = 4.dp),
            )

            // Progress and status
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.totalEpisodes > 0) {
                    val progress = entry.progress / entry.totalEpisodes
                    androidx.compose.material3.LinearProgressIndicator(
                        modifier = Modifier.weight(1f),
                        progress = progress.coerceIn(0f, 1f),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                statusText?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Progress text below
            Text(
                text = progressText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, bottom = 4.dp),
            )
        }
    }
}
