package software.rivi.workspace.features.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView

/**
 * One conversation: the transcript, the answer as it streams, and the question bar above the keyboard. The list is laid
 * out from the bottom, so it stays on the newest words while the answer grows and holds still once the person scrolls
 * up to read; the answer, the meter and any failure share its bottom item, so nothing new lands below the fold.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantChatScreen(model: AssistantChatModel, opening: String?, onBack: () -> Unit) {
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val uriHandler = remember(context, client) { AssistantUriHandler(context, client.server) }

    LaunchedEffect(model, client) {
        model.load(client)?.join()
        model.sendOpening(client, opening)
    }

    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(model.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LoadStateView(model.history, retry = { model.load(client)?.join() }) { Transcript(model) }
                }
                Composer(model)
            }
        }
    }
}

@Composable
private fun Transcript(model: AssistantChatModel) {
    val client = LocalWorkspaceClient.current
    val suggestions = LocalAppModel.current.me?.suggestions.orEmpty()
    val list = rememberLazyListState()
    // A question sent from here brings the newest words back into view, wherever the person had scrolled.
    // Counted, so coming back to the screen (a rotation) leaves the place the person was reading.
    var scrolledFor by rememberSaveable { mutableIntStateOf(model.sent) }
    LaunchedEffect(model.sent) {
        if (model.sent > scrolledFor) {
            scrolledFor = model.sent
            list.animateScrollToItem(0)
        }
    }
    val transcript = model.transcript.asReversed()
    // Read through a derived state, so a streaming answer does not run the list's content again per word.
    val empty by remember(model) { derivedStateOf { model.isEmpty } }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
    ) {
        item(key = "tail", contentType = "tail") { Tail(model) }
        items(transcript, key = { it.id }, contentType = { if (it.isUser) "question" else "answer" }) { entry ->
            AssistantEntryView(entry)
        }
        if (empty) {
            item(key = "intro", contentType = "intro") {
                Column(Modifier.padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    AssistantIntro()
                    if (suggestions.isNotEmpty()) {
                        AssistantSuggestions(suggestions, onSelect = { model.send(client, it) }, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

/** The answer on its way, the meter until its first words, and what went wrong: always the list's bottom item. */
@Composable
private fun Tail(model: AssistantChatModel) {
    val draft = model.draft
    val error = model.error
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (draft != null) {
            if (draft.blocks.isNotEmpty()) AssistantEntryView(draft.entry)
            if (model.isThinking) AssistantThinking()
        }
        if (error != null) ErrorBanner(error)
    }
}

@Composable
private fun Composer(model: AssistantChatModel) {
    val client = LocalWorkspaceClient.current
    val input = rememberTextFieldState()
    val question = input.text.trim()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        TextField(
            state = input,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Ask about your mail and files") },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = RoundedCornerShape(24.dp),
            colors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
        )
        val colors = IconButtonDefaults.filledIconButtonColors(containerColor = Theme.colors.accent, contentColor = Theme.colors.onAccent)
        if (model.isStreaming) {
            FilledIconButton(onClick = model::stop, modifier = Modifier.size(52.dp), colors = colors) {
                Icon(Icons.Rounded.Stop, contentDescription = "Stop the answer")
            }
        } else {
            FilledIconButton(
                onClick = {
                    val text = input.text.toString().trim()
                    if (text.isNotEmpty() && model.canSend) {
                        input.clearText()
                        model.send(client, text)
                    }
                },
                enabled = question.isNotEmpty() && model.canSend,
                modifier = Modifier.size(52.dp),
                colors = colors,
            ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Send")
            }
        }
    }
}
