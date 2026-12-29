package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One person of each kind, and what each may open. */
class AccessTest {
    private val admin = Access(account(AccountType.SuperAdmin, "super-admin"))
    private val client = Access(account(AccountType.Client, "client", permissions = listOf("workspace-reports-view", "workspace-assets-download")))
    private val staff = Access(account(AccountType.Employee, "viola-staff"))
    private val manager = Access(account(AccountType.Employee, "manager", permissions = listOf("view-production-team", "workspace-spaces", "workspace-reports-view", "workspace-assets-download", "workspace-inspiration")))
    private val writer = Access(account(AccountType.Employee, "content-writer", permissions = listOf("view-production-team", "workspace-spaces", "edit-settings")))
    private val designer = Access(account(AccountType.Employee, "designer", permissions = listOf("view-production-team", "workspace-spaces", "workspace-developer")))
    private val production = Access(account(AccountType.Production, "production-team"))

    private fun who(area: Area) = listOf("admin" to admin, "client" to client, "staff" to staff, "manager" to manager, "writer" to writer, "designer" to designer, "production" to production)
        .filter { it.second.canOpen(area) }.map { it.first }

    @Test fun `an administrator opens everything`() = assertEquals(Area.entries, Area.entries.filter(admin::canOpen))

    @Test fun `each area opens for the right people`() {
        val everyone = listOf("admin", "client", "staff", "manager", "writer", "designer", "production")
        for (area in listOf(Area.Home, Area.Calendar, Area.Reports, Area.Tools, Area.Profile, Area.Assistant, Area.Notes, Area.Support)) assertEquals(area.name, everyone, who(area))
        assertEquals(listOf("admin", "staff", "manager", "writer", "designer", "production"), who(Area.Production))
        assertEquals(listOf("admin", "staff", "manager", "writer"), who(Area.Spaces))
        assertEquals(listOf("admin", "staff"), who(Area.Passwords))
        assertEquals(listOf("admin", "staff"), who(Area.Inspiration))
        assertEquals(listOf("admin", "staff", "manager"), who(Area.WorkTimer))
        assertEquals(listOf("admin", "manager"), who(Area.TeamAttendance))
        assertEquals(listOf("admin", "manager"), who(Area.BioLink))
        assertEquals(listOf("admin", "client", "staff", "manager"), who(Area.LiveSponsor))
        assertEquals(listOf("admin", "client", "staff", "manager"), who(Area.ClientAssets))
        assertEquals(listOf("admin", "writer"), who(Area.CalendarSettings))
        for (area in listOf(Area.LateWork, Area.Users, Area.Roles, Area.FontStudio, Area.BrandingPresentation, Area.Announcements, Area.Storage)) assertEquals(area.name, listOf("admin"), who(area))
    }

    @Test fun `adding tasks`() {
        assertEquals(listOf(true, false, true, true, true, false, false), listOf(admin, client, staff, manager, writer, designer, production).map { it.canCreateTasks })
        assertFalse(client.seesTeamDetails)
    }

    @Test fun `a listed permission does not open the developer tools`() {
        assertFalse(designer.can("workspace-developer"))
        assertTrue(admin.can("workspace-developer"))
    }

    @Test fun `tools follow the shared order and hide what is not allowed`() {
        val order = listOf("Notes", "Client Assets")
        assertEquals(
            listOf(Tool.WorkTimer, Tool.Inspiration, Tool.Notes, Tool.ClientAssets, Tool.Passwords),
            toolsFor(admin, order).getValue(ToolGroup.Workspace).take(5),
        )
        assertEquals(listOf(Tool.BrandingPresentation, Tool.FontStudio, Tool.BioLink), toolsFor(admin).getValue(ToolGroup.Admin))
        assertFalse(ToolGroup.Admin in toolsFor(manager))
        assertTrue(Tool.BioLink in toolsFor(manager).getValue(ToolGroup.Workspace))
        assertFalse(Tool.WorkTimer in toolsFor(client).getValue(ToolGroup.Workspace))
    }

    @Test fun `moving a card keeps the hidden ones in place`() {
        val moved = movedToolOrder(emptyList(), Tool.Notes, Tool.Passwords)
        assertEquals(listOf("Work Timer", "Inspiration", "Notes", "tool:password-manager"), moved.take(4))
        assertEquals(Tool.entries.size, moved.size)
    }

    @Test fun `tasks on a space are changed by those the server lets`() {
        assertTrue(Access(account(AccountType.Employee, "manager", permissions = listOf("edit-tasks"))).canEditBoardTasks)
        assertFalse(manager.canEditBoardTasks)
        assertFalse(Access(account(AccountType.Employee, "designer", permissions = listOf("edit-tasks"))).canEditBoardTasks)
        assertFalse(Access(account(AccountType.Production, "production-team", permissions = listOf("edit-tasks"))).canEditBoardTasks)
    }
}
