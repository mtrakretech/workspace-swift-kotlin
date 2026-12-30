package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate

/** `GET /reports`: the numbers between two days, for all clients or for one. A client sees only their own businesses. */
@Serializable
public data class ReportPage(
    /** How many tasks are late. Only a Super Admin gets this number. */
    val lateWork: Int? = null,
    @SerialName("designSummary") val designs: Designs = Designs(),
    @SerialName("reelSummary") val reels: Reels = Reels(),
    @SerialName("productionReport") private val production: Production = Production(),
    @SerialName("packageProgress") private val packages: List<Package> = emptyList(),
    val topClients: List<TopClient> = emptyList(),
    /** The days of the report in words, for its paper. */
    val packageMonth: String = "",
    @SerialName("startDate") private val start: String = "",
    @SerialName("endDate") private val end: String = "",
    private val stats: Stats = Stats(),
) {
    @Serializable
    public data class Designs(@SerialName("scheduled") val planned: Int = 0, val completed: Int = 0, val pending: Int = 0)

    @Serializable
    public data class Reels(
        @SerialName("scheduled") val planned: Int = 0,
        val extra: Int = 0,
        val completed: Int = 0,
        /** Edited, and not posted yet. */
        val edited: Int = 0,
        val pending: Int = 0,
    )

    @Serializable
    public data class Choice(val id: Int, val name: String = "", @SerialName("logo_url") val logoUrl: String? = null)

    @Serializable
    public data class Production(internal val clients: List<Choice> = emptyList(), internal val filters: Filters = Filters())

    @Serializable
    public data class Filters(@SerialName("client_id") internal val clientId: JsonElement = JsonNull)

    /** How much of a client's package is planned. */
    @Serializable
    public data class Package(
        val id: Int,
        val name: String = "",
        val logo: String? = null,
        private val counts: Map<String, Count> = emptyMap(),
        /** 0 to 100. */
        val progress: Int = 0,
        val hasPackage: Boolean = false,
    ) {
        @Serializable
        public data class Count(val scheduled: Int = 0, val quota: Int = 0)

        val designs: Count get() = counts["posts"] ?: Count()
        val reels: Count get() = counts["reels"] ?: Count()
        val stories: Count get() = counts["stories"] ?: Count()
        val isCovered: Boolean get() = hasPackage && progress == 100
    }

    @Serializable
    public data class TopClient(val id: Int, val name: String = "", val logo: String? = null, @SerialName("posts") val designs: Int = 0, val reels: Int = 0, val stories: Int = 0)

    @Serializable
    public data class Stats(
        internal val employees: List<Amount> = emptyList(),
        internal val clients: List<Amount> = emptyList(),
        internal val workTypes: List<Amount> = emptyList(),
        internal val phases: List<Amount> = emptyList(),
        internal val completion: List<Completion> = emptyList(),
        internal val timeline: List<Point> = emptyList(),
        internal val recordings: List<Recordings> = emptyList(),
    )

    @Serializable
    public data class Amount(
        val name: String = "", val count: Int = 0, val design: Int = 0, @SerialName("video") val reel: Int = 0, val color: String? = null,
        @SerialName("avatar_url") val avatar: String? = null,
        /** A client's own color. */
        @SerialName("primary_color") val brand: String? = null,
    )

    @Serializable
    public data class Completion(internal val completed: Int = 0)

    @Serializable
    public data class Point(@SerialName("raw_date") private val date: String = "", @SerialName("posts") val designs: Int = 0, @SerialName("productions") val reels: Int = 0) {
        val day: LocalDate? get() = parseWorkspaceDay(date)
    }

    /** The named videos of a client: how many were filmed, and how far they are. */
    @Serializable
    public data class Recordings(val name: String = "", @SerialName("total") val filmed: Int = 0, val edited: Int = 0, val posted: Int = 0)

    /** Someone's tasks in these days, and how many of them are done. */
    public data class Person(val name: String, val avatar: String?, val designs: Int, val reels: Int, val total: Int, val done: Int) {
        /** Work that is neither a design nor a reel. */
        val other: Int get() = maxOf(0, total - designs - reels)
    }

    val from: LocalDate? get() = parseWorkspaceDay(start)
    val through: LocalDate? get() = parseWorkspaceDay(end)
    val clients: List<Choice> get() = production.clients
    val clientId: Int? get() = (production.filters.clientId as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    /** In the order of the server, as they are printed. */
    val printedPackages: List<Package> get() = packages

    /** The full packages first, then the ones nearest to it. */
    val clientPackages: List<Package>
        get() = packages.sortedWith(compareByDescending<Package> { it.isCovered }.thenByDescending { it.progress }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    /** The busiest first. The server counts both lists over the same people in the same order. */
    val people: List<Person>
        get() = stats.employees.mapIndexed { place, one ->
            Person(one.name, one.avatar, one.design, one.reel, one.count, stats.completion.getOrNull(place)?.completed ?: 0)
        }.sortedByDescending { it.total }
    val byClient: List<Amount> get() = stats.clients.sortedByDescending { it.count }
    val byType: List<Amount> get() = stats.workTypes.sortedByDescending { it.count }
    val timeline: List<Point> get() = stats.timeline
    val recordings: List<Recordings> get() = stats.recordings.sortedByDescending { it.filmed }

    /** Designs, reels, and the tasks that are both. */
    val phases: Triple<Int, Int, Int>
        get() {
            fun count(name: String) = stats.phases.firstOrNull { it.name.equals(name, ignoreCase = true) }?.count ?: 0
            return Triple(count("Post Only"), count("Production Only"), count("Both Phases"))
        }
}

/** `GET /reports/late-work`: every task that is not done, the oldest first. Only a Super Admin can open it. */
@Serializable
public data class LateWorkPage(val tasks: List<Item> = emptyList(), val employees: List<Face> = emptyList()) {
    @Serializable
    public data class Face(val id: Int, val name: String = "", val image: String? = null)

    @Serializable
    public data class Item(
        val id: Int,
        @SerialName("due") private val date: String? = null,
        @SerialName("late") val isLate: Boolean = false,
        val client: Face? = null,
        val name: String = "",
        val type: String? = null,
        val color: String? = null,
        val notes: String = "",
        val people: List<Face> = emptyList(),
    ) {
        /** The last of its days. */
        val due: LocalDate? get() = parseWorkspaceDay(date)
    }

    /** Everybody who has an open task, also people who have left. */
    val people: List<Face> get() = tasks.flatMap { it.people }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    val clients: List<Face> get() = tasks.mapNotNull { it.client }.distinctBy { it.id }.sortedBy { it.name.lowercase() }

    public fun shown(lateOnly: Boolean, person: Int?, client: Int?): List<Item> = tasks.filter { task ->
        (task.isLate || !lateOnly) && (person == null || task.people.any { it.id == person }) && (client == null || task.client?.id == client)
    }
}
