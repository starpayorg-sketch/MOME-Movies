package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.R
import dev.mome.nativeapp.Source
import kotlinx.coroutines.launch
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Season, Quality & File Size Parsers (Zero Confusion Movie/Series Handling)
// ---------------------------------------------------------------------------

internal fun extractQualityTier(raw: String): String {
    val s = raw.lowercase()
    return when {
        Regex("""\b(2160p|4k|uhd)\b""").containsMatchIn(s) -> "4K"
        Regex("""\b(1080p|fhd|full\s*hd)\b""").containsMatchIn(s) -> "1080p"
        Regex("""\b(720p|hd\s*rip)\b""").containsMatchIn(s) || Regex("""\bhd\b""").containsMatchIn(s) -> "720p"
        Regex("""\b(480p|sd)\b""").containsMatchIn(s) -> "480p"
        Regex("""\b360p\b""").containsMatchIn(s) -> "360p"
        Regex("""\b(embed|play4u|7movies|cinezo|vidqueen|atlantic|vidy|iframe)\b""").containsMatchIn(s) -> "Embed"
        else -> "Direct"
    }
}

internal fun qualityTierOrder(tier: String): Int = when (tier) {
    "4K" -> 0
    "1080p" -> 1
    "720p" -> 2
    "480p" -> 3
    "360p" -> 4
    "Direct" -> 5
    "Embed" -> 6
    else -> 7
}

internal fun extractFileSizeTag(label: String): String? =
    Regex("""(?i)\b(\d+(?:\.\d+)?\s*(?:GB|MB|KB|GiB|MiB))\b""").find(label)?.value?.uppercase()

internal fun extractSeasonNumber(label: String): Int? =
    Regex("""(?i)(?:^|\b)(?:season|s)\s*0*(\d+)\b""").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull()

internal fun extractEpisodeBadge(title: String, fallbackIndex: Int): String {
    val se = Regex("""(?i)\bs0*(\d+)\s*e0*(\d+)\b""").find(title)
    if (se != null) return "E${se.groupValues[2].padStart(2, '0')}"
    val ep = Regex("""(?i)(?:episode|ep|e)\s*0*(\d+)\b""").find(title)
    if (ep != null) return "E${ep.groupValues[1].padStart(2, '0')}"
    return "E${(fallbackIndex + 1).toString().padStart(2, '0')}"
}

internal fun isSeriesMetadata(type: String, groups: List<Map<String, Any?>>): Boolean {
    if (type.equals("series", true) || type.equals("tv", true)) return true
    if (groups.any { !it["episodesLink"]?.toString().isNullOrBlank() || !it["episodeLink"]?.toString().isNullOrBlank() }) {
        return true
    }
    val seasonCount = groups.count { g -> extractSeasonNumber(g["title"]?.toString().orEmpty()) != null }
    return seasonCount >= 2
}

@Immutable
internal data class SeasonOption(
    val label: String,
    val seasonNum: Int?,
    val groupIndices: List<Int>,
)

internal fun buildSeasonOptions(groups: List<Map<String, Any?>>): List<SeasonOption> {
    if (groups.isEmpty()) return emptyList()
    val bySeason = linkedMapOf<Int, MutableList<Int>>()
    val unnumbered = ArrayList<Pair<String, Int>>()
    groups.forEachIndexed { idx, group ->
        val title = group["title"]?.toString()?.takeUnless { it == "null" }.orEmpty().ifBlank { "Season ${idx + 1}" }
        val num = extractSeasonNumber(title)
        if (num != null) {
            bySeason.getOrPut(num) { mutableListOf() }.add(idx)
        } else {
            unnumbered.add(title to idx)
        }
    }
    return buildList {
        bySeason.entries.sortedBy { it.key }.forEach { (num, indices) ->
            add(SeasonOption("Season $num", num, indices))
        }
        unnumbered.forEach { (title, idx) ->
            add(SeasonOption(title, null, listOf(idx)))
        }
    }
}

@Immutable
internal data class QualityDownloadItem(
    val quality: String,
    val label: String,
    val target: StreamTarget,
    val sizeTag: String?,
    val groupLabel: String,
    val isEmbedOnly: Boolean,
)

