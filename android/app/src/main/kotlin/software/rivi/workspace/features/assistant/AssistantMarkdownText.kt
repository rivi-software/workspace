package software.rivi.workspace.features.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme

/**
 * An answer's text as paragraphs, with bullets and numbers drawn and links tappable. Each paragraph and line is its own
 * `Text` with a stable key, so while an answer streams only the paragraph that grew is laid out again. Links open
 * through `LocalUriHandler`, which the chat sets to [AssistantUriHandler].
 */
@Composable
fun AssistantMarkdownText(text: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { AssistantMarkdown.blocks(text) }
    val styles = markdownStyles()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (block in blocks) {
            key(block.id) {
                when (block) {
                    is AssistantMarkdown.Paragraph -> Paragraph(block, styles)
                    is AssistantMarkdown.Code -> CodeBlock(block.text, styles)
                    is AssistantMarkdown.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Theme.colors.border)
                }
            }
        }
    }
}

/** The colors the inline styles use, read once per answer. */
@Immutable
class MarkdownStyles(val link: Color, val codeBackground: Color, val muted: Color, val rule: Color)

@Composable
private fun markdownStyles(): MarkdownStyles {
    val colors = Theme.colors
    return remember(colors) { MarkdownStyles(colors.accent, colors.border.copy(alpha = 0.6f), colors.muted, colors.faint) }
}

@Composable
private fun Paragraph(paragraph: AssistantMarkdown.Paragraph, styles: MarkdownStyles) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in paragraph.lines) {
            key(line.id) { Line(line, styles) }
        }
    }
}

@Composable
private fun Line(line: AssistantMarkdown.Line, styles: MarkdownStyles) {
    val content = remember(line.content, styles) { annotated(line.content, styles) }
    val body = MaterialTheme.typography.bodyLarge
    when (val kind = line.kind) {
        AssistantMarkdown.Kind.Text -> Text(content, style = body)
        is AssistantMarkdown.Kind.Bullet ->
            Row(Modifier.padding(start = (kind.depth * 16).dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("•", style = body)
                Text(content, style = body)
            }
        is AssistantMarkdown.Kind.Numbered ->
            Row(Modifier.padding(start = (kind.depth * 16).dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${kind.number}.", style = body.copy(fontFeatureSettings = "tnum"))
                Text(content, style = body)
            }
        is AssistantMarkdown.Kind.Heading ->
            Text(
                content,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
        AssistantMarkdown.Kind.Quote ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(styles.rule, RoundedCornerShape(2.dp)))
                Text(content, style = body, color = styles.muted)
            }
    }
}

@Composable
private fun CodeBlock(text: String, styles: MarkdownStyles) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(styles.codeBackground, RoundedCornerShape(10.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, softWrap = false)
    }
}

/** The runs as styled text; a link carries its address for `LocalUriHandler`. */
fun annotated(inlines: List<Inline>, styles: MarkdownStyles): AnnotatedString =
    buildAnnotatedString { appendInlines(inlines, styles) }

private fun AnnotatedString.Builder.appendInlines(inlines: List<Inline>, styles: MarkdownStyles) {
    for (inline in inlines) {
        when (inline) {
            is Inline.Text -> append(inline.text)
            is Inline.Code ->
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = styles.codeBackground)) { append(inline.text) }
            is Inline.Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInlines(inline.children, styles) }
            is Inline.Strong -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { appendInlines(inline.children, styles) }
            is Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendInlines(inline.children, styles) }
            is Inline.Link ->
                withLink(
                    LinkAnnotation.Url(
                        inline.url,
                        TextLinkStyles(style = SpanStyle(color = styles.link, textDecoration = TextDecoration.Underline)),
                    ),
                ) { appendInlines(inline.children, styles) }
        }
    }
}
