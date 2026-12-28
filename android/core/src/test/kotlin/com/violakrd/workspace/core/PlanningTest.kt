package com.violakrd.workspace.core

import okhttp3.MultipartBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

class PlanningTest {
    private val day = LocalDate.of(2026, 12, 28)

    /** The fields of a form as `name=value`, a file as `name=<its name>`. */
    private fun fields(body: MultipartBody): List<String> = body.parts.map { part ->
        val head = part.headers!!["Content-Disposition"]!!
        val name = Regex(" name=\"([^\"]*)\"").find(head)!!.groupValues[1]
        val file = Regex("filename=\"([^\"]*)\"").find(head)?.groupValues?.get(1)
        "$name=" + (file?.let { "<$it>" } ?: Buffer().also(part.body::writeTo).readUtf8())
    }

    private fun plan(vararg rows: WorkPlan.Row) = WorkPlan(3, WorkPlan.Assignee.Role(4), rows.toList())

    @Test fun `a repeated task is planned on each of its weekdays in its month`() {
        val file = Upload("a.jpg", "image/jpeg", 1) { byteArrayOf(1).inputStream() }
        val plan = plan(WorkPlan.Row(WorkDays(day), 1, " Winter ", listOf(file), listOf("", " https://example.com/a "), setOf(DayOfWeek.MONDAY)))
        assertEquals(4, plan.count)
        assertNull(plan.problem)
        val sent = fields(plan.body())
        assertEquals(listOf("client_id=3", "role_id=4"), sent.take(2))
        assertEquals(listOf("07", "14", "21", "28").mapIndexed { place, it -> "tasks[$place][scheduled_date]=2026-12-$it" }, sent.filter { "scheduled_date" in it })
        assertEquals(
            listOf(
                "tasks[0][work_type_id]=1", "tasks[0][task_mode]=post", "tasks[0][scheduled_date]=2026-12-07", "tasks[0][notes]=Winter",
                "tasks[0][files][0]=<a.jpg>", "tasks[0][links][0]=https://example.com/a",
            ),
            sent.subList(2, 8),
        )
    }

    @Test fun `work with two days sends both and does not repeat`() {
        val row = WorkPlan.Row(WorkDays(day, prepare = day.minusDays(2), mode = TaskMode.Both), 1, weekdays = setOf(DayOfWeek.MONDAY))
        assertFalse(row.canRepeat)
        assertEquals(listOf(row.days), row.planned)
        val sent = fields(plan(row).body())
        assertTrue("tasks[0][prepare_date]=2026-12-26" in sent)
        assertTrue(sent.none { "production_date" in it })
    }

    @Test fun `a plan says what is missing`() {
        val row = WorkPlan.Row(WorkDays(day), 1)
        assertEquals("Choose a client.", WorkPlan(rows = listOf(row)).problem)
        assertEquals("Choose a person or a role.", WorkPlan(1, rows = listOf(row)).problem)
        assertEquals("Choose what kind of work it is.", plan(row.copy(workTypeId = null)).problem)
        assertNull(plan(row).problem)
        assertTrue(plan(row.copy(links = listOf("javascript:alert(1)"))).problem!!.startsWith("javascript:alert(1) is not a web address"))
        val daily = row.copy(weekdays = DayOfWeek.entries.toSet())
        assertEquals(31, plan(daily).count)
        assertEquals("At most 50 tasks at once. Choose fewer weekdays.", plan(daily, daily).problem)
    }

    @Test fun `an edit starts as the task is and sends only changed space notes`() {
        val task = WorkspaceJson.decodeFromString(
            WorkspaceTask.serializer(),
            """
            {"id":102,"user_id":7,"client_id":2,"scheduled_date":"2026-12-27T21:00:00.000000Z","prepare_date":"2026-12-26T21:00:00.000000Z","task_mode":"both",
             "notes":"Old","work_type":{"id":1,"name":"Design","slug":"post"},"references":[{"id":9,"kind":"link","name":"a","url":"https://example.com"}],
             "space_nodes":[{"id":50,"kind":"note","content":"One"},{"id":51,"kind":"list","content":"Two"},{"id":52,"kind":"file","file_name":"x.pdf"}]}
            """,
        )
        val edit = WorkEdit.of(task, LocalDate.of(2026, 1, 1))
        assertNull(edit.problem)
        assertEquals(
            listOf(
                "_method=put", "user_id=7", "client_id=2", "work_type_id=1", "task_mode=both", "scheduled_date=2026-12-28", "prepare_date=2026-12-27", "notes=Old",
                "removed_references[0]=9", "space_notes[0][id]=51", "space_notes[0][content]=Changed",
            ),
            fields(edit.copy(spaceNotes = edit.spaceNotes + (51 to "Changed"), removed = setOf(9)).body()),
        )
    }

    @Test fun `a reminder is sent in Erbil time and an old one may keep its time`() {
        val plan = WorkspaceJson.decodeFromString(
            ReminderDraft.serializer(),
            """{"reminder":{"id":4,"client_id":null,"subject_name":"Dentist","note":"Call","date":"2026-12-28","time":"15:00","user_ids":[8,7]},"clients":[],"employees":[{"id":7,"name":"Rona Test"}],"can_assign":true}""",
        ).plan
        val later = Instant.parse("2026-12-28T13:00:00Z")
        assertEquals(Instant.parse("2026-12-28T12:00:00Z"), plan.at)
        assertNull(plan.problem(later, canAssign = true))
        assertEquals("""{"client_id":null,"subject_name":"Dentist","note":"Call","date":"2026-12-28","time":"15:00","user_ids":[7,8]}""", plan.body(canAssign = true).toString())
        assertEquals("Choose a time that is still to come.", plan.copy(time = plan.time.plusMinutes(59)).problem(later, canAssign = true))
        assertFalse("user_ids" in plan.body(canAssign = false))
        assertEquals("Choose who to remind.", plan.copy(people = emptySet()).problem(later, canAssign = true))
    }

    @Test fun `extra work is for a client or a name`() {
        val extra = ExtraWork(day)
        assertEquals("Choose a client or type a name.", extra.problem)
        assertEquals(listOf("external_name=New shop", "kind=reel", "date=2026-12-28", "notes="), fields(extra.copy(name = " New shop ", isReel = true).body()))
    }

    @Test fun `only staff and administrators move or delete the work of others`() {
        val task = WorkspaceTask(1, userId = 7)
        fun access(id: Int, role: String, permission: String? = null, type: AccountType = AccountType.Employee) =
            Access(Account(id, "a@example.com", "", roles = listOf(role), permissions = listOfNotNull(permission), accountType = type))
        assertTrue(access(1, "viola-staff").canDelete(task) && access(1, "super-admin", type = AccountType.SuperAdmin).canDelete(task))
        assertTrue(!access(1, "manager", "delete-tasks").canDelete(task) && access(7, "manager", "delete-tasks").canDelete(task))
        assertTrue(!access(7, "designer").canDelete(task) && !access(7, "client", "delete-tasks", AccountType.Client).canDelete(task))
        assertTrue(!access(7, "designer").canNoteWhenFinishing && !access(7, "production-team").canNoteWhenFinishing && access(7, "viola-staff").canNoteWhenFinishing)
        assertTrue(access(1, "viola-staff").canReassignTasks && !access(7, "manager").canReassignTasks)
    }
}
