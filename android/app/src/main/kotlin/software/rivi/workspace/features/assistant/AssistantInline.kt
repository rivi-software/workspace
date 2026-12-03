package software.rivi.workspace.features.assistant

import androidx.compose.runtime.Immutable

/** A run of an answer's inline Markdown, as [MarkdownInline.parse] reads it. */
@Immutable
sealed interface Inline {
    data class Text(val text: String) : Inline

    data class Code(val text: String) : Inline

    data class Emphasis(val children: List<Inline>) : Inline

    data class Strong(val children: List<Inline>) : Inline

    data class Strike(val children: List<Inline>) : Inline

    /** A link whose [url] passed [AssistantLinks.isAllowed]; a refused one is its words alone. */
    data class Link(val url: String, val children: List<Inline>) : Inline
}

/**
 * The inline syntax of CommonMark that answers use, read in one pass and then matched as CommonMark matches emphasis:
 * code spans, backslash escapes, links and autolinks, `*` and `_` emphasis (an `_` inside a word stays a letter), `~~`
 * strikethrough, and images as their words. Anything unclosed (an answer mid-stream) stays as the characters it is.
 */
object MarkdownInline {
    private const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

    fun parse(source: String): List<Inline> {
        val tokens = tokenize(source)
        matchEmphasis(tokens)
        return inlines(tokens)
    }

    /** The words of [inlines] without their styling, as a screen reader or a refused link reads them. */
    fun plain(inlines: List<Inline>): String =
        buildString {
            for (inline in inlines) {
                when (inline) {
                    is Inline.Text -> append(inline.text)
                    is Inline.Code -> append(inline.text)
                    is Inline.Emphasis -> append(plain(inline.children))
                    is Inline.Strong -> append(plain(inline.children))
                    is Inline.Strike -> append(plain(inline.children))
                    is Inline.Link -> append(plain(inline.children))
                }
            }
        }

    private sealed class Token {
        class Node(val inline: Inline) : Token()

        class Delimiter(val char: Char, var count: Int, val original: Int, val canOpen: Boolean, val canClose: Boolean) : Token()
    }

