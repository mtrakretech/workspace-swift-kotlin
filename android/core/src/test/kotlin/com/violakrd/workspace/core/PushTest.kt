package com.violakrd.workspace.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTest {
    @Test fun `an alert carries its words, place and sound`() {
        assertEquals(
            PushMessage.Alert("41", "New task", "Test Cafe", "/clients-calendar/reports", false, AlertSound(4, "https://example.com/4.wav")),
            PushMessage.of(mapOf("title" to "New task", "body" to "Test Cafe", "url" to "/clients-calendar/reports", "id" to "41", "sound_id" to "4", "sound_url" to "https://example.com/4.wav")),
        )
        assertEquals(PushMessage.Alert(null, "Viola Workspace", "Hello", null, true, null), PushMessage.of(mapOf("body" to "Hello", "silent" to "1")))
    }

    @Test fun `stories are found before the kind they hide under`() {
        assertEquals(PushMessage.Stories("made-up"), PushMessage.of(mapOf("kind" to "reminder-logo", "stories" to "made-up")))
        assertEquals(PushMessage.ReminderLogo("0123456789ab", "UklG"), PushMessage.of(mapOf("kind" to "reminder-logo", "name" to "0123456789ab", "logo" to "UklG")))
        assertEquals(PushMessage.Reminders(12, "[]"), PushMessage.of(mapOf("kind" to "reminders", "at" to "12")))
    }

    @Test fun `a kind of the future shows nothing`() {
        assertEquals(PushMessage.Unknown, PushMessage.of(mapOf("kind" to "calls", "title" to "Ringing")))
        assertEquals(PushMessage.Unknown, PushMessage.of(emptyMap()))
        assertEquals(PushMessage.Unknown, PushMessage.of(mapOf("kind" to "reminder-logo")))
    }

    @Test fun `the keys have the form the server checks`() {
        val (key, secret) = PhoneAddress.newKeys()
        assertTrue(Regex("[A-Za-z0-9_-]{87}").matches(key))
        assertTrue(Regex("[A-Za-z0-9_-]{22}").matches(secret))
        assertNotEquals(key, PhoneAddress.newKeys().first)
    }

    @Test fun `only a sound file counts as one`() {
        assertTrue(AlertSound.isWave("RIFF\u0001\u0001\u0001\u0001WAVEfmt ".encodeToByteArray()))
        assertFalse(AlertSound.isWave("<!DOCTYPE html>".encodeToByteArray()))
        assertFalse(AlertSound.isWave(ByteArray(3)))
    }
}
