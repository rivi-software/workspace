package software.rivi.workspace.features.assistant

import org.junit.Assert.assertEquals
import org.junit.Test
import software.rivi.workspace.features.assistant.Inline.Code
import software.rivi.workspace.features.assistant.Inline.Emphasis
import software.rivi.workspace.features.assistant.Inline.Link
import software.rivi.workspace.features.assistant.Inline.Strike
import software.rivi.workspace.features.assistant.Inline.Strong
import software.rivi.workspace.features.assistant.Inline.Text

class MarkdownInlineTest {
    private fun parse(source: String) = MarkdownInline.parse(source)

    @Test fun plainTextStaysOneRun() = assertEquals(listOf(Text("Hello there.")), parse("Hello there."))

    @Test fun readsBoldAndItalic() {
        assertEquals(listOf(Text("a "), Strong(listOf(Text("b"))), Text(" c")), parse("a **b** c"))
        assertEquals(listOf(Text("a "), Emphasis(listOf(Text("b"))), Text(" c")), parse("a *b* c"))
        assertEquals(listOf(Strong(listOf(Text("b")))), parse("__b__"))
        assertEquals(listOf(Emphasis(listOf(Text("b")))), parse("_b_"))
    }

    @Test fun nestsEmphasisInsideBoldAndBoldInsideEmphasis() {
        assertEquals(
            listOf(Strong(listOf(Text("bold "), Emphasis(listOf(Text("and italic"))), Text(" text")))),
            parse("**bold *and italic* text**"),
        )
        assertEquals(
            listOf(Emphasis(listOf(Text("a "), Strong(listOf(Text("b"))), Text(" c")))),
            parse("*a **b** c*"),
        )
    }

    @Test fun readsTripleDelimitersAsBoth() {
        assertEquals(listOf(Emphasis(listOf(Strong(listOf(Text("both")))))), parse("***both***"))
    }

    @Test fun leavesUnderscoresInsideWordsAlone() {
        assertEquals(listOf(Text("snake_case_name and file_name.txt")), parse("snake_case_name and file_name.txt"))
    }

    @Test fun leavesLoneAsterisksAlone() {
        assertEquals(listOf(Text("2 * 3 * 4 = 24")), parse("2 * 3 * 4 = 24"))
        assertEquals(listOf(Text("5 *")), parse("5 *"))
    }

    @Test fun readsStrikethroughOnlyWithTwoTildes() {
        assertEquals(listOf(Strike(listOf(Text("gone")))), parse("~~gone~~"))
        assertEquals(listOf(Text("about ~5 minutes")), parse("about ~5 minutes"))
    }

    @Test fun codeSpansKeepAsterisksAndUnderscores() {
        assertEquals(listOf(Text("Run "), Code("a*b*c"), Text(" now")), parse("Run `a*b*c` now"))
        assertEquals(listOf(Code("**not bold**")), parse("`**not bold**`"))
        assertEquals(listOf(Code("a ` b")), parse("`` a ` b ``"))
    }

    @Test fun emphasisAroundCodeSpans() {
        assertEquals(listOf(Strong(listOf(Text("see "), Code("x*y")))), parse("**see `x*y`**"))
    }

    @Test fun backslashEscapes() {
        assertEquals(listOf(Text("*not italic*")), parse("\\*not italic\\*"))
        assertEquals(listOf(Text("[not a link]")), parse("\\[not a link\\]"))
    }

    @Test fun readsLinksOnPathsAndTheWeb() {
        assertEquals(listOf(Text("See "), Link("/mail/t/th_1", listOf(Text("the thread"))), Text(".")), parse("See [the thread](/mail/t/th_1)."))
        assertEquals(listOf(Link("https://github.com/a/b/issues/3", listOf(Text("#3")))), parse("[#3](https://github.com/a/b/issues/3)"))
        assertEquals(listOf(Link("mailto:ada@example.com", listOf(Text("Ada")))), parse("[Ada](mailto:ada@example.com)"))
    }

    @Test fun readsStyledLinkWordsAndTitles() {
        assertEquals(listOf(Link("/drive/d/f_1", listOf(Strong(listOf(Text("Report")))))), parse("[**Report**](/drive/d/f_1)"))
        assertEquals(listOf(Link("/tasks", listOf(Text("Tasks")))), parse("[Tasks](/tasks \"Your tasks\")"))
        assertEquals(listOf(Link("https://x.test/a_(b)", listOf(Text("x")))), parse("[x](https://x.test/a_(b))"))
        assertEquals(listOf(Link("/calendar?date=2026-12-03", listOf(Text("today")))), parse("[today](</calendar?date=2026-12-03>)"))
    }

    @Test fun refusesUnsafeSchemesAndKeepsTheWords() {
        assertEquals(listOf(Text("click")), parse("[click](javascript:alert(1))"))
        assertEquals(listOf(Text("click")), parse("[click](JavaScript:alert(1))"))
        assertEquals(listOf(Text("open")), parse("[open](intent://scan/#Intent;scheme=zxing;end)"))
        assertEquals(listOf(Text("file")), parse("[file](file:///etc/passwd)"))
        assertEquals(listOf(Text("data")), parse("[data](data:text/html,hi)"))
        assertEquals(listOf(Strong(listOf(Text("bold")))), parse("[**bold**](vbscript:x)"))
    }

    @Test fun autolinks() {
        assertEquals(listOf(Text("at "), Link("https://example.com", listOf(Text("https://example.com")))), parse("at <https://example.com>"))
        assertEquals(listOf(Link("mailto:ada@example.com", listOf(Text("ada@example.com")))), parse("<ada@example.com>"))
        assertEquals(listOf(Text("javascript:alert(1)")), parse("<javascript:alert(1)>"))
        assertEquals(listOf(Text("a < b > c")), parse("a < b > c"))
    }

    @Test fun imagesShowTheirWords() {
        assertEquals(listOf(Text("A chart here")), parse("A ![chart](https://x.test/c.png) here"))
    }

    @Test fun aLinkInsideLinkWordsIsWordsOnly() {
        assertEquals(listOf(Link("/a", listOf(Text("x "), Text("y")))), parse("[x [y](/b)](/a)"))
    }

    @Test fun unterminatedConstructsStayAsTheyAreMidStream() {
        assertEquals(listOf(Text("**bold te")), parse("**bold te"))
        assertEquals(listOf(Text("a `code")), parse("a `code"))
        assertEquals(listOf(Text("see [the thr")), parse("see [the thr"))
        assertEquals(listOf(Text("see [the thread](/mail/t/th")), parse("see [the thread](/mail/t/th"))
        assertEquals(listOf(Text("see [the thread]")), parse("see [the thread]"))
        assertEquals(listOf(Text("x ~~gon")), parse("x ~~gon"))
        assertEquals(listOf(Text("<https://exa")), parse("<https://exa"))
        assertEquals(listOf(Text("trailing \\")), parse("trailing \\"))
        assertEquals(listOf(Strong(listOf(Text("done"))), Text(" and *more")), parse("**done** and *more"))
    }

    @Test fun manyDelimitersEndQuickly() {
        val source = "*a ".repeat(2_000) + "_b ".repeat(2_000) + "[".repeat(500)
        val plain = MarkdownInline.plain(parse(source))
        assertEquals(source, plain)
    }

    @Test fun plainReadsTheWords() {
        assertEquals("bold link code", MarkdownInline.plain(parse("**bold** [link](/a) `code`")))
    }
}
