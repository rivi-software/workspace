package software.rivi.workspace.features.mail

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.DialogSystemBars
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.kit.models.ComposeData
import software.rivi.workspace.kit.models.ComposeSource

/**
 * The composer, full screen over the app: from, the recipients with their suggestions, the subject, the body over the
 * quoted original, a signature, the files, and Send. [onClose] runs once, with whether a message went or a draft was
 * saved or deleted (the caller reloads); closing with changes asks whether to keep them as a draft.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailComposeDialog(source: ComposeSource, box: String?, onClose: (changed: Boolean) -> Unit) {
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val token = rememberSaveable { UUID.randomUUID().toString() }
    val model: MailComposeModel = viewModel(key = "mail-compose-$token") { MailComposeModel(source, box, createSavedStateHandle()) }
    val scope = rememberCoroutineScope()
    var askingToClose by rememberSaveable { mutableStateOf(false) }

    fun finish(changed: Boolean) {
        model.discard()
        onClose(changed)
    }
    fun close() {
        if (model.isDirty) askingToClose = true else finish(false)
    }
    fun add(uris: List<Uri>) {
        scope.launch { uris.forEach { addPicked(context, model, it) } }
    }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { add(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }
    LaunchedEffect(model) { model.load(client) }
    // What is typed outlives the process, as the token above does.
    LaunchedEffect(model) { snapshotFlow { model.typed() }.collect { model.keep() } }

    Dialog(
        onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        DialogSystemBars()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(model.title) },
                    navigationIcon = { IconButton(onClick = ::close) { Icon(Icons.Rounded.Close, contentDescription = "Cancel") } },
                    actions = {
                        FilledTonalButton(
                            onClick = { scope.launch { if (model.send(client)) finish(true) } },
                            enabled = model.hasRecipient && !model.isSending && model.data.value != null,
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            if (model.isSending) {
                                WorkspaceLoader(size = 18.dp)
                            } else {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("Send", modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            LoadStateView(model.data, Modifier.padding(padding).consumeWindowInsets(padding), retry = { model.load(client) }) { data ->
                Form(
                    model,
                    data,
                    addPhoto = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    addFile = { files.launch(arrayOf("*/*")) },
                )
            }
        }

        if (askingToClose) {
            AlertDialog(
                onDismissRequest = { askingToClose = false },
                title = { Text("Keep this message?") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            askingToClose = false
                            scope.launch { if (model.saveDraft(client)) finish(true) }
                        },
                        enabled = !model.isSaving,
                    ) { Text("Save draft") }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = {
                                askingToClose = false
                                scope.launch { if (model.deleteDraft(client)) finish(model.draftId != null) }
                            },
                        ) { Text(if (model.draftId == null) "Discard" else "Delete draft", color = Theme.colors.red) }
                        TextButton(onClick = { askingToClose = false }) { Text("Keep editing") }
                    }
                },
            )
        }
    }
}

/** Reads a picked file, after checking from its size that it fits beside the others. */
private suspend fun addPicked(context: Context, model: MailComposeModel, uri: Uri) {
    try {
        val (name, size) = MailComposeFiles.describe(context, uri)
        if (size != null && !model.fits(name, size)) return
        val room = MailComposeModel.MAX_ATTACHMENT_BYTES - model.attachmentBytes
        try {
            model.add(MailComposeFiles.read(context, uri, name, room))
        } catch (_: IOException) {
            // Past the room left, or not readable: say which.
            if (model.fits(name, room + 1)) model.error = "$name could not be read."
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        model.error = "The file could not be read."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Form(model: MailComposeModel, data: ComposeData, addPhoto: () -> Unit, addFile: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        model.error?.let { ErrorBanner(it) }
        if (data.froms.size > 1) {
            MailPicker("From", model.from, data.froms.map { it.typed to it.typed }) { model.from = it }
        }
        MailRecipientField("To", model.to, model.box)
        if (model.showCcBcc) {
            MailRecipientField("Cc", model.cc, model.box)
            MailRecipientField("Bcc", model.bcc, model.box)
        } else {
            TextButton(onClick = { model.showCcBcc = true }) { Text("Add Cc or Bcc") }
        }
        OutlinedTextField(
            state = model.subject,
            label = { Text("Subject") },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            state = model.text,
            label = { Text("Message") },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 10),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        if (data.signatures.isNotEmpty()) {
            val options = listOf<Pair<String?, String>>(null to "None") + data.signatures.map { it.id to it.name }
            MailPicker("Signature", model.signatureId, options) { model.signatureId = it }
        }
        Text("Attachments", style = MaterialTheme.typography.titleSmall, color = Theme.colors.accent, modifier = Modifier.padding(top = 8.dp))
        data.prefill.files.forEach { file ->
            FileRow(file.filename, Formatter.formatShortFileSize(context, file.size), kept = true)
        }
        model.attachments.forEach { attachment ->
            FileRow(attachment.name, Formatter.formatShortFileSize(context, attachment.size.toLong()), kept = false) { model.remove(attachment.id) }
        }
        if (data.prefill.files.isNotEmpty()) {
            Text("The files kept with the draft or the original go with it.", style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = addPhoto) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Add a photo", modifier = Modifier.padding(start = 8.dp))
            }
            TextButton(onClick = addFile) {
                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Add a file", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun FileRow(name: String, size: String, kept: Boolean, remove: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = if (kept) Theme.colors.muted else Theme.colors.accent, modifier = Modifier.size(18.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(size, style = MaterialTheme.typography.labelSmall, color = Theme.colors.muted)
        if (remove != null) {
            IconButton(onClick = remove) { Icon(Icons.Rounded.Close, contentDescription = "Remove $name") }
        }
    }
}
