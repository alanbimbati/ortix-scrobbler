package com.arn.scrobble.ortix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.arn.scrobble.icons.Check
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.icons.OpenInBrowser
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.ui.PanoOutlinedSecureTextField
import com.arn.scrobble.ui.PanoOutlinedTextField
import com.arn.scrobble.utils.PlatformStuff
import com.arn.scrobble.utils.Stuff
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.Res
import pano_scrobbler.composeapp.generated.resources.ortix_get_key
import pano_scrobbler.composeapp.generated.resources.ortix_lastfm_key_desc
import pano_scrobbler.composeapp.generated.resources.ortix_save
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd

/** Last.fm wants a key per app. The original app's is not ours to use, so the user brings one. */
@Composable
fun LastfmApiKeyScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val key = rememberTextFieldState()
    val secret = rememberTextFieldState()

    LaunchedEffect(Unit) {
        val prefs = PlatformStuff.mainPrefs.data.first()
        key.setTextAndPlaceCursorAtEnd(prefs.lastfmApiKey)
        secret.setTextAndPlaceCursorAtEnd(prefs.lastfmApiSecret)
    }

    val k = key.text.toString().trim()
    val s = secret.text.toString().trim()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        Text(stringResource(Res.string.ortix_lastfm_key_desc))

        ButtonWithIcon(
            onClick = { PlatformStuff.openInBrowser("https://www.last.fm/api/account/create") },
            icon = Icons.OpenInBrowser,
            text = stringResource(Res.string.ortix_get_key)
        )

        PanoOutlinedTextField(
            state = key,
            label = { Text("API key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        PanoOutlinedSecureTextField(
            state = secret,
            label = { Text("Shared secret") },
            modifier = Modifier.fillMaxWidth()
        )

        ButtonWithIcon(
            onClick = {
                Stuff.appScope.launch {
                    PlatformStuff.mainPrefs.updateData {
                        it.copy(lastfmApiKey = k, lastfmApiSecret = s)
                    }
                }
                onBack()
            },
            enabled = k.isLastfmKey() && s.isLastfmKey() || k.isEmpty() && s.isEmpty(),
            icon = Icons.Check,
            text = stringResource(Res.string.ortix_save)
        )
    }
}

private fun String.isLastfmKey() = length == 32 && all { it in "0123456789abcdefABCDEF" }
