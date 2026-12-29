package com.violakrd.workspace

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.violakrd.workspace.core.*
import com.violakrd.workspace.ui.profile.*
import com.violakrd.workspace.ui.shell.Tab
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages under the profile. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi", application = android.app.Application::class)
class ProfilePictures : Pictures() {
    private fun personal(name: String, account: Account = designer, state: UsernameState = UsernameState.Free, problem: String? = null) =
        picture(name, Tab.Profile) { PersonalContent(account, ProfileDraft(account.name, "rona.t", account.jobTitle.orEmpty(), "0750 000 0000"), state, problem, false, {}, {}, {}) {} }
    @Test fun personal() = personal("f15-personal")
    @Test fun personalKurdish() = personal("f15-personal-kurdish", designer.copy(name = "شیلان نموونە", jobTitle = "دیزاینەر"), UsernameState.Taken, "That username is already in use.")
    @Test @Config(fontScale = 1.6f) fun personalLarge() = personal("f15-personal-large-text")

    private val photo get() = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRect(0f, 0f, 1200f, 800f, Paint().apply { shader = LinearGradient(0f, 0f, 1200f, 800f, intArrayOf(0xFF24434D.toInt(), 0xFFB56B45.toInt(), 0xFF1D1A2A.toInt()), null, Shader.TileMode.CLAMP) })
    }
    @Test fun photoChoices() = picture("f15-photo-menu", Tab.Profile) { Box(Modifier.fillMaxSize().padding(40.dp), Alignment.Center) { PhotoChoices(true, {}, {}, {}, {}) } }
    @Test fun crop() = picture("f15-photo-crop", Tab.Profile) { Box(Modifier.fillMaxSize().padding(40.dp), Alignment.Center) { CropCard(photo, false, "You're offline.", {}) {} } }

    private fun security(name: String, open: SecurityPart?, form: SecurityForm = SecurityForm(), problem: String? = null) =
        picture(name, Tab.Profile) { SecurityContent("rona@example.com", open, form, problem, false, {}, {}, {}, {}, {}) }
    @Test fun security() = security("f15-security", null)
    @Test fun password() = security("f15-security-password", SecurityPart.Password, SecurityForm(PasswordDraft("old", "twelve-chars", "twelve")), "New password and confirmation do not match.")
    @Test fun email() = security("f15-security-email", SecurityPart.Email, SecurityForm(oldEmail = "rona@example.com", newEmail = "new@example.com", code = "123", isCodeSent = true))

    private val history get() = read("reminder-history", ReminderHistory.serializer())
    private fun reminders(name: String, page: ReminderHistory? = history, team: List<ReminderHistory.Person> = emptyList(), look: PastView = PastView(), problem: String? = null) =
        picture(name, Tab.Profile) { PastRemindersContent(page, team, 7, null, problem, look, null, {}, {}, {}, {}) {} }
    @Test fun reminders() = reminders("f15-reminders")
    @Test fun remindersOfAdmin() = reminders("f15-reminders-admin", team = history.team, look = PastView(isForOthers = true))
    @Test fun remindersEmpty() = reminders("f15-reminders-empty", ReminderHistory(7))
    @Test fun remindersOffline() = reminders("f15-reminders-offline", null, problem = "You're offline.")
    @Test @Config(fontScale = 1.6f) fun remindersLarge() = reminders("f15-reminders-large-text")

    private val time get() = read("screen-time", ScreenTime.serializer())
    @Test fun screenTime() = picture("f15-screen-time-team", Tab.Profile) { ScreenTimeContent(time, null, true, ScreenTime.Period.Day, {}, {}) {} }
    @Test fun screenTimeOwn() = picture("f15-screen-time-own", Tab.Profile) { ScreenTimeContent(time.copy(items = time.items.filter { it.id == 7 }), null, false, ScreenTime.Period.Month, {}, {}) {} }
    @Test @Config(fontScale = 1.6f) fun screenTimeLarge() = picture("f15-screen-time-large-text", Tab.Profile) { ScreenTimeContent(time, "You're offline.", true, ScreenTime.Period.Week, {}, {}) {} }

    private val phone = StorageReport(rows = listOf(StorageReport.Row("Pictures and opened files", 48_234_496, "Come back by themselves. Your phone removes them when space is short."), StorageReport.Row("Fonts", 912_000, "Keep: Viola's own letters.")))
    @Test @Config(qualifiers = "w412dp-h1200dp-xhdpi") fun storageOfAdmin() = picture("f15-storage-admin", Tab.Profile) { StorageContent(phone, true, read("storage", StorageReport.serializer()), null, false, {}) {} }
    @Test fun storage() = picture("f15-storage", Tab.Profile) { StorageContent(phone, false, null, null, false, {}) {} }

    @Test fun `the crop never leaves the photo`() {
        val whole = Crop(1200, 800)
        assertEquals(800f, whole.side, 0f)
        assertEquals(200f, whole.left, 0f)
        // Half a frame to the right shows what lies further left, and then the edge holds.
        assertEquals(0f, whole.moved(0.5f, 0.5f).left, 0f)
        assertEquals(0f, whole.moved(0.1f, 0.5f).top, 0f)
        assertEquals(120f, whole.moved(0.1f, 0f).left, 0.01f)
        assertEquals(3f, whole.zoomed(10f).zoom, 0f)
        assertEquals(1f, whole.zoomed(0.2f).zoom, 0f)
        val cut = photo.cut(whole.zoomed(2f))
        val made = android.graphics.BitmapFactory.decodeByteArray(cut, 0, cut.size)
        assertEquals(900 to 900, made.width to made.height)
    }
}
