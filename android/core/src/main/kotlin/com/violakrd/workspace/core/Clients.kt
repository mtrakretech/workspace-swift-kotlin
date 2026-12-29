package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.MultipartBody

/** The seven folders that every client has. */
public enum class ClientSection(public val title: String) {
    Brief("Brief"), Logos("Logos"), Fonts("Fonts"), BrandAssets("Brand Assets"), VideoOutro("Video Outro"), Notes("Notes"), Links("Links");

    /** What belongs in it, as it stands under the name on the website. */
    public val words: String
        get() = when (this) {
            Brief -> "Strategy & Directives"
            Logos -> "Vectors & Marks"
            Fonts -> "Typography & Glyphs"
            BrandAssets -> "Colors & Guidelines"
            VideoOutro -> "Video end cards"
            Notes -> "Client notes"
            Links -> "Saved URLs"
        }

    /** Written here, instead of files. */
    public val holdsEntries: Boolean get() = this == Notes || this == Links

    public companion object {
        public fun of(title: String?): ClientSection? = entries.firstOrNull { it.title == title }
    }
}

/** What the server can show inside a page. Everything else is only downloaded. */
public enum class MediaKind {
    Image, Video, Audio, Pdf;

    public companion object {
        private val kinds = mapOf(
            Image to setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "svg"),
            Video to setOf("mp4", "m4v", "mov", "webm", "ogv"),
            Audio to setOf("mp3", "m4a", "aac", "wav", "ogg", "oga", "flac"),
            Pdf to setOf("pdf"),
        )

        public fun of(fileName: String): MediaKind? = fileName.substringAfterLast('.', "").lowercase().let { end -> kinds.entries.firstOrNull { end in it.value }?.key }
    }
}

@Serializable
public data class ClientAsset(
    val id: Int,
    val category: String = "",
    val name: String = "",
    /** Its place inside a folder that was uploaded whole, such as `Logos/print/black.pdf`. */
    @SerialName("relative_path") val relativePath: String? = null,
    @SerialName("is_entry") @Serializable(with = LooseBoolean::class) val isEntry: Boolean = false,
    /** The text of a note, or the address of a link. */
    val content: String? = null,
) {
    val section: ClientSection? get() = ClientSection.of(category)
    val shownName: String get() = relativePath?.ifBlank { null } ?: name
    val kind: MediaKind? get() = if (isEntry) null else MediaKind.of(name)
    val ending: String get() = name.substringAfterLast('.', "").uppercase().take(5).ifEmpty { "FILE" }

    /** Finds part of a name, and also an ending written as `.png`. */
    public fun fits(search: String): Boolean = search.trim().removePrefix(".").let { it.isEmpty() || "$name ${relativePath.orEmpty()}".contains(it, ignoreCase = true) }
}

@Serializable
public data class Client(
    val id: Int,
    val name: String = "",
    val description: String? = null,
    @SerialName("is_active") @Serializable(with = LooseBoolean::class) val isActive: Boolean = true,
    @SerialName("monthly_reels") val monthlyReels: Int = 0,
    @SerialName("monthly_posts") val monthlyPosts: Int = 0,
    @SerialName("monthly_stories") val monthlyStories: Int = 0,
    @SerialName("main_logo_url") val logoUrl: String? = null,
    @SerialName("main_logo_path") val logoPath: String? = null,
    @SerialName("print_primary_color") val primaryColor: String? = null,
    @SerialName("print_accent_color") val accentColor: String? = null,
    @SerialName("print_reel_color") val reelColor: String? = null,
    @SerialName("print_text_color") val textColor: String? = null,
)

/** `GET /clients`: a folder for each client. */
@Serializable
public data class ClientsPage(
    val clients: List<Client> = emptyList(),
    @Serializable(with = FolderAssets::class) val folderAssets: Map<String, List<ClientAsset>> = emptyMap(),
    @SerialName("canDownloadFolderAssets") val canDownload: Boolean = false,
) {
    /** The folders of a client that hold something. */
    public fun filled(client: Client): List<ClientSection> = ClientSection.entries.filter { section ->
        folderAssets["${client.id}"].orEmpty().any { it.section == section } ||
            section == ClientSection.Brief && !client.description.isNullOrBlank() || section == ClientSection.Logos && canDownload && client.logoUrl != null
    }
}

