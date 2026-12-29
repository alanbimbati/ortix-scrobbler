package com.arn.scrobble.ortix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import pano_scrobbler.composeapp.generated.resources.ortix_centro_folder
import com.arn.scrobble.icons.Check
import com.arn.scrobble.icons.Close
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.icons.Refresh
import com.arn.scrobble.icons.ResetSettings
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.ui.PanoOutlinedTextField
import com.arn.scrobble.ui.PanoSnackbarVisuals
import com.arn.scrobble.utils.LocaleUtils.format
import com.arn.scrobble.utils.PanoTimeFormatter
import com.arn.scrobble.utils.Stuff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.Res
import pano_scrobbler.composeapp.generated.resources.ortix_bad_lines
import pano_scrobbler.composeapp.generated.resources.ortix_device_name
import pano_scrobbler.composeapp.generated.resources.ortix_devices
import pano_scrobbler.composeapp.generated.resources.ortix_folder
import pano_scrobbler.composeapp.generated.resources.ortix_folder_desc
import pano_scrobbler.composeapp.generated.resources.ortix_folder_problem
import pano_scrobbler.composeapp.generated.resources.ortix_folder_problem_desc
import pano_scrobbler.composeapp.generated.resources.ortix_last_listen
import pano_scrobbler.composeapp.generated.resources.ortix_last_sync
import pano_scrobbler.composeapp.generated.resources.ortix_no_folder
import pano_scrobbler.composeapp.generated.resources.ortix_pending
import pano_scrobbler.composeapp.generated.resources.ortix_rebuild
import pano_scrobbler.composeapp.generated.resources.ortix_save_name
import pano_scrobbler.composeapp.generated.resources.ortix_stop_folder
import pano_scrobbler.composeapp.generated.resources.ortix_sync_now
import pano_scrobbler.composeapp.generated.resources.ortix_this_device
import pano_scrobbler.composeapp.generated.resources.scrobbles
import pano_scrobbler.composeapp.generated.resources.time_just_now

class OrtixFolderVM : ViewModel() {
    private val store = Ortix.store

    private val _status = MutableStateFlow<OrtixStatus?>(null)
    val status = _status.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    init {
        run { store.sync(force = true) }
    }

    private val _centro = MutableStateFlow<CentroState?>(null)
    val centro = _centro.asStateFlow()

    /** Whether the listens are written in the folder Ortix speaks of. */
    private val _inOrtixFolder = MutableStateFlow(false)
    val inOrtixFolder = _inOrtixFolder.asStateFlow()

    suspend fun checkCentro() = withContext(Dispatchers.IO) {
        val state = ortixCentroState()
        val folder = store.status().folder
        val path = folder?.let { runCatching { openSyncFolder(it).path() }.getOrNull() }
        _inOrtixFolder.value =
            state?.covers(folder, path?.let(::canonicalPath), pathsIgnoreCase) == true
        _centro.value = state
    }

    fun useOrtixFolder() = run {
        ortixCentroFolder()?.let { store.setFolder(it) }
        checkCentro()
    }

    fun setFolder(uri: String?) = run {
        store.setFolder(uri)
        checkCentro()
    }
    fun sync() = run { store.sync(force = true) }
    fun rebuild() = run { store.rebuild() }
    fun rename(name: String) = run { store.setDeviceName(name) }

    private fun run(block: suspend () -> Unit) {
        // leaving the screen must not leave the work half done
        Stuff.appScope.launch(Dispatchers.IO) {
            _busy.value = true
            try {
                block()
            } catch (e: Exception) {
                showError(e.message ?: e.toString())
            } finally {
                _status.value = store.status()
                _busy.value = false
            }
        }
    }

    fun showError(message: String) {
        viewModelScope.launch {
            Stuff.globalSnackbarFlow.emit(PanoSnackbarVisuals(message, isError = true))
        }
    }
}

