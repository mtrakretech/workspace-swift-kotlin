package com.violakrd.workspace.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Something that is asked of the server again and again, by many places in the app. It never runs twice side by side.
 * Whoever asks gets an answer that began after the question, and one that failed is tried again by itself.
 * Use it from the one thread of its [scope].
 */
public class Fetch(
    private val scope: CoroutineScope,
    /** After a false the work runs again when each of these is over, until it works. */
    private val pauses: List<Long> = listOf(400, 1_000, 2_000, 4_000),
    private val work: suspend () -> Boolean,
) {
    private var running: Job? = null
    private var again: Job? = null
    private var isAskedAgain = false
    private var failures = 0

    public fun run(): Job {
        running?.takeIf { it.isActive }?.let { isAskedAgain = true; return it }
        again?.cancel(); again = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var isDone: Boolean
            do { isAskedAgain = false; isDone = work() } while (isAskedAgain)
            if (isDone) failures = 0 else later()
        }
        running = job
        job.start()
        return job
    }

    private fun later() {
        val pause = pauses.getOrNull(failures) ?: return run { failures = 0 }
        failures++
        // Let go of first, so that asking does not stop itself.
        again = scope.launch { delay(pause); again = null; run() }
    }
}
