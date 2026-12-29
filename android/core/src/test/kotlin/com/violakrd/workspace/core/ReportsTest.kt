package com.violakrd.workspace.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReportsTest {
    private fun <T> props(name: String, type: KSerializer<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, WorkspaceJson.parseToJsonElement(Fixtures.text(name)).jsonObject.getValue("props"))

    @Test fun `the numbers of a month are read`() {
        val report = props("reports", ReportPage.serializer())
        assertEquals(7, report.lateWork)
        assertEquals(ReportPage.Designs(23, 17, 6), report.designs)
        assertEquals(ReportPage.Reels(20, 2, 9, 3, 11), report.reels)
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31), report.from to report.through)
        assertEquals(listOf("Blue Door Studio", "Cedar Cafe", "North Star Gym", "Quiet Corner Books"), report.clientPackages.map { it.name })
        assertEquals(listOf(true, false, false, false), report.clientPackages.map { it.isCovered })
        assertEquals(ReportPage.Package.Count(9, 10), report.clientPackages[1].reels)
        assertEquals(Triple(23, 14, 2), report.phases)
        assertEquals(31, report.timeline.size)
        assertEquals(LocalDate.of(2026, 12, 1), report.timeline[0].day)
        assertEquals("Cedar Cafe", report.recordings[0].name)
    }

    @Test fun `a person's tasks stand beside what they finished`() {
        val lana = props("reports", ReportPage.serializer()).people[0]
        assertEquals(ReportPage.Person("Lana Test", null, 12, 6, 18, 14), lana)
        assertEquals(0, lana.other)
    }

    @Test fun `the paper keeps the server's order and its words for the days`() {
        val page = WorkspaceJson.decodeFromString(ReportPage.serializer(), """{"packageMonth":"01 Dec 2026 – 31 Dec 2026","packageProgress":[{"id":1,"name":"Late","progress":10,"hasPackage":true},{"id":2,"name":"Full","progress":100,"hasPackage":true}]}""")
        assertEquals("01 Dec 2026 – 31 Dec 2026", page.packageMonth)
        assertEquals(listOf(1, 2), page.printedPackages.map { it.id })
        assertEquals(listOf(2, 1), page.clientPackages.map { it.id })
    }

    @Test fun `the table of filmed videos is only for the office`() {
        fun may(type: AccountType) = Access(Account(1, "a@example.com", "A", accountType = type)).canExportProduction
        assertEquals(listOf(true, false, false), listOf(AccountType.SuperAdmin, AccountType.Client, AccountType.Production).map(::may))
    }

    @Test fun `the chosen client can be a number, a text or nothing`() {
        fun chosen(value: String) = WorkspaceJson.decodeFromString(ReportPage.serializer(), """{"productionReport":{"filters":{"client_id":$value}}}""").clientId
        assertEquals(listOf(4, 4, null, null), listOf(chosen("4"), chosen("\"4\""), chosen("\"\""), chosen("null")))
    }

    @Test fun `late work can be narrowed to one person and one client`() {
        val page = props("late-work", LateWorkPage.serializer())
        assertEquals(listOf(61, 62, 71, 72), page.shown(true, null, null).map { it.id })
        assertEquals(listOf(61, 62, 73), page.shown(false, 9, null).map { it.id })
        assertEquals(listOf(61, 73), page.shown(false, 9, 1).map { it.id })
        assertEquals(listOf("Karo Test", "Lana Test", "Rona Test"), page.people.map { it.name })
        assertEquals(listOf("Blue Door Studio", "Cedar Cafe"), page.clients.map { it.name })
        assertNull(page.tasks.last().due)
        assertTrue(page.tasks[0].due == LocalDate.of(2026, 11, 24))
    }
}
