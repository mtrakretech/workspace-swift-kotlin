package com.violakrd.workspace.ui.parts

import androidx.compose.runtime.staticCompositionLocalOf

/** Knows of a page with words that are not saved, so that leaving it by another way than "Back" asks too. */
class Unsaved {
    /** Set while such a page is open. It shows its question and goes on only after a yes. */
    var ask: ((go: () -> Unit) -> Unit)? = null
    fun before(go: () -> Unit) = ask?.invoke(go) ?: go()
}

val LocalUnsaved = staticCompositionLocalOf { Unsaved() }
