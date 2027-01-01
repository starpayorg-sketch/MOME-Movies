package dev.mome.nativeapp.ui.screens

import android.net.Uri
import android.util.LruCache
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class ExtendedDetails(
    val title: String,
    val year: String = "",
    val type: String = "movie",
    val overview: String = "",
    val director: String = "",
    val writers: String = "",
    val producers: String = "",
    val studio: String = "",
    val network: String = "",
    val certification: String = "",
    val runtime: String = "",
    val budget: String = "",
    val revenue: String = "",
    val country: String = "",
    val language: String = "",
    val imdbRating: String = "",
    val tomatoRating: String = "",
    val simklRating: String = "",
    val streamingProviders: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val wikipediaExtract: String = "",
    val wikipediaTitle: String = "",
    val wikidataId: String = "",
    val imdbId: String = "",
    val tmdbId: String = "",
    val simklSlug: String = "",
    val logoUrl: String = "",
    val trailerUrl: String = "",
    val trailerName: String = "",
    val tagline: String = "",
    val runtimeMinutes: Int = 0,
    val status: String = "",
)

private const val EXT_TMDB_KEY = "426a40c5472a731b577da9abc723b103"
private const val EXT_TMDB_API = "https://api.themoviedb.org/3"

private object ExtendedDetailsCache {
    val cache = LruCache<String, ExtendedDetails>(128)
}

private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 4500): String? = runCatching {
    val client = if (timeoutMs == 4500) {
        MomeFastCache.sharedHttpClient
    } else {
        MomeFastCache.sharedHttpClient.newBuilder()
            .callTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .build()
    }
    val req = Request.Builder()
        .url(urlStr)
        .header("User-Agent", "Sadify/1.0 (Android; native)")
        .header("Accept", "application/json, text/plain, */*")
        .apply { headers.forEach { (k, v) -> header(k, v) } }
        .build()
    client.newCall(req).execute().use { resp ->
        if (resp.isSuccessful) resp.body?.string() else null
    }
}.getOrNull()

private fun ExtendedDetails.toCacheJson(): JSONObject = JSONObject()
    .put("title", title)
    .put("year", year)
    .put("type", type)
    .put("overview", overview)
    .put("director", director)
    .put("writers", writers)
    .put("producers", producers)
    .put("studio", studio)
    .put("network", network)
    .put("certification", certification)
    .put("runtime", runtime)
    .put("budget", budget)
    .put("revenue", revenue)
    .put("country", country)
    .put("language", language)
    .put("imdbRating", imdbRating)
    .put("tomatoRating", tomatoRating)
    .put("simklRating", simklRating)
    .put("streamingProviders", JSONArray(streamingProviders))
    .put("genres", JSONArray(genres))
    .put("cast", JSONArray().apply {
        cast.forEach { member ->
            put(JSONObject().put("name", member.name).put("portrait", member.portrait.orEmpty()).put("role", member.role.orEmpty()))
        }
    })
    .put("wikipediaExtract", wikipediaExtract)
    .put("wikipediaTitle", wikipediaTitle)
    .put("wikidataId", wikidataId)
    .put("imdbId", imdbId)
    .put("tmdbId", tmdbId)
    .put("simklSlug", simklSlug)
    .put("logoUrl", logoUrl)
    .put("trailerUrl", trailerUrl)
    .put("trailerName", trailerName)
    .put("tagline", tagline)
    .put("runtimeMinutes", runtimeMinutes)
    .put("status", status)

private fun parseExtendedCacheJson(raw: String): ExtendedDetails? = runCatching {
    val obj = JSONObject(raw)
    val providersArr = obj.optJSONArray("streamingProviders") ?: JSONArray()
    val genresArr = obj.optJSONArray("genres") ?: JSONArray()
    val castArr = obj.optJSONArray("cast") ?: JSONArray()
    ExtendedDetails(
        title = obj.optString("title"),
        year = obj.optString("year"),
        type = obj.optString("type", "movie"),
        overview = obj.optString("overview"),
        director = obj.optString("director"),
        writers = obj.optString("writers"),
        producers = obj.optString("producers"),
        studio = obj.optString("studio"),
        network = obj.optString("network"),
        certification = obj.optString("certification"),
        runtime = obj.optString("runtime"),
        budget = obj.optString("budget"),
        revenue = obj.optString("revenue"),
        country = obj.optString("country"),
        language = obj.optString("language"),
        imdbRating = obj.optString("imdbRating"),
        tomatoRating = obj.optString("tomatoRating"),
        simklRating = obj.optString("simklRating"),
        streamingProviders = (0 until providersArr.length()).mapNotNull { providersArr.optString(it).takeIf(String::isNotBlank) },
        genres = (0 until genresArr.length()).mapNotNull { genresArr.optString(it).takeIf(String::isNotBlank) },
        cast = (0 until castArr.length()).mapNotNull { idx ->
            castArr.optJSONObject(idx)?.let { c ->
                CastMember(
                    name = c.optString("name"),
                    portrait = c.optString("portrait").takeIf(String::isNotBlank),
                    role = c.optString("role").takeIf(String::isNotBlank),
                )
            }?.takeIf { it.name.isNotBlank() }
        },
        wikipediaExtract = obj.optString("wikipediaExtract"),
        wikipediaTitle = obj.optString("wikipediaTitle"),
        wikidataId = obj.optString("wikidataId"),
        imdbId = obj.optString("imdbId"),
        tmdbId = obj.optString("tmdbId"),
        simklSlug = obj.optString("simklSlug"),
        logoUrl = obj.optString("logoUrl"),
        trailerUrl = obj.optString("trailerUrl"),
        trailerName = obj.optString("trailerName"),
        tagline = obj.optString("tagline"),
        runtimeMinutes = obj.optInt("runtimeMinutes", 0),
        status = obj.optString("status"),
    )
}.getOrNull()

