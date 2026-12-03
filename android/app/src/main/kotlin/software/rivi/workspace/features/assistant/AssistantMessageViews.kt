package software.rivi.workspace.features.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.SignalMeter
import software.rivi.workspace.kit.models.AssistantTool

/** The step's line while it runs. */
val AssistantTool.runningLabel: String
    get() =
        when (this) {
            AssistantTool.SearchMail -> "Searching mail…"
            AssistantTool.ReadConversation -> "Reading a conversation…"
            AssistantTool.SearchDrive -> "Searching Drive…"
            AssistantTool.ReadFile -> "Reading a file…"
            AssistantTool.CreateDraft -> "Preparing a draft…"
            else -> "Working on it…"
        }

val AssistantTool.icon: ImageVector
    get() =
        when (this) {
            AssistantTool.SearchMail -> Icons.Outlined.Search
            AssistantTool.ReadConversation -> Icons.Outlined.Drafts
            AssistantTool.SearchDrive -> Icons.Outlined.Folder
            AssistantTool.ReadFile -> Icons.Outlined.Description
            AssistantTool.CreateDraft -> Icons.Outlined.EditNote
            else -> Icons.Outlined.AutoAwesome
        }

/** What the chat says under an answer that ended without a word, as the console says it. */
const val SILENT_ANSWER = "The assistant gave no answer. Ask again, or in other words."

/** One message: the person's as a bubble on the right, the assistant's as text and step pills on the left. */
@Composable
fun AssistantEntryView(entry: AssistantEntry, modifier: Modifier = Modifier) {
    if (entry.isUser) {
        AssistantBubble(entry.text, modifier)
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in entry.blocks) {
            key(block.key) {
                when (block) {
                    is AssistantBlock.Text -> if (block.text.isNotEmpty()) SelectionContainer { AssistantMarkdownText(block.text) }
                    is AssistantBlock.Step -> AssistantStepPill(block.step)
                }
            }
        }
        if (entry.silent) {
            Text(SILENT_ANSWER, style = MaterialTheme.typography.bodyLarge, color = Theme.colors.muted)
        }
    }
}

/** The person's words, in the accent. */
@Composable
fun AssistantBubble(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
        SelectionContainer(Modifier.semantics { contentDescription = "You said: $text" }) {
            Text(
                text,
                color = Theme.colors.onAccent,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.background(Theme.colors.accent, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** A tool's step as a small pill, with the input's one line behind a tap. */
@Composable
fun AssistantStepPill(step: AssistantStep, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(step.id) { mutableStateOf(false) }
    val summary = step.summary
    val label = if (step.running) step.tool.runningLabel else step.tool.stepLabel
    val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "chevron")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val content: @Composable () -> Unit = {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step.running) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Theme.colors.muted)
                } else {
                    Icon(step.tool.icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = Theme.colors.muted)
                }
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                if (summary != null) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp).rotate(turn))
                }
            }
        }
        val shape = CircleShape
        val color = MaterialTheme.colorScheme.surfaceContainerHigh
        if (summary == null) {
            Surface(shape = shape, color = color, content = content)
        } else {
            Surface(
                onClick = { expanded = !expanded },
                shape = shape,
                color = color,
                modifier = Modifier.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
                content = content,
            )
        }
        AnimatedVisibility(expanded && summary != null) {
            Text(
                summary.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Theme.colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp),
            )
        }
    }
}

/** The RIVI mark's bars as a level meter, moving until the answer's first words. */
@Composable
fun AssistantThinking(modifier: Modifier = Modifier) {
    SignalMeter(modifier.padding(vertical = 6.dp).semantics { contentDescription = "Thinking" }, height = 18.dp, active = true)
}

/** What the assistant is and what to ask, under the mark's bars at rest: the empty list's opening and a new conversation's. */
@Composable
fun AssistantIntro(modifier: Modifier = Modifier, centered: Boolean = false) {
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SignalMeter(Modifier.padding(bottom = 6.dp), height = if (centered) 44.dp else 30.dp, active = false, bars = Theme.colors.foreground)
        Text(
            "Ask the assistant",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "It searches your mail and Drive, reads what it finds and answers with links.",
            style = MaterialTheme.typography.bodyLarge,
            color = Theme.colors.muted,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
    }
}

/** The opening questions as chips; a tap asks one. */
@Composable
fun AssistantSuggestions(suggestions: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier, centered: Boolean = false) {
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        suggestions.forEachIndexed { index, suggestion ->
            key(index) {
                OutlinedButton(onClick = { onSelect(suggestion) }) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp).clearAndSetSemantics {})
                    Text(suggestion, modifier = Modifier.padding(start = 8.dp), textAlign = TextAlign.Start)
                }
            }
        }
    }
}
