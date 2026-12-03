package software.rivi.workspace.features.mail

import androidx.compose.runtime.Composable
import software.rivi.workspace.kit.models.ComposeSource

/**
 * The create button's new message, from [box] (the mailbox Mail shows: a shared inbox sends as the group; null for
 * the person's own). Presents itself (a full-screen composer) and calls [onClose] once, with whether it sent or kept
 * something; `CreateFlows` then moves `ChangeSignal.mail`.
 */
@Composable
fun NewMessageHost(box: String?, onClose: (sent: Boolean) -> Unit) {
    MailComposeDialog(ComposeSource.Blank, box = box, onClose = onClose)
}