private fun formatCurrency(amount: Long): String {
    if (amount <= 0) return ""
    return when {
        amount >= 1_000_000_000 -> "$${String.format(java.util.Locale.US, "%.1f", amount / 1_000_000_000f)}B"
        amount >= 1_000_000 -> "$${amount / 1_000_000}M"
        amount >= 1_000 -> "$${amount / 1_000}K"
        else -> "$$amount"
    }
}

private fun formatRuntime(minutes: Int): String {
    if (minutes <= 0) return ""
    val hours = minutes / 60
    val mins = minutes % 60
    return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
}

internal suspend fun fetchExtendedMovieDetails(
    title: String,
    imdbId: String?,
    type: String?,
    year: String?,
    fallbackOverview: String? = null,
): ExtendedDetails = withContext(Dispatchers.IO) {
    val cleanTitle = title.trim()
    val cacheKey = "$cleanTitle:${imdbId.orEmpty()}:${type.orEmpty()}"
    ExtendedDetailsCache.cache.get(cacheKey)?.let { return@withContext it }
    MomeFastCache.getExtendedJson(cacheKey)?.let(::parseExtendedCacheJson)?.let { cached ->
        ExtendedDetailsCache.cache.put(cacheKey, cached)
        return@withContext cached
    }

    var resolvedImdbId = imdbId?.takeIf { it.startsWith("tt") }
    var resolvedTitle = cleanTitle
    var resolvedYear = year?.trim().orEmpty()
    val mediaType = type?.lowercase()?.takeIf { it in setOf("movie", "series", "tv", "anime") } ?: "movie"
    val isSeries = mediaType == "series" || mediaType == "tv"

    // 1. If no tt ID, query IMDb Suggest for fastest ID resolution & top cast
    var suggestTopCast = emptyList<String>()
    if (resolvedImdbId == null && cleanTitle.isNotBlank()) {
        val firstChar = cleanTitle.first().lowercaseChar().let { if (it in 'a'..'z') it.toString() else "x" }
        val suggestUrl = "https://v3.sg.media-imdb.com/suggestion/$firstChar/${Uri.encode(cleanTitle)}.json"
        val suggestJson = httpGet(suggestUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val array = suggestJson?.optJSONArray("d")
        if (array != null && array.length() > 0) {
            val candidate = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .firstOrNull { obj ->
                    val label = obj.optString("l")
                    label.equals(cleanTitle, ignoreCase = true) || label.contains(cleanTitle, ignoreCase = true)
                } ?: array.optJSONObject(0)

            if (candidate != null) {
                resolvedImdbId = candidate.optString("id").takeIf { it.startsWith("tt") }
                if (resolvedYear.isBlank()) {
                    resolvedYear = candidate.optInt("y", 0).takeIf { it > 0 }?.toString().orEmpty()
                }
                val topCastStr = candidate.optString("s")
                if (topCastStr.isNotBlank()) {
                    suggestTopCast = topCastStr.split(",").map(String::trim).filter(String::isNotBlank)
                }
            }
        }
    }

    // 2. Fetch all other APIs in parallel
    coroutineScope {
        val simklDeferred = async {
            withTimeoutOrNull(4_000L) {
                val tt = resolvedImdbId
                if (tt != null) {
                    val endpoint = if (isSeries) "https://api.simkl.com/tv/$tt" else "https://api.simkl.com/movies/$tt"
                    httpGet(endpoint)?.let { runCatching { JSONObject(it) }.getOrNull() }
                } else null
            }
        }

        val wikiDeferred = async {
            withTimeoutOrNull(3_200L) {
                val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/${Uri.encode(cleanTitle)}"
                var wikiJson = httpGet(summaryUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
                if (wikiJson == null || wikiJson.optString("type") == "disambiguation") {
                    val fallbackSuffix = if (isSeries) "_(TV_series)" else "_(film)"
                    val retryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/${Uri.encode(cleanTitle)}$fallbackSuffix"
                    wikiJson = httpGet(retryUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
                }
                wikiJson
            }
        }

        val justWatchDeferred = async {
            withTimeoutOrNull(3_000L) {
                val jwUrl = "https://imdb.iamidiotareyoutoo.com/justwatch?q=${Uri.encode(cleanTitle)}"
                httpGet(jwUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }

        val cinemetaDeferred = async {
            withTimeoutOrNull(4_500L) {
                val tt = resolvedImdbId
                if (tt != null) {
                    val cmType = if (isSeries) "series" else "movie"
                    val cmUrl = "https://v3-cinemeta.strem.io/meta/$cmType/${Uri.encode(tt)}.json"
                    httpGet(cmUrl)?.let { runCatching { JSONObject(it).optJSONObject("meta") }.getOrNull() }
                } else null
            }
        }

        val tvmazeDeferred = async {
            withTimeoutOrNull(3_500L) {
                if (isSeries && resolvedImdbId != null) {
                    val tvUrl = "https://api.tvmaze.com/lookup/shows?imdb=$resolvedImdbId"
                    httpGet(tvUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
                } else null
            }
        }

        val tmdbVideoDeferred = async {
            withTimeoutOrNull(2_400L) {
                val tmdbMedia = if (isSeries) "tv" else "movie"
                var resolvedTmdb = ""
                if (resolvedImdbId != null) {
                    val f = httpGet("$EXT_TMDB_API/find/$resolvedImdbId?api_key=$EXT_TMDB_KEY&external_source=imdb_id&language=en-US", timeoutMs = 2_000)
                        ?.let { runCatching { JSONObject(it) }.getOrNull() }
                    resolvedTmdb = (f?.optJSONArray(if (isSeries) "tv_results" else "movie_results")?.optJSONObject(0)
                        ?: f?.optJSONArray(if (isSeries) "movie_results" else "tv_results")?.optJSONObject(0))
                        ?.optString("id").orEmpty()
                }
                if (resolvedTmdb.isBlank() && cleanTitle.isNotBlank()) {
                    val s = httpGet("$EXT_TMDB_API/search/$tmdbMedia?api_key=$EXT_TMDB_KEY&query=${Uri.encode(cleanTitle)}&language=en-US", timeoutMs = 2_000)
                        ?.let { runCatching { JSONObject(it).optJSONArray("results")?.optJSONObject(0) }.getOrNull() }
                    resolvedTmdb = s?.optString("id").orEmpty()
                }
                if (resolvedTmdb.isBlank()) return@withTimeoutOrNull null
                httpGet("$EXT_TMDB_API/$tmdbMedia/$resolvedTmdb?api_key=$EXT_TMDB_KEY&language=en-US&append_to_response=videos", timeoutMs = 2_200)
                    ?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
        }

        val simkl = simklDeferred.await()
        val wiki = wikiDeferred.await()
        val justWatch = justWatchDeferred.await()
        val cinemeta = cinemetaDeferred.await()
        val tvmaze = tvmazeDeferred.await()
        val tmdbMeta = tmdbVideoDeferred.await()

        // Extract metadata fields
        val director = simkl?.optString("director").orEmpty()
            .ifBlank { cinemeta?.optJSONArray("director")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it) }.joinToString(", ") }.orEmpty() }
            .ifBlank { cinemeta?.optString("director").orEmpty() }

        val writers = cinemeta?.optJSONArray("writer")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it) }.joinToString(", ") }.orEmpty()
            .ifBlank { cinemeta?.optString("writer").orEmpty() }

        val network = simkl?.optString("network").orEmpty()
            .ifBlank { tvmaze?.optJSONObject("network")?.optString("name").orEmpty() }
            .ifBlank { tvmaze?.optJSONObject("webChannel")?.optString("name").orEmpty() }

        val studio = if (isSeries) network else ""
        val certification = simkl?.optString("certification").orEmpty()
            .ifBlank { cinemeta?.optString("certification").orEmpty() }

        val runtimeMinutes = simkl?.optInt("runtime", 0)?.takeIf { it > 0 }
            ?: tvmaze?.optInt("runtime", 0)?.takeIf { it > 0 }
            ?: cinemeta?.optString("runtime")?.filter { it.isDigit() }?.toIntOrNull() ?: 0

        val runtimeStr = formatRuntime(runtimeMinutes)
        val budget = formatCurrency(simkl?.optLong("budget", 0) ?: 0)
        val revenue = formatCurrency(simkl?.optLong("revenue", 0) ?: 0)
        val country = simkl?.optString("country").orEmpty()
            .ifBlank { tvmaze?.optJSONObject("network")?.optJSONObject("country")?.optString("code").orEmpty() }
        val language = simkl?.optString("original_language").orEmpty().uppercase()

        // Ratings
        val imdbRating = simkl?.optJSONObject("ratings")?.optJSONObject("imdb")?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }
            ?: cinemeta?.optString("imdbRating").orEmpty()

        val simklRating = simkl?.optJSONObject("ratings")?.optJSONObject("simkl")?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }.orEmpty()

        // JustWatch data (tomato meter, streaming offers)
        var tomatoRating = ""
        val streamingProviders = mutableListOf<String>()
        val jwDescription = justWatch?.optJSONArray("description")
        if (jwDescription != null && jwDescription.length() > 0) {
            val jwFirst = jwDescription.optJSONObject(0)
            val tomato = jwFirst?.optInt("tomatoMeter", -1) ?: -1
            if (tomato in 0..100) {
                tomatoRating = "$tomato%"
            }
            val offers = jwFirst?.optJSONArray("offers")
            if (offers != null) {
                for (i in 0 until offers.length()) {
                    val offer = offers.optJSONObject(i) ?: continue
                    val name = offer.optString("name")
                    if (name.isNotBlank() && name !in streamingProviders) {
                        streamingProviders.add(name)
                    }
                }
            }
        }

        // Genres
        val genres = mutableListOf<String>()
        simkl?.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optString(i)
                if (g.isNotBlank() && g !in genres) genres.add(g)
            }
        }
        if (genres.isEmpty()) {
            cinemeta?.optJSONArray("genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val g = arr.optString(i)
                    if (g.isNotBlank() && g !in genres) genres.add(g)
                }
            }
        }

        // Cast parsing
        var castList = providerCast(cinemeta?.optJSONArray("cast")?.let { rows ->
            (0 until rows.length()).map { index ->
                when (val entry = rows.opt(index)) {
                    is JSONObject -> entry.keys().asSequence().associateWith { entry.opt(it) }
                    else -> entry
                }
            }
        })

        if (castList.isEmpty() && suggestTopCast.isNotEmpty()) {
            castList = suggestTopCast.map { CastMember(name = it) }
        }

        // Wikipedia summary & QID
        val wikipediaExtract = wiki?.optString("extract").orEmpty()
        val wikipediaTitle = wiki?.optString("title").orEmpty()
        val wikidataId = wiki?.optString("wikibase_item").orEmpty()

        // Overview resolution
        val bestOverview = listOfNotNull(
            fallbackOverview?.takeIf { it.isNotBlank() },
            simkl?.optString("overview")?.takeIf { it.isNotBlank() },
            cinemeta?.optString("description")?.takeIf { it.isNotBlank() },
            wikipediaExtract.takeIf { it.isNotBlank() },
            tvmaze?.optString("summary")?.replace(Regex("<[^>]*>"), "")?.trim()?.takeIf { it.isNotBlank() }
        ).firstOrNull() ?: ""

        val logoUrl = cinemeta?.optString("logo").orEmpty().takeUnless { it == "null" || it.isBlank() }.orEmpty()
        val tmdbVideos = tmdbMeta?.optJSONObject("videos")?.optJSONArray("results")
        val pickedTmdbVideo = tmdbVideos?.let { arr ->
            val items = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .filter { it.optString("site").equals("YouTube", true) && it.optString("key").isNotBlank() }
            items.firstOrNull { it.optString("type") == "Trailer" && it.optBoolean("official") }
                ?: items.firstOrNull { it.optString("type") == "Trailer" }
                ?: items.firstOrNull { it.optString("type") == "Teaser" }
                ?: items.firstOrNull()
        }
        val rawTrailer = cinemeta?.optJSONArray("trailers")?.optJSONObject(0)?.optString("source").orEmpty()
            .ifBlank { simkl?.optJSONArray("trailers")?.optJSONObject(0)?.optString("youtube")?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty() }
        val trailerUrl = if (rawTrailer.isNotBlank() && !rawTrailer.startsWith("http")) {
            "https://www.youtube.com/watch?v=$rawTrailer"
        } else {
            rawTrailer.ifBlank {
                pickedTmdbVideo?.optString("key")?.takeIf(String::isNotBlank)?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty()
            }
        }
        val trailerName = pickedTmdbVideo?.optString("name")?.takeUnless { it == "null" }.orEmpty()
        val tagline = tmdbMeta?.optString("tagline")?.takeUnless { it == "null" }.orEmpty()
            .ifBlank { simkl?.optString("tagline")?.takeUnless { it == "null" }.orEmpty() }

        val status = simkl?.optString("status").orEmpty()
            .ifBlank { tvmaze?.optString("status").orEmpty() }
            .ifBlank { tmdbMeta?.optString("status")?.takeUnless { it == "null" }.orEmpty() }

        val tmdbId = simkl?.optJSONObject("ids")?.optString("tmdb")?.takeIf { it.isNotBlank() }
            ?: tmdbMeta?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
        val tmdbRuntimeFallback = if (isSeries) {
            tmdbMeta?.optJSONArray("episode_run_time")?.optInt(0, 0)?.takeIf { it > 0 } ?: 0
        } else {
            tmdbMeta?.optInt("runtime", 0)?.takeIf { it > 0 } ?: 0
        }
        val effectiveMinutes = if (runtimeMinutes > 0) runtimeMinutes else tmdbRuntimeFallback
        val simklSlug = simkl?.optJSONObject("ids")?.optString("slug").orEmpty()

        val result = ExtendedDetails(
            title = resolvedTitle,
            year = resolvedYear.ifBlank { simkl?.optString("year").orEmpty() },
            type = mediaType,
            overview = bestOverview,
            director = director,
            writers = writers,
            producers = simkl?.optString("producer").orEmpty(),
            studio = studio,
            network = network,
            certification = certification,
            runtime = runtimeStr.ifBlank { formatRuntime(effectiveMinutes) },
            budget = budget,
            revenue = revenue,
            country = country,
            language = language,
            imdbRating = imdbRating,
            tomatoRating = tomatoRating,
            simklRating = simklRating,
            streamingProviders = streamingProviders,
            genres = genres,
            cast = castList,
            wikipediaExtract = wikipediaExtract,
            wikipediaTitle = wikipediaTitle,
            wikidataId = wikidataId,
            imdbId = resolvedImdbId.orEmpty(),
            tmdbId = tmdbId,
            simklSlug = simklSlug,
            logoUrl = logoUrl,
            trailerUrl = trailerUrl,
            trailerName = trailerName,
            tagline = tagline,
            runtimeMinutes = effectiveMinutes,
            status = status,
        )

        ExtendedDetailsCache.cache.put(cacheKey, result)
        MomeFastCache.putExtendedJson(cacheKey, result.toCacheJson().toString())
        result
    }
}

