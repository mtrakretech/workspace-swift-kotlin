package com.violakrd.workspace.ui.parts

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.violakrd.workspace.session.SignedIn
import java.io.File

/** A photo of the phone's camera, in a file that the caller deletes. */
class Shot(val file: File, val address: Uri)

/**
 * Takes one photo with the phone's own camera app. Because Viola has a camera of its own for stories, Android lets it
 * open the phone's camera only after the person has allowed the camera, so that is asked first.
 */
@Composable
fun rememberPhotoTaker(person: SignedIn, name: String, onPhoto: (Shot) -> Unit): () -> Unit {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onPhoto)
    // The phone may put the app away while its camera is open.
    var path by rememberSaveable { mutableStateOf<String?>(null) }
    fun shot(file: File) = Shot(file, FileProvider.getUriForFile(context, "${context.packageName}.files", file))
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { done ->
        val file = path?.let(::File)
        path = null
        if (file != null) if (done) latest(shot(file)) else file.delete()
    }
    fun take() {
        val fresh = File(File(context.cacheDir, "opened").apply { mkdirs() }, "$name-${System.currentTimeMillis()}.jpg")
        path = fresh.path
        try { camera.launch(shot(fresh).address) } catch (_: ActivityNotFoundException) { person.tell("This phone has no camera app.", isProblem = true) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAllowed ->
        if (isAllowed) take() else person.tell("Viola may not use the camera. You can allow it in your phone's settings.", isProblem = true)
    }
    return { if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) take() else ask.launch(Manifest.permission.CAMERA) }
}
