package com.nuvio.app.features.streams

import kotlin.math.max
import kotlinx.serialization.Serializable

/** What smart ranking compares, one after the other: a later one only breaks ties of those before it. */
@Serializable
enum class SmartRankingCriterion { ADDON, QUALITY, LANGUAGE, EPISODE, SIZE }

/** The user's rules for the "smart ranking" auto-play mode. */
@Serializable
data class SmartRankingSettings(
    val priority: List<SmartRankingCriterion> = SmartRankingCriterion.entries,
    /** Addon names, best first. Installed addons missing here follow in their default order. */
    val addonOrder: List<String> = emptyList(),
    /** Quality tiers, best first. Tiers missing here rank last, higher resolutions first. */
    val qualityOrder: List<String> = listOf("1080p", "4K", "720p"),
    /** Names from [SmartRankingLanguages], best first. */
    val languageOrder: List<String> = listOf(SmartRankingLanguages.ENGLISH),
    /** Releases that say nothing about their language are usually plain English ones. */
    val unknownLanguageIsEnglish: Boolean = true,
    /** Leaves out sources a debrid service would still have to download. */
    val cachedOnly: Boolean = true,
    /** Prefers releases naming the episode, for shows release groups number differently. */
    val matchEpisodeName: Boolean = true,
    val maxSizeGb: Int = 20,
    val idealMovieMinGb: Float = 2f,
    val idealMovieMaxGb: Float = 3.5f,
    val idealEpisodeMinGb: Float = 0f,
    val idealEpisodeMaxGb: Float = 1.5f,
    /** Whole words that drop a release when its title has them. */
    val excludedWords: List<String> = listOf(
        "trailer", "sample", "cam", "hdcam", "camrip", "hdts", "telesync", "telecine",
    ),
    /** Seconds the pick is shown before it plays; 0 plays at once. */
    val countdownSeconds: Int = 5,
    /** Picks from what has arrived after this long. */
    val maxWaitSeconds: Int = 15,
    /** How long the list must be quiet once the addons ranked by name have answered. */
    val settleSeconds: Float = 1.5f,
    /** How long the list must be quiet once the best addon has answered. */
    val idleSeconds: Int = 5,
) {
    /** The stored priority with every criterion exactly once. */
    val fullPriority: List<SmartRankingCriterion>
        get() = (priority + SmartRankingCriterion.entries).distinct()
}

/** The title being played, which ranking needs besides the rules. */
data class SmartRankingContext(
    val settings: SmartRankingSettings = SmartRankingSettings(),
    val isMovie: Boolean = false,
    val episodeName: String? = null,
)

internal class SmartRankingLanguage(val name: String, val flags: Set<String>, keywords: List<String>) {
    val keywordRegex: Regex = wholeWordRegex(keywords)
}

/**
 * The languages smart ranking can tell apart. Torrentio shows every Indian language as the same
 * flag, so those are found by the words in the release title only.
 */
internal object SmartRankingLanguages {
    const val ENGLISH = "English"

    val all: List<SmartRankingLanguage> = listOf(
        SmartRankingLanguage(ENGLISH, setOf(flag("GB"), flag("US")), listOf("eng", "english")),
        SmartRankingLanguage("Malayalam", emptySet(), listOf("mal", "malayalam")),
        SmartRankingLanguage("Hindi", emptySet(), listOf("hin", "hindi")),
        SmartRankingLanguage("Tamil", emptySet(), listOf("tam", "tamil")),
        SmartRankingLanguage("Telugu", emptySet(), listOf("tel", "telugu")),
        SmartRankingLanguage("Kannada", emptySet(), listOf("kan", "kannada")),
        SmartRankingLanguage("Bengali", emptySet(), listOf("ben", "bengali")),
        SmartRankingLanguage("Arabic", setOf(flag("SA"), flag("AE")), listOf("ara", "arabic")),
        SmartRankingLanguage("Chinese", setOf(flag("CN"), flag("TW")), listOf("chi", "chinese", "mandarin")),
        SmartRankingLanguage("Dutch", setOf(flag("NL")), listOf("dut", "dutch")),
        SmartRankingLanguage("French", setOf(flag("FR")), listOf("fre", "french", "vff", "truefrench")),
        SmartRankingLanguage("German", setOf(flag("DE")), listOf("ger", "german", "deutsch")),
        SmartRankingLanguage("Italian", setOf(flag("IT")), listOf("ita", "italian")),
        SmartRankingLanguage("Japanese", setOf(flag("JP")), listOf("jpn", "japanese")),
        SmartRankingLanguage("Korean", setOf(flag("KR")), listOf("kor", "korean")),
        SmartRankingLanguage("Polish", setOf(flag("PL")), listOf("pol", "polish", "lektor")),
        SmartRankingLanguage("Portuguese", setOf(flag("PT"), flag("BR")), listOf("por", "portuguese", "dublado")),
        SmartRankingLanguage("Russian", setOf(flag("RU")), listOf("rus", "russian")),
        SmartRankingLanguage("Spanish", setOf(flag("ES"), flag("MX")), listOf("spa", "spanish", "latino", "castellano")),
        SmartRankingLanguage("Turkish", setOf(flag("TR")), listOf("tur", "turkish")),
    )

