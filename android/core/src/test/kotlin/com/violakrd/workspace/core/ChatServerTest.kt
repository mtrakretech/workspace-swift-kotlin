package com.violakrd.workspace.core

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The chats against a real server on this computer, with invented people: `VIOLA_LOCAL=http://localhost:8123 ./gradlew :core:test --tests '*ChatServerTest*'`.
 * Without that address it does not run. It never takes another host than this computer.
 */
class ChatServerTest {
    private val site: HttpUrl? = System.getenv("VIOLA_LOCAL")?.toHttpUrlOrNull()?.takeIf { it.host in setOf("localhost", "127.0.0.1") }

    private suspend fun signedIn(name: String): Workspace {
        val vault = object : CookieVault { override fun read() = emptyList<String>(); override fun write(cookies: List<String>) = Unit }
        return Workspace(WorkspaceHttp(site!!, SessionCookies(site, vault), "ViolaTest/1")).also { it.signIn(name + "@" + "example.test", "local-only-1234") }
    }
    private suspend fun refused(what: suspend () -> Unit) = assertTrue(try { what(); false } catch (_: IOException) { true })

    @Test fun `a whole conversation`() = runBlocking {
        assumeTrue(site != null)
        val hers = signedIn("sara"); val his = signedIn("karo")
        val sara = hers.chats; val karo = his.chats
        val team = sara.all().chats.first { it.kind == Chat.Kind.Team }
        val me = team.people.first { it.name.startsWith("Sara") }.id; val him = team.people.first { it.name.startsWith("Karo") }.id
        val group = ChatMessage.newId()
        sara.make(group, "گرووپی نوێ", listOf(him))
        val hello = ChatMessage(from = me, text = "سڵاو Karo 👋")
        assertNotNull(sara.send(hello, emptyMap(), group).seq)
        // Sent twice by a bad connection, it stands there once.
        sara.send(hello, emptyMap(), group)
        assertEquals(listOf("سڵاو Karo 👋"), ChatTalk().taking(karo.talk(group)).messages.filter { !it.isNote }.map { it.text })
        assertEquals(1, karo.all().chats.first { it.id == group }.unread)

        val answer = ChatMessage(from = him, text = "Yes", replyTo = hello.id)
        karo.send(answer, emptyMap(), group)
        karo.react("👍", hello.id, group)
        karo.read(mapOf(group to answer.id))
        sara.edit(hello.id, "Hello Karo", group)
        sara.pin(hello.id, true, group)
        val seen = ChatTalk().taking(sara.talk(group)).message(hello.id)!!
        assertEquals("Hello Karo", seen.text)
        assertTrue(seen.isEdited && seen.isPinned && him in seen.seen)
        assertEquals(listOf(ChatReaction("👍", listOf(him))), seen.reactions)

        assertEquals(listOf(him), sara.seen(hello.id, group, me).map { it.person })
        // The calendar knows the day, and one answer reaches back to its first message.
        val day = sara.days(group).single()
        assertEquals(seen.id, day.message)
        assertTrue(sara.talk(group, before = ChatTalk().taking(sara.talk(group)).message(answer.id)!!.seq, to = day.message).messages.any { it.id == day.message })
        assertTrue(karo.find("HELLO karo").any { it.chat == group && it.message.id == hello.id })
        assertTrue(sara.find("100% nowhere_").isEmpty())

        // A file in two parts, whole again for the other one.
        val bytes = ByteArray(9_000_000) { (it * 31).toByte() }; val upload = ChatMessage.newId()
        sara.sendPart(upload, 0, bytes.size.toLong(), bytes.copyOfRange(0, ChatService.PART))
        sara.sendPart(upload, ChatService.PART.toLong(), bytes.size.toLong(), bytes.copyOfRange(ChatService.PART, bytes.size))
        val file = sara.send(ChatMessage(from = me, media = listOf(ChatMedia(id = "x", address = "file:///x.bin", name = "Plan.bin", bytes = bytes.size.toLong()))), mapOf("x" to upload), group).media.single()
        assertEquals("Plan.bin", file.name)
        his.http.client.newCall(okhttp3.Request.Builder().url(his.file(file.address)!!).build()).execute().use { assertArrayEquals(bytes, it.body.bytes()) }

        val list = ChatMessage(from = me, poll = ChatPoll.of("Before Thursday", listOf("Photos", "Reel"), isChecklist = true))
        sara.send(list, emptyMap(), group)
        karo.vote(1, list.id, group)
        val place = ChatMessage(from = me, spot = ChatSpot(36.19, 44.01, "Citadel"))
        sara.send(place, emptyMap(), group)
        val talk = ChatTalk().taking(sara.talk(group))
        assertEquals(listOf(him), talk.message(list.id)!!.poll!!.options[1].voters)
        assertEquals("Citadel", talk.message(place.id)!!.spot!!.name)

        sara.set(him, ChatPerson.Standing.Admin, group)
        sara.change(group, mapOf("muted" to JsonPrimitive(true)))
        sara.pins(listOf(group))
        sara.delete(listOf(answer.id), group)
        val changed = sara.all().chats.first { it.id == group }
        assertTrue(changed.isPinned && changed.isMuted && changed.person(him)?.standing == ChatPerson.Standing.Admin)
        assertEquals(null, ChatTalk().taking(karo.talk(group)).message(answer.id))
        sara.archive(listOf(group), true)
        assertTrue(sara.all().chats.first { it.id == group }.isArchived)
        sara.remove(him, group)
        refused { karo.talk(group) }
        sara.leave(listOf(group))
        assertFalse(sara.all().chats.any { it.id == group })
        refused { sara.leave(listOf(team.id)) }
    }

