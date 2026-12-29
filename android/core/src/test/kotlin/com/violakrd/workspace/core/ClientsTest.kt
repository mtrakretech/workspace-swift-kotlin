package com.violakrd.workspace.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientsTest {
    private fun <T> props(name: String, type: KSerializer<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, WorkspaceJson.parseToJsonElement(Fixtures.text(name)).jsonObject.getValue("props"))

    @Test fun `a client's folders show what holds something`() {
        val page = props("clients", ClientsPage.serializer())
        assertEquals(listOf(ClientSection.Brief, ClientSection.Logos, ClientSection.Fonts, ClientSection.Links), page.filled(page.clients[0]))
        assertEquals(emptyList<ClientSection>(), page.filled(page.clients[1]))
        assertEquals(listOf(true, true, false), page.clients.map { it.isActive })
        // A list without anything arrives as [] and not as {}.
        assertTrue(WorkspaceJson.decodeFromString(ClientsPage.serializer(), """{"clients":[],"folderAssets":[]}""").folderAssets.isEmpty())
    }

    @Test fun `files and notes are told apart by the database's one and zero`() {
        val page = props("client", ClientPage.serializer())
        assertTrue(page.client.isActive)
        assertEquals(listOf(MediaKind.Image, MediaKind.Pdf, null), page.inside(ClientSection.Logos).map { it.kind })
        assertEquals(listOf("Cedar mark.png", "Logos/print/Cedar print.pdf", "Cedar source.ai"), page.inside(ClientSection.Logos).map { it.shownName })
        assertEquals(listOf(true, true), (page.inside(ClientSection.Notes) + page.inside(ClientSection.Links)).map { it.isEntry })
        assertNull(page.inside(ClientSection.Notes)[0].kind)
        assertEquals(listOf("Logos/print/Cedar print.pdf"), page.assets.filter { it.fits(".pdf") }.map { it.shownName })
        assertEquals(1, page.assets.count { it.fits("PRINT/") })
    }

    @Test fun `every part of a client says what belongs in it`() {
        assertEquals("Strategy & Directives", ClientSection.Brief.words)
        assertEquals(ClientSection.entries.size, ClientSection.entries.map { it.words }.toSet().size)
    }

    @Test fun `a change to a client is written as the server reads it`() {
        val draft = ClientDraft(props("client", ClientPage.serializer()).client).copy(name = " Cedar ", isActive = false, designs = 9)
        assertNull(draft.problem)
        val sent = okio.Buffer().also { draft.body().writeTo(it) }.readUtf8()
        for ((name, value) in listOf("_method" to "PUT", "name" to "Cedar", "is_active" to "0", "monthly_posts" to "9", "print_primary_color" to "#1F6F54"))
            assertTrue(name, Regex("name=\"$name\"\r\n(Content-Length: \\d+\r\n)?\r\n${Regex.escape(value)}\r\n").containsMatchIn(sent))
        assertEquals("Write the client's name.", ClientDraft().problem)
        assertEquals("A color is written like #0F3F35.", draft.copy(textColor = "white").problem)
        assertEquals("The logo can be 2 MB at most.", draft.copy(logo = Upload("a.png", "image/png", 3L shl 20) { error("not read") }).problem)
    }
}