    fun byName(name: String): SmartRankingLanguage? = all.firstOrNull { it.name.equals(name, ignoreCase = true) }
}

/** What ranking read from one stream, with its rank per criterion (lower is better). */
internal data class SmartRankedStream(
    val stream: StreamItem,
    val title: String,
    val quality: String,
    val sizeGb: Double?,
    val seeders: Int,
    val language: String?,
    /** Whether the release names the episode; null when there is no episode name to look for. */
    val namesEpisode: Boolean?,
    private val ranks: Map<SmartRankingCriterion, Int>,
    val sizeDistance: Double,
    val resolution: Int,
    val index: Int,
) {
    fun rank(criterion: SmartRankingCriterion): Int = ranks[criterion] ?: 0
}

/** Ranks streams the way the user's rules say. Everything it knows comes from the text addons show. */
internal object SmartStreamRanking {
    val qualityTiers = listOf("4K", "1080p", "720p", "480p")

    private val sizeRegex = Regex("💾\\s*([\\d.,]+)\\s*(TB|GB|MB|KB)", RegexOption.IGNORE_CASE)
    private val seedersRegex = Regex("(?:👤|👥)\\s*(\\d+)")
    private val resolutionRegex = Regex("\\b(\\d{3,4})p\\b", RegexOption.IGNORE_CASE)
    private val ultraHdRegex = Regex("\\b(2160p|4k|uhd)\\b", RegexOption.IGNORE_CASE)

    /** "[TB download] Torrentio" and the like: the service has to download it before it plays. */
    private val uncachedRegex = Regex("\\[[^]]*(?:download|⏳|⬇)[^]]*]", RegexOption.IGNORE_CASE)
    private val multiAudioRegex = Regex("\\bmulti[ -]?audio\\b", RegexOption.IGNORE_CASE)
    private val genericEpisodeNameRegex = Regex("^(episode|ep\\.?|part|chapter)\\s*\\d+$", RegexOption.IGNORE_CASE)
    private val nonWordRegex = Regex("[^\\p{L}\\p{N}]+")
    private val leadingArticleRegex = Regex("^(the|a|an) ")

