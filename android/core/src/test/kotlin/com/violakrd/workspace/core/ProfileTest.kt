package com.violakrd.workspace.core

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ProfileTest {
    @Test fun `a profile is sent the way the server keeps it`() {
        val draft = ProfileDraft(" Rona Test ", "@Rona.T", "", " 0750 ")
        assertEquals("""{"name":"Rona Test","email":"rona@example.com","username":"rona.t","job_title":null,"phone":"0750"}""", draft.body("Rona@Example.com ").toString())
        assertTrue(""""email_code":"123456"""" in draft.body("new@example.com", "123456").toString())
        assertNull(draft.problem(UsernameState.Free))
        assertNull(draft.copy(username = "").problem(UsernameState.Same))
        assertEquals("Write your name.", draft.copy(name = " ").problem(UsernameState.Free))
        assertEquals("That username is already in use.", draft.problem(UsernameState.Taken))
        assertEquals("Choose a username with at least 4 valid characters.", draft.copy(username = "abc").problem(UsernameState.Invalid))
        assertFalse(ProfileDraft.isUsername("ڕۆنا123"))
    }

    @Test fun `a new password is checked before it is sent`() {
        assertEquals("Please enter your current password.", PasswordDraft().problem)
        assertEquals("Enter a new password.", PasswordDraft("old").problem)
        assertEquals("New password and confirmation do not match.", PasswordDraft("old", "abcd", "abce").problem)
        assertNull(PasswordDraft("old", "abcd", "abcd").problem)
        assertEquals(listOf(0 to "Weak", 1 to "Weak", 1 to "Good", 2 to "Strong", 3 to "Strong"), listOf(0, 5, 8, 12, 14).map { PasswordDraft(fresh = "x".repeat(it)).let { one -> one.strength to one.strengthWords } })
    }

    @Test fun `reminders are told apart by whom they are for`() {
        val page = Fixtures.read("reminder-history", ReminderHistory.serializer())
        assertEquals(listOf("r41", "t12", "h30", "h29", "h28"), page.forThem.map { it.key })
        assertEquals(listOf("r44"), page.forOthers.map { it.key })
        assertEquals(listOf("h30", "h28"), page.forThem.filter { ReminderFilter.Done.takes(it.status) }.map { it.key })
        assertEquals(listOf("You", "Karo Test", "Someone who left"), listOf(page.forThem[1].setBy, page.forThem[0].setBy, page.forThem[2].setBy).map { page.name(it, me = 7) })
        // An administrator who looks at this list is not Rona.
        assertEquals("Rona Test", page.name(page.forThem[1].setBy, me = 1))
        assertEquals("2 hours late", page.forThem[2].lateness)
        assertNull(page.forThem[0].lateness)
        assertEquals("on time", page.forThem[4].lateness)
    }

    @Test fun `screen time is measured against a day of work`() {
        val page = Fixtures.read("screen-time", ScreenTime.serializer())
        assertEquals("4:12:05", ScreenTime.words(page.seconds(page.items[0], ScreenTime.Period.Day)))
        assertEquals("111:45:00", ScreenTime.words(page.items[0].monthSeconds))
        assertEquals(0.525f, page.share(page.items[0], ScreenTime.Period.Day), 0.001f)
        assertEquals(1f, page.share(page.items[0], ScreenTime.Period.Month), 0f)
        assertEquals(LocalDate.of(2026, 12, 1), page.since(ScreenTime.Period.Month))
    }

    @Test fun `sizes are short`() {
        val report = Fixtures.read("storage", StorageReport.serializer())
        assertEquals(listOf("5.5 GB", "700 MB", "1.5 KB", "Unavailable"), report.rows.map { StorageReport.size(it.bytes) })
        assertEquals("0 B", StorageReport.size(0))
    }

    @Test fun `time counts while somebody is there and stops five minutes after the last touch`() = runTest {
        val sent = mutableListOf<Triple<Long, Boolean, Boolean>>()
        val pulse = Pulse({ currentTime }) { active, flush -> sent += Triple(currentTime / 1000, active, flush) }
        val job = launch { pulse.run() }
        advanceTimeBy(130_001)
        assertEquals(listOf(0L, 60L, 120L), sent.map { it.first })
        assertTrue(sent.all { it.second && !it.third })
        sent.clear()
        advanceTimeBy(300_000)
        assertEquals(Triple(300L, false, true), sent.first { !it.second })
        assertTrue(sent.dropWhile { it.second }.all { !it.second })
        sent.clear()
        pulse.touch()
        advanceTimeBy(1)
        assertEquals(listOf(true to false), sent.map { it.second to it.third })
        job.cancel()
    }
}
