package dev.mome.nativeapp

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Tracks transient provider failures and orchestrates automatic sub-second failover:
 * 1. Cross-provider title lookup when a primary provider errors or returns empty links/streams.
 * 2. Universal direct embed synthesis (Play4u + 7Movies multi-server) via IMDb/TMDB when scrapers fail.
 */
internal object ProviderFailover {
    private const val COOLDOWN_MS = 60_000L
    private const val HOME_PROBE_TIMEOUT_MS = 5_000L
    private const val SEARCH_TIMEOUT_MS = 5_500L
    private const val STREAM_TIMEOUT_MS = 8_000L
    private const val IDENTITY_TMDB_KEY = "426a40c5472a731b577da9abc723b103"
    private const val IDENTITY_TMDB_API = "https://api.themoviedb.org/3"
    private const val IDENTITY_TMDB_LOGO_BASE = "https://image.tmdb.org/t/p/w500"

    data class ResolvedMediaIdentity(
        val imdbId: String,
        val tmdbId: String,
        val logoUrl: String,
    )

    private val failedUntil = ConcurrentHashMap<String, Long>()
    private val identityMemoryCache = ConcurrentHashMap<String, ResolvedMediaIdentity>()
    private val play4uProbeCache = ConcurrentHashMap<String, Pair<Boolean, Long>>()

    private val play4uProbeClient by lazy {
        MomeFastCache.sharedHttpClient.newBuilder()
            .connectTimeout(2_400L, TimeUnit.MILLISECONDS)
            .readTimeout(2_400L, TimeUnit.MILLISECONDS)
            .callTimeout(3_000L, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private fun providerKey(provider: ProviderExtension): String =
        "${provider.source.author}:${provider.value}"

    fun markSuccess(provider: ProviderExtension) {
        failedUntil.remove(providerKey(provider))
    }

    fun markFailure(provider: ProviderExtension) {
        failedUntil[providerKey(provider)] = System.currentTimeMillis() + COOLDOWN_MS
    }

    fun resetHealth() {
        failedUntil.clear()
    }

    fun isCoolingDown(provider: ProviderExtension): Boolean {
        val until = failedUntil[providerKey(provider)] ?: return false
        if (System.currentTimeMillis() >= until) {
            failedUntil.remove(providerKey(provider))
            return false
        }
        return true
    }

    fun candidateOrder(
        manager: NativeProviderManager,
        excludeValues: Set<String> = emptySet(),
    ): List<ProviderExtension> {
        val installed = manager.repository.installedProviders()
            .filterNot { it.disabled || it.value in excludeValues }
        return installed.sortedWith(
            compareBy<ProviderExtension>(
                { isCoolingDown(it) },
                { priorityRank(it.value) },
                { it.displayName.lowercase() },
            ),
        )
    }

    private fun priorityRank(value: String): Int = when (value.lowercase()) {
        "netvlyx" -> 0
        "airflix" -> 1
        "drive" -> 2
        "4khdhub" -> 3
        "vega" -> 4
        "mod" -> 5
        "hdhub4u" -> 6
        "movies4u" -> 7
        "flixhq" -> 8
        else -> 12
    }

    /** Switch Home to the first healthy installed provider if the active one failed cold. */
    suspend fun findHealthyHomeProvider(
        manager: NativeProviderManager,
        failedProvider: ProviderExtension,
    ): Pair<ProviderExtension, List<Map<String, Any?>>>? {
        markFailure(failedProvider)
        val candidates = candidateOrder(manager, excludeValues = setOf(failedProvider.value))
        for (candidate in candidates.take(4)) {
            val probe = withTimeoutOrNull(HOME_PROBE_TIMEOUT_MS) {
                runCatching {
                    val cat = manager.getCatalog(candidate).firstOrNull() ?: return@runCatching null
                    val posts = manager.getPosts(candidate, cat["filter"]?.toString().orEmpty(), 1)
                    if (posts.isNotEmpty()) candidate to listOf(cat) else null
                }.getOrNull()
            }
            if (probe != null) {
                markSuccess(candidate)
                return probe
            }
        }
        return null
    }

    data class FallbackContent(
        val ref: ProviderContentRef,
        val metadata: Map<String, Any?>,
    )

    /** Query the active selected provider first; only fall back to other healthy providers if it has no match. */
    suspend fun resolveContentForPreferredProvider(
        title: String,
        year: String = "",
        mediaType: String = "",
        preferredProvider: ProviderExtension?,
        imdbId: String = "",
        tmdbId: String = "",
        manager: NativeProviderManager,
    ): FallbackContent? {
        val cleanTitle = title.trim()
        val chosen = preferredProvider?.takeUnless { it.disabled }
        if (chosen != null && cleanTitle.isNotBlank()) {
            val match = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                runCatching {
                    val rows = manager.getSearchPosts(chosen, cleanTitle)
                    pickBestTitleMatch(rows, cleanTitle, year, mediaType)
                }.getOrNull()
            }
            if (match != null) {
                val ref = ProviderContentRef(chosen, match)
                val meta = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                    runCatching { manager.getMeta(chosen, ref.link) }.getOrNull()
                }
                val links = (meta?.get("linkList") as? List<*> ?: meta?.get("links") as? List<*>).orEmpty()
                if (meta != null && links.isNotEmpty()) {
                    markSuccess(chosen)
                    return FallbackContent(ref, meta)
                }
            }
        }
        val excluded = chosen?.let { setOf(it.value) }.orEmpty()
        resolveFallbackContent(cleanTitle, year, mediaType, manager, excluded)?.let { return it }

        val anchorProvider = chosen ?: candidateOrder(manager).firstOrNull() ?: return null
        val universalGroup = buildUniversalBackupLinkGroup(imdbId, tmdbId, mediaType.ifBlank { "movie" }, cleanTitle)
            ?: return null
        val postMap = mapOf(
            "title" to cleanTitle,
            "link" to "universal:${imdbId.ifBlank { tmdbId }}",
            "type" to if (mediaType.equals("series", true) || mediaType.equals("tv", true)) "series" else "movie",
            "year" to year,
            "imdbId" to imdbId,
            "tmdbId" to tmdbId,
        )
        val metaMap = postMap + mapOf("linkList" to listOf(universalGroup))
        return FallbackContent(ProviderContentRef(anchorProvider, postMap), metaMap)
    }

