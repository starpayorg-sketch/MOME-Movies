package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.roundToInt

@Immutable
internal data class TopTenSpotlightItem(
    val id: String,
    val title: String,
    val posterUrl: String,
    val year: String = "",
    val onOpen: () -> Unit,
)

private val TopTenPosterShape = RoundedCornerShape(13.dp)

@Composable
internal fun TopTenSpotlightRow(
    items: List<TopTenSpotlightItem>,
    palette: SynopsisPalette? = null,
    title: String = "Top 10 on Sadify",
    subtitle: String = "The most watched titles right now",
    modifier: Modifier = Modifier,
) {
    val visibleItems = remember(items) { items.filter { it.posterUrl.isNotBlank() }.take(10) }
    if (visibleItems.isEmpty()) return

    Column(modifier = modifier.padding(top = 18.dp, bottom = 12.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = MomeOnSurface,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.65f).sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = MomeMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .springEdge(horizontal = true),
            contentPadding = PaddingValues(start = 18.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(
                items = visibleItems,
                key = { idx, item -> "top10:${idx + 1}:${item.id}" },
            ) { index, item ->
                TopTenSpotlightCard(
                    rank = index + 1,
                    item = item,
                    accentColor = palette?.accent ?: Color(0xFFE50914),
                )
            }
        }
    }
}

@Composable
private fun TopTenSpotlightCard(
    rank: Int,
    item: TopTenSpotlightItem,
    accentColor: Color,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = rememberMomeHaptics()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var posterBounds by remember { mutableStateOf<Rect?>(null) }

    val strokeColor by animateColorAsState(
        targetValue = when {
            pressed -> accentColor
            isMomeLightMode -> Color(0xFF111216).copy(alpha = 0.54f)
            else -> Color(0xFFF3EFE7).copy(alpha = 0.60f)
        },
        animationSpec = tween(durationMillis = 220),
        label = "top10Stroke",
    )
    val innerFillColor = if (isMomeLightMode) {
        Color.White.copy(alpha = 0.50f)
    } else {
        Color(0xFF0A0B0E).copy(alpha = 0.55f)
    }

    val overlapDp = if (rank >= 10) 21.dp else 11.dp
    val numeralSize = if (rank >= 10) 108.sp else 116.sp
    val numeralTracking = if (rank >= 10) (-8.5f).sp else (-4f).sp
    val strokePx = with(density) { 2.dp.toPx() }
    val overlapPx = with(density) { overlapDp.toPx() }.roundToInt()

    val baseRankStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = numeralSize,
        lineHeight = 90.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = numeralTracking,
        fontFeatureSettings = "tnum",
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

    val imageRequest = remember(item.posterUrl, context) {
        ImageRequest.Builder(context)
            .data(item.posterUrl)
            .size(360, 540)
            .crossfade(160)
            .build()
    }

    Row(
        modifier = Modifier
            .press3DTouchLamp(maxTilt = 4.5f, pressedScale = 0.96f, lampStrength = 0.14f)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = "#$rank ${item.title}",
                onClick = {
                    haptics.play(MomeHapticCue.TAP)
                    MomePosterLaunchRegistry.record(posterBounds, cornerRadiusDp = 13f, artwork = item.posterUrl)
                    item.onOpen()
                },
            )
            .padding(start = 2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        // Outlined numeral sits below the poster's left edge; negative layout overlap prevents wasted gap after "10".
        Box(
            modifier = Modifier
                .zIndex(0f)
                .offset(y = 6.dp)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val trimmedWidth = (placeable.width - overlapPx).coerceAtLeast(1)
                    layout(trimmedWidth, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                },
        ) {
            Text(
                text = rank.toString(),
                color = innerFillColor,
                style = baseRankStyle,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = rank.toString(),
                color = strokeColor,
                style = baseRankStyle.copy(
                    drawStyle = Stroke(
                        width = strokePx,
                        join = StrokeJoin.Round,
                        cap = StrokeCap.Round,
                    ),
                ),
                maxLines = 1,
                softWrap = false,
            )
        }

        Box(
            modifier = Modifier
                .zIndex(1f)
                .width(102.dp)
                .aspectRatio(2f / 3f)
                .onGloballyPositioned { coords ->
                    if (coords.isAttached) posterBounds = coords.boundsInRoot()
                }
                .shadow(
                    elevation = 14.dp,
                    shape = TopTenPosterShape,
                    ambientColor = Color.Black.copy(alpha = 0.72f),
                    spotColor = Color.Black.copy(alpha = 0.85f),
                )
                .clip(TopTenPosterShape)
                .background(if (isMomeLightMode) MomeRaised else Color(0xFF141419))
                .chromeHairline(
                    cornerRadiusDp = 13f,
                    color = if (isMomeLightMode) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.13f),
                ),
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = "#$rank ${item.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
