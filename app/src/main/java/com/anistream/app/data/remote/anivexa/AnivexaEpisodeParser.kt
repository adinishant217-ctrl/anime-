package com.anistream.app.data.remote.anivexa

import com.anistream.app.core.common.EpisodeSlug
import com.anistream.app.domain.model.Episode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * One episode as Anivexa publishes it, before AniStream identity is applied.
 *
 * `number` is a double upstream (pahenime and animeheaven can publish `1.5`
 * specials). The domain model numbers episodes with an Int, so a fractional
 * entry is floored and dropped if it collides with an episode that already
 * exists — the app never renumbers silently to make a gap disappear.
 */
data class AnivexaEpisode(
    val provider: String,
    val providerEpisodeId: String?,
    val sourceNumber: Double?,
    val number: Double,
    val title: String?,
    val image: String?,
    val airDate: String?,
    val durationSeconds: Int?,
    val description: String?,
    val subtitled: Boolean,
    val dubbed: Boolean,
    val filler: Boolean
)

/** The episode list one provider returned, plus anything it reported as an error. */
data class AnivexaProviderEpisodes(
    val provider: String,
    val seriesTitle: String?,
    val episodes: List<AnivexaEpisode>,
    val error: String?
) {
    val hasEpisodes: Boolean get() = episodes.isNotEmpty()
}

/**
 * Parses `GET /episodes/...` from Anivexa.
 *
 * The response is a flat object: a few envelope keys (`page`, `type`,
 * `mappings`, `_unknownProviders`) plus one key per provider. A provider key
 * holds either `{ meta, episodes { sub, dub, raw } }` or `{ error, stack }`.
 * Only the fields listed above are read; the `stack` trace is ignored.
 */
object AnivexaEpisodeParser {

    private val envelopeKeys = setOf("page", "type", "mappings", "_unknownProviders")

    fun parse(
        body: String,
        anilistId: Int,
        providerPreference: List<String> = emptyList()
    ): List<AnivexaProviderEpisodes> {
        val root = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return emptyList()

        val parsed = root.entries
            .filter { it.key !in envelopeKeys }
            .mapNotNull { (name, value) ->
                (value as? JsonObject)?.let { parseProvider(name, it, anilistId) }
            }
            .filter { it.error != null || it.hasEpisodes }

        val order = providerPreference.withIndex().associate { (index, name) -> name to index }
        return parsed.sortedBy { order[it.provider] ?: Int.MAX_VALUE }
    }

    private fun parseProvider(
        name: String,
        payload: JsonObject,
        anilistId: Int
    ): AnivexaProviderEpisodes {
        val error = payload["error"].valueOrNull()
        val episodesObject = payload["episodes"] as? JsonObject
            ?: return AnivexaProviderEpisodes(name, null, emptyList(), error)

        val meta = payload["meta"] as? JsonObject
        val seriesTitle = meta?.get("title").valueOrNull()

        val sub = episodesObject["sub"].episodeArray()
        val dub = episodesObject["dub"].episodeArray()

        // Safety: Anivexa episode ids are `watch/<provider>/<anilistId>/<audio>/...`.
        // If a provider ever answers with a different AniList id, that payload is
        // for another title (or season) and is discarded rather than merged.
        val mismatched = (sub + dub).any { episode ->
            val id = episode.stringOrNull("id") ?: return@any false
            !id.contains("/$anilistId/")
        }

        val merged = LinkedHashMap<Double, AnivexaEpisode>()

        fun accept(raw: JsonObject, audio: String) {
            val number = raw.numberOrNull("number") ?: return
            if (number <= 0.0) return
            val existing = merged[number]
            val entry = AnivexaEpisode(
                provider = name,
                providerEpisodeId = raw.stringOrNull("id"),
                sourceNumber = raw.numberOrNull("sourceNumber"),
                number = number,
                title = raw.stringOrNull("title"),
                image = raw.stringOrNull("image") ?: raw.stringOrNull("thumbnail"),
                airDate = raw.stringOrNull("airDate") ?: raw.stringOrNull("aired"),
                durationSeconds = (raw["duration"] as? JsonPrimitive)?.intOrNull,
                description = raw.stringOrNull("description"),
                subtitled = audio == "sub" || existing?.subtitled == true,
                dubbed = audio == "dub" || existing?.dubbed == true,
                filler = (raw["filler"] as? JsonPrimitive)?.booleanOrNull ?: false
            )
            // Keep the first provider entry's metadata, but never lose an audio
            // variant that only the other list reported.
            merged[number] = existing?.copy(
                subtitled = existing.subtitled || entry.subtitled,
                dubbed = existing.dubbed || entry.dubbed
            ) ?: entry
        }

        sub.forEach { accept(it, "sub") }
        dub.forEach { accept(it, "dub") }

        val episodes = merged.values.sortedBy { it.number }
        return AnivexaProviderEpisodes(
            provider = name,
            seriesTitle = seriesTitle,
            episodes = if (mismatched) emptyList() else episodes,
            error = if (mismatched) {
                "Anivexa returned episodes for a different AniList id; ignoring them."
            } else {
                error
            }
        )
    }

    /**
     * Chooses the provider whose numbering AniStream will publish.
     *
     * The first provider (in preference order, then response order) with
     * episodes wins. Other providers are not merged in, because two sites can
     * count a split-cour season differently and mixing them would invent
     * episodes that do not exist.
     */
    fun selectPrimary(providers: List<AnivexaProviderEpisodes>): AnivexaProviderEpisodes? =
        providers.firstOrNull { it.hasEpisodes }
}

/** Maps the chosen provider's list into AniStream episodes keyed by AniList id. */
fun AnivexaProviderEpisodes.toDomainEpisodes(anilistId: Int): List<Episode> {
    val seen = LinkedHashSet<Int>()
    return episodes
        .sortedBy { it.number }
        .mapNotNull { raw ->
            val number = raw.number.toInt()
            if (number <= 0 || !seen.add(number)) return@mapNotNull null
            val cleanedTitle = raw.title?.trim()?.takeIf { it.isNotEmpty() }
            Episode(
                slug = EpisodeSlug.encode(anilistId.toString(), number),
                title = cleanedTitle ?: "Episode $number",
                number = number,
                date = raw.airDate?.take(10),
                url = null,
                displayTitle = cleanedTitle ?: "Episode $number",
                thumbnailUrl = raw.image,
                subtitled = raw.subtitled,
                dubbed = raw.dubbed
            )
        }
}

private fun JsonElement?.episodeArray(): List<JsonObject> =
    (this as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.stringOrNull(key: String): String? = this[key].valueOrNull()

/** A JSON string value, trimmed, ignoring numbers and booleans. */
private fun JsonElement?.valueOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

private fun JsonObject.numberOrNull(key: String): Double? =
    (this[key] as? JsonPrimitive)?.doubleOrNull

