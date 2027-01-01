package dev.mome.nativeapp.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.R
import dev.mome.nativeapp.SavedPlaybackProgress
import dev.mome.nativeapp.fetchJson
import dev.mome.nativeapp.fetchJsonArray
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

private const val MOVY_TMDB_KEY = "426a40c5472a731b577da9abc723b103"
private const val MOVY_TMDB_API = "https://api.themoviedb.org/3"
private const val MOVY_STILL_BASE = "https://image.tmdb.org/t/p/w500"
private const val EPISODE_BATCH_SIZE = 16

@Immutable
internal data class TmdbEpisodeMetadata(
    val episodeNumber: Int,
    val name: String,
    val overview: String,
    val stillUrl: String,
    val runtimeMin: Int,
    val voteAverage: Double,
)

internal suspend fun fetchTmdbSeasonEpisodes(
    identity: TmdbStoryIdentity,
    seasonNumber: Int,
    title: String = "",
    year: String = "",
    fallbackRuntimeMin: Int = 0,
): Map<Int, TmdbEpisodeMetadata> {
    if (seasonNumber <= 0) return emptyMap()
    return coroutineScope {
        val tmdbId = resolveTvTmdbId(identity, title, year).takeIf { it.isNotBlank() }

        val tmdbSeasonDeferred = async {
            if (tmdbId.isNullOrBlank()) return@async emptyMap()
            val cacheKey = "season:$tmdbId:$seasonNumber"
            val rawJson = MomeFastCache.getRawText("tmdb_season", cacheKey, 24L * 60L * 60L * 1000L)
                ?: withTimeoutOrNull(3_200L) {
                    runCatching {
                        val res = fetchJson("$MOVY_TMDB_API/tv/$tmdbId/season/$seasonNumber?api_key=$MOVY_TMDB_KEY&language=en-US")
                        res.toString().also { MomeFastCache.putRawText("tmdb_season", cacheKey, it) }
                    }.getOrNull()
                }
            if (rawJson.isNullOrBlank()) emptyMap() else parseTmdbSeasonEpisodes(rawJson)
        }

        val showAvgRuntimeDeferred = async {
            if (tmdbId.isNullOrBlank()) return@async 0
            val rtKey = "tv_rt:$tmdbId"
            val raw = MomeFastCache.getRawText("tmdb_season", rtKey, 7L * 24L * 60L * 60L * 1000L)
                ?: withTimeoutOrNull(2_400L) {
                    runCatching {
                        val res = fetchJson("$MOVY_TMDB_API/tv/$tmdbId?api_key=$MOVY_TMDB_KEY&language=en-US")
                        res.toString().also { MomeFastCache.putRawText("tmdb_season", rtKey, it) }
                    }.getOrNull()
                }
            val obj = raw?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            val arr = obj?.optJSONArray("episode_run_time")
            val fromArr = if (arr != null && arr.length() > 0) arr.optInt(0, 0).coerceAtLeast(0) else 0
            if (fromArr > 0) fromArr else obj?.optInt("last_episode_to_air_runtime", 0)?.coerceAtLeast(0) ?: 0
        }

        val tmdbMap = tmdbSeasonDeferred.await()
        val needsBackup = tmdbMap.isEmpty() ||
            tmdbMap.values.any { it.stillUrl.isBlank() || it.runtimeMin <= 0 }

        val tvmazeMap = if (needsBackup && (title.isNotBlank() || identity.imdbId.isNotBlank())) {
            withTimeoutOrNull(2_800L) {
                fetchTvMazeSeasonEpisodes(
                    imdbId = identity.imdbId,
                    title = title,
                    seasonNumber = seasonNumber,
                )
            }.orEmpty()
        } else emptyMap()

        val defaultRt = listOf(
            showAvgRuntimeDeferred.await(),
            fallbackRuntimeMin,
            tvmazeMap.values.firstOrNull { it.runtimeMin > 0 }?.runtimeMin ?: 0,
            tmdbMap.values.firstOrNull { it.runtimeMin > 0 }?.runtimeMin ?: 0,
        ).firstOrNull { it > 0 } ?: 0

        if (tmdbMap.isEmpty() && tvmazeMap.isEmpty()) return@coroutineScope emptyMap()

        val allNumbers = (tmdbMap.keys + tvmazeMap.keys).distinct().sorted()
        val merged = LinkedHashMap<Int, TmdbEpisodeMetadata>(allNumbers.size)
        for (epNum in allNumbers) {
            val tm = tmdbMap[epNum]
            val mz = tvmazeMap[epNum]
            val resolvedName = tm?.name?.takeIf(String::isNotBlank) ?: mz?.name.orEmpty()
            val resolvedOverview = tm?.overview?.takeIf(String::isNotBlank) ?: mz?.overview.orEmpty()
            val resolvedStill = tm?.stillUrl?.takeIf(String::isNotBlank) ?: mz?.stillUrl.orEmpty()
            val resolvedRt = when {
                (tm?.runtimeMin ?: 0) > 0 -> tm!!.runtimeMin
                (mz?.runtimeMin ?: 0) > 0 -> mz!!.runtimeMin
                else -> defaultRt
            }
            val resolvedVote = when {
                (tm?.voteAverage ?: 0.0) > 0.0 -> tm!!.voteAverage
                else -> mz?.voteAverage ?: 0.0
            }
            merged[epNum] = TmdbEpisodeMetadata(
                episodeNumber = epNum,
                name = resolvedName,
                overview = resolvedOverview,
                stillUrl = resolvedStill,
                runtimeMin = resolvedRt,
                voteAverage = resolvedVote,
            )
        }
        merged
    }
}