    private fun tokenize(source: String): MutableList<Token> {
        val tokens = mutableListOf<Token>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) {
                tokens += Token.Node(Inline.Text(text.toString()))
                text.clear()
            }
        }
        var index = 0
        while (index < source.length) {
            val char = source[index]
            when {
                char == '\\' && index + 1 < source.length && source[index + 1] in ESCAPABLE -> {
                    text.append(source[index + 1])
                    index += 2
                }
                char == '`' -> {
                    val run = runLength(source, index, '`')
                    val close = closingBackticks(source, index + run, run)
                    if (close < 0) {
                        text.append(source, index, index + run)
                        index += run
                    } else {
                        flush()
                        tokens += Token.Node(Inline.Code(codeContent(source.substring(index + run, close))))
                        index = close + run
                    }
                }
                char == '*' || char == '_' || char == '~' -> {
                    val run = runLength(source, index, char)
                    flush()
                    tokens += delimiter(source, index, run, char)
                    index += run
                }
                char == '!' && source.startsWith("[", index + 1) -> {
                    val link = link(source, index + 1)
                    if (link == null) {
                        text.append(char)
                        index++
                    } else {
                        // An image shows as its description: the chat draws no pictures.
                        text.append(plain(link.children))
                        index = link.end
                    }
                }
                char == '[' -> {
                    val link = link(source, index)
                    if (link == null) {
                        text.append(char)
                        index++
                    } else {
                        flush()
                        if (AssistantLinks.isAllowed(link.url)) {
                            tokens += Token.Node(Inline.Link(link.url, unlinked(link.children)))
                        } else {
                            link.children.forEach { tokens += Token.Node(it) }
                        }
                        index = link.end
                    }
                }
                char == '<' -> {
                    val end = autolinkEnd(source, index)
                    val target = if (end < 0) null else autolinkTarget(source.substring(index + 1, end))
                    if (end < 0 || target == null) {
                        text.append(char)
                        index++
                    } else {
                        val words = source.substring(index + 1, end)
                        flush()
                        tokens += Token.Node(if (AssistantLinks.isAllowed(target)) Inline.Link(target, listOf(Inline.Text(words))) else Inline.Text(words))
                        index = end + 1
                    }
                }
                else -> {
                    text.append(char)
                    index++
                }
            }
        }
        flush()
        return tokens
    }

    private fun runLength(source: String, from: Int, char: Char): Int {
        var end = from
        while (end < source.length && source[end] == char) end++
        return end - from
    }

    /** Where a run of exactly [length] backticks starts after [from], or -1. */
    private fun closingBackticks(source: String, from: Int, length: Int): Int {
        var index = from
        while (index < source.length) {
            if (source[index] == '`') {
                val run = runLength(source, index, '`')
                if (run == length) return index
                index += run
            } else {
                index++
            }
        }
        return -1
    }

    private fun codeContent(raw: String): String {
        val flat = raw.replace('\n', ' ')
        return if (flat.length >= 2 && flat.first() == ' ' && flat.last() == ' ' && flat.isNotBlank()) flat.substring(1, flat.length - 1) else flat
    }

    private fun isPunctuation(char: Char): Boolean = !char.isLetterOrDigit() && !char.isWhitespace()

    private fun delimiter(source: String, index: Int, run: Int, char: Char): Token.Delimiter {
        val before = if (index > 0) source[index - 1] else ' '
        val after = if (index + run < source.length) source[index + run] else ' '
        val left = !after.isWhitespace() && (!isPunctuation(after) || before.isWhitespace() || isPunctuation(before))
        val right = !before.isWhitespace() && (!isPunctuation(before) || after.isWhitespace() || isPunctuation(after))
        val underscore = char == '_'
        val canOpen = if (underscore) left && (!right || isPunctuation(before)) else left
        val canClose = if (underscore) right && (!left || isPunctuation(after)) else right
        return Token.Delimiter(char, run, run, canOpen, canClose)
    }

    private class ParsedLink(val url: String, val children: List<Inline>, val end: Int)

    /** `[words](destination "title")` from the `[` at [start], or null when it is not one (yet). */
    private fun link(source: String, start: Int): ParsedLink? {
        var depth = 0
        var index = start
        while (index < source.length) {
            when (source[index]) {
                '\\' -> index++
                '`' -> {
                    val run = runLength(source, index, '`')
                    val close = closingBackticks(source, index + run, run)
                    index = if (close < 0) index + run - 1 else close + run - 1
                }
                '[' -> depth++
                ']' -> if (--depth == 0) break
            }
            index++
        }
        if (index >= source.length || !source.startsWith("(", index + 1)) return null
        val label = source.substring(start + 1, index)
        var at = skipSpaces(source, index + 2)
        val url: String
        if (source.startsWith("<", at)) {
            val close = source.indexOf('>', at + 1)
            if (close < 0) return null
            url = source.substring(at + 1, close)
            if (url.any { it == '<' || it == '\n' }) return null
            at = close + 1
        } else {
            val begin = at
            var parens = 0
            while (at < source.length) {
                val char = source[at]
                if (char == '\\' && at + 1 < source.length) {
                    at += 2
                    continue
                }
                if (char.isWhitespace()) break
                if (char == '(') parens++
                if (char == ')') {
                    if (parens == 0) break
                    parens--
                }
                at++
            }
            if (at >= source.length) return null
            url = unescape(source.substring(begin, at))
        }
        at = skipSpaces(source, at)
        if (at < source.length && source[at] in "\"'(") {
            val close = source.indexOf(if (source[at] == '(') ')' else source[at], at + 1)
            if (close < 0) return null
            at = skipSpaces(source, close + 1)
        }
        if (!source.startsWith(")", at)) return null
        return ParsedLink(url, parse(label), at + 1)
    }

    private fun skipSpaces(source: String, from: Int): Int {
        var index = from
        while (index < source.length && source[index].isWhitespace()) index++
        return index
    }

    private fun unescape(raw: String): String =
        buildString {
            var index = 0
            while (index < raw.length) {
                if (raw[index] == '\\' && index + 1 < raw.length && raw[index + 1] in ESCAPABLE) index++
                append(raw[index])
                index++
            }
        }

    /** A link inside a link's words is only words. */
    private fun unlinked(inlines: List<Inline>): List<Inline> =
        inlines.flatMap { inline ->
            when (inline) {
                is Inline.Link -> unlinked(inline.children)
                is Inline.Emphasis -> listOf(Inline.Emphasis(unlinked(inline.children)))
                is Inline.Strong -> listOf(Inline.Strong(unlinked(inline.children)))
                is Inline.Strike -> listOf(Inline.Strike(unlinked(inline.children)))
                is Inline.Text, is Inline.Code -> listOf(inline)
            }
        }

    /** The `>` of an autolink that starts at [start], or -1. */
    private fun autolinkEnd(source: String, start: Int): Int {
        var index = start + 1
        while (index < source.length) {
            val char = source[index]
            if (char == '>') return if (index > start + 1) index else -1
            if (char == '<' || char.isWhitespace()) return -1
            index++
        }
        return -1
    }

    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]{1,31}:")
    private val EMAIL = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+$")

    private fun autolinkTarget(content: String): String? =
        when {
            SCHEME.containsMatchIn(content) -> content
            EMAIL.matches(content) -> "mailto:$content"
            else -> null
        }

    /** Matches emphasis delimiters as CommonMark's "process emphasis" does, closers from the left. */
    private fun matchEmphasis(tokens: MutableList<Token>) {
        var closerAt = 0
        while (closerAt < tokens.size) {
            val closer = tokens[closerAt]
            if (closer !is Token.Delimiter || !closer.canClose || closer.count == 0) {
                closerAt++
                continue
            }
            var openerAt = closerAt - 1
            var opener: Token.Delimiter? = null
            while (openerAt >= 0) {
                val candidate = tokens[openerAt]
                if (candidate is Token.Delimiter && candidate.char == closer.char && candidate.canOpen && candidate.count > 0 && pairs(candidate, closer)) {
                    opener = candidate
                    break
                }
                openerAt--
            }
            if (opener == null) {
                closerAt++
                continue
            }
            val used = if (closer.char == '~' || (opener.count >= 2 && closer.count >= 2)) 2 else 1
            val inside = inlines(tokens.subList(openerAt + 1, closerAt))
            val node =
                when {
                    closer.char == '~' -> Inline.Strike(inside)
                    used == 2 -> Inline.Strong(inside)
                    else -> Inline.Emphasis(inside)
                }
            tokens.subList(openerAt + 1, closerAt).clear()
            tokens.add(openerAt + 1, Token.Node(node))
            closerAt = openerAt + 2
            opener.count -= used
            closer.count -= used
            if (opener.count == 0) {
                tokens.removeAt(openerAt)
                closerAt--
            }
            if (closer.count == 0) tokens.removeAt(closerAt)
        }
    }

    /** Whether an opener and a closer pair: `~~` with `~~`, and CommonMark's rule of three for `*` and `_`. */
    private fun pairs(opener: Token.Delimiter, closer: Token.Delimiter): Boolean {
        if (closer.char == '~') return opener.count >= 2 && closer.count >= 2
        val eitherBoth = opener.canClose || closer.canOpen
        val sum = opener.original + closer.original
        return !(eitherBoth && sum % 3 == 0 && !(opener.original % 3 == 0 && closer.original % 3 == 0))
    }

    /** The tokens as runs, an unmatched delimiter as its characters, neighboring text joined. */
    private fun inlines(tokens: List<Token>): List<Inline> {
        val out = mutableListOf<Inline>()
        for (token in tokens) {
            val inline =
                when (token) {
                    is Token.Node -> token.inline
                    is Token.Delimiter -> if (token.count == 0) continue else Inline.Text(token.char.toString().repeat(token.count))
                }
            val last = out.lastOrNull()
            if (inline is Inline.Text && last is Inline.Text) out[out.size - 1] = Inline.Text(last.text + inline.text) else out += inline
        }
        return out
    }
}
