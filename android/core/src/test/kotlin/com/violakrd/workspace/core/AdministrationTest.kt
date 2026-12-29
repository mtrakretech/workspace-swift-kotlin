package com.violakrd.workspace.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdministrationTest {
    @Serializable private data class Page<T>(val props: T)
    private fun <T> page(name: String, type: kotlinx.serialization.KSerializer<T>): T = Fixtures.read(name, Page.serializer(type)).props

    private val users get() = page("users", UsersPage.serializer())

    @Test fun `people who wait stand apart from members and clients`() {
        assertEquals(listOf("New Person"), users.waiting.map { it.name })
        assertEquals(listOf(1, 7, 8), users.shown(clients = false, active = null, words = "").map { it.id })
        assertEquals(listOf(8), users.shown(clients = false, active = false, words = "").map { it.id })
        assertEquals(listOf(7), users.shown(clients = false, active = null, words = " RONA@ ").map { it.id })
        assertEquals(listOf(9), users.shown(clients = true, active = true, words = "").map { it.id })
        assertTrue(users.users.first { it.id == 1 }.isSuperAdmin)
    }

    @Test fun `a client's account holds no other role`() {
        val staff = UserDraft(name = "A", email = "a@example.com", password = "secret1", roles = setOf(3))
        val client = staff.toggled(4, clientRole = 4)
        assertEquals(setOf(4), client.roles)
        assertEquals("Choose the client of this account.", client.problem(4))
        val linked = client.copy(clientId = 11)
        assertNull(linked.problem(4))
        assertEquals("Client accounts cannot be linked to attendance. Choose a staff role or select Not linked.", linked.copy(fingerprintId = "101").problem(4))
        val again = linked.toggled(5, clientRole = 4)
        assertEquals(setOf(5) to null, again.roles to again.clientId)
        assertEquals(setOf(3, 5), staff.toggled(5, 4).roles)
    }

    @Test fun `an account is sent without what this form does not show`() {
        val body = UserDraft(users.users.first { it.id == 7 }).body()
        assertEquals("""{"name":"Rona Test","email":"rona@example.com","is_active":true,"roles":[2,3],"client_id":null,"attendance_employee_id":"102"}""", body.toString())
        assertFalse("telegram_usernames" in body || "password" in body)
        assertEquals("The password needs at least 6 characters.", UserDraft(name = "A", email = "a@example.com", password = "12345").problem(4))
        assertEquals("Write a full email address.", UserDraft(name = "A", email = "a@example").problem(4))
    }

    @Test fun `roles that the server needs stay`() {
        val page = page("roles", RolesPage.serializer())
        assertEquals(listOf("photographer", "manager").toSet(), page.roles.filter { it.canDelete }.map { it.slug }.toSet())
        assertFalse(page.roles.first { it.slug == "super-admin" }.canEdit)
        assertEquals(listOf("calendar", "settings"), page.permissions.keys.toList())
        assertEquals("video-editor-2", RoleDraft().named("Video  Editor 2!").slug)
        // A role keeps the short name that the server knows it by.
        assertEquals("manager", RoleDraft(page.roles.first { it.slug == "manager" }).named("Leader").slug)
        assertFalse("slug" in RoleDraft(page.roles.first { it.slug == "manager" }).body())
    }

    @Test fun `only changed calendar settings are sent`() {
        val look = page("calendar-settings", CalendarLook.serializer())
        assertEquals("Our plan" to "No work", look.values["calendar_title"] to look.values["calendar_empty_text"])
        val new = look.with("calendar_post_color", "#ff0000").with("calendar_title", "Our plan")
        assertEquals(mapOf("calendar_post_color" to "#ff0000"), new.changesFrom(look))
        assertNull(new.problem)
        assertEquals("Post: a colour looks like #F4E8BE.", look.with("calendar_post_color", "red").problem)
    }

    @Test fun `mail settings never carry the old password`() {
        val mail = Fixtures.read("mail-settings", MailPage.serializer()).settings
        assertNull(mail.problem)
        val body = mail.body("")
        assertEquals("\"\"", body["password"].toString())
        assertFalse("password_set" in body)
        assertEquals("Templates must contain {{code}}.", mail.copy(templates = listOf(MailTemplate("A", "B", "code"))).problem)
        assertEquals("One of the administrators' emails is not complete.", mail.copy(notify = "a@example.com, karo").problem)
    }

    @Test fun `site settings are checked`() {
        val seo = Fixtures.read("seo", SeoSettings.serializer())
        assertNull(seo.problem)
        assertEquals("Use an HTTPS image URL.", seo.copy(image = "http://example.com/a.png").problem)
        assertNull(seo.copy(image = "/clients-calendar/workspace/seo-image/a.png").problem)
        val brand = Fixtures.read("branding", WorkspaceBrand.serializer())
        assertNull(brand.problem)
        assertEquals("Good Morning, Alex!", brand.welcome("Good Morning", "Alex"))
        assertEquals("The logo size goes from 20 to 52.", brand.copy(logoSize = "53").problem)
        // Fields that still have their first value are sent as well.
        assertEquals(18, WorkspaceBrand().body().size)
        assertFalse("logo" in WorkspaceBrand().body())
    }

    @Test fun `a section keeps what this app does not show`() {
        val looks = Fixtures.read("appearance", SectionLooks.serializer()).sections
        val look = looks.getValue("calendar")
        assertTrue(look.isHardToRead)
        assertFalse(SectionLook().isHardToRead)
        assertEquals(21.0, SectionLook.contrast("#000000", "#ffffff"), 0.01)
        val body = look.with("accent text", "#000000").body()
        assertEquals("""{"--sample-color":"#ff8800"}""" to """{"copy-0123456789ab":"New task"}""", body["tokens"].toString() to body["copy"].toString())
        assertEquals("\"#000000\"", body["accent_text"].toString())
        assertEquals("{}", looks.getValue("reports").body()["copy"].toString())
        assertEquals(22, SectionLook.sections.sumOf { it.second.size })
    }

    @Test fun `announcements know their readers`() {
        val list = Fixtures.read("announcements", AnnouncementList.serializer())
        assertEquals(listOf("Employees", "All workspace users", "Automatic / task / reminder"), list.items.map { Audience.words(it.audience) })
        assertEquals("""{"title":"Hi","message":"All","audience":"clients","sound":"chime","requestId":"n1"}""", AnnouncementDraft(Audience.Clients, " Hi ", "All ").body("n1").toString())
        assertEquals(6, Fixtures.read("daily-messages", DailyMessages.serializer()).templates.size)
        assertEquals(4, Fixtures.read("delivery-health", DeliveryHealth.serializer()).devices["android"])
        assertEquals("Bell", Fixtures.read("notification-sounds", TeamSounds.serializer()).sounds.single { it.active }.name)
    }

    @Test fun `a sound becomes one channel at the rate that phones play`() {
        // One second of a quiet tone in two channels.
        val points = ShortArray(48_000 * 2) { (Math.sin(it / 2 * 2 * Math.PI * 440 / 48_000) * 3000).toInt().toShort() }
        val wave = SoundWave.wav(points, channels = 2, rate = 48_000)
        val read = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF" to "WAVEfmt ", String(wave, 0, 4) to String(wave, 8, 8))
        assertEquals(listOf(1, 1, 16), listOf(read.getShort(20).toInt(), read.getShort(22).toInt(), read.getShort(34).toInt()))
        assertEquals(44_100, read.getInt(24))
        assertEquals(44 + 44_100 * 2, wave.size)
        assertEquals(wave.size - 8, read.getInt(4))
        val loudest = (44 until wave.size step 2).maxOf { Math.abs(read.getShort(it).toInt()) }
        assertEquals(0.89 * 32767, loudest.toDouble(), 60.0)
        // What is longer is cut, silence stays silence, and nothing breaks without a point.
        assertEquals(44 + SoundWave.MOST_SECONDS * 44_100 * 2, SoundWave.wav(ShortArray(8000 * 40), 1, 8000).size)
        assertEquals(44, SoundWave.wav(ShortArray(0), 1, 8000).size)
    }

    // Telegram

    private val telegram get() = page("telegram", TelegramPage.serializer())

    @Test fun `telegram is read in every shape that the server uses`() {
        assertTrue(telegram.config.enabled && telegram.messageConfig.hidesLinks && !telegram.messageConfig.silent)
        assertEquals(listOf("-1000000000001", "1000001"), telegram.places.map { it.chat })
        assertEquals("Cafe Sample" to null, telegram.deliveries.data[0].event?.payload?.client to telegram.deliveries.data[1].event?.payload?.client)
    }

    @Test fun `a telegram setup is checked and sends a token only when there is a new one`() {
        val setup = TelegramSetup(telegram)
        assertNull(setup.problem)
        assertFalse("bot_token" in setup.body())
        assertEquals("""{"editing":"both","posted":"checked","cancelled":"off"}""", setup.body()["rules"].toString())
        assertFalse("message_templates" in setup.body())
        assertEquals("This is not a bot token from BotFather.", setup.copy(token = "abc").problem)
        assertEquals("Save a bot token before turning the messages on.", setup.copy(removesToken = true).problem)
        assertEquals("The longest delay is 24 hours.", setup.copy(config = setup.config.copy(delay = 86_401)).problem)
    }

    @Test fun `telegram names and chats are checked`() {
        assertEquals(listOf("@one_two", "@three"), Telegram.names(" one_two, @three  one_two"))
        assertNull(Telegram.problem(listOf("@one_two")))
        assertEquals("@abc is not a Telegram name. They have 5 to 32 letters, numbers or _.", Telegram.problem(listOf("@abc")))
        val place = TelegramPlace(name = "Group", chat = "-100123")
        assertNull(place.problem)
        assertEquals("null", place.body()["thread_id"].toString())
        assertEquals("Private messages need a numeric user chat ID. The user must first start the bot.", place.copy(type = "private").problem)
        assertEquals("Close each table block with three backticks.", TelegramLayout(name = "A", template = "```\nx").problem)
        assertNull(TelegramLayout(name = "A", template = TelegramLayout.TABLE).problem)
    }

    // What happened

    private val logs get() = page("activity-log", ActivityPage.serializer()).logs.items

    @Test fun `an event says what happened in words`() {
        assertEquals(
            listOf("Rona Test updated Winter menu for Cafe Sample", "Added User · New Person", "Checked notification status", "Signed in", "Updated · settings update"),
            logs.map { it.title },
        )
        assertEquals(listOf(ActivityKind.Changed, ActivityKind.Added, ActivityKind.Alert, ActivityKind.SignIn, ActivityKind.Refused), logs.map { it.kind })
        assertEquals("notifications", logs[2].shownCategory)
        assertEquals("Chrome on Android", logs[0].device)
        assertEquals("Unknown browser/device", logs[0].copy(agent = null).device)
        assertEquals("PUT · tasks.update", logs[0].request)
    }

    @Test fun `an event shows only the fields that changed`() {
        val record = logs[0].records.single()
        assertEquals(listOf(FieldChange("Posting status", "pending", "posted"), FieldChange("Completed at", "Not set", "2026-12-29")), record.changes)
        assertEquals("Scheduled Task · Winter menu", record.title)
        assertTrue("is extra" to "No" in record.values)
        assertEquals("/clients-calendar/activity-logs/90/files/f1?preview=1", logs[0].client?.logo)
        assertEquals(listOf("Preparation" to "2026-12-29"), logs[0].task?.days)
        assertEquals(listOf(true, false), logs[0].files.map { it.isPicture })
        assertEquals(listOf("calendar title" to "نوێ"), logs[4].records.single().values)
        // Old events kept nothing, and PHP writes that as a list.
        assertTrue(logs[3].records.isEmpty() && logs[3].files.isEmpty())
    }

    @Test fun `the filter of the log goes to the server`() {
        val filter = ActivityFilter(LocalDateTime.of(2026, 12, 1, 0, 0), person = 7, category = "tasks", words = " menu ")
        assertEquals(mapOf("from" to "2026-12-01T00:00", "to" to null, "user_id" to "7", "category" to "tasks", "search" to "menu"), filter.query())
    }
}
