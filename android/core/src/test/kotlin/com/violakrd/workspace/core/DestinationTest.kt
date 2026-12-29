package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DestinationTest {
    private fun to(link: String?) = Destination.parse(link)

    @Test fun `every address the server sends has a screen`() {
        assertEquals(Destination.Story(88), to("/?story=88"))
        assertEquals(Destination.SupportThread("t-1"), to("/?support=t-1"))
        assertEquals(Destination.Approvals, to("/?approvals=1"))
        assertEquals(Destination.Approvals, to("/clients-calendar/users?approvals=1"))
        assertEquals(Destination.Open(Area.Home), to("/?tool=stories"))
        assertEquals(Destination.Open(Area.Passwords), to("/?tool=password-manager"))
        assertEquals(Destination.Open(Area.LogoBrief), to("/?tool=logo-branding-brief"))
        assertEquals(Destination.Open(Area.SocialBrief), to("/clients-calendar/social-brief/admin/submissions"))
        assertEquals(Destination.Unknown, to("/clients-calendar/social-brief/b/cedar"))
        assertEquals(Destination.Reminders(), to("/clients-calendar/dashboard#reminder-overdue"))
        assertEquals(Destination.Open(Area.Reports), to("/clients-calendar/reports"))
        assertEquals(Destination.ProductionClient(4, "2026-12"), to("/clients-calendar/production-team/4?month=2026-12&page=1#production-row-5"))
        assertEquals(Destination.CalendarDay("2026-12-28"), to("https://workspace.violakrd.com/clients-calendar/calendar?date=2026-12-28"))
        assertEquals(Destination.ClientAssets(6), to("/clients-calendar/clients/6"))
        assertEquals(Destination.Story(3), to("/?destination=%2F%3Fstory%3D3"))
        assertEquals(Destination.Reminders("r12"), to("viola://reminder/r12"))
    }

    @Test fun `settings, search results and conversations have screens too`() {
        assertEquals(Destination.Open(Area.Telegram), to("/clients-calendar/settings/telegram"))
        assertEquals(Destination.Open(Area.Telegram), to("/clients-calendar/telegram"))
        assertEquals(Destination.Open(Area.CalendarSettings), to("/clients-calendar/settings"))
        assertEquals(Destination.Open(Area.ActivityLog), to("/clients-calendar/activity"))
        assertEquals(Destination.Open(Area.Production), to("/clients-calendar/production"))
        assertEquals(Destination.CalendarDay(null), to("/clients-calendar/tasks"))
        assertEquals(Destination.CalendarDay("2026-12-28", 41), to("/clients-calendar/calendar?task=41&date=2026-12-28"))
        assertEquals(Destination.Open(Area.Inbox), to("/?notifications=1"))
        assertEquals(Destination.Conversation("9"), to("/?conversation=9"))
        assertEquals(Destination.Open(Area.Inbox), to("/?destination=%2F%3Fnotifications%3D1"))
    }

    @Test fun `a reminder's address keeps which one it is`() {
        assertEquals(Destination.Reminders("r12"), to("/clients-calendar/dashboard#reminder-12"))
    }

    @Test fun `what search finds opens at the right place`() {
        val task = Finding("task-41", "Cedar Cafe", "2026-12-28 · pending", "/clients-calendar/calendar?task=41", "Calendar")
        assertEquals(Destination.CalendarDay("2026-12-28", 41), to(task.link))
        assertEquals("/clients-calendar/calendar?task=41", task.copy(subtitle = " · pending").link)
        assertEquals(Destination.ClientAssets(6, "Brand Assets"), to("/?tab=assets&destination=%2Fclients-calendar%2Fclients%2F6%3Fsection%3DBrand%2520Assets"))
    }

    @Test fun `other addresses lead nowhere`() {
        for (link in listOf(null, "", "https://example.com/?story=1", "http://workspace.violakrd.com/?story=1", "javascript:alert(1)", "viola://reminder/r12/../x", "/?tool=unknown", "/api/keys", "//example.com/clients-calendar/users"))
            assertEquals(link, Destination.Unknown, to(link))
    }
}
