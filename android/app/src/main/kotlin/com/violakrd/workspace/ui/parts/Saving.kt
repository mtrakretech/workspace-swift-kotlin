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

/** Saves a file of our own site to `Downloads/Viola`. */
@Composable
fun rememberSaver(person: SignedIn): (HttpUrl, String) -> Unit {
    val save = rememberKeeper(person)
    return { address, name ->
        save {
            person.tell("Saving the file.")
            val saved = person.graph.downloads.keep(address, name)
            if (saved == null) person.tell("This file could not be saved.", isProblem = true) else person.tell("Saved to Downloads/Viola: $saved")
        }
    }
}

/** Runs something that writes into the phone's own folders. Up to Android 9 the phone has to allow that first. */
@Composable
fun rememberKeeper(person: SignedIn): (suspend () -> Unit) -> Unit {
    val context = LocalContext.current
    var asked by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isAllowed ->
        val work = asked
        if (isAllowed && work != null) person.scope.launch { work() } else person.tell("Your phone does not let Viola save files.", isProblem = true)
    }
    return { work ->
        if (Build.VERSION.SDK_INT >= 29 || context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) person.scope.launch { work() }
        else { asked = work; ask.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}
