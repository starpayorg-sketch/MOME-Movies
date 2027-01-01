package dev.mome.nativeapp.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import android.util.LruCache
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.ProviderContentRef
import dev.mome.nativeapp.ProviderExtension
import dev.mome.nativeapp.R
import dev.mome.nativeapp.searchMovies
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private sealed interface SearchBatch {
    data class Provider(val titles: List<ProviderContentRef>) : SearchBatch
    data class Catalog(val titles: List<Movie>) : SearchBatch
}

private object SearchQueryCache {
    val lru = LruCache<String, List<SearchBatch>>(32)
}

@Composable
internal fun SearchMatches(
    query: String,
    manager: NativeProviderManager,
    providers: List<ProviderExtension>,
    includeCatalog: Boolean,
    onProviderSelect: (ProviderContentRef) -> Unit,
    modifier: Modifier = Modifier,
    onMovieSelect: (Movie) -> Unit = {},
    showTopResult: Boolean = false,
) {
    val term = query.trim()
    val context = androidx.compose.ui.platform.LocalContext.current
    val cacheKey = remember(term, providers, includeCatalog) {
        "$term:${providers.joinToString(",") { it.value }}:$includeCatalog"
    }
    var attempt by remember(term, providers, includeCatalog) { mutableIntStateOf(0) }
    val cachedBatches = remember(cacheKey, attempt) {
        if (attempt == 0 && term.isNotBlank()) SearchQueryCache.lru.get(cacheKey) else null
    }
    val batches = remember(term, providers, includeCatalog, attempt) {
        mutableStateListOf<SearchBatch>().apply {
            cachedBatches?.let { addAll(it) }
        }
    }
    val sourceCount = providers.size + if (includeCatalog) 2 else 0
    var pending by remember(term, providers, includeCatalog, attempt) {
        mutableIntStateOf(if (cachedBatches != null) 0 else sourceCount)
    }
    val unsuccessful = remember(term, providers, includeCatalog, attempt) { mutableStateListOf<Pair<String, Boolean>>() }
    val failures = unsuccessful.count { it.second }

    LaunchedEffect(term, manager, providers, includeCatalog, attempt) {
        if (term.isBlank() || cachedBatches != null) return@LaunchedEffect
        suspend fun searchSource(label: String, fetch: suspend () -> SearchBatch?) {
            try {
                val batch = fetch()
                currentCoroutineContext().ensureActive()
                if (batch != null) {
                    batches.add(batch)
                    SearchQueryCache.lru.put(cacheKey, batches.toList())
                    val urls = when (batch) {
                        is SearchBatch.Provider -> batch.titles.take(8).map { it.image }
                        is SearchBatch.Catalog -> batch.titles.take(8).map { it.poster }
                    }
                    MomeFastCache.prefetchImages(context, urls, maxCount = 8)
                } else {
                    unsuccessful.add(label to false)
                }
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                unsuccessful.add(label to true)
            } finally {
                pending--
            }
        }
        for (provider in providers) launch {
            searchSource(provider.displayName) {
                val rows = manager.getSearchPosts(provider, term)
                    .map { ProviderContentRef(provider, it) }.distinctBy { it.link }
                if (rows.isEmpty()) null else SearchBatch.Provider(rows)
            }
        }
        if (includeCatalog) for (type in listOf("movie", "series")) launch {
            searchSource(if (type == "series") "Cinemeta · Series" else "Cinemeta · Movies") {
                val rows = searchMovies(term, type)
                if (rows.isEmpty()) null else SearchBatch.Catalog(rows)
            }
        }
    }
    if (term.isBlank()) return
    val status = when {
        pending > 0 -> "Searching ${pending} ${if (pending == 1) "source" else "sources"}…"
        sourceCount == 0 -> "Install providers in Settings → Provider Manager to search their catalogs."
        failures > 0 -> "Could not search $failures ${if (failures == 1) "source" else "sources"}."
        batches.isEmpty() -> "No results found"
        else -> ""
    }
    val top = if (showTopResult) {
        val candidates = batches.flatMap { batch ->
            when (batch) {
                is SearchBatch.Provider -> batch.titles.map { item ->
                    TitleResult(item.title, item.image, providerName(item.provider)) { onProviderSelect(item) }
                }
                is SearchBatch.Catalog -> batch.titles.map { item ->
                    val detail = listOf(if (item.type == "series") "TV Show" else "Movie", item.year)
                        .filter(String::isNotBlank).joinToString(" · ")
                    TitleResult(item.title, item.poster, detail) { onMovieSelect(item) }
                }
            }
        }
        val normalized = term.filter(Char::isLetterOrDigit)
        candidates.firstOrNull {
            it.title.filter(Char::isLetterOrDigit).equals(normalized, ignoreCase = true)
        } ?: candidates.firstOrNull()
    } else null

    Column(modifier) {
        if (!showTopResult && status.isNotEmpty()) {
            Text(status, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.springEdge(startFadeDp = 8.dp, endFadeDp = 32.dp).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            if (top != null) item(key = "top-result") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    TitleResultHeader("Top Result")
                    TopTitleResult(top)
                }
            } else if (showTopResult && pending > 0) item(key = "top-result-loading") {
                MomeShimmer(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(90.dp), radius = 16.dp)
            }
            for (batch in batches) {
                val heading = when (batch) {
                    is SearchBatch.Provider -> providerName(batch.titles.first().provider)
                    is SearchBatch.Catalog -> if (batch.titles.first().type == "series") "Cinemeta · Series" else "Cinemeta · Movies"
                }
                item {
                    Text(heading, Modifier.padding(start = 18.dp, top = 16.dp, bottom = 8.dp),
                        color = MomeOnSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    LazyRow(Modifier.springEdge(horizontal = true), contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (batch) {
                            is SearchBatch.Provider -> items(batch.titles, key = { it.link }) { item ->
                                PosterCard(item.title, item.image) { onProviderSelect(item) }
                            }
                            is SearchBatch.Catalog -> items(batch.titles, key = { it.id }) { item ->
                                PosterCard(item.title, item.poster) { onMovieSelect(item) }
                            }
                        }
                    }
                }
            }
            if (showTopResult && status.isNotEmpty()) {
                item { Text(status, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), color = SearchSecondary, fontSize = 14.sp) }
            }
            val sourceMessages = if (showTopResult) unsuccessful.filter { it.second } else unsuccessful
            items(sourceMessages) { (source, failed) ->
                Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text(source, color = MomeOnSurface, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(if (failed) "Search unavailable" else "No matches", color = MomeMuted, fontSize = 14.sp)
                }
            }
            if (pending == 0 && failures > 0) item { TextButton(onClick = { attempt++ }) { Text("Retry search") } }
        }
    }
}

