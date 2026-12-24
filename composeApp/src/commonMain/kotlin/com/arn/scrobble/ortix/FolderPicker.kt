package com.arn.scrobble.ortix

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Lets the user choose the shared folder. [onPicked] gets what [openSyncFolder] understands. */
@Composable
expect fun FolderPicker(
    hasFolder: Boolean,
    onPicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
)
