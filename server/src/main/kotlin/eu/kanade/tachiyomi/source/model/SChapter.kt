@file:Suppress("ktlint:standard:property-naming")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

interface SChapter : Serializable {
    var url: String

    var name: String

    var thumbnail: Thumbnail?

    var volume: String?

    var chapter_number: Float

    var number: String?

    var scanlator: String?

    var scanlators: List<String>

    var date_upload: Long

    var language: String?

    var contentAccess: ContentAccess

    var note: String?

    var stats: Stats

    var hasMusic: Boolean

    /**
     * Source-specific metadata introduced by TachiyomiX 1.6.
     */
    var memo: JsonObject

    fun copyFrom(other: SChapter) {
        name = other.name
        url = other.url
        date_upload = other.date_upload
        runCatching { other.volume }.getOrNull()?.let { volume = it }
        chapter_number = other.chapter_number
        runCatching { other.number }.getOrNull()?.let { number = it }
        scanlator = other.scanlator
        runCatching { other.scanlators }.getOrNull()?.let { scanlators = it }
        runCatching { other.language }.getOrNull()?.let { language = it }
        runCatching { other.contentAccess }.getOrNull()?.let { contentAccess = it }
        runCatching { other.note }.getOrNull()?.let { note = it }
        runCatching { other.stats }.getOrNull()?.let { stats = it }
        runCatching { other.hasMusic }.getOrNull()?.let { hasMusic = it }
        runCatching { other.thumbnail }.getOrNull()?.let { thumbnail = it }
        runCatching { other.memo }.getOrNull()?.let { memo = it }
    }

    class Thumbnail(
        val url: String,
        val aspectRatio: Double = 1.0,
    )

    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
    )

    sealed interface ContentAccess {
        data object Open : ContentAccess

        data object Unlocked : ContentAccess

        data object Locked : ContentAccess

        @OptIn(ExperimentalTime::class)
        data class Scheduled(
            val unlockAt: Instant,
        ) : ContentAccess
    }

    companion object {
        fun create(): SChapter = SChapterImpl()
    }
}
