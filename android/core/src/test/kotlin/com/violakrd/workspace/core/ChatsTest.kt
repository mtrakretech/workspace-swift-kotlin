package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ChatsTest {
    private fun at(text: String) = Instant.parse(text)
    private fun message(id: String, from: Int?, time: String) = ChatMessage(id, from, id, at(time))

    // A client's logo is never cut by a circle, a picture that was chosen fills it.
    @Test fun `a chosen picture is not the logo`() {
        val chat = Chat("a", Chat.Kind.Client, "Test Cafe")
        assertFalse(chat.hasOwnPhoto)
        assertFalse(chat.copy(photo = "https://workspace.example/storage/clients/logo.png").hasOwnPhoto)
        for (own in listOf("https://workspace.example/clients-calendar/workspace/chats/a/photo?v=1", "/clients-calendar/workspace/chats/a/photo?v=1", "file:///tmp/a.jpg")) assertTrue(chat.copy(photo = own).hasOwnPhoto)
    }

    @Test fun `messages of one person stand together`() {
        val lines = ChatLine.lines(listOf(
            message("a", 1, "2026-12-30T09:00:00Z"), message("b", 1, "2026-12-30T09:02:00Z"), message("c", 2, "2026-12-30T09:03:00Z"),
            message("d", 2, "2026-12-30T09:20:00Z"), message("e", null, "2026-12-31T09:00:00Z"), message("f", 2, "2026-12-31T09:01:00Z"),
        ), "f")
        assertEquals(listOf("day", "a first", "b last", "c first last", "d first last", "day", "note e", "unread", "f first last"), lines.map {
            when (it) {
                is ChatLine.Day -> "day"; ChatLine.Unread -> "unread"; is ChatLine.Note -> "note ${it.message.id}"
                is ChatLine.Said -> it.id + (if (it.isFirst) " first" else "") + if (it.isLast) " last" else ""
            }
        })
        assertEquals(lines.size, lines.map { it.id }.toSet().size)
    }

    // 22:30 in London is already the next day in Erbil.
    @Test fun `days are the ones in Erbil`() = assertEquals(4, ChatLine.lines(listOf(message("a", 1, "2026-12-30T20:00:00Z"), message("b", 1, "2026-12-30T22:30:00Z"))).size)

    @Test fun `one person has one reaction`() {
        val one = message("a", 1, "2026-12-30T09:00:00Z").reacted("👍", 2).reacted("👍", 3).reacted("🔥", 2)
        assertEquals(listOf(ChatReaction("👍", listOf(3)), ChatReaction("🔥", listOf(2))), one.reactions)
        assertEquals(listOf(ChatReaction("👍", listOf(3))), one.reacted("🔥", 2).reactions)
    }

    @Test fun `a poll takes one answer or many`() {
        val poll = ChatPoll.of("Lunch?", listOf("Rice", " ", "Soup"))
        assertTrue(poll.isReady)
        assertEquals(listOf("Rice", "Soup"), poll.options.map { it.text })
        val once = poll.chosen(0, 1).chosen(1, 1)
        assertEquals(listOf(emptyList(), listOf(1)), once.options.map { it.voters })
        assertTrue(once.chosen(1, 1).voters.isEmpty())
        val many = poll.copy(allowsMany = true).chosen(0, 1).chosen(1, 1)
        assertEquals(listOf(listOf(1), listOf(1)), many.options.map { it.voters })
        assertEquals(1f, many.share(many.options[0]))
        assertFalse(ChatPoll.of("Only one?", listOf("Yes")).isReady)
        val list = ChatPoll.of("To do", listOf("Film"), isChecklist = true).chosen(0, 1)
        assertTrue(list.isReady && list.options[0].voters == listOf(1) && list.chosen(0, 2).options[0].voters.isEmpty())
    }

    @Test fun `emoji alone are large`() {
        fun large(text: String) = ChatMessage(from = 1, text = text).isLargeEmoji
        for (one in listOf("👍", "❤️🔥", "👨‍👩‍👧", "🇮🇶", "✅")) assertTrue(one, large(one))
        for (one in listOf("123", "ok 👍", "👍👍👍👍", "", "سڵاو", "©")) assertFalse(one, large(one))
    }

    @Test fun `rights in a group`() {
        val chat = Chat("c", Chat.Kind.Client, "Cedar", listOf(ChatPerson(1, "A", standing = ChatPerson.Standing.Owner), ChatPerson(2, "B")))
        assertTrue(chat.may(Chat.Right.Manage, 1) && chat.may(Chat.Right.Pin, 1) && chat.may(Chat.Right.Send, 2))
        assertFalse(chat.may(Chat.Right.Manage, 2) || chat.may(Chat.Right.Pin, 2) || chat.may(Chat.Right.Send, 3))
        val quiet = chat.copy(rules = ChatRules(canSend = false))
        assertTrue(!quiet.may(Chat.Right.SendMedia, 2) && quiet.may(Chat.Right.Send, 1))
    }

    @Test fun `who can join`() {
        val rose = Chat("r", Chat.Kind.Client, "Rose", listOf(ChatPerson(1, "Me", standing = ChatPerson.Standing.Admin)), clientId = 8)
        val guest = ChatPerson(2, "Guest", isClient = true, clientId = 8); val karo = ChatPerson(4, "Karo")
        assertTrue(rose.canTake(guest) && rose.canTake(karo) && !rose.canTake(guest.copy(id = 3, clientId = 9)) && !rose.canTake(rose.people[0]))
        val team = rose.copy(kind = Chat.Kind.Team, clientId = null)
        assertFalse(rose.copy(kind = Chat.Kind.Group, clientId = null).canTake(guest) || team.canTake(karo) || team.may(Chat.Right.Add, 1))
        assertTrue(team.may(Chat.Right.Manage, 1))
    }

    @Test fun `the list puts pinned ones first and counts only loud chats`() {
        fun chat(id: String, kind: Chat.Kind, time: String, unread: Int) = Chat(id, kind, id, last = message(id, 1, time), unread = unread)
        val chats = listOf(
            chat("old", Chat.Kind.Client, "2026-12-01T09:00:00Z", 2), chat("new", Chat.Kind.Client, "2026-12-30T09:00:00Z", 1).copy(isMuted = true),
            chat("fresh", Chat.Kind.Group, "2026-12-30T09:00:00Z", 0), chat("team", Chat.Kind.Team, "2026-11-01T09:00:00Z", 0).copy(isPinned = true, isMarkedUnread = true),
            chat("away", Chat.Kind.Client, "2026-12-31T09:00:00Z", 5).copy(isArchived = true),
        )
        assertEquals(listOf("team", "fresh"), chats.shown(clients = false).map { it.id })
        assertEquals(listOf("new", "old"), chats.shown(clients = true).map { it.id })
        assertEquals(listOf("away"), chats.shown(clients = false, isArchive = true).map { it.id })
        assertEquals(listOf("old"), chats.shown(clients = false, words = "OL").map { it.id })
        assertEquals(3, chats.unread)
    }

    @Test fun words() {
        val now = at("2026-12-31T09:00:00Z")
        assertEquals(listOf("9:05 AM", "Tue", "20/12", "20/12/25"), listOf("2026-12-31T06:05:00Z", "2026-12-29T09:00:00Z", "2026-12-20T09:00:00Z", "2025-12-20T09:00:00Z").map { ChatWords.moment(at(it), now) })
        assertEquals(listOf("Today, 9:05 AM", "Yesterday, 12:00 PM", "Tuesday", "December 20", "December 20, 2025"),
            listOf("2026-12-31T06:05:00Z", "2026-12-30T09:00:00Z", "2026-12-29T09:00:00Z", "2026-12-20T09:00:00Z", "2025-12-20T09:00:00Z").map { ChatWords.listed(at(it), now) })
        assertEquals(listOf("Today at 9:05 AM", "Yesterday at 1:39 PM", "December 21 at 12:30 AM", "December 20, 2025 at 12:00 PM"),
            listOf("2026-12-31T06:05:00Z", "2026-12-30T10:39:00Z", "2026-12-20T21:30:00Z", "2025-12-20T09:00:00Z").map { ChatWords.exact(at(it), now) })
        assertEquals(listOf("12:05 AM", "12:00 PM", "1:39 PM"), listOf("2026-12-30T21:05:00Z", "2026-12-31T09:00:00Z", "2026-12-31T10:39:00Z").map { ChatWords.time(at(it)) })
        assertEquals(listOf("0:07", "12:40"), listOf(7.9, 760.0).map(ChatWords::length))
        assertEquals(listOf("1 KB", "5.0 MB"), listOf(500L, 5L shl 20).map(ChatWords::size))
        assertEquals("last seen 5 min ago", ChatWords.presence(ChatPerson(1, lastSeen = at("2026-12-31T08:55:00Z")), now))
        val photo = ChatMedia(kind = ChatMedia.Kind.Photo)
        assertEquals("2 photos", ChatMessage(from = 1, media = listOf(photo, photo.again)).summary)
        assertEquals("3 photos and videos", ChatMessage(from = 1, media = listOf(photo, photo.again, ChatMedia(kind = ChatMedia.Kind.Video))).summary)
    }

    @Test fun `addresses in the text can be opened`() {
        val words = "See violakrd.com, and https://example.com/a?b=1. Mail a@example.com or v1.2 now"
        val links = ChatMessage(from = 1, text = words).links
        assertEquals(listOf("https://violakrd.com", "https://example.com/a?b=1"), links.map { it.second })
        assertEquals("violakrd.com", words.substring(links[0].first))
    }
}
