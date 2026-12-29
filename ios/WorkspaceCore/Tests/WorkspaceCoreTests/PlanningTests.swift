import Foundation
import Testing
@testable import WorkspaceCore

struct PlanningTests {
    /// The fields of a form as `name=value`, a file as `name=<its name>`.
    private func fields(_ form: FormBody) -> [String] {
        String(decoding: form.data, as: UTF8.self).components(separatedBy: "--\(form.boundary)").dropFirst().dropLast().map { part in
            let name = part.firstMatch(of: /name="([^"]*)"/).map { String($0.1) } ?? "?"
            if let file = part.firstMatch(of: /filename="([^"]*)"/) { return "\(name)=<\(file.1)>" }
            return "\(name)=\(part.components(separatedBy: "\r\n\r\n").dropFirst().joined().trimmingCharacters(in: .newlines))"
        }
    }

    @Test func aRepeatedTaskIsPlannedOnEachOfItsWeekdaysInItsMonth() {
        var plan = WorkPlan(on: Day(2026, 12, 28), clientId: 3, workTypeId: 1)
        plan.assignee = .role(4)
        plan.rows[0].weekdays = [2]
        plan.rows[0].notes = " Winter "
        plan.rows[0].links = ["", " https://example.com/a "]
        plan.rows[0].files = [Upload(name: "a.jpg", type: "image/jpeg", data: Data([1]))]
        #expect(plan.count == 4 && plan.problem == nil)
        let sent = fields(plan.form())
        #expect(sent.prefix(2) == ["client_id=3", "role_id=4"])
        #expect(sent.filter { $0.contains("scheduled_date") } == ["07", "14", "21", "28"].enumerated().map { "tasks[\($0)][scheduled_date]=2026-12-\($1)" })
        #expect(
            Array(sent[2 ..< 8]) == [
                "tasks[0][work_type_id]=1", "tasks[0][task_mode]=post", "tasks[0][scheduled_date]=2026-12-07", "tasks[0][notes]=Winter",
                "tasks[0][files][0]=<a.jpg>", "tasks[0][links][0]=https://example.com/a"
            ])
    }

    @Test func workWithTwoDaysSendsBothAndDoesNotRepeat() {
        var row = WorkPlan.Row(Day(2026, 12, 28), workTypeId: 1)
        row.days.mode = .both
        row.days.prepare = Day(2026, 12, 26)
        row.weekdays = [1, 2]
        #expect(!row.canRepeat && row.planned == [row.days])
        var plan = WorkPlan(on: Day(2026, 12, 28), clientId: 3)
        plan.rows = [row]
        #expect(fields(plan.form()).contains("tasks[0][prepare_date]=2026-12-26"))
        #expect(!fields(plan.form()).contains { $0.contains("production_date") })
    }

    @Test func aPlanSaysWhatIsMissing() {
        var plan = WorkPlan(on: Day(2026, 12, 28))
        #expect(plan.problem == "Choose a client.")
        plan.clientId = 1
        #expect(plan.problem == "Choose a person or a role.")
        plan.assignee = .person(7)
        #expect(plan.problem == "Choose what kind of work it is.")
        plan.rows[0].workTypeId = 1
        #expect(plan.problem == nil)
        plan.rows[0].links = ["javascript:alert(1)"]
        #expect(plan.problem?.hasPrefix("javascript:alert(1) is not a web address") == true)
        plan.rows[0].links = []
        plan.rows[0].weekdays = Set(1 ... 7)
        #expect(plan.count == 31 && plan.problem == nil)
        plan.rows.append(plan.rows[0])
        #expect(plan.problem == "At most 50 tasks at once. Choose fewer weekdays.")
    }

    @Test func anEditStartsAsTheTaskIsAndSendsOnlyChangedSpaceNotes() throws {
        let task = try JSONDecoder().decode(
            WorkspaceTask.self,
            from: Data(
                """
                {"id":102,"user_id":7,"client_id":2,"scheduled_date":"2026-12-27T21:00:00.000000Z","prepare_date":"2026-12-26T21:00:00.000000Z","task_mode":"both",
                 "notes":"Old","work_type":{"id":1,"name":"Design","slug":"post"},"references":[{"id":9,"kind":"link","name":"a","url":"https://example.com"}],
                 "space_nodes":[{"id":50,"kind":"note","content":"One"},{"id":51,"kind":"list","content":"Two"},{"id":52,"kind":"file","file_name":"x.pdf"}]}
                """.utf8))
        var edit = WorkEdit(task, today: Day(2026, 1, 1))
        #expect(edit.problem == nil && edit.days.post == Day(2026, 12, 28) && edit.days.prepare == Day(2026, 12, 27))
        edit.spaceNotes[51] = "Changed"
        edit.removed = [9]
        #expect(
            fields(edit.form()) == [
                "_method=put", "user_id=7", "client_id=2", "work_type_id=1", "task_mode=both", "scheduled_date=2026-12-28", "prepare_date=2026-12-27", "notes=Old",
                "removed_references[0]=9", "space_notes[0][id]=51", "space_notes[0][content]=Changed"
            ])
    }

    @Test func aReminderIsSentInErbilTimeAndAnOldOneMayKeepItsTime() throws {
        let draft = try JSONDecoder().decode(
            ReminderDraft.self,
            from: Data(
                """
                {"reminder":{"id":4,"client_id":null,"subject_name":"Dentist","note":"Call","date":"2026-12-28","time":"15:00","user_ids":[7,8]},"clients":[],"employees":[{"id":7,"name":"Rona Test"}],"can_assign":true}
                """.utf8))
        var plan = draft.plan
        let later = try #require(ErbilTime.moment("2026-12-28 16:00:00"))
        #expect(plan.problem(at: later, canAssign: true) == nil)
        #expect(
            plan.body(canAssign: true) == [
                "client_id": .null, "subject_name": .string("Dentist"), "note": .string("Call"), "date": .string("2026-12-28"), "time": .string("15:00"),
                "user_ids": .list([.int(7), .int(8)])
            ])
        plan.at = later.addingTimeInterval(-60)
        #expect(plan.problem(at: later, canAssign: true) == "Choose a time that is still to come.")
        #expect(plan.body(canAssign: false)["user_ids"] == nil)
        plan.people = []
        #expect(plan.problem(at: later, canAssign: true) == "Choose who to remind.")
    }

    @Test func extraWorkIsForAClientOrAName() {
        var extra = ExtraWork(on: Day(2026, 12, 30))
        #expect(extra.problem == "Choose a client or type a name.")
        extra.name = " New shop "
        extra.isReel = true
        #expect(extra.problem == nil)
        #expect(fields(extra.form()) == ["external_name=New shop", "kind=reel", "date=2026-12-30", "notes="])
    }

    @Test func onlyStaffAndAdministratorsMoveOrDeleteTheWorkOfOthers() throws {
        let task = try JSONDecoder().decode(WorkspaceTask.self, from: Data(#"{"id":1,"user_id":7}"#.utf8))
        func access(_ id: Int, _ role: String, _ permissions: [String] = [], _ type: AccountType = .employee) -> Access {
            Access(Account(id: id, accountType: type, roles: [role], permissions: permissions))
        }
        #expect(access(1, "viola-staff").canDelete(task) && access(1, "super-admin", [], .superAdmin).canDelete(task))
        #expect(!access(1, "manager", ["delete-tasks"]).canDelete(task) && access(7, "manager", ["delete-tasks"]).canDelete(task))
        #expect(!access(7, "designer").canDelete(task) && !access(7, "client", ["delete-tasks"], .client).canDelete(task))
        #expect(!access(7, "designer").canNoteWhenFinishing && !access(7, "production-team").canNoteWhenFinishing && access(7, "viola-staff").canNoteWhenFinishing)
        #expect(access(1, "viola-staff").canReassignTasks && !access(7, "manager").canReassignTasks)
    }
}