    @Test fun `a big file is seen before it is there`() = runBlocking {
        assumeTrue(site != null)
        val hers = signedIn("sara"); val his = signedIn("karo")
        val sara = hers.chats; val karo = his.chats
        val team = sara.all().chats.first { it.kind == Chat.Kind.Team }
        val me = team.people.first { it.name.startsWith("Sara") }.id; val him = team.people.first { it.name.startsWith("Karo") }.id
        val group = ChatMessage.newId()
        sara.make(group, "Big files", listOf(him))
        val bytes = ByteArray(45_000_000).also { kotlin.random.Random(7).nextBytes(it) }
        val file = java.io.File.createTempFile("big", ".bin").apply { writeBytes(bytes); deleteOnExit() }
        val message = ChatMessage(from = me, text = "Plan", media = listOf(ChatMedia(id = "x", address = file.toURI().toString(), name = "گەورە.bin", bytes = file.length())))
        val out = ChatOutgoing.of(group, message, knowsParts = true)
        assertTrue(out.waits)
        val sender = ChatSender(sara)
        assertEquals(0, sender.place(out) { }.media.single().waiting)
        suspend fun seen() = ChatTalk().taking(karo.talk(group)).message(message.id)!!
        assertTrue(seen().isWaiting && seen().text == "Plan")
        // The last part is there already, as after a closed app: only the others go.
        val parts = ChatParts(file.length()); val last = parts.count - 1
        sara.sendPart(out.uploads.values.single(), parts.offset(last), file.length(), bytes.copyOfRange(parts.offset(last).toInt(), bytes.size))
        assertEquals(listOf(last), sara.uploaded(out.uploads.values.single()).parts)
        val told = mutableListOf<Int>()
        sender.fill(out, { told += it }) { }
        assertTrue(told.first() > 0 && told.last() == 100)
        val there = withTimeout(60_000) { var now = seen(); while (now.isWaiting) { kotlinx.coroutines.delay(500); now = seen() }; now.media.single() }
        assertEquals("گەورە.bin", there.name); assertEquals(file.length(), there.bytes)
        val address = his.file(there.address)!!
        his.http.client.newCall(okhttp3.Request.Builder().url(address).build()).execute().use { assertArrayEquals(bytes, it.body.bytes()) }
        his.http.client.newCall(okhttp3.Request.Builder().url(address).header("Range", "bytes=30000000-30999999").build()).execute().use {
            assertEquals(206, it.code); assertArrayEquals(bytes.copyOfRange(30_000_000, 31_000_000), it.body.bytes())
        }
        sara.leave(listOf(group))
    }
}
