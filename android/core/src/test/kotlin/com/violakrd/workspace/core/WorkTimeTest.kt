package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WorkTimeTest {
    private val day = LocalDate.of(2026, 12, 28)
    private fun <T> read(name: String, type: kotlinx.serialization.KSerializer<T>): T = WorkspaceJson.decodeFromString(type, Fixtures.text(name))

    @Test fun `the timer goes on only while the person is there`() {
        assertEquals(130, WorkDay.seconds(100, true, 1_000, 31_000))
        assertEquals(100, WorkDay.seconds(100, false, 1_000, 31_000))
        // A phone whose clock was set back never takes time away.
        assertEquals(100, WorkDay.seconds(100, true, 31_000, 1_000))
        assertEquals("10:07:12 AM", WorkDay.punch("2026-12-28T10:07:12"))
        assertEquals("6:30 PM", WorkDay.punch("2026-12-28T18:30:00"))
        assertNull(WorkDay.punch(null))
    }

    @Test fun `no record is not the same as no time`() {
        val team = read("attendance-team", TeamDay.serializer()).items
        assertEquals(listOf(true, true, false, false), team.map { it.hasRecord })
        assertEquals(listOf("Rona Test"), team.filter { it.onLeave }.map { it.name })
    }

    @Test fun `a managed day names everyone and says what can be edited`() {
        val page = read("attendance-manage", ManagedDay.serializer())
        assertEquals("8h 35m", page.records[1].total)
        assertEquals("Lana Test", page.name("8"))
        assertEquals("Former employee", page.name("99"))
        assertEquals(listOf(true, false), page.corrections.map { it.canEdit })
        assertEquals("Correct arrival and departure", page.corrections[0].title)
    }

    @Test fun `a correction sends what its kind needs`() {
        val draft = CorrectionDraft(start = day, reason = " Clock was off ")
        assertEquals("Choose an employee.", draft.problem)
        val times = draft.copy(employee = "8", checkIn = "10:00", checkOut = "18:00:30")
        assertNull(times.problem)
        assertEquals("""{"employee_id":"8","kind":"times","start":"2026-12-28","end":"2026-12-28","friday":false,"minutes":null,"check_in":"10:00","check_out":"18:00:30","reason":"Clock was off"}""", times.body().toString())
        assertEquals("Write the arrival like 10:00.", times.copy(kind = CorrectionKind.Schedule, checkIn = "10:00:05").problem)
        val hours = draft.copy(employee = "8", kind = CorrectionKind.Hours, hours = "7.5", friday = true, end = day.plusDays(1))
        assertEquals("""{"employee_id":"8","kind":"hours","start":"2026-12-28","end":"2026-12-29","friday":true,"minutes":450,"reason":"Clock was off"}""", hours.body().toString())
        assertEquals("Write the hours, up to 16.", hours.copy(hours = "17").problem)
        val parts = draft.copy(employee = "8", kind = CorrectionKind.Intervals, end = day.plusDays(4), intervals = listOf("10:00" to "12:00", "13:00" to "18:00"))
        assertNull(parts.problem)
        assertTrue(""""end":"2026-12-28"""" in parts.body().toString())
        assertTrue(""""intervals":[{"start":"10:00","end":"12:00"},{"start":"13:00","end":"18:00"}]""" in parts.body().toString())
        val scan = draft.copy(employee = "8", kind = CorrectionKind.Ignore, timestamp = "2026-12-28T10:07:12")
        assertNull(scan.problem)
        assertFalse(scan.copy(timestamp = "10:07").problem == null)
    }

    @Test fun `an edit keeps the time that was left empty`() {
        val edit = CorrectionEdit(read("attendance-manage", ManagedDay.serializer()).corrections[0], checkOut = "18:45", reason = "Later")
        assertNull(edit.problem)
        assertEquals("""{"action":"edit-times","id":4,"reason":"Later","check_out":"18:45"}""", edit.body().toString())
        assertEquals("Write the reason.", edit.copy(reason = " ").problem)
    }

    @Test fun `leave needs a person, days in order and minutes`() {
        val leave = LeaveDraft("9", start = day)
        assertNull(leave.problem)
        assertEquals("""{"employee_id":"9","type":"Paid leave","start":"2026-12-28","end":"2026-12-28","minutes":480,"note":""}""", leave.body().toString())
        assertEquals("Write the minutes for each day, up to 1440.", leave.copy(minutes = "1441").problem)
        assertEquals("The last day is before the first one.", leave.copy(end = day.minusDays(1)).problem)
    }

    @Test fun `messages and requests stand in one conversation`() {
        val requests = read("attendance-requests", RequestPage.serializer())
        val chat = read("attendance-chat", StaffChat.serializer())
        assertTrue(requests.reviewer)
        assertEquals(2, requests.items.lastPage)
        assertEquals(listOf("m1", "m2"), talk(chat.messages, requests.items.data).map { it.key }.take(2))
        assertEquals(RequestStatus.Pending, (talk(chat.messages, requests.items.data).last() as TalkEntry.Asked).request.status)
        assertEquals("2026-12-28 · 10:20 AM", requests.items.data[0].days)
        assertEquals("2026-12-28 to 2026-12-29", requests.items.data[1].days)
        assertEquals(1, read("attendance-thread", RequestThread.serializer()).messages.size)
    }

    @Test fun `a punch needs a photo and leave needs a day that is still to come`() {
        val photo = Upload("a.jpg", "image/jpeg", 3) { byteArrayOf(1, 2, 3).inputStream() }
        val draft = RequestDraft(firstDay = day, words = "Outside")
        assertNull(draft.problem(day))
        assertEquals("The first day is over already.", draft.problem(day.plusDays(1)))
        assertEquals("The last day is before the first day.", draft.copy(lastDay = day.minusDays(1)).problem(day))
        assertEquals("Take a photo as proof.", draft.copy(kind = RequestKind.CheckIn).problem(day))
        fun sent(draft: RequestDraft) = okio.Buffer().also { draft.body().writeTo(it) }.readUtf8()
        // The server refuses a photo with leave, and a punch belongs to now.
        sent(draft.copy(firstDay = day.plusDays(3), lastDay = day.plusDays(5), photo = photo)).let {
            assertTrue(it.substringAfter("start_date").substringBefore("--").contains("${day.plusDays(3)}"))
            assertTrue(it.substringAfter("end_date").substringBefore("--").contains("${day.plusDays(5)}"))
            assertFalse("proof" in it)
        }
        sent(draft.copy(kind = RequestKind.CheckOut, photo = photo)).let { assertTrue("check_out" in it); assertTrue("attendance-proof.jpg" in it); assertFalse("end_date" in it || "start_date" in it) }
    }

    @Test fun `a written time is read with AM or PM, and what is no time stays unread`() {
        assertEquals(listOf("12:00 AM", "10:07 AM", "12:30 PM", "6:00:05 PM"), listOf("00:00", "10:07:00", "12:30", "18:00:05").map(WorkDay::clock))
        assertEquals(listOf(null, null, null, null), listOf("", "18", "25:00", null).map(WorkDay::clock))
    }
}
