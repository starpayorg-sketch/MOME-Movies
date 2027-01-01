package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.R
import dev.mome.nativeapp.SavedPlaybackProgress

@Composable
internal fun MovyMovieWatchSection(
    title: String,
    moviePlan: CleanMoviePlan,
    backdropArtwork: String,
    fallbackArtwork: String,
    runtimeText: String,
    palette: SynopsisPalette?,
    progressForLink: (String) -> SavedPlaybackProgress?,
    onPlay: (StreamTarget) -> Unit,
    onDownloadRelease: (MovieReleaseOption, String?) -> Unit,
    onDownloadZip: (ZipPackOption) -> Unit,
    onSelectedReleaseChanged: ((StreamTarget) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cleanTitle = remember(title) { cleanMediaLabel(title, title.ifBlank { "Feature Film" }) }
    val releases = moviePlan.releases
    var activeTier by rememberSaveable(title) { mutableStateOf("All") }
    var selectedReleaseId by rememberSaveable(title) {
        mutableStateOf(releases.firstOrNull()?.id.orEmpty())
    }
    var expandedReleaseId by remember(title) { mutableStateOf<String?>(null) }

    LaunchedEffect(releases) {
        if (activeTier != "All" && releases.none { it.quality.equals(activeTier, ignoreCase = true) }) {
            activeTier = "All"
        }
        if (releases.isNotEmpty() && releases.none { it.id == selectedReleaseId }) {
            selectedReleaseId = releases.first().id
        }
    }

    val activeRelease = remember(releases, selectedReleaseId) {
        releases.firstOrNull { it.id == selectedReleaseId } ?: releases.firstOrNull()
    }

    LaunchedEffect(activeRelease?.target?.link) {
        activeRelease?.target?.let { onSelectedReleaseChanged?.invoke(it) }
    }

    val filteredReleases = remember(releases, activeTier) {
        if (activeTier == "All") releases
        else releases.filter { it.quality.equals(activeTier, ignoreCase = true) }
    }

    val resolvedProgress = remember(activeRelease, releases, progressForLink) {
        activeRelease?.let { progressForLink(it.target.link) }
            ?: releases.mapNotNull { progressForLink(it.target.link) }.maxByOrNull { it.updatedAt }
    }

    val tierCounts = remember(moviePlan.qualityTiers, releases) {
        moviePlan.qualityTiers.map { tier ->
            tier to releases.count { it.quality.equals(tier, ignoreCase = true) }
        }.filter { it.second > 0 }
    }

    val directCount = remember(releases) { releases.count { it.isDirect } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Section Header + Source Summary Badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Watch & Sources",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MomeOnSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (releases.isNotEmpty() || moviePlan.zipPacks.isNotEmpty()) {
                val summaryText = buildString {
                    if (directCount > 0) append("$directCount Direct")
                    else append("${releases.size} Source${if (releases.size == 1) "" else "s"}")
                    if (moviePlan.zipPacks.isNotEmpty()) {
                        append(" · ${moviePlan.zipPacks.size} Archive")
                    }
                }
                val pillFill = if (isMomeLightMode) Color(0xFFE7E9EF) else Color.White.copy(alpha = 0.08f)
                val pillBorder = if (isMomeLightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MomeMuted,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(pillFill, CircleShape)
                        .border(0.75.dp, pillBorder, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    maxLines = 1,
                )
            }
        }

        // Animated Hero Play / Resume Card
        if (activeRelease != null) {
            AnimatedContent(
                targetState = activeRelease,
                transitionSpec = {
                    (fadeIn(tween(220, easing = MomeMotion.FastOutCubic)) +
                        slideInVertically(tween(220, easing = MomeMotion.FastOutCubic)) { it / 8 })
                        .togetherWith(fadeOut(tween(150, easing = MomeMotion.FastOutCubic)))
                },
                label = "heroReleaseMorph",
            ) { release ->
                val portalLauncher = LocalSynopsisPlayLauncher.current
                MovyMovieHeroCard(
                    title = cleanTitle,
                    release = release,
                    backdropArtwork = backdropArtwork,
                    fallbackArtwork = fallbackArtwork,
                    runtimeText = runtimeText,
                    savedProgress = resolvedProgress,
                    palette = palette,
                    onPlay = { portalLauncher { onPlay(release.target) } },
                    onDownload = {
                        val filter = release.quality.takeIf { it.isNotBlank() && it != "HD" && it != "Auto" }
                        onDownloadRelease(release, filter)
                    },
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }

        // FMHY-Inspired Quality Filter Strip (All / 4K / 1080p / 720p ...)
        if (tierCounts.size > 1) {
            MovyQualityFilterRow(
                totalCount = releases.size,
                tierCounts = tierCounts,
                activeTier = activeTier,
                onSelectTier = { nextTier ->
                    activeTier = nextTier
                    expandedReleaseId = null
                    val matching = if (nextTier == "All") releases else releases.filter { it.quality == nextTier }
                    matching.firstOrNull()?.let { firstInTier ->
                        selectedReleaseId = firstInTier.id
                    }
                },
            )
        }

        // Expandable Direct Releases & Mirrors List
        if (filteredReleases.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (activeTier == "All") "Direct Downloads & Releases" else "$activeTier Releases",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MomeOnSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Text(
                    text = "${filteredReleases.size} ${if (filteredReleases.size == 1) "file" else "files"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MomeMuted,
                )
            }

            AnimatedContent(
                targetState = activeTier,
                transitionSpec = {
                    (fadeIn(tween(220, easing = MomeMotion.FastOutCubic)) +
                        slideInVertically(tween(220, easing = MomeMotion.FastOutCubic)) { it / 12 })
                        .togetherWith(fadeOut(tween(140)))
                },
                label = "releaseTierList",
            ) { tierKey ->
                val portalLauncher = LocalSynopsisPlayLauncher.current
                val tierItems = remember(releases, tierKey) {
                    if (tierKey == "All") releases
                    else releases.filter { it.quality.equals(tierKey, ignoreCase = true) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tierItems.forEach { release ->
                        val isSelected = release.id == activeRelease?.id
                        val isExpanded = expandedReleaseId == release.id
                        MovyMovieReleaseRow(
                            release = release,
                            selected = isSelected,
                            expanded = isExpanded,
                            palette = palette,
                            onSelectAndToggle = {
                                selectedReleaseId = release.id
                                expandedReleaseId = if (isExpanded) null else release.id
                            },
                            onPlay = {
                                selectedReleaseId = release.id
                                portalLauncher { onPlay(release.target) }
                            },
                            onDownload = {
                                selectedReleaseId = release.id
                                val filter = release.quality.takeIf { it.isNotBlank() && it != "HD" && it != "Auto" }
                                onDownloadRelease(release, filter)
                            },
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }

        // Complete Archive / Batch Packs (.zip)
        if (moviePlan.zipPacks.isNotEmpty()) {
            AnimatedVisibility(
                visible = true,
                enter = fadeIn(tween(260)) + expandVertically(tween(260, easing = MomeMotion.FastOutCubic)),
            ) {
                MochySeasonZipCard(
                    heading = "Archive / Batch Pack (.zip)",
                    zipPacks = moviePlan.zipPacks,
                    palette = palette,
                    onDownloadZip = onDownloadZip,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MovyMovieHeroCard(
    title: String,
    release: MovieReleaseOption,
    backdropArtwork: String,
    fallbackArtwork: String,
    runtimeText: String,
    savedProgress: SavedPlaybackProgress?,
    palette: SynopsisPalette?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(20.dp)
    val glassBg = if (isMomeLightMode) {
        Color.White
    } else {
        Color(0xFF14151B).copy(alpha = 0.88f)
            .compositeOver(palette?.wash?.copy(alpha = 0.18f) ?: Color.Transparent)
    }
    val borderColor = if (isMomeLightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.11f)

    val stillUrl = remember(backdropArtwork, fallbackArtwork) {
        backdropArtwork.ifBlank { fallbackArtwork }
    }
    val stillRequest = remember(stillUrl, context) {
        ImageRequest.Builder(context)
            .data(stillUrl)
            .size(480, 320)
            .crossfade(160)
            .build()
    }

    val (rawFrac, finished, remainingLabel) = remember(savedProgress) {
        computeMovieProgressMeta(savedProgress)
    }
    val animatedFrac by animateFloatAsState(
        targetValue = rawFrac,
        animationSpec = tween(420, easing = MomeMotion.FastOutCubic),
        label = "movieProgressFill",
    )

    val specLine = remember(release, runtimeText) {
        listOfNotNull(
            release.codec.takeIf { it.isNotBlank() },
            release.sourceFormat.takeIf { it.isNotBlank() },
            release.languages.takeIf { it.isNotBlank() },
            release.audioSpec.takeIf { it.isNotBlank() },
            release.sizeTag?.takeIf { it.isNotBlank() },
            runtimeText.takeIf { it.isNotBlank() },
        ).joinToString("  ·  ")
    }

    // Subtle idle pulse on the primary Play badge so Watch feels crisp and responsive
    val pulseTransition = rememberInfiniteTransition(label = "watchCtaPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "watchPulseScale",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .press3DTouchLamp(maxTilt = 4.0f, pressedScale = 0.985f, lampStrength = 0.14f)
            .clip(cardShape)
            .background(glassBg, cardShape)
            .frostGrainOverlay()
            .chromeHairline(20f, color = borderColor)
            .defaultMinSize(minHeight = 116.dp)
            .height(IntrinsicSize.Min)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                onPlay()
            },
    ) {
        // Left edge-faded landscape artwork strip matching Movy.sc linear-gradient(90deg, #000 56%, transparent 98%)
        Box(
            modifier = Modifier
                .width(134.dp)
                .fillMaxHeight()
                .align(Alignment.CenterStart),
        ) {
            if (stillUrl.isNotBlank()) {
                AsyncImage(
                    model = stillRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = if (finished) 0.44f else 0.92f,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.0f to Color.Black,
                                    0.54f to Color.Black,
                                    0.98f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            }
            val runtimeBadge = remember(savedProgress, runtimeText) {
                if (savedProgress != null && savedProgress.positionMs > 0L && savedProgress.durationMs > 0L) {
                    fun fmtClock(ms: Long): String {
                        val sec = (ms / 1000L).coerceAtLeast(0L)
                        val h = sec / 3600L
                        val m = (sec % 3600L) / 60L
                        val s = sec % 60L
                        return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
                    }
                    "${fmtClock(savedProgress.positionMs)} / ${fmtClock(savedProgress.durationMs)}"
                } else runtimeText
            }
            if (runtimeBadge.isNotBlank()) {
                Text(
                    text = runtimeBadge,
                    color = Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 8.dp, bottom = if (rawFrac > 0f && !finished) 9.dp else 8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.70f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (finished) {
                Box(
                    modifier = Modifier
                        .padding(start = 12.dp, top = 12.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(0.75.dp, Color.Black.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_simple),
                        contentDescription = "Watched",
                        tint = Color(0xFF0E0F12),
                        modifier = Modifier.size(14.dp),
                    )
                }
            } else if (rawFrac > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.78f)
                        .height(3.5.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedFrac.coerceAtLeast(0.05f))
                            .background(palette?.accent ?: Color(0xFFE50914)),
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 118.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val eyebrow = when {
                    finished -> "WATCHED"
                    rawFrac > 0f -> "RESUME · ${(rawFrac * 100f).toInt().coerceIn(1, 99)}%"
                    release.isRecommended -> "★ RECOMMENDED"
                    release.isDirect -> "DIRECT DDL"
                    else -> "BACKUP MIRROR"
                }
                val eyebrowColor = when {
                    finished -> Color(0xFF6BE09E)
                    rawFrac > 0f -> palette?.accent?.takeIf { !isMomeLightMode } ?: MomeButtonTint
                    release.isRecommended -> Color(0xFFF6C453)
                    else -> MomeMuted
                }
                Text(
                    text = eyebrow,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp,
                        fontSize = 10.sp,
                    ),
                    color = eyebrowColor,
                    maxLines = 1,
                )
                if (release.quality.isNotBlank()) {
                    Text(
                        text = release.quality,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                        color = MomeOnSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(MomeButtonChipFill)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (remainingLabel.isNotBlank()) {
                    Text(
                        text = remainingLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MomeMuted,
                        maxLines = 1,
                    )
                }
            }

            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                ),
                color = MomeOnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (specLine.isNotBlank()) {
                Text(
                    text = specLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = MomeMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(2.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                        .clip(CircleShape)
                        .background(MomeButtonTint, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    MomeCreativeGlyph(
                        kind = MomeGlyphKind.Play,
                        color = MomeButtonActiveText,
                        size = 13.dp,
                    )
                    Text(
                        text = when {
                            finished -> "Watch Again"
                            rawFrac > 0f -> "Resume"
                            else -> "Watch Now"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MomeButtonActiveText,
                        maxLines = 1,
                    )
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.90f, lampStrength = 0.16f)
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
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    MomeCreativeGlyph(
                        kind = MomeGlyphKind.Download,
                        color = MomeButtonTint,
                        size = 15.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MovyQualityFilterRow(
    totalCount: Int,
    tierCounts: List<Pair<String, Int>>,
    activeTier: String,
    onSelectTier: (String) -> Unit,
) {
    val light = isMomeLightMode
    val entries = remember(totalCount, tierCounts) {
        buildList {
            add("All" to "All ($totalCount)")
            tierCounts.forEach { (tier, count) ->
                add(tier to if (count > 1) "$tier · $count" else tier)
            }
        }
    }
    val selectedEntry = entries.firstOrNull { it.first == activeTier } ?: entries.first()
    val trackBg = if (light) Color.Black.copy(alpha = 0.05f) else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.72f)
    val trackBorder = if (light) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.10f)
    val pillFill = Brush.horizontalGradient(listOf(MomeButtonTint, MomeButtonTint))
    val pillBorder = MomeButtonTint.copy(alpha = 0.48f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        MomeLiquidLensTrack(
            items = entries,
            selected = selectedEntry,
            onSelect = { (key, _) -> onSelectTier(key) },
            style = MomeLensSegmentStyle(
                cornerDp = 20f,
                trackBg = trackBg,
                trackBorder = trackBorder,
                pillFill = pillFill,
                pillBorder = pillBorder,
                insetDp = 3f,
                bend = 0.16f,
                ends = 0.22f,
                shade = 0.12f,
                body = 0.07f,
            ),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) { (_, display), selected ->
            val textColor by animateColorAsState(
                targetValue = if (selected) MomeButtonActiveText else MomeOnSurface.copy(alpha = 0.85f),
                animationSpec = MomeMotion.quickTween(180),
                label = "tierFilterFg",
            )
            Box(
                modifier = Modifier
                    .height(33.dp)
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = display,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MovyMovieReleaseRow(
    release: MovieReleaseOption,
    selected: Boolean,
    expanded: Boolean,
    palette: SynopsisPalette?,
    onSelectAndToggle: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(16.dp)
    val rowBg by animateColorAsState(
        targetValue = when {
            isMomeLightMode && expanded -> Color(0xFFE7E9EF)
            isMomeLightMode -> Color.White
            expanded -> Color(0xFF1E2027).copy(alpha = 0.94f)
                .compositeOver(palette?.wash?.copy(alpha = 0.16f) ?: Color.Transparent)
            selected -> Color(0xFF181A22).copy(alpha = 0.90f)
                .compositeOver(palette?.wash?.copy(alpha = 0.14f) ?: Color.Transparent)
            else -> Color(0xFF14151B).copy(alpha = 0.84f)
                .compositeOver(palette?.wash?.copy(alpha = 0.10f) ?: Color.Transparent)
        },
        animationSpec = tween(200),
        label = "movieReleaseBg",
    )
    val outlineColor by animateColorAsState(
        targetValue = when {
            selected -> MomeButtonTint.copy(alpha = 0.40f)
            isMomeLightMode -> Color.Black.copy(alpha = 0.08f)
            else -> Color.White.copy(alpha = 0.08f)
        },
        animationSpec = tween(200),
        label = "movieReleaseBorder",
    )
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MomeMotion.Snappy,
        label = "movieReleaseChevron",
    )

    val fmhyTaxonomy = remember(release) {
        listOfNotNull(
            release.codec.takeIf { it.isNotBlank() },
            release.sourceFormat.takeIf { it.isNotBlank() },
            release.languages.takeIf { it.isNotBlank() },
            release.audioSpec.takeIf { it.isNotBlank() },
            release.sizeTag?.takeIf { it.isNotBlank() },
            if (release.isDirect) "Direct DDL" else "Web Backup",
        ).joinToString("  /  ")
    }

    val tierBg = when (release.quality) {
        "4K" -> Color(0xFFF6C453).copy(alpha = if (isMomeLightMode) 0.18f else 0.16f)
        "1080p" -> MomeButtonChipFill
        else -> if (isMomeLightMode) Color(0xFFEDEEF3) else Color.White.copy(alpha = 0.08f)
    }
    val tierFg = when (release.quality) {
        "4K" -> if (isMomeLightMode) Color(0xFF915D00) else Color(0xFFF8CF70)
        else -> MomeOnSurface
    }

    val headline = remember(release) {
        listOfNotNull(
            release.sourceFormat.takeIf { it.isNotBlank() },
            release.languages.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { release.title }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(rowBg, cardShape)
            .chromeHairline(16f, color = outlineColor)
            .animateContentSize(animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                ) {
                    haptics.play(MomeHapticCue.TICK)
                    onSelectAndToggle()
                }
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(52.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tierBg, RoundedCornerShape(10.dp))
                    .border(0.75.dp, outlineColor, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = release.quality.ifBlank { "HD" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                    color = tierFg,
                    maxLines = 1,
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                        ),
                        color = MomeOnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (release.isRecommended) {
                        Text(
                            text = "★ Best",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                            color = if (isMomeLightMode) Color(0xFF915D00) else Color(0xFFF6C453),
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFFF6C453).copy(alpha = 0.16f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    } else if (release.isDirect) {
                        Text(
                            text = "Direct",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                            color = MomeButtonTint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(MomeButtonChipFill)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = fmhyTaxonomy,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = MomeMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                painter = painterResource(R.drawable.expand_more),
                contentDescription = if (expanded) "Collapse details" else "Expand details",
                tint = MomeMuted,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRot),
            )

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.90f, lampStrength = 0.16f)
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
                    },
                contentAlignment = Alignment.Center,
            ) {
                MomeCreativeGlyph(
                    kind = MomeGlyphKind.Download,
                    color = MomeButtonTint,
                    size = 15.dp,
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220, easing = MomeMotion.FastOutCubic)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180, easing = MomeMotion.FastOutCubic)) + fadeOut(tween(120)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 13.dp, end = 13.dp, bottom = 13.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(
                    color = if (isMomeLightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.08f),
                )

                val specBadges = buildList {
                    if (release.quality.isNotBlank()) add("Quality" to release.quality)
                    if (release.codec.isNotBlank()) add("Codec" to release.codec)
                    if (release.sourceFormat.isNotBlank()) add("Format" to release.sourceFormat)
                    if (release.languages.isNotBlank()) add("Audio" to release.languages)
                    if (release.audioSpec.isNotBlank()) add("Channel" to release.audioSpec)
                    release.sizeTag?.takeIf { it.isNotBlank() }?.let { add("Size" to it) }
                    add("Access" to if (release.isDirect) "Direct DDL" else "Web Mirror")
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    specBadges.forEach { (k, v) ->
                        val chipFill = if (isMomeLightMode) Color.Black.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.07f)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(chipFill)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "$k:",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = MomeMuted,
                            )
                            Text(
                                text = v,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp),
                                color = MomeOnSurface,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.96f, lampStrength = 0.14f)
                            .clip(CircleShape)
                            .background(MomeButtonTint, CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                            ) {
                                haptics.play(MomeHapticCue.PLAY)
                                onPlay()
                            }
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    ) {
                        MomeCreativeGlyph(
                            kind = MomeGlyphKind.Play,
                            color = MomeButtonActiveText,
                            size = 13.dp,
                        )
                        Text(
                            text = "Watch This Source",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MomeButtonActiveText,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.96f, lampStrength = 0.14f)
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
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    ) {
                        MomeCreativeGlyph(
                            kind = MomeGlyphKind.Download,
                            color = MomeButtonTint,
                            size = 14.dp,
                        )
                        Text(
                            text = "Download File",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MomeButtonTint,
                        )
                    }
                }
            }
        }
    }
}

private fun computeMovieProgressMeta(progress: SavedPlaybackProgress?): Triple<Float, Boolean, String> {
    if (progress == null) return Triple(0f, false, "")
    val dur = progress.durationMs
    val pos = progress.positionMs.coerceAtLeast(0L)
    if (progress.completed || (dur > 0L && pos.toFloat() / dur.toFloat() >= 0.90f)) {
        return Triple(1f, true, "")
    }
    if (dur <= 0L || pos <= 0L) return Triple(0f, false, "")
    val frac = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    val leftMin = ((dur - pos).coerceAtLeast(0L) / 60_000L).toInt()
    val rem = when {
        leftMin >= 60 -> "${leftMin / 60}h ${leftMin % 60}m left"
        leftMin > 0 -> "${leftMin}m left"
        else -> "<1m left"
    }
    return Triple(frac, false, rem)
}
