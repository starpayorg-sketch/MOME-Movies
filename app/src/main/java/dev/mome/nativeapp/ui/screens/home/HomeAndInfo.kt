package dev.mome.nativeapp.ui.screens
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import dev.mome.nativeapp.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.ProviderContentRef
@Composable internal fun HomeScreen(
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    continueWatching: (@Composable () -> Unit)? = null,
    dynamicHomeScreen: Boolean = true,
    onHeroArtwork: ((String) -> Unit)? = null,
    onScrollFraction: ((Float) -> Unit)? = null,
) {
    val heroSlides = remember(movies) {
        movies.take(8).map { movie ->
            MochyHeroSlide(
                id = movie.id,
                title = movie.title,
                subtitle = movie.year,
                imageUrl = movie.backdrop.ifBlank { movie.poster },
                badgeLabel = "Popular right now",
                thumbUrl = movie.poster.takeIf { it.isNotBlank() },
                imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) },
                genres = movie.genres,
                onOpen = { onSelect(movie) },
            )
        }
    }
    val gachaSlides = remember(movies) {
        movies.map { movie ->
            MochyHeroSlide(
                id = movie.id,
                title = movie.title,
                subtitle = movie.year,
                imageUrl = movie.backdrop.ifBlank { movie.poster },
                badgeLabel = "Random pick",
                thumbUrl = movie.poster.takeIf { it.isNotBlank() },
                imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) },
                genres = movie.genres,
                onOpen = { onSelect(movie) },
            )
        }
    }
    var activeHeroArt by remember { mutableStateOf("") }
    val heroImage = activeHeroArt.ifBlank { heroSlides.firstOrNull()?.imageUrl.orEmpty() }
    LaunchedEffect(heroImage) {
        if (heroImage.isNotBlank()) onHeroArtwork?.invoke(heroImage)
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val collapsePx = with(androidx.compose.ui.platform.LocalDensity.current) { mochyHeroHeight().toPx().coerceAtLeast(1f) * 0.88f }
    val heroScrollProgress = {
        if (listState.firstVisibleItemIndex > 0) 1f
        else (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
    }
    LaunchedEffect(listState, collapsePx) {
        snapshotFlow(heroScrollProgress).collect { onScrollFraction?.invoke(it) }
    }
    val defaultBg = MaterialTheme.colorScheme.background
    val palette = if (dynamicHomeScreen) {
        rememberSynopsisPalette(heroImage, defaultBg)
    } else {
        val defaultAccent = MomeOnSurface
        remember(defaultBg, defaultAccent) { SynopsisPalette(defaultBg, defaultAccent, 0.26f) }
    }
    val screenBackdropMod = if (dynamicHomeScreen) {
        Modifier.background(
            Brush.verticalGradient(
                0f to palette.wash,
                0.55f to palette.wash,
                1f to defaultBg,
            ),
        )
    } else {
        Modifier.background(defaultBg)
    }

    Box(Modifier.fillMaxSize().then(screenBackdropMod)) {
        if (dynamicHomeScreen) {
            MomeHomeTopGlow(
                leftColor = palette.cornerLeft,
                rightColor = palette.cornerRight,
                visibility = {
                    if (listState.firstVisibleItemIndex > 0) 0f
                    else (1f - (listState.firstVisibleItemScrollOffset / collapsePx) * 1.15f).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().height(260.dp),
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.springEdge(anchorTop = true).fillMaxSize(),
            contentPadding = PaddingValues(bottom = if (dynamicHomeScreen) 128.dp else 32.dp),
        ) {
            if (heroSlides.isNotEmpty()) item(key = "home-cover") {
                MochyHeroCarousel(
                    slides = heroSlides,
                    gachaPool = gachaSlides,
                    scrollProgress = heroScrollProgress,
                    palette = palette,
                    dynamicBg = dynamicHomeScreen,
                    onActiveArtwork = { art ->
                        if (art.isNotBlank()) activeHeroArt = art
                    },
                )
            }
            if (continueWatching != null) item(key = "continue-watching") { continueWatching() }
            item { MovieRow("Popular right now", movies, onSelect, onCollection, palette, dynamicHomeScreen) }
            item { MovieRow("Discover", movies.reversed(), onSelect, onCollection, palette, dynamicHomeScreen) }
        }
        if (dynamicHomeScreen) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            1f to defaultBg.copy(alpha = 0.92f),
                        ),
                    ),
            )
        }
    }
}

