package software.rivi.workspace.features.mail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.kit.api.endpoints.contacts
import software.rivi.workspace.kit.models.Address

/**
 * A To, Cc or Bcc field: a typed list, with the contacts that match what is being typed under it, from the mailbox
 * [box]; a tap puts one in and starts the next entry.
 */
@Composable
fun MailRecipientField(title: String, state: TextFieldState, box: String?, modifier: Modifier = Modifier) {
    val client = LocalWorkspaceClient.current
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf(emptyList<Address>()) }

    LaunchedEffect(state, focused) {
        if (!focused) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        snapshotFlow { MailRecipients.term(state.text.toString()) }
            .distinctUntilChanged()
            .collectLatest { term ->
                if (term.isEmpty()) {
                    suggestions = emptyList()
                    return@collectLatest
                }
                delay(250)
                suggestions =
                    try {
                        client.contacts(term, box)
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        // Suggestions are a help; a failure leaves the field as it is.
                        emptyList()
                    }
            }
    }

    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            state = state,
            label = { Text(title) },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        if (focused) {
            suggestions.forEach { contact ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            state.setTextAndPlaceCursorAtEnd(MailRecipients.insert(state.text.toString(), contact))
                            suggestions = emptyList()
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .semantics(mergeDescendants = true) { contentDescription = contact.typed },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AvatarView(contact.displayName, size = 28.dp, described = false)
                    Column(Modifier.weight(1f)) {
                        Text(contact.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (contact.name != null) {
                            Text(contact.email, style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** The recipient field's text arithmetic, apart from Compose so it is tested. */
object MailRecipients {
    /** What is being typed: the part after the last comma. */
    fun term(text: String): String = text.substringAfterLast(',').trim()

    /** Replaces what is being typed with the contact, and starts the next entry. */
    fun insert(text: String, contact: Address): String {
        val parts = text.split(",").toMutableList()
        parts[parts.lastIndex] = contact.typed
        return parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") + ", "
    }
}