internal object FolderAssets : PhpMapSerializer<List<ClientAsset>>(kotlinx.serialization.builtins.ListSerializer(ClientAsset.serializer()))

/** `GET /clients/{client}`: everything in one client's folders. */
@Serializable
public data class ClientPage(val client: Client, val assets: List<ClientAsset> = emptyList(), @SerialName("canDownloadAssets") val canDownload: Boolean = false) {
    public fun inside(section: ClientSection): List<ClientAsset> = assets.filter { it.section == section }
}

/** A client as an administrator writes it. */
public data class ClientDraft(
    val id: Int? = null,
    val name: String = "",
    val description: String = "",
    val isActive: Boolean = true,
    val reels: Int = 0,
    val designs: Int = 0,
    val stories: Int = 0,
    val primaryColor: String = "#0F3F35",
    val accentColor: String = "#FFD22E",
    val reelColor: String = "#FF3366",
    val textColor: String = "#FFFFFF",
    val logo: Upload? = null,
) {
    public constructor(client: Client) : this(
        client.id, client.name, client.description.orEmpty(), client.isActive, client.monthlyReels, client.monthlyPosts, client.monthlyStories,
        client.primaryColor ?: "#0F3F35", client.accentColor ?: "#FFD22E", client.reelColor ?: "#FF3366", client.textColor ?: "#FFFFFF",
    )

    /** What still stands in the way of saving, or null. */
    val problem: String?
        get() = when {
            name.isBlank() -> "Write the client's name."
            listOf(reels, designs, stories).any { it !in 0..10_000 } -> "A number is too large."
            listOf(primaryColor, accentColor, reelColor, textColor).any { !color.matches(it) } -> "A color is written like #0F3F35."
            (logo?.size ?: 0) > 2L shl 20 -> "The logo can be 2 MB at most."
            else -> null
        }

    internal fun body(): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
        // PHP reads files only from a POST, so a change to a client says what it is in a field.
        if (id != null) addFormDataPart("_method", "PUT")
        for ((name, value) in listOf(
            "name" to name.trim(), "description" to description.trim(), "is_active" to if (isActive) "1" else "0",
            "monthly_reels" to "$reels", "monthly_posts" to "$designs", "monthly_stories" to "$stories",
            "print_primary_color" to primaryColor, "print_accent_color" to accentColor, "print_reel_color" to reelColor, "print_text_color" to textColor,
        )) addFormDataPart(name, value)
        logo?.let { addFormDataPart("main_logo", it.name, it.body()) }
    }.build()

    private companion object {
        val color = Regex("#[0-9A-Fa-f]{6}")
    }
}

public val Access.canUploadAssets: Boolean get() = isAdmin || can("workspace-assets-upload")

public fun WorkspaceHttp.assetFile(client: Int, asset: ClientAsset): HttpUrl = address("clients/$client/assets/${asset.id}")

/** For looking at it inside the app. A [small] picture is made by the server; a film becomes one that every phone can play. */
public fun WorkspaceHttp.assetMedia(client: Int, asset: ClientAsset, small: Boolean = false): HttpUrl =
    address("clients/$client/assets/${asset.id}/media", mapOf("preview" to "1".takeIf { small }))

/** The filmed videos of a month as a CSV file. */
public fun WorkspaceHttp.productionTable(month: java.time.YearMonth, client: Int?): HttpUrl =
    address("reports/production-team/export", mapOf("month" to "$month", "client_id" to client?.toString().orEmpty(), "status" to "all"))

public fun WorkspaceHttp.originalLogo(client: Int): HttpUrl = address("clients/$client/assets/original-logo")
