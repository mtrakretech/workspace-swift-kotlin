package com.violakrd.workspace.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** `GET /workspace/inspiration`: one document with everything on the board. The team's board counts its [revision]s. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class InspirationBoard(@EncodeDefault val items: List<Idea> = emptyList(), @EncodeDefault val categories: List<Category> = emptyList(), @EncodeDefault val revision: Int = 0) {
    @Serializable
    public data class Category(val id: String, val name: String) {
        public companion object { public fun new(name: String): Category = Category("custom-" + UUID.randomUUID().toString().take(18), name.trim()) }
    }

    public fun ideas(category: String): List<Idea> = items.filter { it.clientId == category }.sortedByDescending { it.moment }
    public fun cover(category: String): String? = ideas(category).firstNotNullOfOrNull { it.picture }

    /** Null when the name can be used for a category. */
    public fun problem(name: String, own: String? = null): String? = when {
        name.isBlank() -> "Write a name."
        name.trim().length > 60 -> "The name can have 60 letters."
        categories.any { it.id != own && it.name.equals(name.trim(), ignoreCase = true) } -> "A category with this name already exists."
        own == null && categories.size >= 40 -> "There are already 40 categories."
        else -> null
    }

    public fun with(category: Category): InspirationBoard = copy(categories = categories + category)
    public fun renamed(id: String, name: String): InspirationBoard =
        copy(categories = categories.map { if (it.id == id) it.copy(name = name.trim()) else it }, items = items.map { if (it.clientId == id) it.copy(category = name.trim()) else it })
    public fun without(category: String): InspirationBoard = copy(categories = categories.filter { it.id != category }, items = items.filter { it.clientId != category })
    public fun with(idea: Idea): InspirationBoard = if (items.any { it.id == idea.id }) copy(items = items.map { if (it.id == idea.id) idea else it }) else copy(items = listOf(idea) + items)
    public fun withoutIdea(id: String): InspirationBoard = copy(items = items.filter { it.id != id })
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Idea(
    val id: String, @EncodeDefault val title: String = "Inspiration", @EncodeDefault val category: String = "", val clientId: String? = null, val industryType: String? = null,
    val note: String? = null, val sourceUrl: String? = null, val imageUrl: String? = null, val images: List<String>? = null,
    val isPinned: Boolean? = null, val linkPreview: Boolean? = null, val viewerLiked: Boolean? = null, val likeCount: Int? = null,
    val createdAt: String? = null, val updatedAt: String? = null, val author: Author? = null,
) {
    @Serializable public data class Author(val id: String? = null, val name: String? = null, val avatar: String? = null)

    val picture: String? get() = images?.firstOrNull() ?: imageUrl?.ifBlank { null }
    val moment: Instant get() = (createdAt ?: updatedAt)?.let(::parseWorkspaceTime) ?: Instant.EPOCH
    /** Old ideas had their link in the note. */
    val link: String? get() = (sourceUrl?.ifBlank { null } ?: note?.takeIf(::isLink))?.trim()
    val words: String get() = note?.trim().orEmpty().takeIf { it != link }.orEmpty()
    val platform: String? get() = link?.let(::platformOf)
    /** What stands on the button of the link. */
    val linkWords: String? get() = link?.let { platformOf(it) ?: host(it)?.removePrefix("www.") ?: "Saved link" }
    /** A post saved from Instagram and such opens there. A photo of our own opens large. */
    val opensLink: Boolean get() = picture == null && link != null || platform != null && (linkPreview == true || picture?.startsWith(OWN) != true)

    public fun written(note: String, now: Instant = Instant.now()): Idea = copy(sourceUrl = link, note = note.trim().take(4000), updatedAt = stamp(now))
    public fun linked(link: String, now: Instant = Instant.now()): Idea = copy(note = words, sourceUrl = fullLink(link).ifBlank { null }, updatedAt = stamp(now))

    public companion object {
        private const val OWN = "/clients-calendar/workspace/inspiration/images/"
        private val platforms = listOf(
            "Instagram" to listOf("instagram.com", "instagr.am"), "Facebook" to listOf("facebook.com", "fb.watch", "fb.com"), "TikTok" to listOf("tiktok.com"),
            "Pinterest" to listOf("pinterest.com", "pin.it"), "X" to listOf("x.com", "twitter.com"),
        )

        internal fun stamp(now: Instant) = "${now.truncatedTo(ChronoUnit.MILLIS)}"
        public fun isLink(text: String): Boolean = Regex("(?i)^(https?://|www\\.)\\S+$").matches(text.trim())
        public fun fullLink(text: String): String = text.trim().let { if (it.startsWith("www.", ignoreCase = true)) "https://$it" else it }
        private fun host(link: String): String? = runCatching { java.net.URI(fullLink(link)).host?.lowercase() }.getOrNull()
        public fun platformOf(link: String): String? = host(link)?.let { host -> platforms.firstOrNull { (_, all) -> all.any { host == it || host.endsWith(".$it") } }?.first }
        /** A link that is a picture itself is shown as one. */
        public fun isPicture(link: String): Boolean = Regex("(?i)\\.(jpe?g|png|gif|webp|avif)([?#].*)?$").containsMatchIn(link.trim())
        /** The small version, which only our own pictures have. */
        public fun small(address: String): String = if (address.startsWith(OWN)) address + (if ('?' in address) "&" else "?") + "thumbnail=1" else address

        public fun new(category: InspirationBoard.Category, picture: String?, link: String, note: String, isPreview: Boolean = false, now: Instant = Instant.now()): Idea {
            val words = note.trim()
            val source = fullLink(link).ifBlank { null }
            return Idea(
                "insp_${UUID.randomUUID()}", if (source != null) "Web Resource" else words.take(30).ifBlank { "Inspiration" }, category.name, category.id, category.id, words, source,
                images = listOfNotNull(picture), isPinned = false, linkPreview = isPreview, viewerLiked = false, likeCount = 0, createdAt = stamp(now), updatedAt = stamp(now),
            )
        }
    }
}

