package com.nuvio.app.features.streams

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartStreamRankingTest {
    private fun torrentio(
        title: String,
        meta: String = "👤 10 💾 700 MB ⚙️ 1337x",
        tag: String = "[TB+]",
        quality: String = "1080p",
        addon: String = "Torrentio TB",
    ) = StreamItem(
        name = "$tag Torrentio\n$quality",
        description = "$title\n$meta",
        url = "https://torrentio.strem.fun/resolve/torbox/key/${title.hashCode()}/file/0",
        addonName = addon,
        addonId = "addon:$addon",
    )

    private fun ranked(
        vararg streams: StreamItem,
        settings: SmartRankingSettings = SmartRankingSettings(),
        episode: String? = null,
        movie: Boolean = false,
    ) = SmartStreamRanking.rank(streams.toList(), SmartRankingContext(settings, movie, episode))

    private fun best(vararg streams: StreamItem, episode: String? = null, movie: Boolean = false) =
        ranked(*streams, episode = episode, movie = movie).first().stream

    @Test
    fun `a better addon beats a better quality`() {
        val ad = torrentio("The.Simpsons.S36E03.1080p", tag = "[AD+]", addon = "Torrentio AD")
        val tb = torrentio("The.Simpsons.S36E03.720p", quality = "720p")
        assertEquals(tb, best(ad, tb))
    }

    @Test
    fun `qualities follow the configured order`() {
        val uhd = torrentio("Movie 2160p", quality = "4k")
        val hd = torrentio("Movie 720p", quality = "720p")
        val fullHd = torrentio("Movie 1080p")
        assertEquals(listOf(fullHd, uhd, hd), ranked(hd, uhd, fullHd).map { it.stream })
    }

    @Test
    fun `sources still to be downloaded are left out unless allowed`() {
        val uncached = torrentio("The.Simpsons.S36E03.1080p", tag = "[TB download]")
        assertTrue(ranked(uncached).isEmpty())
        assertEquals(1, ranked(uncached, settings = SmartRankingSettings(cachedOnly = false)).size)
    }

    @Test
    fun `the release naming the episode wins a tie`() {
        val bare = torrentio("Futurama.S10E04.1080p.WEB.h264", meta = "👤 900 💾 700 MB")
        val other = torrentio("Futurama S10E04 The Numberland Gap 1080p")
        val pack = torrentio("Futurama S10 1080p", meta = "Futurama.S10E04.Forty.Percent.Leadbelly.mkv\n👤 1 💾 700 MB")
        val result = ranked(bare, other, pack, episode = "Forty Percent Leadbelly")
        assertEquals(pack, result.first().stream)
        assertEquals(listOf(true, false, false), result.map { it.namesEpisode })
    }

    @Test
    fun `articles and punctuation do not matter in episode names`() {
        val bare = torrentio("Futurama.S10E04.1080p", meta = "👤 900 💾 700 MB")
        val gap = torrentio("Futurama.S10E04.Numberland.Gap.1080p")
        assertEquals(gap, best(bare, gap, episode = "The Numberland Gap"))
        val ampersand = torrentio("Futurama.S01E01.Fry.and.Leelas.Big.Fling.1080p")
        assertEquals(ampersand, best(bare, ampersand, episode = "Fry & Leela's Big Fling"))
    }

    @Test
    fun `generic episode names say nothing`() {
        assertEquals(null, ranked(torrentio("Show S01E04 1080p"), episode = "Episode 4").single().namesEpisode)
    }

    @Test
    fun `languages are read from flags and whole words`() {
        val russian = torrentio("Show 1080p", meta = "👤 90 💾 700 MB\n🇷🇺")
        val english = torrentio("Show 1080p x", meta = "👤 1 💾 700 MB\n🇬🇧 / 🇷🇺")
        val unlabelled = torrentio("Show 1080p y", meta = "👤 5 💾 700 MB")
        val hindi = torrentio("Show 1080p Hin")
        val notHindi = torrentio("Behind Show 1080p", meta = "👤 1 💾 700 MB\n🇷🇺")
        val result = ranked(
            russian, english, unlabelled, hindi, notHindi,
            settings = SmartRankingSettings(languageOrder = listOf("Hindi", "English")),
        )
        assertEquals(listOf(hindi, unlabelled, english, russian, notHindi), result.map { it.stream })
        assertEquals(listOf("Hindi", "English", "English", null, null), result.map { it.language })
    }

    @Test
    fun `a Czech release listed first does not beat an English one`() {
        val czech = torrentio(
            "Simpsonovi / The Simpsons S34 (CZ)[WEB-DL][1080p]",
            meta = "The.Simpsons.S34E07.1080p.WEB.H264-CAKES.mkv\n👤 91 💾 636.08 MB ⚙️ EXT\n🇨🇿",
        )
        val english = torrentio(
            "The.Simpsons.S34.1080p.HULU.WEBRip.DDP5.1.x264-NTb[rartv]",
            meta = "The.Simpsons.S34E07.From.Beer.to.Paternity.1080p.HULU.WEB-DL.DD5.1.H.264-NTb.mkv\n👤 80 💾 454.92 MB ⚙️ RARBG",
        )
        val result = ranked(czech, english, episode = "From Beer to Paternity")
        assertEquals(listOf(english, czech), result.map { it.stream })
        assertEquals(listOf("English", null), result.map { it.language })
    }

    @Test
    fun `a multi audio pack without flags is not taken for English`() {
        val pack = torrentio(
            "The Simpsons (S02)(1990)(Complete)(HD)(720p)(WebDl)(x264)(AAC 2.0-Multi 9 lang)(MultiSub) PHDTeam",
            meta = "S02/Simpsonovi_S02E02_Homerova dobrá víla.mkv\n👤 15 💾 727.29 MB ⚙️ TorrentGalaxy\nMulti Audio / Multi Subs",
            quality = "720p",
        )
        val english = torrentio("The Simpsons S02E02 720p", meta = "👤 1 💾 700 MB\nMulti Subs", quality = "720p")
        assertEquals(listOf("English", null), ranked(pack, english).map { it.language })
    }

    @Test
    fun `size cap and ideal range apply per type`() {
        val huge = torrentio("Movie 1080p remux", meta = "👤 1 💾 35.2 GB")
        val ideal = torrentio("Movie 1080p web", meta = "👤 1 💾 2.5 GB")
        val small = torrentio("Movie 1080p tiny", meta = "👤 900 💾 900 MB")
        assertEquals(listOf(ideal, small), ranked(huge, small, ideal, movie = true).map { it.stream })
        assertEquals(small, best(huge, small, ideal))
    }

    @Test
    fun `excluded words match whole words only`() {
        val cam = torrentio("Movie 2024 HDCAM 1080p")
        val camera = torrentio("Camera Obscura 1080p")
        assertEquals(listOf(camera), ranked(cam, camera).map { it.stream })
        assertEquals(2, ranked(cam, camera, settings = SmartRankingSettings(excludedWords = emptyList())).size)
    }

    @Test
    fun `size falls back to the one the addon declares`() {
        val stream = StreamItem(
            name = "Direct 1080p", url = "https://a.test/v.mkv", addonName = "A", addonId = "addon:a",
            behaviorHints = StreamBehaviorHints(videoSize = 1_073_741_824L, filename = "Show.S01E01.1080p.mkv"),
        )
        val result = ranked(stream).single()
        assertEquals(1.0, result.sizeGb)
        assertEquals("1080p", result.quality)
    }

    @Test
    fun `addon order keeps the stored one and drops removed addons`() {
        val installed = listOf("Comet", "Jackettio", "Torrentio AD", "Torrentio TB")
        assertEquals(
            listOf("Torrentio TB", "Torrentio AD", "Jackettio", "Comet"),
            SmartStreamRanking.addonOrder(emptyList(), installed),
        )
        assertEquals(
            listOf("Comet", "Torrentio TB", "Torrentio AD", "Jackettio"),
            SmartStreamRanking.addonOrder(listOf("Gone", "Comet"), installed),
        )
    }

    @Test
    fun `rules survive being stored`() {
        val rules = SmartRankingSettings(
            priority = listOf(SmartRankingCriterion.SIZE), addonOrder = listOf("B", "A"), settleSeconds = 2.5f,
        )
        assertEquals(rules, Json.decodeFromString(Json.encodeToString(rules)))
        assertEquals(SmartRankingCriterion.entries.toSet(), rules.fullPriority.toSet())
        assertEquals(SmartRankingCriterion.SIZE, rules.fullPriority.first())
    }

    @Test
    fun `picking waits for the ranked addons and a quiet list`() {
        val rules = SmartRankingSettings()
        val stream = torrentio("Show 1080p")
        fun group(name: String, loading: Boolean, streams: List<StreamItem> = listOf(stream)) =
            AddonStreamGroup(addonName = name, addonId = name, streams = streams, isLoading = loading)
        val slowOther = listOf(group("Torrentio TB", false), group("Comet", true, emptyList()))
        assertFalse(slowOther.isSettledForSmartPick(rules, quietMs = 1_000))
        assertTrue(slowOther.isSettledForSmartPick(rules, quietMs = 1_500))
        val slowSecond = listOf(group("Torrentio TB", false), group("Torrentio AD", true, emptyList()))
        assertFalse(slowSecond.isSettledForSmartPick(rules, quietMs = 4_000))
        assertTrue(slowSecond.isSettledForSmartPick(rules, quietMs = 5_000))
        val slowBest = listOf(group("Torrentio TB", true, emptyList()), group("Torrentio AD", false))
        assertFalse(slowBest.isSettledForSmartPick(rules, quietMs = 9_000))
        assertFalse(listOf(group("Torrentio TB", false, emptyList())).isSettledForSmartPick(rules, quietMs = 9_000))
    }
}