@Composable internal fun MovieRow(
    title: String,
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = false,
) {
    Column(Modifier.padding(top = 18.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MomeOnSurface)
            Text(
                "See all",
                Modifier
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(
                        if (dynamicBg && palette != null) palette.accent.copy(alpha = 0.12f) else MomeRaised.copy(alpha = 0.7f),
                    )
                    .chromeHairline(-1f)
                    .pressAction(tiltDeg = 4f, onClick = { onCollection(title) })
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                color = if (dynamicBg && palette != null) palette.accent else MomeMuted,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (movies.isEmpty()) Text("No matching titles", Modifier.padding(20.dp), color = MomeMuted)
        LazyRow(
            Modifier.springEdge(horizontal = true),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(movies, key = { it.id }) { movie ->
                PosterCard(movie.title, movie.poster) { onSelect(movie) }
            }
        }
    }
}

@Composable internal fun MovieDetails(movie:Movie,onBack:()->Unit,isSaved:Boolean,onSave:()->Unit,manager:NativeProviderManager,onProviderSelect:(ProviderContentRef)->Unit,onStoryVisibilityChanged:(Boolean)->Unit = {}) {
    var titleLogo by remember(movie.type, movie.id) { mutableStateOf<String?>(null) }
    var storyOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    var searchOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    val storyIdentity = remember(movie.type, movie.id) {
        TmdbStoryIdentity(
            tmdbId = movie.id.takeIf { it.all(Char::isDigit) }.orEmpty(),
            imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) }.orEmpty(),
            type = movie.type,
        )
    }
    LaunchedEffect(storyOpen) { onStoryVisibilityChanged(storyOpen) }
    DisposableEffect(Unit) { onDispose { onStoryVisibilityChanged(false) } }

    val details = remember(movie) {
        listOf(movie.year, movie.type.replaceFirstChar { it.uppercase() }) + movie.genres.take(3) +
            listOfNotNull(movie.rating.takeIf { it.isNotBlank() && it != "0.0" }?.let { "$it Rating" })
    }

    SynopsisPage(
        artwork = movie.backdrop.ifBlank { movie.poster },
        title = movie.title,
        onBack = onBack,
        fallbackArtwork = movie.poster,
        logo = titleLogo,
        imdbId = movie.id,
        details = details,
        onPlay = { searchOpen = true },
        playLabel = "Watch ${movie.title}",
        secondaryAction = SynopsisAction(R.drawable.ic_explore, "Explore") { storyOpen = true },
        saved = isSaved,
        onSave = onSave,
        onExplore = { storyOpen = true },
    ) { palette ->
        item(key = "synopsis-about") {
            SynopsisExtendedDetails(
                title = movie.title,
                imdbId = movie.id,
                type = movie.type,
                year = movie.year,
                overview = movie.overview,
                palette = palette,
                onLogo = { titleLogo = it },
            )
        }
        item(key = "synopsis-providers") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    "Find this title in your providers",
                    Modifier.padding(bottom = 12.dp),
                    color = MomeOnSurface,
                    style = MaterialTheme.typography.titleLarge,
                )
                StreamPicker(movie, manager, onProviderSelect, palette)
            }
        }
    }

    if (searchOpen) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { searchOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 18.dp)) {
                PageHeader("${movie.title} · Providers", back = { searchOpen = false })
                ProviderSearchResults(
                    query = movie.title,
                    manager = manager,
                    onSelect = { item ->
                        searchOpen = false
                        onProviderSelect(item)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (storyOpen) TmdbStoryDialog(
        storyIdentity, movie.title, movie.overview, movie.backdrop.ifBlank { movie.poster },
    ) { storyOpen = false }
}
