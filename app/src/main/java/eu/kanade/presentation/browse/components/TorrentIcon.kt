package eu.kanade.presentation.browse.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.R
import tachiyomi.i18n.ank.AMR
import tachiyomi.presentation.core.i18n.stringResource

// ANK -->
/**
 * Small magnet icon marking a torrent extension or source.
 */
@Composable
fun TorrentIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = ImageVector.vectorResource(R.drawable.ic_magnet_24dp),
        contentDescription = stringResource(AMR.strings.ext_torrent_short),
        modifier = modifier.size(16.dp),
        tint = MaterialTheme.colorScheme.tertiary,
    )
}
// ANK <--