    fun rank(streams: List<StreamItem>, context: SmartRankingContext): List<SmartRankedStream> {
        val settings = context.settings
        val addonOrder = addonOrder(settings.addonOrder, streams.map { it.addonName })
        // A media server set to be preferred leads the list, and stays ahead of every addon.
        val serverFirst = streams.firstOrNull()?.serverTarget != null
        val excluded = settings.excludedWords.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let(::wholeWordRegex)
        val languages = settings.languageOrder.mapNotNull(SmartRankingLanguages::byName)
        val episodeWords = episodeWords(context)

        val ranked = streams.mapIndexedNotNull { index, stream ->
            val read = read(stream)
            when {
                settings.cachedOnly && stream.isKnownUncached() -> return@mapIndexedNotNull null
                excluded?.containsMatchIn(read.title) == true -> return@mapIndexedNotNull null
                read.sizeGb != null && read.sizeGb > settings.maxSizeGb -> return@mapIndexedNotNull null
            }
            val languageRank = languageRank(read, languages, settings.unknownLanguageIsEnglish)
            val namesEpisode = episodeWords?.let { words -> names(read.searchText, words) }
            val sizeDistance = sizeDistance(read.sizeGb, context)
            SmartRankedStream(
                stream = stream,
                title = read.title,
                quality = read.quality,
                sizeGb = read.sizeGb,
                seeders = read.seeders,
                language = languages.getOrNull(languageRank)?.name,
                namesEpisode = namesEpisode,
                ranks = mapOf(
                    SmartRankingCriterion.ADDON to
                        if (serverFirst && stream.serverTarget != null) -1 else addonOrder.indexOf(stream.addonName),
                    SmartRankingCriterion.QUALITY to settings.qualityOrder
                        .indexOfFirst { it.equals(read.quality, ignoreCase = true) }
                        .let { if (it >= 0) it else settings.qualityOrder.size },
                    SmartRankingCriterion.LANGUAGE to languageRank,
                    SmartRankingCriterion.EPISODE to if (namesEpisode == false) 1 else 0,
                    SmartRankingCriterion.SIZE to if (sizeDistance == 0.0) 0 else 1,
                ),
                sizeDistance = sizeDistance,
                resolution = read.resolution,
                index = index,
            )
        }
        return ranked.sortedWith(comparator(settings.fullPriority))
    }

    /** [stored] names that are installed, then the other [installed] ones: Torrentio and Jackettio first. */
    fun addonOrder(stored: List<String>, installed: List<String>): List<String> {
        val names = installed.distinct()
        val chosen = stored.filter { it in names }.distinct()
        return chosen + (names - chosen.toSet()).sortedBy(::defaultAddonRank)
    }

    /** Whether [name] is ranked on purpose, by the user or by default, so picking waits for it. */
    fun isRankedByName(name: String, stored: List<String>): Boolean =
        if (stored.isEmpty()) defaultAddonRank(name) < DEFAULT_REST_RANK else name in stored.take(RANKED_ADDONS_WAITED_FOR)

    private fun defaultAddonRank(name: String): Int = when {
        name.equals("Torrentio TB", ignoreCase = true) -> 0
        name.equals("Torrentio AD", ignoreCase = true) -> 1
        name.startsWith("Torrentio", ignoreCase = true) -> 2
        name.startsWith("Jackettio", ignoreCase = true) -> 3
        else -> DEFAULT_REST_RANK
    }

    private const val DEFAULT_REST_RANK = 4
    private const val RANKED_ADDONS_WAITED_FOR = 3

    private fun comparator(priority: List<SmartRankingCriterion>): Comparator<SmartRankedStream> =
        Comparator { a, b ->
            for (criterion in priority) {
                val byCriterion = a.rank(criterion).compareTo(b.rank(criterion))
                if (byCriterion != 0) return@Comparator byCriterion
            }
            compareValuesBy(
                a, b,
                { it.sizeDistance },
                { -it.resolution },
                { -it.seeders },
                { it.index },
            )
        }

    private class ReadStream(
        val title: String,
        val searchText: String,
        val quality: String,
        val resolution: Int,
        val sizeGb: Double?,
        val seeders: Int,
        val flags: List<String>,
        val isMultiAudio: Boolean,
    )

    private fun read(stream: StreamItem): ReadStream {
        val nameLines = stream.name.orEmpty().nonBlankLines()
        val descriptionLines = (stream.description ?: stream.title).orEmpty().nonBlankLines()
        val filename = stream.behaviorHints.filename.orEmpty()
        val title = descriptionLines.firstOrNull() ?: filename.ifBlank { stream.name.orEmpty() }
        val meta = descriptionLines.drop(1).joinToString(" ")
        val (quality, resolution) = quality(nameLines.drop(1).joinToString(" ") + " " + title)
            .takeIf { it.second > 0 }
            ?: quality("${nameLines.firstOrNull().orEmpty()} $filename")
        return ReadStream(
            title = title,
            // Season packs put the episode's file on the second line.
            searchText = (descriptionLines + filename).joinToString(" "),
            quality = quality,
            resolution = resolution,
            sizeGb = size("$title $meta") ?: stream.behaviorHints.videoSize?.takeIf { it > 0 }?.let { it / BYTES_PER_GB },
            seeders = seedersRegex.find(meta)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            flags = flags(meta),
            isMultiAudio = multiAudioRegex.containsMatchIn(meta),
        )
    }

