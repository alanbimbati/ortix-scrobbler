package com.arn.scrobble.ortix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arn.scrobble.icons.CheckCircleFilled
import com.arn.scrobble.icons.Close
import com.arn.scrobble.icons.KeyboardArrowDown
import com.arn.scrobble.icons.KeyboardArrowUp
import pano_scrobbler.composeapp.generated.resources.ortix_advanced
import com.arn.scrobble.icons.ContentCopy
import com.arn.scrobble.icons.Description
import com.arn.scrobble.icons.Error
import com.arn.scrobble.icons.Folder
import com.arn.scrobble.icons.Icons
import com.arn.scrobble.icons.Info
import com.arn.scrobble.icons.Lock
import com.arn.scrobble.icons.OpenInBrowser
import com.arn.scrobble.icons.Refresh
import com.arn.scrobble.icons.SwapVert
import com.arn.scrobble.ui.ButtonWithIcon
import com.arn.scrobble.ui.FilePicker
import com.arn.scrobble.ui.FilePickerMode
import com.arn.scrobble.ui.FileType
import com.arn.scrobble.ui.PanoOutlinedTextField
import com.arn.scrobble.ui.PanoSnackbarVisuals
import com.arn.scrobble.utils.LocaleUtils.format
import com.arn.scrobble.utils.PlatformFile
import com.arn.scrobble.utils.PlatformStuff
import com.arn.scrobble.utils.Stuff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import pano_scrobbler.composeapp.generated.resources.*
import java.io.File
import kotlin.time.Duration.Companion.seconds

class SyncthingVM : ViewModel() {
    private val access = Ortix.syncthingAccess
    private val checking = Mutex()

    private val _report = MutableStateFlow<SyncthingReport?>(null)
    val report = _report.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    suspend fun check() = checking.withLock {
        withContext(Dispatchers.IO) {
            try {
                val status = Ortix.store.status()
                _report.value = status.folder?.let {
                    checkSyncthing(openSyncFolder(it), access.load(), status.deviceId, status.pending)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the folder is gone or not readable: the screen already says so
                _report.value = null
            }
        }
    }

    fun recheck() = run { }

    fun paste(address: String) = run {
        val key = readClipboard()?.trim().orEmpty()
        if (!SyncthingConfig.isKey(key))
            return@run show(Res.string.ortix_st_not_a_key)
        clearClipboard()
        link(address, key, null)
    }

    fun readFrom(file: PlatformFile) = run {
        var config: SyncthingConfig? = null
        file.read { config = SyncthingConfig.read(it) }
        link(config, null)
    }

    fun readFrom(file: File) = run {
        link(file.inputStream().use(SyncthingConfig::read), file)
    }

    private suspend fun link(config: SyncthingConfig?, file: File?) =
        if (config == null)
            show(Res.string.ortix_st_no_key_in_file)
        else
            link(config.address, config.key, file)

    private suspend fun link(address: String, key: String, file: File?) =
        access.save(SyncthingClient.link(address, key), file)

    fun forget() = run { access.forget() }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            _busy.value = true
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncthingException) {
                show(
                    when (e.problem) {
                        SyncthingProblem.UNREACHABLE -> Res.string.ortix_st_unreachable
                        SyncthingProblem.WRONG_KEY -> Res.string.ortix_st_wrong_key
                        SyncthingProblem.CERTIFICATE_CHANGED -> Res.string.ortix_st_certificate
                        SyncthingProblem.STRANGE_ANSWER -> Res.string.ortix_st_strange
                        SyncthingProblem.NOT_LOCAL -> Res.string.ortix_st_not_local
                    }
                )
            } catch (_: Exception) {
                // no details: they could have the key in them
                show(Res.string.ortix_st_failed)
            } finally {
                _busy.value = false
            }
            check()
        }
    }

    private suspend fun show(message: StringResource) =
        Stuff.globalSnackbarFlow.emit(PanoSnackbarVisuals(getString(message), isError = true))
}

/**
 * @param changed anything that, when it changes, makes the last check old
 * @param guide false with the Ortix app, which has Syncthing inside: no other app to install
 */
