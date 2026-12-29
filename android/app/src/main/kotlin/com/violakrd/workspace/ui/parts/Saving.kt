package com.violakrd.workspace.ui.parts

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.violakrd.workspace.session.SignedIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/** Saves a file of our own site to `Downloads/Viola`. Up to Android 9 the phone has to allow that first. */
@Composable
fun rememberSaver(person: SignedIn): (HttpUrl, String) -> Unit {
    val context = LocalContext.current
    var asked by remember { mutableStateOf<Pair<HttpUrl, String>?>(null) }
    fun save(address: HttpUrl, name: String) {
        person.scope.launch {
            person.tell("Saving the file.")
            val saved = person.graph.downloads.keep(address, name)
            if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAllowed ->
        val file = asked
        if (isAllowed && file != null) save(file.first, file.second) else person.tell("Your phone does not let Viola save files.", isProblem = true)
    }
    return { address, name ->
        if (Build.VERSION.SDK_INT >= 29 || context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) save(address, name)
        else { asked = address to name; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}