private suspend fun resolveTvTmdbId(
    identity: TmdbStoryIdentity,
    title: String = "",
    year: String = "",
): String {
    identity.tmdbId.toLongOrNull()?.takeIf { it > 0L }?.let { return it.toString() }
    val imdb = identity.imdbId.trim()
    if (Regex("^tt\\d+$", RegexOption.IGNORE_CASE).matches(imdb)) {
        val findKey = "find_tv:$imdb"
        val cached = MomeFastCache.getRawText("tmdb_season", findKey, 7L * 24L * 60L * 60L * 1000L)
        val obj = cached?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            ?: withTimeoutOrNull(2_400L) {
                runCatching {
                    val res = fetchJson("$MOVY_TMDB_API/find/$imdb?api_key=$MOVY_TMDB_KEY&external_source=imdb_id&language=en-US")
                    res.also { MomeFastCache.putRawText("tmdb_season", findKey, it.toString()) }
                }.getOrNull()
            }
        val tvMatch = obj?.optJSONArray("tv_results")?.optJSONObject(0)
            ?: obj?.optJSONArray("movie_results")?.optJSONObject(0)
        val byImdb = tvMatch?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
        if (byImdb.isNotBlank()) return byImdb
    }

    val cleanTitle = title.replace(Regex("""\((?:19|20)\d{2}\)"""), "")
        .replace(Regex("""(?i)\b(?:season|part|vol\.?)\s*\d+\b"""), "")
        .trim()
    if (cleanTitle.isBlank()) return ""
    val yearHint = Regex("""\b((?:19|20)\d{2})\b""").find(year.ifBlank { title })?.groupValues?.getOrNull(1).orEmpty()
    val qKey = "find_tv_q:${cleanTitle.lowercase(Locale.ROOT)}:$yearHint"
    val cachedSearch = MomeFastCache.getRawText("tmdb_season", qKey, 7L * 24L * 60L * 60L * 1000L)
    val searchObj = cachedSearch?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
        ?: withTimeoutOrNull(2_600L) {
            runCatching {
                val res = fetchJson("$MOVY_TMDB_API/search/tv?api_key=$MOVY_TMDB_KEY&query=${Uri.encode(cleanTitle)}&language=en-US")
                res.also { MomeFastCache.putRawText("tmdb_season", qKey, it.toString()) }
            }.getOrNull()
        }
    val rows = searchObj?.optJSONArray("results") ?: return ""
    if (rows.length() == 0) return ""
    val match = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
        .firstOrNull { item ->
            if (yearHint.isBlank()) true
            else item.optString("first_air_date").startsWith(yearHint)
        } ?: rows.optJSONObject(0)
    return match?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
}

