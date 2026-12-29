package com.violakrd.workspace.core

import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerGroupsTest {
    @Test fun `the stickers are the ones both apps share`() {
        val shared = Fixtures.json("story-stickers").getValue("groups").jsonArray.map { it.jsonObject }.map { group ->
            group.getValue("name").jsonPrimitive.content to group.getValue("stickers").jsonArray.map { it.jsonObject }.map { Triple(it.getValue("text").jsonPrimitive.content, it.getValue("look").jsonPrimitive.int, it.getValue("move").jsonPrimitive.content) }
        }
        assertEquals(shared, stickerGroups.map { group -> group.name to group.stickers.map { Triple(it.text, it.look, it.move) } })
    }

    @Test fun `the server takes every one of them`() {
        for (one in stickerGroups.flatMap { it.stickers }) { assertTrue(one.text, one.text.length <= 24 && one.look in 0..7); assertTrue(one.move, one.move in StoryLimits.moves) }
    }
}