    private fun StreamItem.isKnownUncached(): Boolean =
        uncachedRegex.containsMatchIn(name.orEmpty().lineSequence().firstOrNull().orEmpty()) ||
            (needsLocalDebridResolve && debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED)

    private fun quality(text: String): Pair<String, Int> {
        if (ultraHdRegex.containsMatchIn(text)) return "4K" to 2160
        val resolution = resolutionRegex.findAll(text).maxOfOrNull { it.groupValues[1].toInt() } ?: return "" to 0
        return "${resolution}p" to resolution
    }

    private fun size(text: String): Double? {
        val match = sizeRegex.find(text) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return when (match.groupValues[2].uppercase()) {
            "TB" -> value * 1024
            "GB" -> value
            "MB" -> value / 1024
            else -> value / (1024 * 1024)
        }
    }

    private fun languageRank(read: ReadStream, languages: List<SmartRankingLanguage>, unknownIsEnglish: Boolean): Int {
        val matched = languages.indexOfFirst { language ->
            read.flags.any(language.flags::contains) || language.keywordRegex.containsMatchIn(read.title)
        }
        if (matched >= 0) return matched
        // "Multi Audio" without flags is not unlabelled: any language can be the one it opens with.
        if (unknownIsEnglish && read.flags.isEmpty() && !read.isMultiAudio) {
            val english = languages.indexOfFirst { it.name == SmartRankingLanguages.ENGLISH }
            if (english >= 0) return english
        }
        return languages.size
    }

    private fun sizeDistance(sizeGb: Double?, context: SmartRankingContext): Double {
        if (sizeGb == null) return Double.MAX_VALUE
        val settings = context.settings
        val low = (if (context.isMovie) settings.idealMovieMinGb else settings.idealEpisodeMinGb).toDouble()
        val high = (if (context.isMovie) settings.idealMovieMaxGb else settings.idealEpisodeMaxGb).toDouble()
        return max(0.0, max(low - sizeGb, sizeGb - high))
    }

    private fun episodeWords(context: SmartRankingContext): String? {
        if (context.isMovie || !context.settings.matchEpisodeName) return null
        val name = context.episodeName?.trim().orEmpty()
        if (name.isEmpty() || genericEpisodeNameRegex.matches(name)) return null
        return normalizeWords(name).takeIf { it.length >= 3 }
    }

    private fun names(text: String, episodeWords: String): Boolean {
        val haystack = " ${normalizeWords(text)} "
        if (" $episodeWords " in haystack) return true
        // Release groups drop leading articles: "Numberland Gap" for "The Numberland Gap".
        val bare = episodeWords.replace(leadingArticleRegex, "")
        return bare != episodeWords && bare.length >= 3 && " $bare " in haystack
    }

    /** "Forty.Percent.Leadbelly" and "forty percent leadbelly" become the same words. */
    private fun normalizeWords(text: String): String = text
        .lowercase()
        .replace("&", " and ")
        .replace("'", "").replace("’", "").replace("`", "")
        .replace(nonWordRegex, " ")
        .trim()

    /** The flag emoji of [text]: pairs of regional indicators, each a surrogate pair of its own. */
    private fun flags(text: String): List<String> = buildList {
        var index = 0
        while (index + 3 < text.length) {
            if (text.isRegionalIndicatorAt(index) && text.isRegionalIndicatorAt(index + 2)) {
                add(text.substring(index, index + 4))
                index += 4
            } else {
                index++
            }
        }
    }

    private fun String.isRegionalIndicatorAt(index: Int): Boolean =
        this[index] == '\uD83C' && this[index + 1] in '\uDDE6'..'\uDDFF'

    private fun String.nonBlankLines(): List<String> = lines().map { it.trim() }.filter { it.isNotEmpty() }

    private const val BYTES_PER_GB = 1024.0 * 1024.0 * 1024.0
}

private fun wholeWordRegex(words: List<String>): Regex =
    Regex("(?<![\\p{L}\\p{N}])(?:${words.joinToString("|") { Regex.escape(it.trim()) }})(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

private fun flag(countryCode: String): String =
    countryCode.map { letter -> "\uD83C" + ('\uDDE6' + (letter - 'A')) }.joinToString("")