internal fun groupTargetsByQuality(
    groups: List<Map<String, Any?>>,
    activeGroupTargets: List<StreamTarget>,
    episodesByLink: Map<String, List<Map<String, Any?>>>,
    fallbackType: String,
): LinkedHashMap<String, List<QualityDownloadItem>> {
    val items = ArrayList<QualityDownloadItem>()
    val seenLinks = HashSet<String>()

    fun append(target: StreamTarget, groupTitle: String, groupQuality: String) {
        if (!seenLinks.add(target.link)) return
        val combinedLabel = "$groupTitle $groupQuality ${target.title} ${target.directMedia?.label.orEmpty()}"
        val tier = extractQualityTier(combinedLabel)
        val size = extractFileSizeTag(combinedLabel)
        val isEmbed = target.directMedia?.type.equals("embed", true) ||
            target.group.contains("Universal Backup", true)
        items.add(
            QualityDownloadItem(
                quality = tier,
                label = target.title.ifBlank { groupTitle },
                target = target,
                sizeTag = size,
                groupLabel = groupTitle,
                isEmbedOnly = isEmbed,
            ),
        )
    }

    activeGroupTargets.forEach { target ->
        append(target, target.group, "")
    }

    // Collect direct movie links from sibling quality groups as well
    groups.forEachIndexed { idx, group ->
        val seasonLink = group["episodesLink"]?.toString()?.takeUnless { it == "null" }
            ?: group["episodeLink"]?.toString()?.takeUnless { it == "null" }
            ?: ""
        if (seasonLink.isNotBlank() && seasonLink !in episodesByLink) return@forEachIndexed
        val gTitle = group["title"]?.toString()?.takeUnless { it == "null" }.orEmpty().ifBlank { "Source ${idx + 1}" }
        val gQuality = group["quality"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        val direct = ((group["directLinks"] as? List<*>) ?: (group["sources"] as? List<*>)).orEmpty()
            .mapNotNull { it as? Map<*, *> }
        direct.forEach { row ->
            val map = row.entries.associate { it.key.toString() to it.value }
            val link = map["link"]?.toString()?.takeUnless { it == "null" }.orEmpty()
            if (link.isNotBlank()) {
                val targetTitle = map["title"]?.toString()?.takeUnless { it == "null" }.orEmpty().ifBlank { gTitle }
                val rowQuality = map["quality"]?.toString()?.takeUnless { it == "null" }.orEmpty()
                val streamType = map["streamType"]?.toString()?.takeUnless { it == "null" }.orEmpty()
                val directSource = if (streamType.equals("embed", true)) {
                    Source(targetTitle, link, type = "embed")
                } else null
                append(
                    StreamTarget(
                        title = targetTitle,
                        link = link,
                        type = map["type"]?.toString()?.takeUnless { it == "null" }?.ifBlank { null } ?: fallbackType,
                        group = gTitle,
                        image = map["image"]?.toString()?.takeUnless { it == "null" }.orEmpty(),
                        description = map["description"]?.toString()?.takeUnless { it == "null" }.orEmpty(),
                        directMedia = directSource,
                    ),
                    gTitle,
                    rowQuality.ifBlank { gQuality },
                )
            }
        }
        val singleLink = group["link"]?.toString()?.takeUnless { it == "null" }.orEmpty()
        if (direct.isEmpty() && seasonLink.isBlank() && singleLink.isNotBlank()) {
            append(
                StreamTarget(gTitle, singleLink, fallbackType, gTitle),
                gTitle,
                gQuality,
            )
        }
    }

    val grouped = LinkedHashMap<String, MutableList<QualityDownloadItem>>()
    items.sortedBy { qualityTierOrder(it.quality) }
        .groupByTo(grouped) { it.quality }
    return LinkedHashMap<String, List<QualityDownloadItem>>(grouped.size).apply {
        putAll(grouped)
    }
}

// ---------------------------------------------------------------------------
// Interactive Left-Edge Swipe-to-Dismiss Container (Mochy Page Close Motion)
// ---------------------------------------------------------------------------

@Composable
internal fun MochySwipeDismissContainer(
    enabled: Boolean = true,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberMomeHaptics()
    val dragOffset = remember { Animatable(0f) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val progress = (dragOffset.value / widthPx).coerceIn(0f, 1f)
        val cornerDp = (progress * 28f).dp

        if (progress > 0.005f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.58f * (1f - progress))),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = (dragOffset.value / widthPx).coerceIn(0f, 1f)
                    translationX = dragOffset.value * 0.90f
                    val scale = 1f - p * 0.085f
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - p * 0.14f
                }
                .clip(RoundedCornerShape(cornerDp))
                .pointerInput(enabled, widthPx) {
                    if (!enabled) return@pointerInput
                    val edgePx = 52.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.position.x > edgePx) return@awaitEachGesture
                        val slop = viewConfiguration.touchSlop
                        var dragging = false
                        var dxSum = 0f
                        var dySum = 0f
                        var pointerId = down.id
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: event.changes.firstOrNull() ?: break
                            pointerId = change.id
                            if (!change.pressed) {
                                if (dragging) {
                                    val vx = velocityTracker.calculateVelocity().x
                                    if (dragOffset.value > widthPx * 0.25f || vx > 850f) {
                                        scope.launch {
                                            haptics.play(MomeHapticCue.TAP)
                                            dragOffset.animateTo(widthPx, tween(210, easing = MomeMotion.FastOutCubic))
                                            onDismiss()
                                        }
                                    } else {
                                        scope.launch {
                                            dragOffset.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
                                        }
                                    }
                                }
                                break
                            }
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange()
                            dxSum += delta.x
                            dySum += delta.y
                            if (!dragging) {
                                if (dxSum > slop && dxSum > abs(dySum) * 1.25f) {
                                    dragging = true
                                    change.consume()
                                } else if (abs(dySum) > slop && abs(dySum) > dxSum) {
                                    break
                                }
                            } else {
                                change.consume()
                                val next = (dragOffset.value + delta.x).coerceAtLeast(0f)
                                scope.launch { dragOffset.snapTo(next) }
                            }
                        }
                    }
                },
        ) {
            content()
        }
    }
}

