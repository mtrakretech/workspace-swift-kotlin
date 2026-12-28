package com.violakrd.workspace

import android.app.Application
import com.violakrd.workspace.data.AppGraph

class ViolaApp : Application() {
    /** Everything that lives as long as the app, made on first use. */
    val graph: AppGraph by lazy { AppGraph(this) }
}
