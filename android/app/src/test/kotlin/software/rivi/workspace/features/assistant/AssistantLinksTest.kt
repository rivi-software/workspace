package software.rivi.workspace.features.assistant

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.features.assistant.AssistantLinks.Target

class AssistantLinksTest {
    private val server = URI("https://work.example.com")

    @Test fun resolvesConsolePathsAgainstTheWorkspace() {
        assertEquals(Target.Workspace(URI("https://work.example.com/mail/t/th_1")), AssistantLinks.target("/mail/t/th_1", server))
        assertEquals(Target.Workspace(URI("https://work.example.com/calendar?date=2026-12-03")), AssistantLinks.target("/calendar?date=2026-12-03", server))
        assertEquals(Target.Workspace(URI("https://work.example.com/tasks")), AssistantLinks.target("tasks", server))
    }

    @Test fun anAddressOnTheWorkspaceHostIsTheWorkspace() {
        assertEquals(Target.Workspace(URI("https://WORK.example.com/drive/d/f_1")), AssistantLinks.target("https://WORK.example.com/drive/d/f_1", server))
    }

    @Test fun otherAddressesAreTheWeb() {
        assertEquals(Target.Web(URI("https://github.com/a/b/issues/3")), AssistantLinks.target("https://github.com/a/b/issues/3", server))
        assertEquals(Target.Web(URI("https://evil.example/x")), AssistantLinks.target("//evil.example/x", server))
    }

    @Test fun mailtoIsMail() {
        assertEquals(Target.Mail(URI("mailto:ada@example.com")), AssistantLinks.target("mailto:ada@example.com", server))
        assertNull(AssistantLinks.target("mailto:", server))
    }

    @Test fun refusesEveryOtherScheme() {
        for (link in listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            " javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///etc/passwd",
            "content://contacts/1",
            "data:text/html,hi",
            "tel:+31200000000",
            "sms:123",
            "market://details?id=x",
            "java\tscript:alert(1)",
            "java\nscript:alert(1)",
            "https://",
            "http:/no-host",
            "",
        )) {
            assertFalse(link, AssistantLinks.isAllowed(link) && AssistantLinks.target(link, server) != null)
            assertNull(link, AssistantLinks.target(link, server))
        }
    }

    @Test fun allowsWhatAnswersLink() {
        assertTrue(AssistantLinks.isAllowed("/mail/t/th_1"))
        assertTrue(AssistantLinks.isAllowed("https://github.com"))
        assertTrue(AssistantLinks.isAllowed("HTTP://example.com"))
        assertTrue(AssistantLinks.isAllowed("mailto:ada@example.com"))
    }
}
