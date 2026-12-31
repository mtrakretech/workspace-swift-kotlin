package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatCallTest {
    private val people = listOf(ChatPerson(1, "Sara"), ChatPerson(2, "Sara Ali"), ChatPerson(3, "Karo Omer"), ChatPerson(4, "سارا عەلی"))
    private fun names(text: String, me: Int = 9) = ChatCall.offers(text, people, me).map { it.id }

    @Test fun `offers people while a name is written`() {
        assertEquals(listOf(1, 2, 3, 4), names("Hello @"))
        assertEquals(listOf(1, 2), names("Hello @sar"))
        assertEquals(listOf(3), names("@ome"))
        assertEquals(listOf(4), names("@سارا"))
        assertEquals(listOf(2, 3, 4), names("@", me = 1))
        assertEquals(listOf(3), names("Line\n@ka"))
    }

    @Test fun `offers nothing outside a name`() {
        for (text in listOf("", "Hello", "mail me@", "sara@example", "@nobody", "@Karo Omer come", "@Karo\nnext", "@Karo Omer ")) assertTrue(text, names(text).isEmpty())
    }

    @Test fun `puts the whole name in`() {
        assertEquals("Hello @Sara Ali ", ChatCall.filled("Hello @sar", people[1]))
        assertEquals("@Sara Ali and @Karo Omer ", ChatCall.filled("@Sara Ali and @", people[2]))
    }

    private fun called(text: String) = ChatCall.ranges(text, people.map { it.name }).map { text.substring(it) }

    @Test fun `finds the names in a message`() {
        assertEquals(listOf("@Sara Ali", "@sara"), called("Hi @Sara Ali, and @sara!"))
        assertEquals(listOf("@سارا عەلی"), called("@سارا عەلی وەرە"))
        assertEquals(emptyList<String>(), called("@Sarah x@Sara Sara @ Sara"))
        assertTrue(ChatCall.ranges("@Sara", emptyList()).isEmpty() && ChatCall.ranges("@Sara", listOf("")).isEmpty())
    }

    @Test fun `shows the words that were found`() {
        fun shown(text: String, words: String) = ChatFound("c", ChatMessage(from = 1, text = text)).excerpt(words)
        assertEquals("The Budget is ready", shown("The Budget is ready", "budget"))
        val long = "one two ".repeat(20) + "the budget is ready"
        assertEquals("…two one two the budget is ready", shown(long, "BUDGET"))
        assertEquals(long, shown(long, "nowhere"))
    }

    @Test fun `reads what a search found`() {
        val json = """{"found":[{"chat":"c1","message":{"id":"m1","seq":5,"from":1,"author":"Sara","text":"Budget","at":1000,"media":[],"reactions":[],"isEdited":false,"isPinned":false}}]}"""
        val found = WorkspaceJson.decodeFromString(ChatFound.Answer.serializer(), json).found
        assertEquals("c1" to "Budget", found.single().let { it.chat to it.message.text })
    }
}