@Composable
fun SyncthingSection(
    changed: Any?,
    modifier: Modifier = Modifier,
    guide: Boolean = true,
    viewModel: SyncthingVM = viewModel { SyncthingVM() },
) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // also when coming back from Syncthing
    val hasAccess = report?.hasAccess == true
    LaunchedEffect(changed, lifecycle, hasAccess) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                viewModel.check()
                delay(5.seconds)
            } while (hasAccess)
        }
    }

    val r = report ?: return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
        Text(
            "Syncthing",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )

        LinkHeader(r.link)

        r.link.details.forEach { Text(it.text(), style = MaterialTheme.typography.bodyMedium) }

        if (r.link.state == LinkState.LINKED && !r.hasAccess)
            Text(
                stringResource(Res.string.ortix_st_only_marker),
                style = MaterialTheme.typography.bodyMedium
            )
        if (r.traces.incoming > 0)
            Text(
                stringResource(Res.string.ortix_st_incoming, r.traces.incoming.format()),
                style = MaterialTheme.typography.bodyMedium
            )
        if (r.traces.conflicts > 0)
            Text(
                stringResource(Res.string.ortix_st_conflicts, r.traces.conflicts.format()),
                style = MaterialTheme.typography.bodyMedium
            )

        if (r.link.state == LinkState.NOT_LINKED && guide)
            FolderGuide(r)
        if (r.link.state == LinkState.UNREACHABLE)
            ButtonWithIcon(
                onClick = { openSyncthing(null) },
                icon = Icons.OpenInBrowser,
                text = stringResource(Res.string.ortix_st_open)
            )

        ButtonWithIcon(
            onClick = viewModel::recheck,
            enabled = !busy,
            icon = Icons.Refresh,
            text = stringResource(Res.string.ortix_st_recheck)
        )

        // ORTIX-103: everything about a key of one's own is under "advanced"
        val wrongKey = r.link.details.any { it.reason in needsNewKey }
        Advanced(openAtStart = wrongKey) {
            if (r.hasAccess)
                ButtonWithIcon(
                    onClick = viewModel::forget,
                    enabled = !busy,
                    icon = Icons.Close,
                    text = stringResource(Res.string.ortix_st_forget)
                )

            if (!r.hasAccess || wrongKey)
                KeyGuide(viewModel, busy)
        }
    }
}

/** A part that opens on request. */
@Composable
fun Advanced(openAtStart: Boolean = false, content: @Composable () -> Unit) {
    var choice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val open = choice ?: openAtStart
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ButtonWithIcon(
            onClick = { choice = !open },
            icon = if (open) Icons.KeyboardArrowUp else Icons.KeyboardArrowDown,
            text = stringResource(Res.string.ortix_advanced)
        )
        if (open) content()
    }
}

private val needsNewKey = setOf(LinkReason.WRONG_KEY, LinkReason.CERTIFICATE_CHANGED)

@Composable
private fun LinkHeader(link: SyncthingLink) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val color: Color
    val icon: ImageVector
    when (link.state) {
        LinkState.UP_TO_DATE -> {
            color = if (dark) Color(0xFF81C784) else Color(0xFF2E7D32)
            icon = Icons.CheckCircleFilled
        }

        LinkState.UNREACHABLE -> {
            color = MaterialTheme.colorScheme.error
            icon = Icons.Error
        }

        LinkState.SYNCING -> {
            color = MaterialTheme.colorScheme.onSurface
            icon = Icons.SwapVert
        }

        LinkState.LINKED -> {
            color = MaterialTheme.colorScheme.onSurface
            icon = Icons.Folder
        }

        LinkState.NOT_LINKED -> {
            color = MaterialTheme.colorScheme.onSurface
            icon = Icons.Info
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = color)
        Text(
            when (link.state) {
                LinkState.NOT_LINKED -> stringResource(Res.string.ortix_st_not_linked)
                LinkState.LINKED -> stringResource(Res.string.ortix_st_linked)
                LinkState.SYNCING -> stringResource(Res.string.ortix_st_syncing)
                LinkState.UP_TO_DATE ->
                    stringResource(Res.string.ortix_st_up_to_date, link.devices.joinToString())

                LinkState.UNREACHABLE -> stringResource(Res.string.ortix_st_unreachable)
            },
            style = MaterialTheme.typography.titleMedium,
            color = color
        )
    }
}

@Composable
private fun LinkDetail.text(): String = when (reason) {
    LinkReason.MARKER_HERE -> stringResource(Res.string.ortix_st_marker_here)
    LinkReason.MARKER_ABOVE -> stringResource(Res.string.ortix_st_marker_above, name)
    LinkReason.NO_MARKER -> stringResource(Res.string.ortix_st_no_marker)
    LinkReason.CANT_LOOK_ABOVE -> stringResource(Res.string.ortix_st_cant_look_above)
    LinkReason.MARKER_LEFT_BEHIND -> stringResource(Res.string.ortix_st_marker_left)
    LinkReason.NOT_IN_SYNCTHING -> stringResource(Res.string.ortix_st_not_in)
    LinkReason.WRONG_KEY -> stringResource(Res.string.ortix_st_wrong_key)
    LinkReason.CERTIFICATE_CHANGED -> stringResource(Res.string.ortix_st_certificate)
    LinkReason.STRANGE_ANSWER -> stringResource(Res.string.ortix_st_strange)
    LinkReason.PAUSED -> stringResource(Res.string.ortix_st_paused)
    LinkReason.FOLDER_ERROR -> stringResource(Res.string.ortix_st_folder_error, name)
    LinkReason.RECEIVE_ONLY -> stringResource(Res.string.ortix_st_receive_only)
    LinkReason.NOT_SHARED -> stringResource(Res.string.ortix_st_not_shared)
    LinkReason.LAST_LISTENS_NOT_SEEN -> stringResource(Res.string.ortix_st_not_seen)
    LinkReason.NO_LISTENS_YET -> stringResource(Res.string.ortix_st_no_listens)
    LinkReason.TO_RECEIVE -> stringResource(Res.string.ortix_st_to_receive, count.format())
    LinkReason.DEVICE_UP_TO_DATE -> stringResource(Res.string.ortix_st_dev_ok, name)
    LinkReason.DEVICE_MISSING -> stringResource(Res.string.ortix_st_dev_missing, name, count.format())
    LinkReason.DEVICE_OFFLINE -> stringResource(Res.string.ortix_st_dev_offline, name)
    LinkReason.DEVICE_OFFLINE_MISSING ->
        stringResource(Res.string.ortix_st_dev_offline_missing, name, count.format())

    LinkReason.DEVICE_NOT_ACCEPTED -> stringResource(Res.string.ortix_st_dev_not_accepted, name)
    LinkReason.DEVICE_CONNECTED -> stringResource(Res.string.ortix_st_dev_connected, name)
    LinkReason.IGNORED_FILES_CAVEAT -> stringResource(Res.string.ortix_st_ignored_caveat)
    LinkReason.DEVICE_UNCONFIRMED -> stringResource(Res.string.ortix_st_dev_unconfirmed, name)
}