private suspend fun fetchTvMazeSeasonEpisodes(
    imdbId: String,
    title: String,
    seasonNumber: Int,
): Map<Int, TmdbEpisodeMetadata> {
    val showKey = "tvmaze:${imdbId.trim()}:${title.trim().lowercase(Locale.ROOT)}"
    val cachedJson = MomeFastCache.getRawText("tmdb_season", showKey, 7L * 24L * 60L * 60L * 1000L)
    val episodesArray: org.json.JSONArray = if (!cachedJson.isNullOrBlank()) {
        runCatching { org.json.JSONArray(cachedJson) }.getOrNull() ?: return emptyMap()
    } else {
        val showObj = if (Regex("^tt\\d+$", RegexOption.IGNORE_CASE).matches(imdbId.trim())) {
            runCatching { fetchJson("https://api.tvmaze.com/lookup/shows?imdb=${Uri.encode(imdbId.trim())}") }.getOrNull()
        } else null
        val resolvedShow = showObj ?: runCatching {
            val clean = title.replace(Regex("""\((?:19|20)\d{2}\)"""), "").trim()
            if (clean.isBlank()) null
            else fetchJson("https://api.tvmaze.com/singlesearch/shows?q=${Uri.encode(clean)}")
        }.getOrNull() ?: return emptyMap()
        val showId = resolvedShow.optLong("id", 0L)
        if (showId <= 0L) return emptyMap()
        val eps = runCatching { fetchJsonArray("https://api.tvmaze.com/shows/$showId/episodes") }.getOrNull()
            ?: return emptyMap()
        MomeFastCache.putRawText("tmdb_season", showKey, eps.toString())
        eps
    }

    val exactSeason = LinkedHashMap<Int, TmdbEpisodeMetadata>()
    val firstSeasonFallback = LinkedHashMap<Int, TmdbEpisodeMetadata>()
    for (i in 0 until episodesArray.length()) {
        val ep = episodesArray.optJSONObject(i) ?: continue
        val epSeason = ep.optInt("season", 1)
        val num = ep.optInt("number", 0)
        if (num <= 0) continue
        val img = ep.optJSONObject("image")?.let {
            it.optString("medium").takeIf { u -> u.startsWith("http") }
                ?: it.optString("original").takeIf { u -> u.startsWith("http") }
        }.orEmpty().replaceFirst("http://", "https://")
        val overview = ep.optString("summary").replace(Regex("<[^>]*>"), "").trim()
        val item = TmdbEpisodeMetadata(
            episodeNumber = num,
            name = ep.optString("name").takeUnless { it == "null" }.orEmpty(),
            overview = overview,
            stillUrl = img,
            runtimeMin = ep.optInt("runtime", 0).coerceAtLeast(0),
            voteAverage = ep.optJSONObject("rating")?.optDouble("average", 0.0)
                ?.takeIf { !it.isNaN() } ?: 0.0,
        )
        if (epSeason == seasonNumber) exactSeason[num] = item
        if (epSeason == 1) firstSeasonFallback[num] = item
    }
    return exactSeason.ifEmpty { if (seasonNumber == 1) firstSeasonFallback else emptyMap() }
}

private fun parseTmdbSeasonEpisodes(rawJson: String): Map<Int, TmdbEpisodeMetadata> = runCatching {
    val obj = org.json.JSONObject(rawJson)
    val episodes = obj.optJSONArray("episodes") ?: return emptyMap()
    val map = LinkedHashMap<Int, TmdbEpisodeMetadata>(episodes.length())
    for (i in 0 until episodes.length()) {
        val ep = episodes.optJSONObject(i) ?: continue
        val num = ep.optInt("episode_number", 0)
        if (num <= 0) continue
        val stillPath = ep.optString("still_path").takeUnless { it.isBlank() || it == "null" }.orEmpty()
        map[num] = TmdbEpisodeMetadata(
            episodeNumber = num,
            name = ep.optString("name").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
            overview = ep.optString("overview").takeUnless { it.isBlank() || it == "null" }.orEmpty(),
            stillUrl = if (stillPath.isNotEmpty()) MOVY_STILL_BASE + stillPath else "",
            runtimeMin = ep.optInt("runtime", 0).coerceAtLeast(0),
            voteAverage = ep.optDouble("vote_average", 0.0).takeIf { !it.isNaN() } ?: 0.0,
        )
    }
    map
}.getOrDefault(emptyMap())