@Composable
internal fun SynopsisExtendedDetails(
    title: String,
    imdbId: String?,
    type: String?,
    year: String?,
    overview: String,
    palette: SynopsisPalette,
    backdropHint: String = "",
    trailerUrl: String? = null,
    onTrailerPlay: ((String) -> Unit)? = null,
    onLogo: ((String?) -> Unit)? = null,
    showExtendedSections: Boolean = true,
    onDetailsReady: ((ExtendedDetails) -> Unit)? = null,
) {
    var details by remember(title, imdbId, type) {
        mutableStateOf<ExtendedDetails?>(ExtendedDetailsCache.cache.get("$title:${imdbId.orEmpty()}:${type.orEmpty()}"))
    }
    var loading by remember(title, imdbId) { mutableStateOf(details == null) }

    LaunchedEffect(title, imdbId, type, year) {
        if (details == null) {
            loading = true
            try {
                val fetched = fetchExtendedMovieDetails(title, imdbId, type, year, overview)
                details = fetched
                onDetailsReady?.invoke(fetched)
                if (onLogo != null && fetched.logoUrl.isNotBlank()) {
                    onLogo(fetched.logoUrl)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep graceful fallback
            } finally {
                loading = false
            }
        } else {
            details?.let { onDetailsReady?.invoke(it) }
            if (onLogo != null && details?.logoUrl?.isNotBlank() == true) {
                onLogo(details?.logoUrl)
            }
        }
    }

    val current = details
    val activeOverview = current?.overview?.ifBlank { overview } ?: overview

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Highlight Stats Chips (Rating, Tomato, Runtime, Age Rating, Year, Status)
        StatChipsRow(current = current, year = year, palette = palette)

        // 2. Editorial Synopsis / Storyline card with optional tagline
        if (activeOverview.isNotBlank()) {
            SynopsisAbout(
                description = activeOverview,
                palette = palette,
                tagline = current?.tagline.orEmpty(),
            )
        }

        // 3. Creative Cinema Trailer Showcase + built-in YouTube Theater sheet
        val effectiveTrailer = trailerUrl?.takeIf { it.isNotBlank() } ?: current?.trailerUrl?.takeIf { it.isNotBlank() }
        if (effectiveTrailer != null) {
            CinemaTrailerShowcase(
                title = title,
                trailerUrl = effectiveTrailer,
                trailerName = current?.trailerName.orEmpty(),
                backdropHint = backdropHint,
                palette = palette,
                onDirectPlay = onTrailerPlay,
            )
        }

        if (showExtendedSections) {
            val castMembers = current?.cast.orEmpty()
            if (castMembers.isNotEmpty()) {
                CastCards(castMembers)
            } else if (loading) {
                ShimmerCastRow()
            }

            if (current != null) {
                StructuredInformationCard(current, palette)
            }

            if (current?.wikipediaExtract?.isNotBlank() == true && current.wikipediaExtract != activeOverview) {
                WikipediaArticleCard(current.wikipediaExtract, current.wikipediaTitle, palette)
            }
        }
    }
}

