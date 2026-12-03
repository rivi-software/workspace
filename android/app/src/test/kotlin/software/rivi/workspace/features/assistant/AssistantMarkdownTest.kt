package software.rivi.workspace.features.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.features.assistant.AssistantMarkdown.Code
import software.rivi.workspace.features.assistant.AssistantMarkdown.Kind
import software.rivi.workspace.features.assistant.AssistantMarkdown.Paragraph
import software.rivi.workspace.features.assistant.AssistantMarkdown.Rule

class AssistantMarkdownTest {
    /** Each block as kinds and words, so a test reads the structure. */
    private fun shape(markdown: String): List<Any> =
        AssistantMarkdown.blocks(markdown).map { block ->
            when (block) {
                is Paragraph -> block.lines.map { it.kind to MarkdownInline.plain(it.content) }
                is Code -> "code:" + block.text
                is Rule -> "rule"
            }
        }

    @Test fun splitsParagraphsOnBlankLines() {
        assertEquals(
            listOf(listOf(Kind.Text to "One\ntwo"), listOf(Kind.Text to "Three")),
            shape("One\ntwo\n\nThree"),
        )
    }

    @Test fun readsBulletsNumbersAndHeadings() {
        assertEquals(
            listOf(
                listOf(Kind.Heading(2) to "Found"),
                listOf(
                    Kind.Text to "Two threads:",
                    Kind.Bullet(0) to "First",
                    Kind.Bullet(1) to "Nested",
                    Kind.Numbered("1", 0) to "Then",
                    Kind.Numbered("12", 0) to "Later",
                ),
            ),
            shape("## Found\n\nTwo threads:\n- First\n  * Nested\n1. Then\n12) Later"),
        )
    }

    @Test fun keepsWhatOnlyLooksLikeAList() {
        assertEquals(listOf(listOf(Kind.Text to "-not a bullet\n1234. too long\n#hashtag")), shape("-not a bullet\n1234. too long\n#hashtag"))
    }

    @Test fun headingKeepsItsTrailingHash() {
        assertEquals(listOf(listOf(Kind.Heading(1) to "C#")), shape("# C#"))
    }

    @Test fun readsFencedCodeAsItIs() {
        assertEquals(
            listOf(listOf(Kind.Text to "Run:"), "code:val a = **b**\n\n  - not a list", listOf(Kind.Text to "Done")),
            shape("Run:\n```kotlin\nval a = **b**\n\n  - not a list\n```\nDone"),
        )
    }

    @Test fun anOpenFenceMidStreamHoldsWhatCame() {
        assertEquals(listOf("code:line one\nline tw"), shape("```\nline one\nline tw"))
    }

    @Test fun readsQuotesAsOneRun() {
        assertEquals(listOf(listOf(Kind.Text to "He wrote:", Kind.Quote to "first\nsecond")), shape("He wrote:\n> first\n> second"))
    }

    @Test fun readsRules() {
        assertEquals(listOf(listOf(Kind.Text to "a"), "rule", listOf(Kind.Text to "b")), shape("a\n\n---\n\nb"))
    }

    @Test fun ignoresCarriageReturnsAndEmptyInput() {
        assertEquals(listOf(listOf(Kind.Text to "a\nb")), shape("a\r\nb\r\n"))
        assertTrue(AssistantMarkdown.blocks("").isEmpty())
        assertTrue(AssistantMarkdown.blocks("\n\n  \n").isEmpty())
    }

    @Test fun idsStayPutAsTheTextGrows() {
        val before = AssistantMarkdown.blocks("Intro\n\n- one\n- tw")
        val after = AssistantMarkdown.blocks("Intro\n\n- one\n- two\n\nMore")
        assertEquals(before.map { it.id }, after.take(before.size).map { it.id })
    }
}
