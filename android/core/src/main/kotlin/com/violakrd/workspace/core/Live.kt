package com.violakrd.workspace.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.random.Random

@Serializable
public data class LiveMarks(@Serializable(with = Marks::class) val areas: Map<String, JsonPrimitive> = emptyMap())

internal object Marks : PhpMapSerializer<JsonPrimitive>(JsonPrimitive.serializer())

/**
 * The server marks each kind of saved change with a number. Asking for the numbers costs it no database work, so the
 * open app asks every three seconds or sooner and reloads only the screens whose number moved.
 */
public class Live(
    /** Asked again for each round, as an open chat wants to know sooner. */
    private val every: () -> Long = { 3_000 },
    private val spread: () -> Long = { Random.nextLong(1_200) },
    /** The first answer, from which on every change is told. */
    private val began: () -> Unit = {},
    private val marks: suspend () -> LiveMarks,
) {
    /** The areas that changed. Collect it while the app is on screen and stop when it is not. */
    public fun changes(): Flow<Set<String>> = flow {
        var known: Map<String, String?>? = null
        var failures = 0
        while (true) {
            try {
                val fresh = marks().areas.mapValues { it.value.contentOrNull }
                val before = known
                known = fresh
                failures = 0
                if (before == null) began()
                val changed = if (before == null) emptySet() else fresh.keys.filterTo(mutableSetOf()) { fresh[it] != before[it] }
                if (changed.isNotEmpty()) {
                    // A short wait of its own for each phone, so the whole team does not ask in the same moment.
                    delay(spread())
                    emit(changed)
                }
            } catch (_: WorkspaceError) {
                failures++
            }
            // One lost answer is asked for again at once. Only a server that stays away is asked less and less.
            delay(minOf(30_000, every() shl (minOf(failures, 6) - 1).coerceAtLeast(0)))
        }
    }

    public companion object {
        /** The marks cost the server next to nothing. Whoever looks at chats where something just happened asks most often. */
        public fun pace(isWatched: Boolean, quiet: Long): Long = if (!isWatched) 3_000 else if (quiet < 45_000) 350 else 600
    }
}