private data class StatChipItem(
    val icon: String,
    val text: String,
    val label: String,
    val iconColor: Color? = null,
    val progressFraction: Float? = null,
    val useOdometer: Boolean = false,
)

private fun parseScoreFraction(raw: String, scaleTen: Boolean): Float? {
    val clean = Regex("""(\d+(?:\.\d+)?)""").find(raw)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return null
    val denom = if (scaleTen && clean <= 10f && !raw.contains('%')) 10f else 100f
    return (clean / denom).coerceIn(0f, 1f)
}

@Composable
private fun StatChipsRow(
    current: ExtendedDetails?,
    year: String?,
    palette: SynopsisPalette,
) {
    val chips = remember(current, year) {
        buildList {
            if (current != null) {
                if (current.imdbRating.isNotBlank()) {
                    add(
                        StatChipItem(
                            icon = "star",
                            text = current.imdbRating,
                            label = "IMDb",
                            iconColor = Color(0xFFFFC107),
                            progressFraction = parseScoreFraction(current.imdbRating, scaleTen = true),
                            useOdometer = true,
                        ),
                    )
                }
                if (current.tomatoRating.isNotBlank()) {
                    add(
                        StatChipItem(
                            icon = "tomato",
                            text = current.tomatoRating,
                            label = "Rotten Tomatoes",
                            iconColor = Color(0xFFFF5252),
                            progressFraction = parseScoreFraction(current.tomatoRating, scaleTen = false),
                            useOdometer = true,
                        ),
                    )
                } else if (current.simklRating.isNotBlank()) {
                    add(
                        StatChipItem(
                            icon = "star",
                            text = current.simklRating,
                            label = "Simkl",
                            iconColor = Color(0xFFFFC107),
                            progressFraction = parseScoreFraction(current.simklRating, scaleTen = true),
                            useOdometer = true,
                        ),
                    )
                }
                if (current.runtime.isNotBlank()) {
                    add(StatChipItem("clock", current.runtime, "Runtime", Color.White.copy(alpha = 0.85f)))
                }
                if (current.certification.isNotBlank()) {
                    add(StatChipItem("badge", current.certification, "Rating", Color.White.copy(alpha = 0.85f)))
                }
                val releaseYear = current.year.ifBlank { year.orEmpty() }
                if (releaseYear.isNotBlank()) {
                    val statusSuffix = if (current.status.isNotBlank()) " · ${current.status}" else ""
                    add(StatChipItem("calendar", "$releaseYear$statusSuffix", "Release", Color.White.copy(alpha = 0.85f)))
                }
                if (current.country.isNotBlank() || current.language.isNotBlank()) {
                    val origin = listOf(current.country, current.language).filter(String::isNotBlank).joinToString(" · ")
                    add(StatChipItem("globe", origin, "Origin", Color.White.copy(alpha = 0.85f)))
                }
            } else if (!year.isNullOrBlank()) {
                add(StatChipItem("calendar", year, "Year", Color.White.copy(alpha = 0.85f)))
            }
        }
    }

    if (chips.isEmpty()) return

    LazyRow(
        Modifier
            .fillMaxWidth()
            .springEdge(horizontal = true, startFadeDp = 0.dp, endFadeDp = 20.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips, key = { "${it.label}:${it.text}" }) { chip ->
            val accent = chip.iconColor ?: MomeButtonTint
            val arcAnim = remember(chip.label, chip.progressFraction) { Animatable(0f) }
            LaunchedEffect(chip.label, chip.progressFraction) {
                val target = chip.progressFraction ?: return@LaunchedEffect
                arcAnim.animateTo(target, tween(durationMillis = 680, easing = MomeMotion.FastOutCubic))
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f), CircleShape)
                    .frostGrainOverlay()
                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (chip.progressFraction != null) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = 2.dp.toPx()
                            drawArc(
                                color = accent.copy(alpha = 0.22f),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = stroke),
                            )
                            drawArc(
                                color = accent,
                                startAngle = -90f,
                                sweepAngle = 360f * arcAnim.value.coerceIn(0f, 1f),
                                useCenter = false,
                                style = Stroke(width = stroke, cap = StrokeCap.Round),
                            )
                        }
                        MomeIcon(
                            name = chip.icon,
                            size = 10.dp,
                            color = accent,
                        )
                    }
                } else {
                    MomeIcon(
                        name = chip.icon,
                        size = 13.dp,
                        color = accent,
                    )
                }
                if (chip.useOdometer) {
                    MomeOdometerText(
                        value = chip.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        animateOnEntry = true,
                        staggerMs = 45,
                    )
                } else {
                    Text(
                        chip.text,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(chip.label, color = MomeMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun extractYouTubeKey(url: String): String? {
    val clean = url.trim()
    Regex("""(?:youtube\.com/watch\?.*?[&?]v=|youtu\.be/|youtube\.com/embed/|youtube\.com/shorts/)([A-Za-z0-9_-]{6,})""")
        .find(clean)?.groupValues?.getOrNull(1)?.let { return it }
    return clean.takeIf { Regex("""^[A-Za-z0-9_-]{11}$""").matches(it) }
}

@Composable
private fun CinemaTrailerShowcase(
    title: String,
    trailerUrl: String,
    trailerName: String,
    backdropHint: String,
    palette: SynopsisPalette,
    onDirectPlay: ((String) -> Unit)?,
) {
    val uriHandler = LocalUriHandler.current
    val haptics = rememberMomeHaptics()
    val ytKey = remember(trailerUrl) { extractYouTubeKey(trailerUrl) }
    var theaterOpen by remember(trailerUrl) { mutableStateOf(false) }
    val thumbUrl = remember(ytKey, backdropHint) {
        ytKey?.let { "https://img.youtube.com/vi/$it/hqdefault.jpg" } ?: backdropHint
    }
    val accent = palette.accent.takeIf { it.alpha > 0.1f } ?: MomeButtonTint
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(82.dp)
            .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.97f, lampStrength = 0.15f)
            .clip(shape)
            .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.72f), shape)
            .background(
                Brush.horizontalGradient(
                    listOf(accent.copy(alpha = 0.14f), Color.Transparent),
                ),
            )
            .frostGrainOverlay()
            .chromeHairline(20f, color = Color.White.copy(alpha = 0.13f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                when {
                    ytKey != null -> theaterOpen = true
                    onDirectPlay != null -> onDirectPlay(trailerUrl)
                    else -> uriHandler.openUri(trailerUrl)
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(134.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbUrl.isNotBlank()) {
                AsyncImage(
                    model = thumbUrl,
                    contentDescription = "$title trailer preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(accent.copy(alpha = 0.24f)),
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color.Black.copy(alpha = 0.20f),
                            0.70f to Color.Black.copy(alpha = 0.45f),
                            1.0f to Color.Black.copy(alpha = 0.85f),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f), CircleShape)
                    .chromeHairline(-1f, color = accent.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                MomeCreativeGlyph(
                    kind = MomeGlyphKind.Play,
                    color = Color(0xFF0A0B0E),
                    accent = accent,
                    size = 15.dp,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (ytKey != null) "OFFICIAL TRAILER" else "PREVIEW",
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                )
                if (ytKey != null) {
                    Text(
                        text = "· YouTube HD",
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = trailerName.ifBlank { "Watch $title Trailer" },
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.65f),
            modifier = Modifier
                .padding(end = 14.dp)
                .size(18.dp),
        )
    }

    if (theaterOpen && ytKey != null) {
        InAppTrailerDialog(
            title = trailerName.ifBlank { "$title · Official Trailer" },
            ytKey = ytKey,
            watchUrl = trailerUrl,
            accent = accent,
            onDismiss = { theaterOpen = false },
        )
    }
}

@Composable
private fun InAppTrailerDialog(
    title: String,
    ytKey: String,
    watchUrl: String,
    accent: Color,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    val haptics = rememberMomeHaptics()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF06070A).copy(alpha = 0.96f))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.92f)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f), CircleShape)
                            .clickable {
                                haptics.play(MomeHapticCue.TICK)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        MomeCreativeGlyph(MomeGlyphKind.Close, color = Color.White, size = 18.dp)
                    }
                }
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black)
                        .chromeHairline(20f, color = Color.White.copy(alpha = 0.16f)),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            webViewClient = WebViewClient()
                            webChromeClient = WebChromeClient()
                            val embedUrl = "https://www.youtube.com/embed/${Uri.encode(ytKey)}?autoplay=1&playsinline=1&rel=0&modestbranding=1&origin=https%3A%2F%2Fsadify.app"
                            val html = """
                                <!doctype html>
                                <html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1" />
                                <style>html,body,iframe{width:100%;height:100%;margin:0;padding:0;border:0;overflow:hidden;background:#000}</style>
                                </head><body><iframe src="$embedUrl" title="Trailer"
                                allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                                referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe></body></html>
                            """.trimIndent()
                            loadDataWithBaseURL("https://sadify.app/", html, "text/html", "UTF-8", null)
                        }
                    },
                    update = {},
                    onRelease = { it.destroy() },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Embedded Cinema Theater",
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 12.sp,
                    )
                    Row(
                        modifier = Modifier
                            .pressAction(tiltDeg = 4f) {
                                haptics.play(MomeHapticCue.TAP)
                                uriHandler.openUri(watchUrl)
                            }
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.18f), CircleShape)
                            .chromeHairline(-1f, color = accent.copy(alpha = 0.45f))
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MomeCreativeGlyph(MomeGlyphKind.Share, color = accent, size = 14.dp)
                        Text("Open in YouTube", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun StructuredInformationCard(
    details: ExtendedDetails,
    palette: SynopsisPalette,
) {
    val hasFacts = details.director.isNotBlank() || details.writers.isNotBlank() ||
        details.producers.isNotBlank() || details.network.isNotBlank() ||
        details.budget.isNotBlank() || details.revenue.isNotBlank() ||
        details.genres.isNotEmpty() || details.streamingProviders.isNotEmpty() ||
        details.imdbId.isNotBlank()

    if (!hasFacts) return

    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(
            "Information",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (details.director.isNotBlank()) {
                FactRow("Director", details.director)
            }
            if (details.writers.isNotBlank()) {
                FactRow("Writers", details.writers)
            }
            if (details.producers.isNotBlank()) {
                FactRow("Producers", details.producers)
            }
            if (details.network.isNotBlank()) {
                FactRow("Network", details.network)
            }
            if (details.budget.isNotBlank()) {
                FactRow("Budget", details.budget)
            }
            if (details.revenue.isNotBlank()) {
                FactRow("Box Office", details.revenue)
            }
            if (details.language.isNotBlank()) {
                FactRow("Original Language", details.language)
            }
            if (details.country.isNotBlank()) {
                FactRow("Country", details.country)
            }
            if (details.genres.isNotEmpty()) {
                FactRow("Genres", details.genres.joinToString("  ·  "))
            }
            if (details.streamingProviders.isNotEmpty()) {
                FactRow("Stream On", details.streamingProviders.take(5).joinToString("  ·  "))
            }

            // External Links & IDs (IMDb, TMDb, Wikipedia, Simkl)
            ExternalBadgesRow(details, palette)
        }
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            color = MomeMuted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.widthIn(max = 130.dp),
        )
        Text(
            value,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun ExternalBadgesRow(
    details: ExtendedDetails,
    palette: SynopsisPalette,
) {
    val uriHandler = LocalUriHandler.current
    val links = remember(details) {
        buildList {
            if (details.imdbId.isNotBlank()) {
                add(Pair("IMDb", "https://www.imdb.com/title/${details.imdbId}/"))
            }
            if (details.tmdbId.isNotBlank()) {
                add(Pair("TMDb", "https://www.themoviedb.org/${details.type}/${details.tmdbId}"))
            }
            if (details.wikipediaTitle.isNotBlank()) {
                add(Pair("Wikipedia", "https://en.wikipedia.org/wiki/${Uri.encode(details.wikipediaTitle)}"))
            }
            if (details.simklSlug.isNotBlank()) {
                add(Pair("Simkl", "https://simkl.com/${details.type}s/${details.simklSlug}"))
            }
        }
    }

    if (links.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("External", color = MomeMuted, style = MaterialTheme.typography.labelSmall)
            links.forEach { (name, url) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                        .clickable { uriHandler.openUri(url) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, color = MomeButtonTint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun WikipediaArticleCard(
    extract: String,
    wikiTitle: String,
    palette: SynopsisPalette,
) {
    var expanded by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Wikipedia Overview", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                "WIKIPEDIA",
                style = MaterialTheme.typography.labelSmall,
                color = MomeMuted,
                letterSpacing = 1.sp,
                modifier = Modifier.clickable {
                    if (wikiTitle.isNotBlank()) {
                        uriHandler.openUri("https://en.wikipedia.org/wiki/${Uri.encode(wikiTitle)}")
                    }
                },
            )
        }
        Text(
            extract,
            modifier = Modifier
                .padding(top = 8.dp)
                .clickable { expanded = !expanded }
                .animateContentSize(),
            color = Color.White.copy(alpha = 0.82f),
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 21.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (expanded) "Show less" else "Read full article",
            color = MomeButtonTint,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .padding(top = 6.dp)
                .clickable { expanded = !expanded },
        )
    }
}

@Composable
private fun ShimmerCastRow() {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) {
            Column(Modifier.width(104.dp)) {
                MomeShimmer(Modifier.size(104.dp, 130.dp), radius = 12.dp)
                Spacer(Modifier.height(6.dp))
                MomeShimmer(Modifier.size(80.dp, 14.dp), radius = 6.dp)
            }
        }
    }
}
