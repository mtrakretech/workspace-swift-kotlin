package com.violakrd.workspace.core

public enum class ToolGroup { Workspace, Clients, Admin, ComingSoon }

/** The cards on the Tools screen. [id] is the server's name for the card, used for the shared order and for badges. */
public enum class Tool(public val id: String, public val title: String, public val group: ToolGroup, public val area: Area?) {
    WorkTimer("Work Timer", "Work Timer", ToolGroup.Workspace, Area.WorkTimer),
    Inspiration("Inspiration", "Inspiration", ToolGroup.Workspace, Area.Inspiration),
    Passwords("tool:password-manager", "Password Manager", ToolGroup.Workspace, Area.Passwords),
    MonthlyReport("tool:monthly-report", "Monthly Report", ToolGroup.Clients, Area.MonthlyReport),
    ClientAssets("Client Assets", "Client Assets", ToolGroup.Workspace, Area.ClientAssets),
    Notes("Notes", "Notes", ToolGroup.Workspace, Area.Notes),
    LogoBrief("tool:logo-branding-brief", "Logo Branding Brief", ToolGroup.Clients, Area.LogoBrief),
    SocialBrief("tool:social-media-brief", "Social Media Brief", ToolGroup.Clients, Area.SocialBrief),
    Services("shortcut:services", "Viola Services", ToolGroup.Workspace, Area.Services),
    Packages("shortcut:packages", "Viola Packages", ToolGroup.Workspace, Area.Packages),
    Support("shortcut:support", "Support", ToolGroup.Workspace, Area.Support),
    Feedback("shortcut:feedback", "Feedback", ToolGroup.Clients, Area.Feedback),
    LiveSponsor("shortcut:sponsor", "Live Sponsor", ToolGroup.Clients, Area.LiveSponsor),
    BrandingPresentation("tool:brand-presentation", "Branding Presentation", ToolGroup.Admin, Area.BrandingPresentation),
    FontStudio("tool:font-name", "Font", ToolGroup.Admin, Area.FontStudio),
    BioLink("Bio Link", "Create Bio Link", ToolGroup.Admin, Area.BioLink),
    Portfolio("shortcut:portfolio", "Portfolio", ToolGroup.ComingSoon, null),
    Team("shortcut:team", "Meet the Team", ToolGroup.ComingSoon, null),
    Jobs("shortcut:jobs", "Jobs", ToolGroup.ComingSoon, null),
}

/** What one person sees on the Tools screen, in the order an administrator chose for everyone. */
public fun toolsFor(access: Access, sharedOrder: List<String> = emptyList()): Map<ToolGroup, List<Tool>> {
    val positions = (listOf(Tool.WorkTimer.id, Tool.Inspiration.id) + sharedOrder + Tool.entries.map { it.id })
        .distinct().withIndex().associate { (index, id) -> id to index }
    return Tool.entries
        .filter { it.area == null || access.canOpen(it.area) }
        // For a manager, Bio Link is an ordinary card and not an administrator's one.
        .groupBy { if (it == Tool.BioLink && !access.isAdmin) ToolGroup.Workspace else it.group }
        .mapValues { (group, tools) ->
            if (group == ToolGroup.Workspace || group == ToolGroup.Clients) tools.sortedBy { positions.getValue(it.id) } else tools
        }
        .toSortedMap()
}

/** The order to save after an administrator moved a card. Cards they cannot see now keep their place. */
public fun movedToolOrder(sharedOrder: List<String>, moved: Tool, to: Tool): List<String> {
    val full = (listOf(Tool.WorkTimer.id, Tool.Inspiration.id) + sharedOrder + Tool.entries.map { it.id }).distinct().toMutableList()
    val target = full.indexOf(to.id)
    full.remove(moved.id)
    full.add(target.coerceAtMost(full.size), moved.id)
    return full
}
