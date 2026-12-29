@file:Suppress("ktlint:standard:property-naming")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SManga : Serializable {
    var url: String

    var title: String

    var altTitles: List<String>

    var thumbnail_url: String?

    var banner: String?

    var artist: String?

    var author: String?

    var status: Int

    var language: String?

    var originalLanguage: String?

    var contentRating: ContentRating?

    var rating: Rating?

    var description: String?

    var genre: String?

    var genres: List<String>

    var externalLinks: List<ExternalLink>

    var extraInfo: List<ExtraInfo>

    var trackers: Map<Tracker, String>

    var stats: Stats

    var readingMode: ReadingMode?

    var update_strategy: UpdateStrategy

    var initialized: Boolean

    /**
     * Source-specific metadata introduced by TachiyomiX 1.6.
     */
    var memo: JsonObject

    fun copyFrom(other: SManga) {
        title = other.title

        if (other.author != null) {
            author = other.author
        }

        if (other.artist != null) {
            artist = other.artist
        }

        if (other.description != null) {
            description = other.description
        }

        runCatching { other.genres }.getOrNull()?.let { genres = it }
        runCatching { other.genre }.getOrNull()?.let { genre = it }

        if (other.thumbnail_url != null) {
            thumbnail_url = other.thumbnail_url
        }

        status = other.status
        runCatching { other.altTitles }.getOrNull()?.let { altTitles = it }
        runCatching { other.banner }.getOrNull()?.let { banner = it }
        runCatching { other.language }.getOrNull()?.let { language = it }
        runCatching { other.originalLanguage }.getOrNull()?.let { originalLanguage = it }
        runCatching { other.contentRating }.getOrNull()?.let { contentRating = it }
        runCatching { other.rating }.getOrNull()?.let { rating = it }
        runCatching { other.externalLinks }.getOrNull()?.let { externalLinks = it }
        runCatching { other.extraInfo }.getOrNull()?.let { extraInfo = it }
        runCatching { other.trackers }.getOrNull()?.let { trackers = it }
        runCatching { other.stats }.getOrNull()?.let { stats = it }
        runCatching { other.readingMode }.getOrNull()?.let { readingMode = it }
        runCatching { other.update_strategy }.getOrNull()?.let { update_strategy = it }
        runCatching { other.memo }.getOrNull()?.let { memo = it }

        if (!initialized) {
            initialized = other.initialized
        }
    }

    fun copy(): SManga =
        create().also {
            it.url = url
            it.title = title
            it.altTitles = altTitles
            it.artist = artist
            it.author = author
            it.description = description
            it.genre = genre
            it.genres = genres
            it.status = status
            it.thumbnail_url = thumbnail_url
            it.banner = banner
            it.language = language
            it.originalLanguage = originalLanguage
            it.contentRating = contentRating
            it.rating = rating
            it.externalLinks = externalLinks
            it.extraInfo = extraInfo
            it.trackers = trackers
            it.stats = stats
            it.readingMode = readingMode
            it.update_strategy = update_strategy
            it.initialized = initialized
            it.memo = memo
        }

    class Rating(
        val score: Int,
        val votes: Int? = null,
    )

    class ExternalLink(
        val label: String,
        val url: String,
        val language: String? = null,
    )

    class ExtraInfo(
        val label: String,
        val value: String,
    )

    enum class Tracker {
        AniList,
        Bangumi,
        Comick,
        Hikka,
        Kitsu,
        MangaBaka,
        MangaUpdates,
        MyAnimeList,
        Shikimori,
        AnimePlanet,
        NovelUpdates,
    }

    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
        val followers: Long? = null,
    )

    enum class ContentRating {
        Everyone,
        Teen,
        Mature,
        Adults,
    }

    enum class ReadingMode {
        RightToLeft,
        LeftToRight,
        LongStrip,
    }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6
        const val DROPPED = 7
        const val UPCOMING = 8

        fun create(): SManga = SMangaImpl()
    }
}