private fun providerName(provider: ProviderExtension) = provider.displayName.ifBlank { provider.value }

private data class TitleResult(val title: String, val artwork: String, val detail: String, val onOpen: () -> Unit)

@Composable
private fun TitleResultHeader(title: String) {
    Text(
        title,
        Modifier.padding(top = 16.dp, bottom = 10.dp),
        color = MomeOnSurface,
        style = MaterialTheme.typography.titleLarge,
    )
}

@Composable
private fun TopTitleResult(item: TitleResult) {
    val shape = MomeCardShape
    val fill = if (isMomeLightMode) Color.White.copy(alpha = 0.94f) else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.84f)
    Row(
        Modifier
            .fillMaxWidth()
            .press3DTouchLamp(maxTilt = 4.5f, pressedScale = 0.98f, lampStrength = 0.16f)
            .clip(shape)
            .background(fill)
            .frostGrainOverlay()
            .chromeHairline(cornerRadiusDp = 18f)
            .pressAction(tiltDeg = 0f, lampStrength = 0f, onClick = item.onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            item.artwork,
            null,
            Modifier
                .size(62.dp)
                .clip(MomeArtShape)
                .background(MomeRaised)
                .chromeHairline(cornerRadiusDp = 14f),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(
                item.title,
                color = MomeOnSurface,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(item.detail, color = MomeMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(painterResource(R.drawable.expand_more), null, Modifier.size(18.dp).rotate(-90f), tint = MomeMuted)
    }
}

@Composable
internal fun PosterCard(title: String, image: String, modifier: Modifier = Modifier.width(132.dp), open: () -> Unit) {
    val context = LocalContext.current
    var posterBounds by remember { mutableStateOf<Rect?>(null) }
    val request = remember(image, context) {
        ImageRequest.Builder(context)
            .data(image)
            .size(420, 630)
            .crossfade(140)
            .build()
    }
    Column(
        modifier
            .pressAction(
                tiltDeg = 6.5f,
                lampStrength = 0f,
                onClick = {
                    MomePosterLaunchRegistry.record(posterBounds, cornerRadiusDp = 14f, artwork = image)
                    open()
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) posterBounds = coords.boundsInRoot()
                }
                .press3DTouchLamp(maxTilt = 0f, pressedScale = 1f, hoverLiftScale = 1f, lampStrength = 0.16f)
                .clip(MomeArtShape)
                .background(MomeSurface)
                .chromeHairline(cornerRadiusDp = 14f),
        ) {
            AsyncImage(
                request,
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Text(
            title,
            Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp, bottom = 3.dp),
            color = MomeOnSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
