package com.arn.scrobble.ortix

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arn.scrobble.icons.Folder
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.utils.AndroidStuff
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.Res
import pano_scrobbler.composeapp.generated.resources.ortix_change_folder
import pano_scrobbler.composeapp.generated.resources.ortix_choose_folder
import pano_scrobbler.composeapp.generated.resources.ortix_no_folder_picker

private const val RW =
    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

@Composable
actual fun FolderPicker(
    hasFolder: Boolean,
    onPicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
) {
    val noPicker = stringResource(Res.string.ortix_no_folder_picker)

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                try {
                    val resolver = AndroidStuff.applicationContext.contentResolver
                    resolver.takePersistableUriPermission(uri, RW)
                    // don't keep access to the folder used before
                    resolver.persistedUriPermissions
                        .filter { it.uri != uri && DocumentsContract.isTreeUri(it.uri) }
                        .forEach { resolver.releasePersistableUriPermission(it.uri, RW) }
                    onPicked(uri.toString())
                } catch (e: SecurityException) {
                    onError(e.message ?: e.toString())
                }
            }
        }

    ButtonWithIcon(
        onClick = {
            try {
                launcher.launch(null)
            } catch (_: ActivityNotFoundException) {
                onError(noPicker)
            }
        },
        icon = Icons.Folder,
        text = stringResource(
            if (hasFolder) Res.string.ortix_change_folder else Res.string.ortix_choose_folder
        ),
        modifier = modifier,
    )
}
