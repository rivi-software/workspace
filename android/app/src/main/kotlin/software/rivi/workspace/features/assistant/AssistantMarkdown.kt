package software.rivi.workspace.features.assistant

import androidx.compose.runtime.Immutable

/**
 * An answer's Markdown as the chat lays it out: paragraphs split on blank lines, each line a bullet, a numbered item,
 * a heading, a quote or running text, with fenced code as a block of its own and the inline syntax read by
 * [MarkdownInline]. The iPhone app reads the same structure; Android's text draws the code and quotes as well.
 */
object AssistantMarkdown {
    @Immutable
    sealed interface Block {
        val id: Int
    }

    /** Lines that belong together, set close; paragraphs are set further apart. */
    @Immutable
    data class Paragraph(override val id: Int, val lines: List<Line>) : Block

    /** A fenced code block, its lines as they are; one still open (mid-stream) holds what came so far. */
    @Immutable
    data class Code(override val id: Int, val text: String) : Block

    /** A line between paragraphs (`---`). */
    @Immutable
    data class Rule(override val id: Int) : Block

    @Immutable
    data class Line(val id: Int, val kind: Kind, val content: List<Inline>)

    @Immutable
    sealed interface Kind {
        data object Text : Kind

        data class Bullet(val depth: Int) : Kind

        data class Numbered(val number: String, val depth: Int) : Kind

        data class Heading(val level: Int) : Kind

        data object Quote : Kind
    }

    private val RULE = Regex("^ {0,3}([-*_])( *\\1){2,} *$")

    fun blocks(markdown: String): List<Block> {
        val builder = Builder()
        var fence: String? = null
        var fenceIndent = 0
        val code = mutableListOf<String>()
        for (raw in markdown.split('\n')) {
            val untabbed = raw.removeSuffix("\r").replace("\t", "    ")
            val line = untabbed.trim()
            val openFence = fence
            if (openFence != null) {
                if (line.startsWith(openFence) && line.all { it == openFence[0] }) {
                    builder.code(code.joinToString("\n"))
                    code.clear()
                    fence = null
                } else {
                    code += untabbed.dropIndent(fenceIndent)
                }
                continue
            }
            val indent = untabbed.length - untabbed.trimStart().length
            when {
                line.isEmpty() -> builder.endParagraph()
                line.startsWith("```") || line.startsWith("~~~") -> {
                    builder.endParagraph()
                    fence = line.takeWhile { it == line[0] }
                    fenceIndent = indent
                }
                RULE.matches(untabbed) -> builder.rule()
                else -> {
                    val bullet = bulletItem(line)
                    val numbered = if (bullet == null) numberedItem(line) else null
                    val heading = if (bullet == null && numbered == null) headingItem(line) else null
                    when {
                        bullet != null -> builder.add(Kind.Bullet(depth(indent)), bullet)
                        numbered != null -> builder.add(Kind.Numbered(numbered.first, depth(indent)), numbered.second)
                        heading != null -> builder.add(Kind.Heading(heading.first), heading.second)
                        line.startsWith(">") -> builder.quote(line.removePrefix(">").removePrefix(" "))
                        else -> builder.text(line)
                    }
                }
            }
        }
        if (fence != null) builder.code(code.joinToString("\n"))
        builder.endParagraph()
        return builder.blocks
    }

    private fun String.dropIndent(count: Int): String {
        var drop = 0
        while (drop < count && drop < length && this[drop] == ' ') drop++
        return substring(drop)
    }

    /** Two spaces (or a tab) to a level of nesting, up to four. */
    private fun depth(indent: Int): Int = (indent / 2).coerceAtMost(4)

    private class Builder {
        val blocks = mutableListOf<Block>()
        private val lines = mutableListOf<Line>()
        private val running = mutableListOf<String>()
        private var runningKind: Kind = Kind.Text
        private var nextId = 0

        fun add(kind: Kind, markdown: String) {
            endRunning()
            lines += Line(nextId++, kind, MarkdownInline.parse(markdown))
        }

        /** Consecutive plain lines are one run of text, and consecutive quoted lines one quote. */
        fun text(line: String) = run(Kind.Text, line)

        fun quote(line: String) = run(Kind.Quote, line)

        private fun run(kind: Kind, line: String) {
            if (running.isNotEmpty() && runningKind != kind) endRunning()
            runningKind = kind
            running += line
        }

        private fun endRunning() {
            if (running.isEmpty()) return
            val text = running.joinToString("\n")
            running.clear()
            lines += Line(nextId++, runningKind, MarkdownInline.parse(text))
        }

        fun endParagraph() {
            endRunning()
            if (lines.isEmpty()) return
            blocks += Paragraph(nextId++, lines.toList())
            lines.clear()
        }

        fun code(text: String) {
            endParagraph()
            blocks += Code(nextId++, text)
        }

        fun rule() {
            endParagraph()
            blocks += Rule(nextId++)
        }
    }

    private fun bulletItem(line: String): String? {
        for (marker in listOf("- ", "* ", "+ ")) {
            if (line.startsWith(marker)) return line.substring(marker.length)
        }
        return null
    }

    private fun numberedItem(line: String): Pair<String, String>? {
        val digits = line.takeWhile { it.isDigit() }
        if (digits.isEmpty() || digits.length > 3) return null
        val rest = line.substring(digits.length)
        if (rest.length < 2 || (rest[0] != '.' && rest[0] != ')') || rest[1] != ' ') return null
        return digits to rest.substring(2)
    }

    private fun headingItem(line: String): Pair<Int, String>? {
        val hashes = line.takeWhile { it == '#' }.length
        if (hashes !in 1..6 || line.getOrNull(hashes) != ' ') return null
        return hashes to line.substring(hashes + 1)
    }
}
