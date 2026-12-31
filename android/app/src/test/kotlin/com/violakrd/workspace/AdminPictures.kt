package com.violakrd.workspace

import androidx.compose.runtime.Composable
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.admin.*
import com.violakrd.workspace.ui.planning.FormBody
import com.violakrd.workspace.ui.profile.ProfilePage
import com.violakrd.workspace.ui.shell.Tab
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@Serializable private data class Props<T>(val props: T)

/** The pages for administrators. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1300dp-xhdpi", application = android.app.Application::class)
class AdminPictures : Pictures() {
    private fun <T> page(name: String, type: KSerializer<T>): T = read(name, Props.serializer(type)).props
    private fun settings(name: String, title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = picture(name, Tab.Profile) { ProfilePage(title, null, {}, content) }
    private fun form(name: String, title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = picture(name, Tab.Profile) { FormBody(title, "Save", null, false, {}, {}, content) }

    private val users get() = page("users", UsersPage.serializer())
    private val none = UsersActions()
    @Test fun users() = picture("f16-users", Tab.Profile) { UsersContent(users, null, UsersView(), none) }
    @Test fun usersClients() = picture("f16-users-clients", Tab.Profile) { UsersContent(users.copy(users = users.users.filter { !it.needsApproval }), "You're offline.", UsersView(clients = true), none) }
    @Test fun usersOffline() = picture("f16-users-offline", Tab.Profile) { UsersContent(null, "You're offline.", UsersView(), none) }
    @Test @Config(fontScale = 1.6f) fun usersLarge() = picture("f16-users-large-text", Tab.Profile) { UsersContent(users, null, UsersView(), none) }
    @Test fun `how much a phone keeps`() = form("f16-user-phone", "Edit account") { PhonePart(PhoneLimit(50)) {}; PhonePart(PhoneLimit(30)) {}; PhonePart(PhoneLimit(PhoneLimit.OWN, "1200")) {} }
    @Test fun userForm() = users.users.first { it.id == 12 }.let { user -> form("f16-user-form", "Edit account") { UserFields(UserDraft(user).copy(roles = setOf(3)), users, user, listOf(FingerprintPerson("101", "Karo")), null, null, {}) {}; AdPagesPart(AdPages(listOf(AdPage("1", "Cafe Sample", "cafe.sample")), listOf("1")), false) {} } }

    private val roles get() = page("roles", RolesPage.serializer())
    @Test fun roles() = picture("f16-roles", Tab.Profile) { RolesContent(roles, null, RolesActions(), open = 5) }
    @Test fun roleForm() = form("f16-role-form", "Edit role") { RoleFields(RoleDraft(roles.roles.first { it.id == 5 }), roles.permissions) {} }

    private val log get() = page("activity-log", ActivityPage.serializer())
    private val activity get() = ActivityState(log.logs.items, true, people = log.users, categories = log.categories)
    @Test fun activity() = picture("f16-activity", Tab.Profile) { ActivityContent(activity, ActivityActions()) }
    @Test @Config(qualifiers = "w412dp-h1900dp-xhdpi") fun activityOpen() = picture("f16-activity-open", Tab.Profile) { ActivityContent(activity.copy(filter = ActivityFilter(from = LocalDate.of(2026, 12, 1).atStartOfDay(), person = 7)), ActivityActions(), open = 90, filters = true) }
    @Test fun activityEmpty() = picture("f16-activity-empty", Tab.Profile) { ActivityContent(ActivityState(emptyList()), ActivityActions()) }
    @Test @Config(fontScale = 1.6f) fun activityLarge() = picture("f16-activity-large-text", Tab.Profile) { ActivityContent(activity, ActivityActions()) }

    @Test fun calendar() = settings("f16-calendar-settings", "Calendar settings") { CalendarFields(page("calendar-settings", CalendarLook.serializer()), {}) {} }
    @Test fun seo() = settings("f16-seo", "SEO Viola") { SeoFields(read("seo", SeoSettings.serializer()), null, null, {}, {}) {} }
    private fun mail(name: String, part: Int) = settings(name, "Email & access") { MailFields(read("mail-settings", MailPage.serializer()).settings, "", part, "karo@example.com", false, {}, {}, {}) {}; SaveRow("Save email settings", true, false, null, {}) {} }
    @Test fun mail() = mail("f16-mail", 0)
    @Test fun mailTemplates() = mail("f16-mail-templates", 2)
    @Test @Config(qualifiers = "w412dp-h2100dp-xhdpi") fun branding() = settings("f16-branding", "Workspace branding") { BrandFields(read("branding", WorkspaceBrand.serializer()), false, {}) {} }
    @Test @Config(qualifiers = "w412dp-h1800dp-xhdpi") fun appearance() = settings("f16-appearance", "Appearance & content") { LookFields("calendar", SectionLook(background = "#101418", text = "#6b6f75", opacity = 90, title = "Our plan", usesPalette = true, tokens = mapOf("--sample-color" to "#ff8800"), copy = mapOf("copy-0123456789ab" to "New task")), {}) {} }

    @Test fun write() = settings("f16-announcement", "Announcements") { WriteFields(AnnouncementDraft(Audience.Employees, "کۆبوونەوەی هەفتانە", "سبەی کاتژمێر ١٠ لە ئۆفیس کۆدەبینەوە."), false, null, {}) {} }
    @Test fun sent() = settings("f16-announcements-sent", "Announcements") { SentList(read("announcements", AnnouncementList.serializer()).items, 22, read("announcement", AnnouncementDetails.serializer()), true, false, {}) {} }
    @Test fun daily() = settings("f16-daily-messages", "Announcements") { DailyFields(read("daily-messages", DailyMessages.serializer()).templates, true) {} }
    @Test fun reminders() = settings("f16-reminder-words", "Announcements") { ReminderWordFields(ReminderWords("بیرخستنەوە 🔔", "{client} · {note}")) {}; HealthPart(read("delivery-health", DeliveryHealth.serializer())) }
    @Test fun sounds() = settings("f16-sounds", "Announcements") { SoundList(listOf(TeamSound(0, "Default", url = "a"), TeamSound(3, "Bell", true, 2400, 211_680, "b")), 3, false, {}, {}, {}, {}) {} }

    private val telegram get() = page("telegram", TelegramPage.serializer())
    @Test @Config(qualifiers = "w412dp-h2300dp-xhdpi") fun telegramSetup() = settings("f16-telegram-setup", "Telegram") { SetupPart(telegram, TelegramSetup(telegram), Instant.parse("2026-12-29T09:00:00Z"), {}) {} }
    @Test fun telegramPlaces() = settings("f16-telegram-places", "Telegram") { PlacesPart(telegram, listOf(TelegramChat("-100555", "New group", "group")), false, {}, {}, {}) {} }
    @Test fun telegramLayouts() = settings("f16-telegram-layouts", "Telegram") { LayoutsPart(telegram) {} }
    @Test fun telegramPeople() = settings("f16-telegram-people", "Telegram") { PeoplePart(telegram.users, false, { _, _ -> }, { _, _ -> }) {} }
    @Test fun telegramLogs() = settings("f16-telegram-logs", "Telegram") { LogsPart(telegram, false, {}, {}) {} }
    @Test fun telegramEditor() = form("f16-telegram-editor", "Edit layout") { LayoutFields(TelegramLayout(3, "Production update", TelegramLayout.TABLE), TelegramLayout.NEW, TelegramPreview("🎬 <b>Production update</b>\n<b>Client:</b> Cafe Sample\n<pre>STATUS   | CURRENT\nEdited   | ✅</pre>"), null) {} }
}
