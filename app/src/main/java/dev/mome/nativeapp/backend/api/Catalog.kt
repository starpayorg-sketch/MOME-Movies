package dev.mome.nativeapp

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL

data class Movie(
    val id: String,
    val title: String,
    val poster: String,
    val backdrop: String,
    val overview: String,
    val rating: String,
    val type: String = "movie",
    val year: String = "",
    val genres: List<String> = emptyList(),
)

internal suspend fun fetchPopular(): List<Movie> = withContext(Dispatchers.IO) {
    val body = MomeFastCache.getRawText("cinemeta", "popular_top", 30L * 60L * 1000L)
        ?: fetchJsonText("https://v3-cinemeta.strem.io/catalog/movie/top.json").also {
            MomeFastCache.putRawText("cinemeta", "popular_top", it)
        }
    val results = JSONObject(body).optJSONArray("metas") ?: return@withContext emptyList()
    (0 until results.length()).map { i ->
        results.getJSONObject(i).let { item ->
            val poster = item.optString("poster").takeUnless { it == "null" }.orEmpty()
            val background = item.optString("background").takeIf { it.isNotBlank() && it != "null" } ?: poster
            val rating = item.optDouble("imdbRating", 0.0)
            Movie(
                item.optString("id", i.toString()),
                item.optString("name", "Untitled"),
                poster,
                background,
                item.optString("description").takeUnless { it == "null" }.orEmpty(),
                "%.1f".format(rating),
            )
        }
    }
}

private const val TMDB_TRENDING_API_KEY = "426a40c5472a731b577da9abc723b103"
private const val TMDB_TRENDING_URL = "https://api.themoviedb.org/3/trending/all/day?api_key=$TMDB_TRENDING_API_KEY&page=1"
private const val TMDB_POSTER_BASE = "https://image.tmdb.org/t/p/w342"
private const val TMDB_BACKDROP_BASE = "https://image.tmdb.org/t/p/w780"

internal fun peekCachedTmdbTrendingTop10(): List<Movie> =
    MomeFastCache.getRawText("tmdb", "trending_all_day", 24L * 60L * 60L * 1000L)
        ?.let(::parseTmdbTrendingTop10)
        .orEmpty()

internal suspend fun fetchTmdbTrendingTop10(forceRefresh: Boolean = false): List<Movie> = withContext(Dispatchers.IO) {
    val cached = if (forceRefresh) null else MomeFastCache.getRawText("tmdb", "trending_all_day", 30L * 60L * 1000L)
    val body = cached ?: runCatching {
        fetchJsonText(TMDB_TRENDING_URL).also { MomeFastCache.putRawText("tmdb", "trending_all_day", it) }
    }.getOrElse {
        MomeFastCache.getRawText("tmdb", "trending_all_day", 24L * 60L * 60L * 1000L).orEmpty()
    }
    if (body.isBlank()) return@withContext emptyList()
    parseTmdbTrendingTop10(body)
}

private fun parseTmdbTrendingTop10(rawJson: String): List<Movie> = runCatching {
    val results = JSONObject(rawJson).optJSONArray("results") ?: return emptyList()
    val seen = HashSet<String>()
    val out = ArrayList<Movie>(10)
    for (i in 0 until results.length()) {
        val obj = results.optJSONObject(i) ?: continue
        val mediaType = obj.optString("media_type")
        if (mediaType == "person") continue
        val id = obj.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
        if (!seen.add(id)) continue
        val posterPath = obj.optString("poster_path").takeUnless { it.isBlank() || it == "null" }.orEmpty()
        val backdropPath = obj.optString("backdrop_path").takeUnless { it.isBlank() || it == "null" }.orEmpty()
        val poster = if (posterPath.isNotEmpty()) TMDB_POSTER_BASE + posterPath else if (backdropPath.isNotEmpty()) TMDB_BACKDROP_BASE + backdropPath else ""
        if (poster.isBlank()) continue
        val backdrop = if (backdropPath.isNotEmpty()) TMDB_BACKDROP_BASE + backdropPath else poster
        val title = obj.optString("title").takeUnless { it.isBlank() || it == "null" }
            ?: obj.optString("name").takeUnless { it.isBlank() || it == "null" }
            ?: continue
        val release = obj.optString("release_date").takeUnless { it.isBlank() || it == "null" }
            ?: obj.optString("first_air_date").takeUnless { it.isBlank() || it == "null" }
            ?: ""
        val ratingVal = obj.optDouble("vote_average", 0.0)
        val rating = if (ratingVal > 0.0) "%.1f".format(ratingVal) else ""
        out += Movie(
            id = id,
            title = title,
            poster = poster,
            backdrop = backdrop,
            overview = obj.optString("overview").takeUnless { it == "null" }.orEmpty(),
            rating = rating,
            type = if (mediaType == "tv") "series" else "movie",
            year = release.take(4),
        )
        if (out.size >= 10) break
    }
    out
}.getOrDefault(emptyList())