@Composable
fun OrtixFolderScreen(
    modifier: Modifier = Modifier,
    viewModel: OrtixFolderVM = viewModel { OrtixFolderVM() },
) {
    val statusOrNull by viewModel.status.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()

    val centro by viewModel.centro.collectAsStateWithLifecycle()
    val inOrtixFolder by viewModel.inOrtixFolder.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // also when coming back from Ortix
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.checkCentro()
                delay(5.seconds)
            }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        Text(stringResource(Res.string.ortix_folder_desc))

        val status = statusOrNull ?: return@Column

        Title(stringResource(Res.string.ortix_folder))
        Text(
            if (status.folder?.startsWith(CentroState.FOLDER_PREFIX) == true)
                stringResource(Res.string.ortix_centro_folder)
            else
                status.folderName ?: stringResource(Res.string.ortix_no_folder)
        )

        if (status.error != null && status.folder != null) {
            Text(
                stringResource(Res.string.ortix_folder_problem) + "\n" +
                        stringResource(Res.string.ortix_folder_problem_desc) + "\n" + status.error,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (status.folder != null) {
            status.lastSync?.let {
                Text(stringResource(Res.string.ortix_last_sync, relative(it)))
            }
            if (status.pending > 0)
                Text(stringResource(Res.string.ortix_pending, status.pending.format()))
            if (status.badLines > 0)
                Text(stringResource(Res.string.ortix_bad_lines, status.badLines.format()))
        }

        FolderPicker(
            hasFolder = status.folder != null,
            onPicked = viewModel::setFolder,
            onError = viewModel::showError,
        )

        val ortix = centro
        if (ortix != null)
            OrtixCentroSection(
                state = ortix,
                here = inOrtixFolder,
                onUseFolder = viewModel::useOrtixFolder,
                onCantAsk = viewModel::showError,
            )

        if (status.folder != null && status.error == null) {
            // with Ortix speaking of this folder, the key of one's own is an extra
            if (ortix != null && inOrtixFolder)
                Advanced(openAtStart = hasSavedKey()) { SyncthingSection(changed = status) }
            else
                SyncthingSection(changed = status, guide = ortix == null)
        }

        if (status.folder != null) {
            ButtonWithIcon(
                onClick = viewModel::sync,
                enabled = !busy,
                icon = Icons.Refresh,
                text = stringResource(Res.string.ortix_sync_now)
            )
            ButtonWithIcon(
                onClick = viewModel::rebuild,
                enabled = !busy,
                icon = Icons.ResetSettings,
                text = stringResource(Res.string.ortix_rebuild)
            )
            ButtonWithIcon(
                onClick = { viewModel.setFolder(null) },
                enabled = !busy,
                icon = Icons.Close,
                text = stringResource(Res.string.ortix_stop_folder)
            )
        }

        Title(stringResource(Res.string.ortix_devices))
        status.devices.forEach { device ->
            val isThis = device.dev == status.deviceId
            Column {
                Text(
                    (device.name ?: device.dev) +
                            if (isThis) " (" + stringResource(Res.string.ortix_this_device) + ")" else "",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(Res.string.scrobbles) + ": " + device.listens.format() +
                            if (device.lastListen > 0)
                                " • " + stringResource(
                                    Res.string.ortix_last_listen,
                                    relative(device.lastListen)
                                )
                            else "",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        val name = rememberTextFieldState(status.deviceName)
        LaunchedEffect(status.deviceName) {
            name.setTextAndPlaceCursorAtEnd(status.deviceName)
        }
        PanoOutlinedTextField(
            state = name,
            label = { Text(stringResource(Res.string.ortix_device_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        ButtonWithIcon(
            onClick = { viewModel.rename(name.text.toString()) },
            enabled = !busy && name.text.isNotBlank() && name.text.toString() != status.deviceName,
            icon = Icons.Check,
            text = stringResource(Res.string.ortix_save_name)
        )
    }
}

@Composable
private fun relative(millis: Long) =
    PanoTimeFormatter.relative(millis, stringResource(Res.string.time_just_now))

@Composable
private fun Title(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.primary
)

@Composable
private fun hasSavedKey(): Boolean {
    val saved by produceState(false) {
        value = withContext(Dispatchers.IO) { Ortix.syncthingAccess.load() != null }
    }
    return saved
}