@Composable
internal fun MovyEpisodesHeaderAndControls(
    seasons: List<CleanSeasonPlan>,
    activeSeasonIndex: Int,
    episodeCount: Int,
    searchQuery: String,
    reverseOrder: Boolean,
    isCardView: Boolean,
    onSelectSeason: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleReverse: () -> Unit,
    onToggleLayout: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val haptics = rememberMomeHaptics()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var seasonMenuOpen by remember { mutableStateOf(false) }

    val activeSeason = seasons.getOrNull(activeSeasonIndex)
    val seasonTitle = activeSeason?.label ?: "Episodes"
    val multiSeason = seasons.size > 1
    val showSearchField = searchOpen || searchQuery.isNotEmpty()
    val searchPillWidth by animateDpAsState(
        targetValue = if (showSearchField) 216.dp else 40.dp,
        animationSpec = MomeMotion.quickTween(240),
        label = "epSearchWidth",
    )

    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val pillBg = if (isMomeLightMode) Color.Black.copy(alpha = 0.07f) else Color(0xFF17181E)
    val pillBorder = if (isMomeLightMode) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.10f)
    val pillTint = MomeOnSurface

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!showSearchField) {
            Box(Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (multiSeason) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptics.play(MomeHapticCue.TICK)
                                    seasonMenuOpen = true
                                }
                            } else Modifier,
                        )
                        .padding(vertical = 2.dp, horizontal = 2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = seasonTitle,
                            color = MomeOnSurface,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                letterSpacing = (-0.4f).sp,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (multiSeason) {
                            Icon(
                                painter = painterResource(R.drawable.expand_more),
                                contentDescription = "Select season",
                                tint = MomeOnSurface.copy(alpha = 0.8f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    if (episodeCount > 0) {
                        Text(
                            text = "$episodeCount ${if (episodeCount == 1) "episode" else "episodes"}",
                            color = MomeMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
                if (multiSeason) {
                    MomeMenu(
                        expanded = seasonMenuOpen,
                        onDismissRequest = { seasonMenuOpen = false },
                    ) {
                        seasons.forEachIndexed { idx, sPlan ->
                            val selected = idx == activeSeasonIndex
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = sPlan.label,
                                        color = MomeOnSurface,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                },
                                onClick = {
                                    seasonMenuOpen = false
                                    haptics.play(MomeHapticCue.TICK)
                                    onSelectSeason(idx)
                                },
                            )
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Expandable inline episode filter pill
            Row(
                modifier = Modifier
                    .width(searchPillWidth)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(pillBg, CircleShape)
                    .border(0.75.dp, pillBorder, CircleShape)
                    .then(
                        if (!showSearchField) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    haptics.play(MomeHapticCue.TAP)
                                    searchOpen = true
                                },
                            )
                        } else Modifier,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (showSearchField) Arrangement.Start else Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.provider_search),
                    contentDescription = "Search episode",
                    tint = pillTint.copy(alpha = 0.88f),
                    modifier = Modifier
                        .padding(horizontal = if (showSearchField) 11.dp else 0.dp)
                        .size(17.dp),
                )
                if (showSearchField) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Search episode…",
                                color = MomeMuted,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MomeOnSurface),
                            cursorBrush = SolidColor(MomeOnSurface),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptics.play(MomeHapticCue.TAP)
                                onSearchChange("")
                                searchOpen = false
                                focusManager.clearFocus()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.provider_close),
                            contentDescription = "Clear search",
                            tint = MomeMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            // Ascending / descending episode order toggle
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.92f, lampStrength = 0.14f)
                    .clip(CircleShape)
                    .background(if (reverseOrder) MomeButtonChipFill else pillBg, CircleShape)
                    .border(0.75.dp, pillBorder, CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                    ) {
                        haptics.play(MomeHapticCue.TICK)
                        onToggleReverse()
                    },
                contentAlignment = Alignment.Center,
            ) {
                MovyControlGlyph(
                    kind = if (reverseOrder) MovyGlyph.SortDescending else MovyGlyph.SortAscending,
                    color = pillTint,
                    modifier = Modifier.size(17.dp),
                )
            }

            // List / Card layout segmented pill toggle with optical liquid refraction lens
            val layoutItems = remember { listOf(false to MovyGlyph.LayoutList, true to MovyGlyph.LayoutCard) }
            val activeLayoutItem = if (isCardView) layoutItems[1] else layoutItems[0]
            val activeFill = MomeButtonTint
            val activeGlyphTint = MomeButtonActiveText
            MomeLiquidLensTrack(
                items = layoutItems,
                selected = activeLayoutItem,
                onSelect = { (cardMode, _) ->
                    context.getSharedPreferences("style", 0).edit()
                        .putString("episodes_view", if (cardMode) "card" else "list")
                        .apply()
                    onToggleLayout(cardMode)
                },
                style = MomeLensSegmentStyle(
                    cornerDp = 20f,
                    trackBg = pillBg,
                    trackBorder = pillBorder,
                    pillFill = Brush.horizontalGradient(listOf(activeFill, activeFill)),
                    pillBorder = activeFill.copy(alpha = 0.48f),
                    insetDp = 3f,
                    bend = 0.14f,
                    ends = 0.18f,
                    shade = 0.10f,
                    body = 0.06f,
                ),
                modifier = Modifier.height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) { (_, glyph), active ->
                val segmentTint by animateColorAsState(
                    targetValue = if (active) activeGlyphTint else MomeMuted,
                    animationSpec = MomeMotion.quickTween(180),
                    label = "epLayoutTint",
                )
                Box(
                    modifier = Modifier.size(width = 36.dp, height = 34.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MovyControlGlyph(kind = glyph, color = segmentTint, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

private enum class MovyGlyph { SortAscending, SortDescending, LayoutList, LayoutCard }

@Composable
private fun MovyControlGlyph(
    kind: MovyGlyph,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        scale(u, pivot = Offset.Zero) {
            val stroke = Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = 2.25f, cap = StrokeCap.Round)
            when (kind) {
                MovyGlyph.SortAscending -> {
                    val arrow = Path().apply { moveTo(3f, 16f); lineTo(7f, 20f); lineTo(11f, 16f) }
                    drawPath(arrow, color, style = stroke)
                    ln(7f, 20f, 7f, 4f)
                    ln(11f, 4f, 15f, 4f)
                    ln(11f, 8f, 18f, 8f)
                    ln(11f, 12f, 21f, 12f)
                }
                MovyGlyph.SortDescending -> {
                    val arrow = Path().apply { moveTo(3f, 16f); lineTo(7f, 20f); lineTo(11f, 16f) }
                    drawPath(arrow, color, style = stroke)
                    ln(7f, 20f, 7f, 4f)
                    ln(11f, 4f, 21f, 4f)
                    ln(11f, 8f, 18f, 8f)
                    ln(11f, 12f, 15f, 12f)
                }
                MovyGlyph.LayoutList -> {
                    ln(8f, 6f, 21f, 6f)
                    ln(8f, 12f, 21f, 12f)
                    ln(8f, 18f, 21f, 18f)
                    ln(3f, 6f, 3.05f, 6f)
                    ln(3f, 12f, 3.05f, 12f)
                    ln(3f, 18f, 3.05f, 18f)
                }
                MovyGlyph.LayoutCard -> {
                    listOf(Offset(3f, 3f), Offset(14f, 3f), Offset(14f, 14f), Offset(3f, 14f)).forEach { pt ->
                        drawRoundRect(
                            color = color,
                            topLeft = pt,
                            size = Size(7f, 7f),
                            cornerRadius = CornerRadius(1.5f, 1.5f),
                            style = stroke,
                        )
                    }
                }
            }
        }
    }
}

private fun formatMovyRuntime(minutes: Int): String? {
    if (minutes <= 0) return null
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

private fun formatEpisodeClockStamp(saved: SavedPlaybackProgress?, runtimeMinutes: Int): String? {
    if (saved != null && saved.positionMs > 0L && saved.durationMs > 0L) {
        fun fmt(ms: Long): String {
            val sec = (ms / 1000L).coerceAtLeast(0L)
            val h = sec / 3600L
            val m = (sec % 3600L) / 60L
            val s = sec % 60L
            return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
        return "${fmt(saved.positionMs)} / ${fmt(saved.durationMs)}"
    }
    return formatMovyRuntime(runtimeMinutes)
}

private fun computeEpisodeProgressState(saved: SavedPlaybackProgress?): Pair<Float, Boolean> {
    if (saved == null) return 0f to false
    if (saved.completed) return 1f to true
    if (saved.durationMs <= 0L) return 0f to false
    val fraction = (saved.positionMs.toFloat() / saved.durationMs.toFloat()).coerceIn(0f, 1f)
    return fraction to (fraction >= 0.95f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MovyEpisodeListRow(
    target: StreamTarget,
    episodeNumber: Int,
    tmdbMeta: TmdbEpisodeMetadata?,
    fallbackArtwork: String,
    groupQuality: String,
    palette: SynopsisPalette?,
    savedProgress: SavedPlaybackProgress?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    fallbackRuntimeMin: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(14.dp)

    val displayTitle = remember(target.title, tmdbMeta, episodeNumber) {
        val cleaned = cleanEpisodeTitle(target.title, episodeNumber, episodeNumber - 1)
        val isGeneric = cleaned.equals("Episode $episodeNumber", ignoreCase = true)
        tmdbMeta?.name?.takeIf { isGeneric && it.isNotBlank() } ?: cleaned
    }
    val displayOverview = remember(target.description, tmdbMeta) {
        cleanMediaLabel(target.description, "").ifBlank { tmdbMeta?.overview.orEmpty() }
    }
    val imageCandidates = remember(target.image, tmdbMeta?.stillUrl, fallbackArtwork) {
        listOf(
            target.image.takeIf { it.isNotBlank() && it != fallbackArtwork }.orEmpty(),
            tmdbMeta?.stillUrl.orEmpty(),
            target.image,
            fallbackArtwork,
        )
            .map { it.trim().replaceFirst("http://", "https://") }
            .filter { it.startsWith("https://") }
            .distinct()
    }
    var candidateIdx by remember(imageCandidates) { mutableIntStateOf(0) }
    var imageExhausted by remember(imageCandidates) { mutableStateOf(false) }
    val activeStillUrl = if (imageExhausted) "" else imageCandidates.getOrNull(candidateIdx).orEmpty()

    val metaRaw = "$groupQuality ${target.title} ${target.directMedia?.label.orEmpty()}"
    val qualityBadge = extractQualityTier(metaRaw).takeIf { it.isNotBlank() }
    val sizeBadge = extractFileSizeTag(metaRaw)
    val (progressFrac, finished) = remember(savedProgress) { computeEpisodeProgressState(savedProgress) }
    val effectiveRuntimeMin = (tmdbMeta?.runtimeMin ?: 0).takeIf { it > 0 } ?: fallbackRuntimeMin
    val durationText = remember(savedProgress, effectiveRuntimeMin, target.durationLabel) {
        formatEpisodeClockStamp(savedProgress, effectiveRuntimeMin) ?: target.durationLabel.takeIf { it.isNotBlank() }
    }

    val rowBg by animateColorAsState(
        targetValue = when {
            isMomeLightMode && expanded -> Color(0xFFE7E9EF)
            isMomeLightMode -> Color.White
            expanded -> Color(0xFF1E2027).copy(alpha = 0.94f)
                .compositeOver(palette?.wash?.copy(alpha = 0.14f) ?: Color.Transparent)
            else -> Color(0xFF14151B).copy(alpha = 0.88f)
                .compositeOver(palette?.wash?.copy(alpha = 0.12f) ?: Color.Transparent)
        },
        animationSpec = tween(200),
        label = "movyEpBg",
    )
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "movyEpChev",
    )
    val request = remember(activeStillUrl, context) {
        activeStillUrl.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(420, 240)
                .crossfade(140)
                .build()
        }
    }

    val facts = remember(episodeNumber, tmdbMeta, durationText, qualityBadge, sizeBadge) {
        buildList {
            add("Episode $episodeNumber")
            if (!durationText.isNullOrBlank()) add(durationText)
            if ((tmdbMeta?.voteAverage ?: 0.0) > 0.0) {
                add("★ ${"%.1f".format(tmdbMeta!!.voteAverage)}")
            } else if (qualityBadge != null) {
                add(qualityBadge)
            }
            if (sizeBadge != null) add(sizeBadge)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(cardShape)
            .background(rowBg, cardShape)
            .chromeHairline(14f, color = Color.White.copy(alpha = if (isMomeLightMode) 0.06f else 0.08f))
            .animateContentSize(animationSpec = tween(220)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 88.dp)
                .height(IntrinsicSize.Min)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                ) {
                    haptics.play(MomeHapticCue.TICK)
                    onToggleExpand()
                },
        ) {
            // Left edge-faded still matching Movy's linear-gradient(90deg, #000 56%, transparent 98%) mask.
            Box(
                modifier = Modifier
                    .width(138.dp)
                    .fillMaxHeight()
                    .align(Alignment.CenterStart),
            ) {
                if (request != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = if (finished) 0.40f else 1f,
                        onError = {
                            if (candidateIdx + 1 < imageCandidates.size) candidateIdx++
                            else imageExhausted = true
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0.0f to Color.Black,
                                        0.56f to Color.Black,
                                        0.98f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        (palette?.accent ?: MomeButtonTint).copy(alpha = 0.24f),
                                        Color(0xFF14161D),
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "EP ${episodeNumber.toString().padStart(2, '0')}",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (!durationText.isNullOrBlank()) {
                    Text(
                        text = durationText,
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 8.dp, bottom = if (progressFrac > 0f && !finished) 8.dp else 7.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.70f))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                if (finished) {
                    Box(
                        modifier = Modifier
                            .padding(start = 10.dp, top = 10.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check_simple),
                            contentDescription = "Watched",
                            tint = Color(0xFF0E0F12),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                } else if (progressFrac > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(0.75f)
                            .height(3.dp)
                            .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progressFrac.coerceAtLeast(0.05f))
                                .background(palette?.accent ?: Color(0xFFE50914)),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(start = 130.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = displayTitle,
                        color = MomeOnSurface,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp,
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        facts.forEachIndexed { idx, fact ->
                            val isStar = fact.startsWith("★")
                            Text(
                                text = if (idx == 0) fact else "·  $fact",
                                color = when {
                                    isStar -> MomeOnSurface
                                    idx == 0 -> MomeOnSurface.copy(alpha = 0.85f)
                                    else -> MomeMuted
                                },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (idx == 0 || isStar) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.expand_more),
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = if (expanded) MomeOnSurface else MomeMuted,
                    modifier = Modifier
                        .size(17.dp)
                        .rotate(chevronRot),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (displayOverview.isNotBlank()) {
                    Text(
                        text = displayOverview,
                        color = MomeOnSurface.copy(alpha = 0.76f),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val portalLauncher = LocalSynopsisPlayLauncher.current
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.95f, lampStrength = 0.16f)
                            .clip(CircleShape)
                            .background(MomeButtonTint, CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                            ) {
                                haptics.play(MomeHapticCue.PLAY)
                                portalLauncher { onPlay() }
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        MomeCreativeGlyph(
                            kind = MomeGlyphKind.Play,
                            color = MomeButtonActiveText,
                            size = 14.dp,
                        )
                        Text(
                            text = "Play",
                            color = MomeButtonActiveText,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.95f, lampStrength = 0.14f)
                            .clip(CircleShape)
                            .background(MomeButtonChipFill, CircleShape)
                            .chromeHairline(-1f, color = MomeButtonChipBorder)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                            ) {
                                haptics.play(MomeHapticCue.TAP)
                                onDownload()
                            }
                            .padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MomeCreativeGlyph(
                            kind = MomeGlyphKind.Download,
                            color = MomeButtonTint,
                            size = 15.dp,
                        )
                        Text(
                            text = "Download",
                            color = MomeButtonTint,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MovyEpisodeCardItem(
    target: StreamTarget,
    episodeNumber: Int,
    tmdbMeta: TmdbEpisodeMetadata?,
    fallbackArtwork: String,
    palette: SynopsisPalette?,
    savedProgress: SavedPlaybackProgress?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    fallbackRuntimeMin: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val shape = RoundedCornerShape(14.dp)

    val displayTitle = remember(target.title, tmdbMeta, episodeNumber) {
        val cleaned = cleanEpisodeTitle(target.title, episodeNumber, episodeNumber - 1)
        val isGeneric = cleaned.equals("Episode $episodeNumber", ignoreCase = true)
        tmdbMeta?.name?.takeIf { isGeneric && it.isNotBlank() } ?: cleaned
    }
    val displayOverview = remember(target.description, tmdbMeta) {
        cleanMediaLabel(target.description, "").ifBlank { tmdbMeta?.overview.orEmpty() }
    }
    val imageCandidates = remember(target.image, tmdbMeta?.stillUrl, fallbackArtwork) {
        listOf(
            target.image.takeIf { it.isNotBlank() && it != fallbackArtwork }.orEmpty(),
            tmdbMeta?.stillUrl.orEmpty(),
            target.image,
            fallbackArtwork,
        )
            .map { it.trim().replaceFirst("http://", "https://") }
            .filter { it.startsWith("https://") }
            .distinct()
    }
    var candidateIdx by remember(imageCandidates) { mutableIntStateOf(0) }
    var imageExhausted by remember(imageCandidates) { mutableStateOf(false) }
    val activeStillUrl = if (imageExhausted) "" else imageCandidates.getOrNull(candidateIdx).orEmpty()

    val (progressFrac, finished) = remember(savedProgress) { computeEpisodeProgressState(savedProgress) }
    val effectiveRuntimeMin = (tmdbMeta?.runtimeMin ?: 0).takeIf { it > 0 } ?: fallbackRuntimeMin
    val dur = remember(savedProgress, effectiveRuntimeMin, target.durationLabel) {
        formatEpisodeClockStamp(savedProgress, effectiveRuntimeMin) ?: target.durationLabel.takeIf { it.isNotBlank() }
    }
    val rating = tmdbMeta?.voteAverage?.takeIf { it > 0.0 }?.let { "%.1f".format(it) }

    val request = remember(activeStillUrl, context) {
        activeStillUrl.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(640, 360)
                .crossfade(140)
                .build()
        }
    }

    val portalLauncher = LocalSynopsisPlayLauncher.current

    Box(
        modifier = modifier
            .width(304.dp)
            .aspectRatio(16f / 9f)
            .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.97f, lampStrength = 0.14f)
            .clip(shape)
            .background(Color(0xFF121318), shape)
            .chromeHairline(14f, color = Color.White.copy(alpha = 0.12f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                portalLauncher { onPlay() }
            },
    ) {
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = displayTitle,
                contentScale = ContentScale.Crop,
                alpha = if (finished) 0.45f else 0.88f,
                onError = {
                    if (candidateIdx + 1 < imageCandidates.size) candidateIdx++
                    else imageExhausted = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                (palette?.accent ?: MomeButtonTint).copy(alpha = 0.24f),
                                Color(0xFF11131A),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "EP ${episodeNumber.toString().padStart(2, '0')}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.28f to Color(0xFF0A0A0C).copy(alpha = 0.10f),
                        0.56f to Color(0xFF0A0A0C).copy(alpha = 0.46f),
                        0.80f to Color(0xFF0A0A0C).copy(alpha = 0.84f),
                        1.0f to Color(0xFF0A0A0C).copy(alpha = 0.96f),
                    ),
                ),
        )

        if (!dur.isNullOrBlank()) {
            Text(
                text = dur,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.66f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }

        if (finished) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = if (!dur.isNullOrBlank()) 72.dp else 10.dp, top = 10.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_check_simple),
                    contentDescription = "Watched",
                    tint = Color(0xFF0E0F12),
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                .border(0.75.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                ) {
                    haptics.play(MomeHapticCue.TAP)
                    onDownload()
                },
            contentAlignment = Alignment.Center,
        ) {
            MomeCreativeGlyph(
                kind = MomeGlyphKind.Download,
                color = Color.White,
                size = 16.dp,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Text(
                text = displayTitle,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = listOfNotNull("Episode $episodeNumber", dur).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (rating != null) {
                    Text(
                        text = "★ $rating",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
            if (displayOverview.isNotBlank()) {
                Text(
                    text = displayOverview,
                    color = Color.White.copy(alpha = 0.70f),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }

        if (progressFrac > 0f && !finished) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFrac.coerceAtLeast(0.05f))
                        .background(palette?.accent ?: Color(0xFFE50914)),
                )
            }
        }
    }
}

@Composable
internal fun MovyLoadMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMomeHaptics()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(38.dp)
                .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.95f, lampStrength = 0.14f)
                .clip(CircleShape)
                .background(MomeButtonChipFill, CircleShape)
                .chromeHairline(-1f, color = MomeButtonChipBorder)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                ) {
                    haptics.play(MomeHapticCue.TAP)
                    onClick()
                }
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.expand_more),
                contentDescription = null,
                tint = MomeButtonTint,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Load more",
                color = MomeButtonTint,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

@Composable
internal fun MovyEpisodeCardsCarousel(
    entries: List<Pair<Int, StreamTarget>>,
    tmdbEpisodes: Map<Int, TmdbEpisodeMetadata>,
    fallbackArtwork: String,
    palette: SynopsisPalette?,
    progressForLink: (String) -> SavedPlaybackProgress?,
    onPlay: (StreamTarget) -> Unit,
    onDownload: (StreamTarget) -> Unit,
    fallbackRuntimeMin: Int = 0,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .springEdge(horizontal = true)
            .padding(vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(
            items = entries,
            key = { pos, (epNum, target) -> "ep-card:$pos:$epNum:${target.link}" },
        ) { _, (epNum, target) ->
            MovyEpisodeCardItem(
                target = target,
                episodeNumber = epNum,
                tmdbMeta = tmdbEpisodes[epNum],
                fallbackArtwork = fallbackArtwork,
                palette = palette,
                savedProgress = progressForLink(target.link),
                onPlay = { onPlay(target) },
                onDownload = { onDownload(target) },
                fallbackRuntimeMin = fallbackRuntimeMin,
            )
        }
    }
}