internal suspend fun searchMovies(query: String, catalogType: String, sortByRating: Boolean = true): List<Movie> {
    val matches = catalogMovies(catalogType, "search=${Uri.encode(query)}")
    return if (sortByRating) matches.sortedByDescending { it.rating.toFloatOrNull() ?: 0f } else matches
}

internal suspend fun browseMoviesByGenre(genre: String, catalogType: String, offset: Int): List<Movie> =
    catalogMovies(catalogType, "genre=${Uri.encode(genre)}&skip=$offset")

private suspend fun catalogMovies(catalogType: String, filters: String): List<Movie> {
    val cacheKey = "cat:$catalogType:$filters"
    val cachedBody = MomeFastCache.getRawText("cinemeta", cacheKey, 15L * 60L * 1000L)
    val rawJson = if (cachedBody != null) {
        cachedBody
    } else {
        val request = Request.Builder()
            .url("https://v3-cinemeta.strem.io/catalog/$catalogType/top/$filters.json")
            .build()
        suspendCancellableCoroutine { continuation ->
            val call = MomeFastCache.sharedHttpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw IOException("Catalog request failed (HTTP ${it.code}).")
                            val bytes = it.peekBody(2_000_001).bytes()
                            if (bytes.size > 2_000_000) throw IOException("Catalog response is too large.")
                            String(bytes, Charsets.UTF_8).also { body ->
                                MomeFastCache.putRawText("cinemeta", cacheKey, body)
                            }
                        }
                    })
                }
            })
        }
    }
    val rows = JSONObject(rawJson).optJSONArray("metas") ?: JSONArray()
    return (0 until rows.length()).mapNotNull { index ->
        rows.optJSONObject(index)?.let { item ->
            val type = item.optString("type").ifBlank { catalogType }
            Movie(
                item.optString("id"),
                item.optString("name"),
                item.optString("poster"),
                item.optString("background").ifBlank { item.optString("poster") },
                item.optString("description"),
                item.optString("imdbRating", "—"),
                type,
                item.optString("releaseInfo").ifBlank { item.optString("year") },
                item.optJSONArray("genre")?.let { genres ->
                    (0 until genres.length()).mapNotNull { genreIndex -> genres.optString(genreIndex).takeIf(String::isNotBlank) }
                }.orEmpty(),
            )
        }
    }.filter { it.id.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.id }
}

internal suspend fun fetchJson(address: String): JSONObject = withContext(Dispatchers.IO) { JSONObject(fetchJsonText(address)) }

internal suspend fun fetchJsonArray(address: String): JSONArray = withContext(Dispatchers.IO) { JSONArray(fetchJsonText(address)) }

private fun fetchJsonText(address: String): String {
    val url = URL(address)
    require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null) { "Use an HTTPS URL." }
    val request = Request.Builder().url(address).build()
    return MomeFastCache.sharedHttpClient.newCall(request).execute().use { response ->
        require(response.isSuccessful) { "Server returned HTTP ${response.code}" }
        val bytes = response.peekBody(2_000_001).bytes()
        require(bytes.size <= 2_000_000) { "Response too large" }
        String(bytes, Charsets.UTF_8)
    }
}
