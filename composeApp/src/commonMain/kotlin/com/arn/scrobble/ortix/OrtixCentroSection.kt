package com.arn.scrobble.ortix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.arn.scrobble.icons.CheckCircleFilled
import com.arn.scrobble.icons.Error
import com.arn.scrobble.icons.Folder
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.icons.SwapVert
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.ui.getActivityOrNull
import com.arn.scrobble.utils.LocaleUtils.format
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.Res
import pano_scrobbler.composeapp.generated.resources.cancel
import pano_scrobbler.composeapp.generated.resources.ortix_centro_cant
import pano_scrobbler.composeapp.generated.resources.ortix_centro_choose
import pano_scrobbler.composeapp.generated.resources.ortix_centro_connected
import pano_scrobbler.composeapp.generated.resources.ortix_centro_current
import pano_scrobbler.composeapp.generated.resources.ortix_centro_ignored
import pano_scrobbler.composeapp.generated.resources.ortix_centro_offline
import pano_scrobbler.composeapp.generated.resources.ortix_centro_other_folder
import pano_scrobbler.composeapp.generated.resources.ortix_centro_share
import pano_scrobbler.composeapp.generated.resources.ortix_centro_title
import pano_scrobbler.composeapp.generated.resources.ortix_centro_use
import pano_scrobbler.composeapp.generated.resources.ortix_centro_use_desc
import pano_scrobbler.composeapp.generated.resources.ortix_st_conflicts

/**
 * The folder never changes by itself: it could be the one shared with Ortix Music.
 *
 * @param here whether the listens are written in the folder of Ortix
 */
@Composable
fun OrtixCentroSection(
    state: CentroState,
    here: Boolean,
    onUseFolder: () -> Unit,
    onCantAsk: (String) -> Unit,
) {
    val activity = getActivityOrNull()
    val cant = stringResource(Res.string.ortix_centro_cant)
    var confirm by remember { mutableStateOf(false) }

    fun ask(share: Boolean) {
        if (!ortixCentroRequest(activity, share)) onCantAsk(cant)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.ortix_centro_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )

        if (state.assigned && !here) {
            // the state of another folder would be misleading
            Text(stringResource(Res.string.ortix_centro_other_folder, state.path.orEmpty()))
            if (state.uri != null)
                ButtonWithIcon(
                    onClick = { confirm = true },
                    icon = Icons.Folder,
                    text = stringResource(Res.string.ortix_centro_use)
                )
        } else {
            // the words and the icon say the state: never the colour alone
            val error = state.code == "errore" || state.code == "ignorata"
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when {
                        state.upToDate -> Icons.CheckCircleFilled
                        error -> Icons.Error
                        state.code == "in_corso" -> Icons.SwapVert
                        else -> Icons.Folder
                    },
                    contentDescription = null,
                    tint = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                Text(state.explanation, style = MaterialTheme.typography.titleMedium)
            }

            state.devices.forEach {
                Text(
                    it.name + ": " + stringResource(
                        when {
                            it.upToDate -> Res.string.ortix_centro_current
                            it.connected -> Res.string.ortix_centro_connected
                            else -> Res.string.ortix_centro_offline
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (state.conflicts > 0)
                Text(stringResource(Res.string.ortix_st_conflicts, state.conflicts.format()))
            if (state.ignored > 0)
                Text(stringResource(Res.string.ortix_centro_ignored, state.ignored.format()))

            ButtonWithIcon(
                onClick = { ask(share = state.assigned) },
                icon = if (state.assigned) Icons.SwapVert else Icons.Folder,
                text = stringResource(
                    if (state.assigned) Res.string.ortix_centro_share
                    else Res.string.ortix_centro_choose
                )
            )
        }
    }

    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(Res.string.ortix_centro_use)) },
            text = { Text(stringResource(Res.string.ortix_centro_use_desc)) },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        confirm = false
                        onUseFolder()
                    }
                ) { Text(stringResource(Res.string.ortix_centro_use)) }
            },
            dismissButton = {
                TextButton(shapes = ButtonDefaults.shapes(), onClick = { confirm = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            }
        )
}