/** A picture for a category that has none, chosen by the words in its name. */
public enum class CategorySign(words: String) {
    Laundry("laundry|laundries|dry clean(ing|ers?)"), Boxes("3d|logos?"), Gift("christmas|xmas|festive|holidays?"), Food("restaurants?|resturants?|restaraunts?|food|dining|catering|kitchen"),
    Gym("gyms?|fitness|workouts?|training|sports?"), Coffee("coffee|cafes?|café|baker(y|ies)"), Drinks("juice|drinks?|beverages?|bars?"), Laser("lasers?"),
    Flower("beauty|salon|spa|cosmetics?|makeup|skincare|flowers?|florist"), Clean("cleaning|cleaners?|car wash"), Interior("interiors?|furniture|decor|decoration"),
    Building("real estate|property|properties|construction|arch|architects?|architecture|architectural|building"), Car("cars?|automotive|auto|vehicles?|garage"),
    Jewel("jewell?e?ry|jewels?|luxury|diamonds?"), Tech("technology|tech|software|digital|computers?|it"), Health("health|healthcare|medical|clinic|hospital|dental|dentist|pharmacy"),
    Clothes("fashion|clothing|clothes|apparel|boutique"), School("education|school|university|learning|courses?"), Travel("travel|tourism|tours?|airline|flights?"),
    Hotel("hotels?|hospitality|resorts?|accommodation"), Bank("finance|bank|banking|accounting|investment"), Camera("photography|photographer|camera|video|film"),
    Pets("pets?|animals?|veterinary|vet"), Games("games?|gaming|toys?|play"), Art("art|artists?|artwork|illustration|illustrator"), Agency("agency|agencies|advertising|marketing|branding"),
    Package("products?|goods|packaging"), Service("services?|maintenance|repair"), Shop("shops?|shopping|store|retail|market"), Other("(?!)");

    private val found = Regex("\\b($words)\\b", RegexOption.IGNORE_CASE)

    public companion object { public fun of(name: String): CategorySign = entries.firstOrNull { it.found.containsMatchIn(name) } ?: Other }
}