/** How to add the folder to Syncthing. */
@Composable
private fun FolderGuide(report: SyncthingReport) {
    val installed = isSyncthingInstalled()
    Text(
        stringResource(
            when {
                PlatformStuff.isDesktop -> Res.string.ortix_st_steps_desktop
                installed -> Res.string.ortix_st_steps
                else -> Res.string.ortix_st_steps_install
            }
        )
    )
    ButtonWithIcon(
        onClick = { openSyncthing(null) },
        icon = Icons.OpenInBrowser,
        text = stringResource(if (installed) Res.string.ortix_st_open else Res.string.ortix_st_get)
    )
    report.path?.let { path ->
        ButtonWithIcon(
            onClick = { PlatformStuff.copyToClipboard(path) },
            icon = Icons.ContentCopy,
            text = stringResource(Res.string.ortix_st_copy_path)
        )
        Text(path, style = MaterialTheme.typography.bodySmall)
    }
}

/** The optional confirmation. */
@Composable
private fun KeyGuide(viewModel: SyncthingVM, busy: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        ButtonWithIcon(
            onClick = { open = true },
            icon = Icons.Lock,
            text = stringResource(Res.string.ortix_st_confirm)
        )
        return
    }

    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<PlatformFile?>(null) }
    var own by remember { mutableStateOf<File?>(null) }
    val address = rememberTextFieldState(SyncthingClient.DEFAULT_ADDRESS)

    Text(
        stringResource(Res.string.ortix_st_confirm),
        style = MaterialTheme.typography.titleMedium
    )
    Text(
        stringResource(
            if (PlatformStuff.isDesktop) Res.string.ortix_st_key_desc_desktop
            else Res.string.ortix_st_key_desc
        )
    )

    val ownFile = remember { syncthingConfigFiles().firstOrNull() }
    if (ownFile != null)
        ButtonWithIcon(
            onClick = { own = ownFile },
            enabled = !busy,
            icon = Icons.Description,
            text = stringResource(Res.string.ortix_st_read_own)
        )

    if (isSyncthingInstalled())
        ButtonWithIcon(
            onClick = { openSyncthing(null) },
            icon = Icons.OpenInBrowser,
            text = stringResource(Res.string.ortix_st_open)
        )
    ButtonWithIcon(
        onClick = { viewModel.paste(address.text.toString()) },
        enabled = !busy,
        icon = Icons.ContentCopy,
        text = stringResource(Res.string.ortix_st_paste)
    )
    ButtonWithIcon(
        onClick = { picking = true },
        enabled = !busy,
        icon = Icons.Description,
        text = stringResource(Res.string.ortix_st_from_file)
    )
    PanoOutlinedTextField(
        state = address,
        label = { Text(stringResource(Res.string.ortix_st_address)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    FilePicker(
        show = picking,
        mode = FilePickerMode.Open(),
        type = FileType.SYNCTHING_CONFIG,
        onDismiss = { picking = false },
        onFilePicked = { picked = it }
    )

    if (picked != null || own != null)
        AlertDialog(
            onDismissRequest = { picked = null; own = null },
            title = { Text(stringResource(Res.string.ortix_st_read_title)) },
            text = {
                Text(
                    stringResource(Res.string.ortix_st_read_desc) +
                            (own?.let {
                                "\n\n" + stringResource(Res.string.ortix_st_read_again, it.path)
                            }.orEmpty())
                )
            },
            confirmButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        picked?.let(viewModel::readFrom)
                        own?.let(viewModel::readFrom)
                        picked = null
                        own = null
                    }
                ) { Text(stringResource(Res.string.ortix_st_read_yes)) }
            },
            dismissButton = {
                TextButton(
                    shapes = ButtonDefaults.shapes(),
                    onClick = { picked = null; own = null }
                ) { Text(stringResource(Res.string.cancel)) }
            }
        )
}