// ---------------------------------------------------------------------------
// Mochy UI Building Blocks: Pill Strip, Episode Card, Quality Download Hub
// ---------------------------------------------------------------------------

@Composable
internal fun MochyPillChipRow(
    labels: List<String>,
    selectedIndex: Int,
    palette: SynopsisPalette?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labels.isEmpty()) return
    val haptics = rememberMomeHaptics()
    val accent = palette?.accent ?: Color.White
    val activeFill = accent
    val activeText = if (accent.luminance() > 0.55f) Color(0xFF121316) else Color.White

    LazyRow(
        modifier = modifier.fillMaxWidth().springEdge(horizontal = true),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(labels) { idx, label ->
            val selected = idx == selectedIndex
            val bg by animateColorAsState(
                targetValue = if (selected) activeFill else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.76f),
                animationSpec = MomeMotion.quickTween(220),
                label = "chipBg",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) activeText else Color.White.copy(alpha = 0.82f),
                animationSpec = MomeMotion.quickTween(220),
                label = "chipFg",
            )
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.16f)
                    .clip(CircleShape)
                    .background(bg)
                    .chromeHairline(
                        cornerRadiusDp = -1f,
                        color = if (selected) accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        haptics.play(MomeHapticCue.TICK)
                        onSelect(idx)
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MochyEpisodeCard(
    target: StreamTarget,
    episodeIndex: Int,
    fallbackArtwork: String,
    groupQuality: String,
    palette: SynopsisPalette?,
    isSeries: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberMomeHaptics()
    val cardShape = RoundedCornerShape(18.dp)
    val thumbShape = RoundedCornerShape(12.dp)
    val glassBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.76f)
        .compositeOver(palette?.wash?.copy(alpha = 0.18f) ?: Color.Transparent)
    val qualityBadge = extractQualityTier("$groupQuality ${target.title} ${target.directMedia?.label.orEmpty()}")
        .takeIf { it != "Direct" }
    val sizeBadge = extractFileSizeTag("$groupQuality ${target.title}")
    val artUrl = target.image.ifBlank { fallbackArtwork }
    val artRequest = remember(artUrl, context) {
        ImageRequest.Builder(context)
            .data(artUrl)
            .crossfade(220)
            .build()
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.98f, lampStrength = 0.14f)
            .clip(cardShape)
            .background(glassBg, cardShape)
            .frostGrainOverlay()
            .chromeHairline(18f, color = Color.White.copy(alpha = 0.08f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                haptics.play(MomeHapticCue.PLAY)
                onPlay()
            }
            .padding(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 64.dp)
                .clip(thumbShape)
                .background(Color.White.copy(alpha = 0.06f))
                .chromeHairline(12f, color = Color.White.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center,
        ) {
            if (artUrl.isNotBlank()) {
                AsyncImage(
                    model = artRequest,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f)),
            )
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.85f))
                    .chromeHairline(-1f, color = Color.White.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.flow_play),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = Color(0xFF15161A),
                )
            }
            if (target.durationLabel.isNotBlank()) {
                Text(
                    text = target.durationLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isSeries) {
                    Text(
                        text = extractEpisodeBadge(target.title, episodeIndex),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette?.accent ?: Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background((palette?.accent ?: Color.White).copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (qualityBadge != null) {
                    Text(
                        text = qualityBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (sizeBadge != null) {
                    Text(
                        text = sizeBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MomeMuted,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = target.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (target.description.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = target.description,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(38.dp)
                .press3DTouchLamp(maxTilt = 5f, pressedScale = 0.90f, lampStrength = 0.18f)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f), CircleShape)
                .border(0.75.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        haptics.play(MomeHapticCue.TAP)
                        onDownload()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = "Download ${target.title}",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun MochyDownloadQualitySection(
    groupedByQuality: Map<String, List<QualityDownloadItem>>,
    selectedQuality: String,
    onSelectQuality: (String) -> Unit,
    palette: SynopsisPalette?,
    onDownloadItem: (QualityDownloadItem, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (groupedByQuality.isEmpty()) return
    val haptics = rememberMomeHaptics()
    val keys = remember(groupedByQuality) { listOf("All") + groupedByQuality.keys.toList() }
    val activeKey = if (selectedQuality in keys) selectedQuality else "All"
    val visibleEntries = remember(groupedByQuality, activeKey) {
        if (activeKey == "All") groupedByQuality.entries.toList()
        else listOfNotNull(groupedByQuality[activeKey]?.let { java.util.AbstractMap.SimpleEntry(activeKey, it) })
    }
    val accent = palette?.accent ?: Color.White
    val glassBg = MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f)
        .compositeOver(palette?.wash?.copy(alpha = 0.18f) ?: Color.Transparent)

    Column(modifier = modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Downloads · By Quality",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MomeOnSurface,
                )
                Text(
                    "Pick a resolution tier to download directly",
                    style = MaterialTheme.typography.bodySmall,
                    color = MomeMuted,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .chromeHairline(-1f, color = accent.copy(alpha = 0.30f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    "${groupedByQuality.values.sumOf { it.size }} files",
                    color = accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        MochyPillChipRow(
            labels = keys,
            selectedIndex = keys.indexOf(activeKey).coerceAtLeast(0),
            palette = palette,
            onSelect = { onSelectQuality(keys[it]) },
        )
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleEntries.forEach { (tier, list) ->
                val shape = RoundedCornerShape(18.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(glassBg, shape)
                        .frostGrainOverlay()
                        .chromeHairline(18f, color = Color.White.copy(alpha = 0.08f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .border(0.75.dp, accent.copy(alpha = 0.36f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                tier,
                                color = accent,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            when (tier) {
                                "4K" -> "Ultra HD · 2160p"
                                "1080p" -> "Full HD · Best Balance"
                                "720p" -> "HD · Fast Download"
                                "480p" -> "Compact · Data Saver"
                                "Embed" -> "Web Stream Server (Playback)"
                                else -> "Direct Video Source"
                            },
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${list.size} ${if (list.size == 1) "link" else "links"}",
                            color = MomeMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    list.take(6).forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .press3DTouchLamp(maxTilt = 3.5f, pressedScale = 0.98f, lampStrength = 0.12f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .chromeHairline(12f, color = Color.White.copy(alpha = 0.06f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    haptics.play(MomeHapticCue.TAP)
                                    onDownloadItem(entry, tier)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.label,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = listOfNotNull(entry.groupLabel.takeIf { it != entry.label }, entry.sizeTag).joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        sub,
                                        color = MomeMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    painter = painterResource(if (entry.isEmbedOnly) R.drawable.flow_play else R.drawable.ic_download),
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    if (entry.isEmbedOnly) "Watch" else "Get",
                                    color = accent,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
