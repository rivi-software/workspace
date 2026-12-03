package software.rivi.workspace.features.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.api.endpoints.act
import software.rivi.workspace.kit.api.endpoints.createLabel
import software.rivi.workspace.kit.models.LabelColor
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.NewLabel
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent

/**
 * The labels on a conversation or a selection, each a checkbox, and a new label to add, in the mailbox [box] (null for
 * the person's own). [onChange] runs as it closes once a label changed: the caller reloads.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailLabelPicker(threadIds: List<String>, applied: Set<String>, box: String?, onDismiss: () -> Unit, onChange: () -> Unit) {
    val app = LocalAppModel.current
    val client = LocalWorkspaceClient.current
    val scope = rememberCoroutineScope()
    var on by rememberSaveable { mutableStateOf(applied.toList()) }
    var busy by remember { mutableStateOf(emptySet<String>()) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newColor by rememberSaveable { mutableStateOf(LabelColor.Gray.raw) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var changed by rememberSaveable { mutableStateOf(false) }

    suspend fun toggle(label: LabelRef, wanted: Boolean) {
        if (label.id in busy) return
        busy = busy + label.id
        error = null
        try {
            client.act(ThreadAction(threadIds, if (wanted) ThreadIntent.Label else ThreadIntent.Unlabel, labelId = label.id), box)
            on = if (wanted) on + label.id else on - label.id
            changed = true
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = failureMessage(failure)
        } finally {
            busy = busy - label.id
        }
    }

    /** Makes the label, refreshes the mailbox's list of them and puts it on the conversations. */
    suspend fun create() {
        val name = newName.trim()
        if (name.isEmpty()) return
        creating = true
        error = null
        try {
            val label = client.createLabel(NewLabel(name, LabelColor(newColor)), box)
            newName = ""
            app.reloadMe()
            toggle(label, true)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = failureMessage(failure)
        } finally {
            creating = false
        }
    }

    val close = {
        if (changed) onChange()
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                "Labels",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
            )
            error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            val labels = app.mailLabels
            if (labels.isEmpty()) {
                Text("No labels yet.", color = Theme.colors.muted, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            }
            labels.forEach { label ->
                val checked = label.id in on
                ListItem(
                    leadingContent = { Box(Modifier.padding(6.dp).size(12.dp).background(Theme.label(label.color.raw), CircleShape)) },
                    trailingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = label.id !in busy) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier =
                        Modifier.toggleable(
                            value = checked,
                            enabled = label.id !in busy,
                            role = Role.Checkbox,
                            onValueChange = { wanted -> scope.launch { toggle(label, wanted) } },
                        ),
                ) { Text(label.name) }
            }
            Text(
                "New label",
                style = MaterialTheme.typography.titleSmall,
                color = Theme.colors.accent,
                modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
            )
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            FlowRow(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                LabelColor.all.forEach { color -> Swatch(color, color.raw == newColor) { newColor = color.raw } }
            }
            OutlinedButton(
                onClick = { scope.launch { create() } },
                enabled = newName.isNotBlank() && !creating,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                if (creating) WorkspaceLoader(size = 18.dp) else Text("Add label")
            }
        }
    }
}

/** A color of the palette as a disc, a check on the chosen one; 48dp to touch. */
@Composable
private fun Swatch(color: LabelColor, chosen: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .selectable(selected = chosen, onClick = onClick, role = Role.RadioButton)
            .semantics { contentDescription = color.title },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(Theme.label(color.raw), CircleShape)
                .then(if (chosen) Modifier.border(2.dp, Theme.colors.foreground, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (chosen) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}
