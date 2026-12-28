package com.violakrd.workspace.ui.start

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.core.WorkspaceError
import com.violakrd.workspace.data.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

enum class StartStep { Welcome, SignIn, SignUp, SignUpCode, Forgot, ForgotCode }

/** The steps before a person is in: sign in, a new account with its code and photo, and a forgotten password. */
@Stable
class SignInModel(private val graph: AppGraph) {
    var step by mutableStateOf(if (graph.settings.hasUsedAccount) StartStep.SignIn else StartStep.Welcome)
        private set
    var name by mutableStateOf("")
    var email by mutableStateOf("")
    var password by mutableStateOf("")
    var repeated by mutableStateOf("")
    var code by mutableStateOf("")
    var photo: Bitmap? by mutableStateOf(null)
        private set

    var busy by mutableStateOf(false)
        private set
    var problem: String? by mutableStateOf(null)
        private set
    var notice: String? by mutableStateOf(null)
        private set

    fun go(to: StartStep) {
        step = to
        problem = null
        notice = null
        code = ""
        if (to == StartStep.SignIn || to == StartStep.Forgot) repeated = ""
        // The new password of a forgotten one is a different password.
        if (to == StartStep.Forgot) password = ""
    }

    fun back(): Boolean {
        go(
            when (step) {
                StartStep.Welcome, StartStep.SignIn -> return false
                StartStep.SignUp, StartStep.Forgot -> StartStep.SignIn
                StartStep.SignUpCode -> StartStep.SignUp
                StartStep.ForgotCode -> StartStep.Forgot
            },
        )
        return true
    }

    suspend fun signIn() = run({ "@" !in email || password.isEmpty() }, "Enter your email and password.") {
        graph.session.signIn(email, password)
        password = ""
    }

    suspend fun signUp() {
        val missing = when {
            photo == null -> "Choose a profile photo to continue."
            name.isBlank() || "@" !in email || password.isEmpty() -> "Fill in your name, email and password."
            password != repeated -> "The two passwords are not the same."
            else -> null
        }
        run({ missing != null }, missing.orEmpty()) {
            graph.workspace.signUp(name, email, password)
            go(StartStep.SignUpCode)
        }
    }

    suspend fun sendCodeAgain() = run({ false }, "") {
        graph.workspace.signUp(name, email, password)
        code = ""
        notice = "A new code is on its way to $email."
    }

    suspend fun confirmSignUp() = run({ code.length != 4 }, "Enter the four digits from the email.") {
        val picture = photo ?: return@run
        graph.workspace.confirmSignUp(code, withContext(Dispatchers.Default) { jpeg(picture) })
        password = ""
        repeated = ""
        graph.session.checkNow()
    }

    suspend fun forgot() = run({ "@" !in email }, "Enter your email.") {
        graph.workspace.startRecovery(email)
        go(StartStep.ForgotCode)
    }

    suspend fun reset() {
        val missing = when {
            code.length != 4 -> "Enter the four digits from the email."
            password.isEmpty() -> "Choose a new password."
            password != repeated -> "The two passwords are not the same."
            else -> null
        }
        run({ missing != null }, missing.orEmpty()) {
            graph.workspace.resetPassword(code, password)
            password = ""
            go(StartStep.SignIn)
            notice = "Your password is changed. Sign in with the new one."
        }
    }

    /** The middle square of the chosen picture, at most 1080 points wide. */
    suspend fun choose(context: Context, address: Uri) {
        val square = withContext(Dispatchers.IO) { runCatching { square(context, address) }.getOrNull() }
        if (square == null) problem = "This picture could not be opened. Try another one."
        else {
            photo = square
            problem = null
        }
    }

    private suspend fun run(isMissing: () -> Boolean, words: String, work: suspend () -> Unit) {
        if (busy) return
        if (isMissing()) {
            problem = words
            return
        }
        busy = true
        problem = null
        notice = null
        try {
            work()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: WorkspaceError) {
            problem = error.message
        } finally {
            busy = false
        }
    }
}

private const val photoSize = 1080

private fun square(context: Context, address: Uri): Bitmap? {
    fun open() = context.contentResolver.openInputStream(address)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val short = minOf(bounds.outWidth, bounds.outHeight)
    if (short <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = (short / photoSize).coerceAtLeast(1).takeHighestOneBit() }
    val picture = open()?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    val turn = open()?.use { turnOf(it) } ?: 0f
    val side = minOf(picture.width, picture.height)
    val change = Matrix().apply {
        val size = minOf(1f, photoSize / side.toFloat())
        postScale(size, size)
        postRotate(turn)
    }
    return Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side, change, true)
}

private fun turnOf(stream: java.io.InputStream): Float {
    return when (android.media.ExifInterface(stream).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
}

private fun jpeg(picture: Bitmap): ByteArray = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
