package com.arn.scrobble.ortix

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arn.scrobble.icons.Folder
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.ui.PanoOutlinedTextField
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.Res
import pano_scrobbler.composeapp.generated.resources.ortix_change_folder
import pano_scrobbler.composeapp.generated.resources.ortix_choose_folder
import pano_scrobbler.composeapp.generated.resources.ortix_folder_path
import pano_scrobbler.composeapp.generated.resources.ortix_not_a_folder
import java.io.File

@Composable
actual fun FolderPicker(
    hasFolder: Boolean,
    onPicked: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier,
) {
    val path = rememberTextFieldState()
    val notAFolder = stringResource(Res.string.ortix_not_a_folder)

    Column(modifier = modifier) {
        PanoOutlinedTextField(
            state = path,
            label = { Text(stringResource(Res.string.ortix_folder_path)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        ButtonWithIcon(
            onClick = {
                val typed = path.text.toString().trim()
                val folder = if (typed == "~" || typed.startsWith("~/"))
                    File(System.getProperty("user.home") + typed.drop(1))
                else
                    File(typed)

                if (folder.isAbsolute && folder.isDirectory && folder.canWrite())
                    onPicked(folder.absolutePath)
                else
                    onError(notAFolder)
            },
            enabled = path.text.isNotBlank(),
            icon = Icons.Folder,
            text = stringResource(
                if (hasFolder) Res.string.ortix_change_folder else Res.string.ortix_choose_folder
            ),
        )
    }
}