    /** Query other healthy providers in parallel when primary getMeta fails or yields zero playable links. */
    suspend fun resolveFallbackContent(
        title: String,
        year: String = "",
        mediaType: String = "",
        manager: NativeProviderManager,
        excludeProviders: Set<String> = emptySet(),
    ): FallbackContent? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null
        val candidates = candidateOrder(manager, excludeProviders).take(5)
        if (candidates.isEmpty()) return null

        return supervisorScope {
            val searches = candidates.map { candidate ->
                async {
                    val match = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                        runCatching {
                            val rows = manager.getSearchPosts(candidate, cleanTitle)
                            pickBestTitleMatch(rows, cleanTitle, year, mediaType)
                        }.getOrNull()
                    } ?: return@async null
                    val ref = ProviderContentRef(candidate, match)
                    val meta = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                        runCatching { manager.getMeta(candidate, ref.link) }.getOrNull()
                    } ?: return@async null
                    val links = (meta["linkList"] as? List<*> ?: meta["links"] as? List<*>).orEmpty()
                    if (links.isEmpty()) {
                        null
                    } else {
                        markSuccess(candidate)
                        FallbackContent(ref, meta)
                    }
                }
            }
            for (job in searches) {
                val found = runCatching { job.await() }.getOrNull()
                if (found != null) {
                    searches.forEach { if (it !== job) it.cancel() }
                    return@supervisorScope found
                }
            }
            null
        }
    }

    data class FallbackStreamBatch(
        val providerValue: String?,
        val providerName: String,
        val sources: List<Source>,
    )

    /** Extract streams across other installed providers (searching by title) or universal embed fallback. */
    suspend fun resolveFallbackStreams(
        title: String,
        year: String = "",
        targetTitle: String = "",
        targetType: String = "movie",
        imdbId: String = "",
        tmdbId: String = "",
        manager: NativeProviderManager,
        excludeProviders: Set<String> = emptySet(),
        onStatus: (String) -> Unit = {},
    ): FallbackStreamBatch {
        val cleanTitle = title.trim()
        val desiredEp = parseSeasonEpisode(targetTitle)
        val candidates = candidateOrder(manager, excludeProviders).take(5)

        if (cleanTitle.isNotBlank()) {
            for (candidate in candidates) {
                onStatus("Trying backup provider ${candidate.displayName}…")
                try {
                    val match = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                        val rows = manager.getSearchPosts(candidate, cleanTitle)
                        pickBestTitleMatch(rows, cleanTitle, year, targetType)
                    } ?: continue
                    val ref = ProviderContentRef(candidate, match)
                    val meta = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                        manager.getMeta(candidate, ref.link)
                    } ?: continue

                    val resolvedLink = pickTargetLinkFromMeta(candidate, meta, targetType, desiredEp, manager)
                        ?: continue
                    val rawStreams = withTimeoutOrNull(STREAM_TIMEOUT_MS) {
                        manager.getStreams(candidate, resolvedLink, targetType)
                    }.orEmpty()
                    val sources = toPlayableSources(candidate.displayName, rawStreams, resolvedLink)
                    if (sources.isNotEmpty()) {
                        markSuccess(candidate)
                        return FallbackStreamBatch(candidate.value, candidate.displayName, sources)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    markFailure(candidate)
                }
            }
        }

        if ("__universal__" in excludeProviders) {
            return FallbackStreamBatch(null, "", emptyList())
        }
        // Final shield: universal Play4u + 7Movies direct embed synthesis if IMDb or TMDB ID is known
        onStatus("Loading Universal Backup Players…")
        val universal = buildUniversalBackupSources(
            imdbId = imdbId,
            tmdbId = tmdbId,
            type = targetType,
            season = desiredEp?.first ?: 1,
            episode = desiredEp?.second ?: 1,
            hasExplicitEpisode = desiredEp != null,
        )
        return if (universal.isNotEmpty()) {
            FallbackStreamBatch("__universal__", "Universal Backup", universal)
        } else {
            FallbackStreamBatch(null, "", emptyList())
        }
    }

    private suspend fun pickTargetLinkFromMeta(
        provider: ProviderExtension,
        meta: Map<String, Any?>,
        targetType: String,
        desiredEp: Pair<Int, Int>?,
        manager: NativeProviderManager,
    ): String? {
        val groups = ((meta["linkList"] as? List<*>) ?: (meta["links"] as? List<*>)).orEmpty()
            .mapNotNull { it as? Map<*, *> }
        if (groups.isEmpty()) return null

        val isSeries = targetType == "series" || targetType == "tv" || desiredEp != null
        if (isSeries && desiredEp != null) {
            val (wantSeason, wantEp) = desiredEp
            val seasonGroup = groups.firstOrNull { grp ->
                val t = grp["title"]?.toString().orEmpty()
                Regex("""(?:season|s)\s*0*$wantSeason\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
            } ?: groups.getOrNull((wantSeason - 1).coerceAtLeast(0)) ?: groups.first()

            val epUrl = (seasonGroup["episodesLink"] ?: seasonGroup["episodeLink"])?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            if (!epUrl.isNullOrBlank()) {
                val episodes = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                    runCatching { manager.getEpisodes(provider, epUrl) }.getOrNull()
                }.orEmpty()
                val matchedEp = episodes.firstOrNull { ep ->
                    val t = ep["title"]?.toString().orEmpty()
                    Regex("""(?:ep(?:isode)?|e)\s*0*$wantEp\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
                } ?: episodes.getOrNull((wantEp - 1).coerceAtLeast(0))
                val link = matchedEp?.get("link")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                if (!link.isNullOrBlank()) return link
            }
            val directEpList = (seasonGroup["directLinks"] as? List<*> ?: seasonGroup["sources"] as? List<*>).orEmpty()
                .mapNotNull { it as? Map<*, *> }
            if (directEpList.isNotEmpty()) {
                val matchedDirect = directEpList.firstOrNull { ep ->
                    val t = ep["title"]?.toString().orEmpty()
                    Regex("""(?:ep(?:isode)?|e)\s*0*$wantEp\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
                } ?: directEpList.getOrNull((wantEp - 1).coerceAtLeast(0))
                val link = matchedDirect?.get("link")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
                if (!link.isNullOrBlank()) return link
            }
        }

        for (grp in groups) {
            val direct = (grp["directLinks"] as? List<*> ?: grp["sources"] as? List<*>).orEmpty()
                .mapNotNull { it as? Map<*, *> }
                .firstOrNull { !it["link"]?.toString().isNullOrBlank() }
            if (direct != null) return direct["link"]?.toString()
            val single = grp["link"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            if (single != null) return single
        }
        return null
    }

    fun buildSevenMoviesBackupCandidates(
        tmdbId: String,
        isSeries: Boolean,
        season: Int = 1,
        episode: Int = 1,
    ): List<Source> {
        val cleanTmdb = tmdbId.trim().takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: return emptyList()
        val s = season.coerceAtLeast(1)
        val e = episode.coerceAtLeast(1)
        val sevenHeaders = mapOf("Referer" to "https://7movies.la/")
        return if (isSeries) {
            listOf(
                Source("7Movies (Player)", "https://7movies.la/tv/$cleanTmdb/watch?season=$s&episode=$e", sevenHeaders, type = "embed"),
                Source("7Movies · VidQueen", "https://player.vidqueen.st/embed/tv/$cleanTmdb/$s/$e?primarycolor=e8e6e1&autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Atlantic", "https://atlantic.st/embed/tv/$cleanTmdb/$s/$e", sevenHeaders, type = "embed"),
                Source("7Movies · Vidy", "https://www.vidy.st/tv/$cleanTmdb/$s/$e?color=e8e6e1&autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Vidly", "https://vidly.pro/tv/$cleanTmdb/$s/$e?autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Cinezo", "https://player.cinezo.live/embed/tv/$cleanTmdb/$s/$e?autoplay=true", sevenHeaders, type = "embed"),
            )
        } else {
            listOf(
                Source("7Movies (Player)", "https://7movies.la/movie/$cleanTmdb/watch", sevenHeaders, type = "embed"),
                Source("7Movies · VidQueen", "https://player.vidqueen.st/embed/movie/$cleanTmdb?primarycolor=e8e6e1&autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Atlantic", "https://atlantic.st/embed/movie/$cleanTmdb", sevenHeaders, type = "embed"),
                Source("7Movies · Vidy", "https://www.vidy.st/movie/$cleanTmdb?color=e8e6e1&autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Vidly", "https://vidly.pro/movie/$cleanTmdb?autoplay=true", sevenHeaders, type = "embed"),
                Source("7Movies · Cinezo", "https://player.cinezo.live/embed/movie/$cleanTmdb?autoplay=true", sevenHeaders, type = "embed"),
            )
        }
    }

    fun buildUniversalBackupSources(
        imdbId: String,
        tmdbId: String,
        type: String,
        season: Int = 1,
        episode: Int = 1,
        hasExplicitEpisode: Boolean = false,
    ): List<Source> {
        val cleanImdb = imdbId.trim().takeIf { Regex("""^tt\d+$""", RegexOption.IGNORE_CASE).matches(it) }
        val cleanTmdb = tmdbId.trim().takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        val isTv = type.equals("series", true) || type.equals("tv", true) || hasExplicitEpisode
        val play4uHeaders = mapOf("Referer" to "https://netvlyx.pages.dev/")

        return buildList {
            if (cleanImdb != null) {
                val baseUrl = if (isTv) {
                    "https://play4u.org/series/$cleanImdb/s-${season.toString().padStart(2, '0')}/ep-${episode.toString().padStart(2, '0')}"
                } else {
                    "https://play4u.org/$cleanImdb"
                }
                add(Source("Universal Backup · Play4u", appendPlay4uLanguageParam(baseUrl, DEFAULT_AUDIO_LANGUAGE), play4uHeaders, type = "embed"))
            }
            if (cleanTmdb != null) {
                addAll(buildSevenMoviesBackupCandidates(cleanTmdb, isTv, season, episode))
            }
        }
    }

    fun buildUniversalBackupLinkGroup(
        imdbId: String,
        tmdbId: String,
        type: String,
        title: String,
    ): Map<String, Any?>? {
        val sources = buildUniversalBackupSources(imdbId, tmdbId, type)
        if (sources.isEmpty()) return null
        val directLinks = sources.mapIndexed { idx, src ->
            mapOf(
                "title" to title.ifBlank { "Stream ${idx + 1}" },
                "server" to src.label,
                "link" to src.url,
                "headers" to src.headers,
                "quality" to "Auto",
                "streamType" to "embed",
                "type" to if (type.equals("series", true) || type.equals("tv", true)) "series" else "movie",
            )
        }
        return mapOf(
            "title" to "Streaming",
            "quality" to "Auto",
            "directLinks" to directLinks,
        )
    }

    private fun isHindiPreferred(source: Source): Boolean {
        val text = "${source.language} ${source.label}".lowercase()
        return Regex("""\b(?:hindi|dual\s*audio|multi\s*audio)\b""").containsMatchIn(text)
    }

    fun toPlayableSources(providerName: String, rows: List<Map<String, Any?>>, baseUrl: String): List<Source> =
        rows.mapIndexed { index, row ->
            val source = row.toProviderSource(index, baseUrl)
            source.copy(label = "$providerName · ${source.label}")
        }
            .filter { Uri.parse(it.url).scheme?.lowercase() in setOf("http", "https", "magnet") }
            .distinctBy { it.url to it.headers }
            .sortedWith(compareBy<Source>({ it.isTorrent }, { !isHindiPreferred(it) }))

    internal fun pickBestTitleMatch(
        rows: List<Map<String, Any?>>,
        targetTitle: String,
        targetYear: String,
        targetType: String,
    ): Map<String, Any?>? {
        val targetNorm = normalizeTitle(targetTitle)
        if (targetNorm.isBlank()) return rows.firstOrNull()
        val scored = rows.mapNotNull { row ->
            val rowLink = row["link"]?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return@mapNotNull null
            if (rowLink.isBlank()) return@mapNotNull null
            val candTitle = row["title"]?.toString().orEmpty()
            val candNorm = normalizeTitle(candTitle)
            if (candNorm.isBlank()) return@mapNotNull null

            var score = when {
                candNorm == targetNorm -> 1.0
                candNorm.startsWith(targetNorm) || targetNorm.startsWith(candNorm) -> 0.85
                else -> tokenOverlapScore(targetNorm, candNorm)
            }
            if (targetYear.isNotBlank() && candTitle.contains(targetYear)) score += 0.10
            val candType = row["type"]?.toString().orEmpty().lowercase()
            if (targetType.isNotBlank() && candType.isNotBlank()) {
                val wantSeries = targetType == "series" || targetType == "tv"
                val isSeries = candType == "series" || candType == "tv"
                if (wantSeries == isSeries) score += 0.08 else score -= 0.15
            }
            if (score >= 0.55) row to score else null
        }
        return scored.maxByOrNull { it.second }?.first
    }

    private fun normalizeTitle(value: String): String =
        value.lowercase()
            .replace(Regex("""\(\d{4}\)"""), " ")
            .replace(Regex("""\b(hindi|dubbed|dual audio|4k|1080p|720p|web-dl|bluray|season\s*\d+)\b"""), " ")
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun tokenOverlapScore(a: String, b: String): Double {
        val ta = a.split(' ').filter { it.length > 1 }.toSet()
        val tb = b.split(' ').filter { it.length > 1 }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val overlap = ta.intersect(tb).size.toDouble()
        return overlap / maxOf(ta.size, tb.size).toDouble()
    }

    internal fun parseSeasonEpisode(label: String): Pair<Int, Int>? {
        val se = Regex("""(?:^|\b)s(?:eason)?\s*0*(\d+)\s*(?:[·x\s/-]*e(?:p(?:isode)?)?\s*0*(\d+))""", RegexOption.IGNORE_CASE).find(label)
        if (se != null) {
            val s = se.groupValues[1].toIntOrNull() ?: return null
            val e = se.groupValues[2].toIntOrNull() ?: return null
            return s to e
        }
        val epOnly = Regex("""(?:episode|ep|e)\s*[.: -]*0*(\d+)\b""", RegexOption.IGNORE_CASE).find(label)
        if (epOnly != null) {
            val e = epOnly.groupValues[1].toIntOrNull() ?: return null
            return 1 to e
        }
        val bareNum = Regex("""^\s*0*(\d{1,3})\s*$""").find(label)
        if (bareNum != null) {
            val e = bareNum.groupValues[1].toIntOrNull() ?: return null
            return 1 to e
        }
        return null
    }

    /**
     * Resolves canonical IMDb ID (tt...) and transparent PNG logo sticker URL for Movies, Series,
     * Asian Dramas, and Anime — even when the provider itself supplied neither.
     */
    suspend fun resolveImdbAndLogo(
        title: String,
        year: String = "",
        type: String = "",
        existingImdb: String = "",
        existingTmdb: String = "",
        existingLogo: String = "",
    ): ResolvedMediaIdentity = withContext(Dispatchers.IO) {
        val cleanTitle = cleanLookupTitle(title)
        val initialImdb = existingImdb.trim().takeIf { Regex("""^tt\d+$""", RegexOption.IGNORE_CASE).matches(it) }.orEmpty()
        val initialTmdb = existingTmdb.trim().takeIf { it.isNotBlank() && it.all(Char::isDigit) }.orEmpty()
        val initialLogo = existingLogo.trim().takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty()

        if (initialImdb.isNotBlank() && initialLogo.isNotBlank()) {
            return@withContext ResolvedMediaIdentity(initialImdb, initialTmdb, initialLogo)
        }

        val cacheKey = "${cleanTitle.lowercase(Locale.US)}:${year.trim()}:${type.lowercase(Locale.US)}:$initialImdb:$initialTmdb"
        identityMemoryCache[cacheKey]?.let { cached ->
            val mergedLogo = cached.logoUrl.ifBlank { initialLogo }
            val mergedImdb = cached.imdbId.ifBlank { initialImdb }
            if (mergedImdb.isNotBlank()) {
                return@withContext ResolvedMediaIdentity(mergedImdb, cached.tmdbId.ifBlank { initialTmdb }, mergedLogo)
            }
        }

        var foundImdb = initialImdb
        var foundTmdb = initialTmdb
        var foundLogo = initialLogo
        val mediaHint = if (type.equals("series", true) || type.equals("tv", true) || type.equals("anime", true)) "tv" else "movie"

        // 1. If TMDB numeric ID is already known, grab external_ids + transparent logo PNG directly
        if (foundTmdb.isNotBlank() && (foundImdb.isBlank() || foundLogo.isBlank())) {
            val detail = fetchTmdbDetailsWithLogo(mediaHint, foundTmdb)
                ?: fetchTmdbDetailsWithLogo(if (mediaHint == "tv") "movie" else "tv", foundTmdb)
            if (detail != null) {
                if (foundImdb.isBlank()) foundImdb = detail.imdbId
                if (foundLogo.isBlank()) foundLogo = detail.logoUrl
            }
        }

        // 2. Otherwise search TMDB (broad Asian drama, anime, TV & movie coverage) and IMDb Suggest in parallel
        if ((foundImdb.isBlank() || foundLogo.isBlank()) && cleanTitle.isNotBlank()) {
            val resolved = coroutineScope {
                val tmdbJob = async {
                    withTimeoutOrNull(2_400L) { searchTmdbIdentity(cleanTitle, year, type) }
                }
                val imdbJob = async {
                    if (foundImdb.isBlank()) {
                        withTimeoutOrNull(1_800L) { searchImdbSuggestId(cleanTitle, year, type) }
                    } else ""
                }
                val tmdbRes = tmdbJob.await()
                val suggestId = imdbJob.await().orEmpty()
                tmdbRes to suggestId
            }
            val tmdbRes = resolved.first
            if (tmdbRes != null) {
                if (foundImdb.isBlank()) foundImdb = tmdbRes.imdbId
                if (foundTmdb.isBlank()) foundTmdb = tmdbRes.tmdbId
                if (foundLogo.isBlank()) foundLogo = tmdbRes.logoUrl
            }
            if (foundImdb.isBlank() && resolved.second.isNotBlank()) {
                foundImdb = resolved.second
            }
        }

        // 3. Fallback logo PNG via Metahub whenever IMDb ID was found
        if (foundLogo.isBlank() && foundImdb.isNotBlank()) {
            foundLogo = "https://images.metahub.space/logo/medium/$foundImdb/img"
        }

        val out = ResolvedMediaIdentity(foundImdb, foundTmdb, foundLogo)
        if (foundImdb.isNotBlank() || foundTmdb.isNotBlank() || foundLogo.isNotBlank()) {
            identityMemoryCache[cacheKey] = out
        }
        out
    }

    /**
     * Checks whether Play4u hosts this exact title/episode cleanly (HTTP 200) and returns a configured
     * Hindi-preferred [Source], or null quickly (<3s) on 404/unavailable so the caller falls back cleanly.
     */
    suspend fun probePlay4uCandidate(
        imdbId: String,
        isSeries: Boolean,
        season: Int = 1,
        episode: Int = 1,
        preferredLang: String = DEFAULT_AUDIO_LANGUAGE,
    ): Source? = withContext(Dispatchers.IO) {
        val cleanImdb = imdbId.trim().takeIf { Regex("""^tt\d+$""", RegexOption.IGNORE_CASE).matches(it) }
            ?: return@withContext null
        val baseUrl = if (isSeries) {
            val s = season.coerceAtLeast(1).toString().padStart(2, '0')
            val e = episode.coerceAtLeast(1).toString().padStart(2, '0')
            "https://play4u.org/series/$cleanImdb/s-$s/ep-$e"
        } else {
            "https://play4u.org/$cleanImdb"
        }
        val play4uUrl = appendPlay4uLanguageParam(baseUrl, preferredLang)
        val now = System.currentTimeMillis()
        val cached = play4uProbeCache[play4uUrl]
        val available = if (cached != null && now - cached.second < 15L * 60L * 1000L) {
            cached.first
        } else {
            val ok = runCatching {
                val req = Request.Builder()
                    .url(play4uUrl)
                    .head()
                    .header("Referer", "https://netvlyx.pages.dev/")
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                    .build()
                play4uProbeClient.newCall(req).execute().use { resp ->
                    resp.code in 200..299
                }
            }.getOrDefault(false)
            play4uProbeCache[play4uUrl] = ok to now
            ok
        }
        if (!available) return@withContext null
        Source(
            label = "Play4u",
            url = play4uUrl,
            headers = mapOf("Referer" to "https://netvlyx.pages.dev/"),
            type = "embed",
            language = preferredLang,
        )
    }

    private suspend fun fetchTmdbDetailsWithLogo(mediaType: String, tmdbId: String): ResolvedMediaIdentity? {
        val cacheKey = "id:$mediaType:$tmdbId"
        val raw = MomeFastCache.getRawText("tmdb_id_lookup", cacheKey, 7L * 24L * 60L * 60L * 1000L)
            ?: runCatching {
                val obj = fetchJson("$IDENTITY_TMDB_API/$mediaType/$tmdbId?api_key=$IDENTITY_TMDB_KEY&append_to_response=external_ids,images")
                obj.toString().also { MomeFastCache.putRawText("tmdb_id_lookup", cacheKey, it) }
            }.getOrNull()
            ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val imdb = obj.optJSONObject("external_ids")?.optString("imdb_id").orEmpty()
            .ifBlank { obj.optString("imdb_id") }
            .takeIf { Regex("""^tt\d+$""", RegexOption.IGNORE_CASE).matches(it) }
            .orEmpty()
        val logoPath = pickBestTmdbLogo(obj.optJSONObject("images")?.optJSONArray("logos"))
        return ResolvedMediaIdentity(imdb, tmdbId, logoPath)
    }

    private suspend fun searchTmdbIdentity(title: String, year: String, type: String): ResolvedMediaIdentity? {
        val cacheKey = "search:${title.lowercase(Locale.US)}:$year:$type"
        val raw = MomeFastCache.getRawText("tmdb_id_lookup", cacheKey, 24L * 60L * 60L * 1000L)
            ?: runCatching {
                val obj = fetchJson("$IDENTITY_TMDB_API/search/multi?api_key=$IDENTITY_TMDB_KEY&query=${Uri.encode(title)}&include_adult=false")
                obj.toString().also { MomeFastCache.putRawText("tmdb_id_lookup", cacheKey, it) }
            }.getOrNull()
            ?: return null
        val results = runCatching { JSONObject(raw).optJSONArray("results") }.getOrNull() ?: return null
        val wantSeries = type.equals("series", true) || type.equals("tv", true) || type.equals("anime", true)
        val normTarget = normalizeTitle(title)
        var bestId = ""
        var bestKind = ""
        var bestScore = -1.0
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val mType = item.optString("media_type")
            if (mType !in setOf("movie", "tv")) continue
            val candId = item.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val candTitle = item.optString("title").ifBlank { item.optString("name") }
            val origTitle = item.optString("original_title").ifBlank { item.optString("original_name") }
            val normCand = normalizeTitle(candTitle)
            val normOrig = normalizeTitle(origTitle)
            var score = when {
                normCand == normTarget || normOrig == normTarget -> 1.0
                normCand.startsWith(normTarget) || normTarget.startsWith(normCand) -> 0.85
                else -> maxOf(tokenOverlapScore(normTarget, normCand), tokenOverlapScore(normTarget, normOrig))
            }
            if (score < 0.45) continue
            val relYear = item.optString("release_date").ifBlank { item.optString("first_air_date") }.take(4)
            if (year.isNotBlank() && relYear == year.take(4)) score += 0.12
            if ((mType == "tv") == wantSeries) score += 0.10
            if (score > bestScore) {
                bestScore = score
                bestId = candId
                bestKind = mType
            }
        }
        if (bestId.isBlank()) return null
        return fetchTmdbDetailsWithLogo(bestKind, bestId)
    }

    private suspend fun searchImdbSuggestId(title: String, year: String, type: String): String {
        val clean = title.trim()
        if (clean.isBlank()) return ""
        val first = clean.first().lowercaseChar().let { if (it in 'a'..'z' || it in '0'..'9') it.toString() else "x" }
        val suggestJson = runCatching {
            fetchJson("https://v3.sg.media-imdb.com/suggestion/$first/${Uri.encode(clean)}.json")
        }.getOrNull() ?: return ""
        val arr = suggestJson.optJSONArray("d") ?: return ""
        val wantSeries = type.equals("series", true) || type.equals("tv", true) || type.equals("anime", true)
        val normTarget = normalizeTitle(clean)
        var bestId = ""
        var bestScore = -1.0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id")
            if (!Regex("""^tt\d+$""", RegexOption.IGNORE_CASE).matches(id)) continue
            val label = obj.optString("l")
            val normCand = normalizeTitle(label)
            var score = when {
                normCand == normTarget -> 1.0
                normCand.startsWith(normTarget) || normTarget.startsWith(normCand) -> 0.85
                else -> tokenOverlapScore(normTarget, normCand)
            }
            if (score < 0.45) continue
            val y = obj.optInt("y", 0).takeIf { it > 0 }?.toString().orEmpty()
            if (year.isNotBlank() && y == year.take(4)) score += 0.12
            val qid = obj.optString("qid").lowercase(Locale.US)
            val isTvItem = "series" in qid || "tv" in qid
            if (isTvItem == wantSeries) score += 0.08
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return bestId
    }

    private fun pickBestTmdbLogo(logos: org.json.JSONArray?): String {
        if (logos == null || logos.length() == 0) return ""
        var bestPath = ""
        var bestScore = -1.0
        for (i in 0 until logos.length()) {
            val l = logos.optJSONObject(i) ?: continue
            val path = l.optString("file_path")
            if (path.isBlank() || path == "null") continue
            val lang = l.optString("iso_639_1")
            val score = (when (lang) {
                "en" -> 100.0
                "", "null" -> 60.0
                else -> 20.0
            }) + l.optDouble("vote_average", 0.0)
            if (score > bestScore) {
                bestScore = score
                bestPath = path
            }
        }
        return if (bestPath.isNotBlank()) "$IDENTITY_TMDB_LOGO_BASE$bestPath" else ""
    }

    private fun cleanLookupTitle(raw: String): String =
        raw.replace(Regex("""\(\d{4}\)"""), " ")
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""(?i)\b(hindi|dubbed|dual audio|multi audio|season\s*\d+|s\d+e\d+|4k|1080p|720p|480p|web-dl|bluray|hdrip)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}

private val Source.isTorrent: Boolean
    get() = Uri.parse(url).let {
        it.scheme.equals("magnet", true) || it.path.orEmpty().endsWith(".torrent", true)
    }

internal fun Map<String, Any?>.toProviderSource(index: Int, baseUrl: String): Source {
    fun txt(k: String) = this[k]?.toString()?.takeUnless { it == "null" }.orEmpty()
    val rawLink = txt("link").ifBlank { txt("url") }.ifBlank { txt("uri") }.ifBlank { txt("streamUrl") }.ifBlank { txt("sourceLink") }
    val link = normalizeFallbackUrl(rawLink, baseUrl)
    val headers = (this["headers"] as? Map<*, *>)?.entries
        ?.associate { it.key.toString() to it.value.toString() }.orEmpty()
    val subtitles = (this["subtitles"] as? List<*>)?.mapNotNull { item ->
        val subtitle = (item as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        fun subTxt(k: String) = subtitle[k]?.toString()?.takeUnless { it == "null" }.orEmpty()
        val uri = normalizeFallbackUrl(subTxt("uri").ifBlank { subTxt("url") }.ifBlank { subTxt("link") }, baseUrl)
        if (uri.isBlank()) null else SourceSubtitle(
            title = subTxt("title").ifBlank { "Subtitle" },
            language = subTxt("language"),
            mimeType = subTxt("type").ifBlank { subTxt("mimeType") },
            url = uri,
        )
    }.orEmpty()
    val label = listOf(
        txt("server").ifBlank { txt("provider") }.ifBlank { txt("source") },
        txt("quality").takeIf { it.isNotBlank() }?.let { quality ->
            if (quality.endsWith("p", true) || quality.any { !it.isDigit() }) quality else "${quality}p"
        },
        txt("tag"),
    ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Stream ${index + 1}" }
    val streamType = txt("streamType").ifBlank { txt("type") }.ifBlank {
        when {
            link.substringBefore('?').endsWith(".m3u8", true) -> "hls"
            link.substringBefore('?').endsWith(".mpd", true) -> "dash"
            else -> ""
        }
    }
    return Source(label, link, headers, subtitles, streamType)
}

private fun normalizeFallbackUrl(value: String, baseUrl: String): String = runCatching {
    val trimmed = value.trim()
    when {
        trimmed.isBlank() -> ""
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("data:", true) -> trimmed
        trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
        else -> URI(baseUrl).resolve(trimmed).toString()
    }
}.getOrDefault(value.trim())
