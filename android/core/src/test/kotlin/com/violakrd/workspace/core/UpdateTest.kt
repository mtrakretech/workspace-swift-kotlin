package com.violakrd.workspace.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateTest {
    @Test fun `only an older build with a file at hand has to update`() {
        val out = Json.decodeFromString(AppVersions.serializer(), """{"ios":{"oldest":2},"android":{"oldest":18,"file":"/downloads/app.apk"}}""").android
        assertEquals("/downloads/app.apk", out.updateFor(17))
        assertNull(out.updateFor(18)); assertNull(out.updateFor(19))
        assertNull(PlatformVersion(18).updateFor(17)); assertNull(PlatformVersion().updateFor(1))
    }
}
