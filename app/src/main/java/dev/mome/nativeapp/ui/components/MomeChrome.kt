package dev.mome.nativeapp.ui.screens

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.mome.nativeapp.ProviderExtension
import dev.mome.nativeapp.R

@Composable
internal fun SadifyAppBadge(
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color(0xFF1A1A1A))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(cornerRadius)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_mark),
            contentDescription = "Sadify",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
internal fun SadifyBrandLogo(
    height: Dp,
    modifier: Modifier = Modifier,
    color: Color = MomeOnSurface,
) {
    val iconSize = (height.value * 0.92f).dp
    val corner = (height.value * 0.28f).dp
    val fontSize = (height.value * 0.70f).sp
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SadifyAppBadge(size = iconSize, cornerRadius = corner)
        Text(
            text = "Sadify",
            color = color,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.6).sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun MomeNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    dynamicHomeScreen: Boolean = true,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onSelect: (String) -> Unit,
) {
    if (dynamicHomeScreen) {
        FloatingPillNavigationBar(
            selected = selected,
            labels = labels,
            hideDownloads = hideDownloads,
            backdrop = backdrop,
            origin = origin,
            palette = palette,
            onSelect = onSelect,
        )
    } else {
        ClassicNavigationBar(
            selected = selected,
            labels = labels,
            hideDownloads = hideDownloads,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun FloatingPillNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onSelect: (String) -> Unit,
) {
    val haptics = rememberMomeHaptics()
    val lightMode = isMomeLightMode
    val wash = palette?.wash ?: if (lightMode) Color(0xFFFFFFFF) else MomeChromeTokens.DarkChromeTint
    val accent = MomeButtonTint
    val navTint = MomeOnSurface
    val destinations = remember(hideDownloads) {
        listOf("Home", "Downloads", "Watchlist", "Settings").filterNot { hideDownloads && it == "Downloads" }
    }
    val activeIdx = destinations.indexOf(selected).coerceAtLeast(0)
    val animatedIdx by androidx.compose.animation.core.animateFloatAsState(
        targetValue = activeIdx.toFloat(),
        animationSpec = MomeMotion.Morph,
        label = "navPillSlide",
    )
    var heldIdx by remember { mutableStateOf<Int?>(null) }
    val lensAmount by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (heldIdx != null) 1f else 0f,
        animationSpec = MomeMotion.Snappy,
        label = "navLens",
    )

    val pillBg = remember(wash, backdrop, lightMode) {
        if (lightMode) {
            Color.White.copy(alpha = if (backdrop != null) 0.80f else 0.94f)
        } else {
            MomeChromeTokens.DarkChromeTint.copy(alpha = if (backdrop != null) 0.62f else MomeChromeTokens.FrostTintAlpha)
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 410.dp)
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.25f),
                    spotColor = Color.Black.copy(alpha = 0.65f),
                )
                .clip(CircleShape)
                .chromeHairline(
                    cornerRadiusDp = -1f,
                    color = if (lightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.07f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (backdrop != null) {
                BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = true)
            }

            Box(
                Modifier
                    .matchParentSize()
                    .background(pillBg)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                accent.copy(alpha = if (lightMode) 0.06f else 0.10f),
                                Color.Transparent,
                                Color.Black.copy(alpha = if (lightMode) 0.03f else 0.24f),
                            ),
                        ),
                    )
                    .frostGrainOverlay(),
            )

            // Sliding optical capsule behind the active tab + liquid lens refraction when held
            val padPx = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.toPx() }
            val slotW = ((constraints.maxWidth - padPx * 2f) / destinations.size.coerceAtLeast(1)).coerceAtLeast(1f)
            val focusIdx = heldIdx?.toFloat() ?: animatedIdx
            Box(
                Modifier
                    .matchParentSize()
                    .momeHeldLens {
                        if (lensAmount < 0.02f) null
                        else {
                            val left = padPx + focusIdx * slotW + 2f
                            val top = 6.dp.toPx()
                            MomeLens(
                                box = androidx.compose.ui.geometry.Rect(left, top, left + slotW - 4f, size.height - top),
                                amount = lensAmount,
                                bend = 0.14f,
                                ends = 0.18f,
                                shade = 0.10f,
                                body = 0.06f,
                            )
                        }
                    }
                    .drawBehind {
                        val indicatorLeft = padPx + animatedIdx * slotW + 3f
                        val indicatorTop = 6.dp.toPx()
                        val indicatorH = (size.height - indicatorTop * 2f).coerceAtLeast(1f)
                        val indicatorW = (slotW - 6f).coerceAtLeast(1f)
                        val r = androidx.compose.ui.geometry.CornerRadius(24.dp.toPx(), 24.dp.toPx())
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    accent.copy(alpha = if (lightMode) 0.14f else 0.20f),
                                    wash.copy(alpha = 0.12f),
                                    accent.copy(alpha = if (lightMode) 0.14f else 0.20f),
                                ),
                            ),
                            topLeft = Offset(indicatorLeft, indicatorTop),
                            size = androidx.compose.ui.geometry.Size(indicatorW, indicatorH),
                            cornerRadius = r,
                        )
                        drawRoundRect(
                            color = if (lightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f),
                            topLeft = Offset(indicatorLeft + 1f, indicatorTop + 1f),
                            size = androidx.compose.ui.geometry.Size((indicatorW - 2f).coerceAtLeast(1f), (indicatorH - 2f).coerceAtLeast(1f)),
                            cornerRadius = r,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = MomeChromeTokens.ChromeOutlineWidthPx),
                        )
                    },
            )

            Row(
                Modifier
                    .fillMaxSize()
                    .selectableGroup()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEachIndexed { idx, destination ->
                    val active = selected == destination
                    val interactionSource = remember(destination) { MutableInteractionSource() }
                    LaunchedEffect(interactionSource, idx) {
                        interactionSource.interactions.collect { interaction ->
                            when (interaction) {
                                is PressInteraction.Press -> heldIdx = idx
                                is PressInteraction.Release,
                                is PressInteraction.Cancel -> if (heldIdx == idx) heldIdx = null
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .padding(horizontal = 3.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.18f)
                            .selectable(
                                selected = active,
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    haptics.play(MomeHapticCue.TICK)
                                    onSelect(destination)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            when (destination) {
                                "Home" -> Icon(
                                    painter = painterResource(R.drawable.ic_home),
                                    contentDescription = "Home",
                                    modifier = Modifier.size(22.dp),
                                    tint = if (active) navTint else navTint.copy(alpha = 0.56f),
                                )
                                "Downloads" -> Icon(
                                    painter = painterResource(R.drawable.ic_download),
                                    contentDescription = "Downloads",
                                    modifier = Modifier.size(22.dp),
                                    tint = if (active) navTint else navTint.copy(alpha = 0.56f),
                                )
                                "Watchlist" -> Icon(
                                    painter = painterResource(if (active) R.drawable.watch_bookmark_filled else R.drawable.watch_bookmark),
                                    contentDescription = "Watchlist",
                                    modifier = Modifier.size(22.dp),
                                    tint = if (active) navTint else navTint.copy(alpha = 0.56f),
                                )
                                else -> Icon(
                                    painter = painterResource(R.drawable.ic_settings_nav),
                                    contentDescription = "Settings",
                                    modifier = Modifier.size(22.dp),
                                    tint = if (active) navTint else navTint.copy(alpha = 0.56f),
                                )
                            }
                            if (labels) {
                                Text(
                                    text = destination,
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = if (active) navTint else navTint.copy(alpha = 0.58f),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassicNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    onSelect: (String) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, contentColor = MomeOnSurface) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().navigationBarsPadding().height(if (labels) 66.dp else 54.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("Home", "Downloads", "Watchlist", "Settings").filterNot { hideDownloads && it == "Downloads" }.forEach { destination ->
                val active = selected == destination
                val glyph = when (destination) {
                    "Home" -> "home"
                    "Downloads" -> "download"
                    "Watchlist" -> "bookmark"
                    else -> "settings"
                }
                val interactionSource = remember(destination) { MutableInteractionSource() }
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics { if (!labels) contentDescription = destination }
                        .pressFeedback(interactionSource)
                        .selectable(selected = active, interactionSource = interactionSource, indication = null,
                            role = Role.Tab) { onSelect(destination) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(52.dp, 30.dp).background(if (active) MomeRaised else Color.Transparent,
                        CircleShape), contentAlignment = Alignment.Center) {
                        MomeIcon(glyph, size = 22.dp, color = if (active) MomeOnSurface else MomeMuted)
                    }
                    if (labels) {
                        Text(
                            destination,
                            Modifier.padding(top = 3.dp),
                            color = if (active) MomeOnSurface else MomeMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderDrawerPanel(
    visible: Boolean,
    providers: List<ProviderExtension>,
    selectedProvider: String,
    dynamicHomeScreen: Boolean = true,
    amoled: Boolean = false,
    lightMode: Boolean = isMomeLightMode,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onClose: () -> Unit,
    onSelectProvider: (ProviderExtension) -> Unit,
    onToggleTheme: () -> Unit = {},
    onOpenCast: () -> Unit = {},
    onSelectDownloads: () -> Unit,
    onSelectSettings: () -> Unit,
    onManageProviders: () -> Unit,
) {
    val wash = palette?.wash ?: if (lightMode) Color(0xFFFFFFFF) else Color(0xFF141416)
    val accent = MomeButtonTint
    val sheetShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    val sheetBg = when {
        dynamicHomeScreen -> wash.copy(alpha = if (backdrop != null) (if (lightMode) 0.84f else 0.56f) else (if (lightMode) 0.96f else 0.88f))
        lightMode -> Color(0xFFFFFFFF)
        amoled -> Color.Black
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(durationMillis = 280, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(durationMillis = 230, easing = FastOutSlowInEasing)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        ) {
            Box(
                modifier = Modifier
                    .animateEnterExit(
                        enter = slideInHorizontally(
                            animationSpec = tween(durationMillis = 340, easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)),
                            initialOffsetX = { -it },
                        ),
                        exit = slideOutHorizontally(
                            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                            targetOffsetX = { -it },
                        ),
                    )
                    .width(310.dp)
                    .fillMaxHeight()
                    .shadow(
                        elevation = 24.dp,
                        shape = sheetShape,
                        ambientColor = if (dynamicHomeScreen) wash.copy(alpha = 0.70f) else Color.Black.copy(alpha = 0.85f),
                        spotColor = Color.Black.copy(alpha = 0.90f),
                    )
                    .clip(sheetShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                if (dynamicHomeScreen && backdrop != null) {
                    BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = false)
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(sheetBg)
                        .then(
                            if (dynamicHomeScreen) {
                                Modifier.background(
                                    Brush.verticalGradient(
                                        listOf(
                                            accent.copy(alpha = if (lightMode) 0.08f else 0.16f),
                                            wash.copy(alpha = 0.08f),
                                            if (lightMode) Color.Black.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.34f),
                                        )
                                    )
                                )
                            } else Modifier
                        )
                        .border(
                            width = 0.6.dp,
                            brush = if (dynamicHomeScreen) {
                                Brush.verticalGradient(
                                    listOf(
                                        accent.copy(alpha = 0.42f),
                                        wash.copy(alpha = 0.18f),
                                        accent.copy(alpha = 0.28f),
                                    )
                                )
                            } else {
                                SolidColor(if (amoled) Color.White.copy(alpha = 0.12f) else MomeEdge)
                            },
                            shape = sheetShape,
                        )
                )

                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Column(Modifier.padding(start = 22.dp, end = 16.dp, top = 20.dp, bottom = 14.dp)) {
                        SadifyBrandLogo(
                            height = 32.dp,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Choose source",
                                modifier = Modifier.weight(1f),
                                color = MomeOnSurface,
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MomeRaised)
                                    .border(0.5.dp, MomeEdge, CircleShape)
                                    .pressAction(onClick = onToggleTheme),
                                contentAlignment = Alignment.Center,
                            ) {
                                MomeIcon(
                                    name = if (lightMode) "moon" else "sun",
                                    size = 19.dp,
                                    color = MomeOnSurface,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MomeEdge)
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.springEdge().weight(1f).padding(horizontal = 8.dp),
                    ) {
                        items(providers.size, key = { providers[it].value }) { index ->
                            val provider = providers[index]
                            val chosen = provider.value == selectedProvider
                            val chosenModifier = if (chosen) {
                                if (dynamicHomeScreen) {
                                    Modifier
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    accent.copy(alpha = 0.22f),
                                                    wash.copy(alpha = 0.15f),
                                                    accent.copy(alpha = 0.22f),
                                                )
                                            )
                                        )
                                        .border(0.5.dp, accent.copy(alpha = 0.35f), MomeCardShape)
                                } else {
                                    Modifier.background(MomeOnSurface.copy(alpha = if (amoled) .10f else .08f))
                                }
                            } else Modifier

                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                    .clip(MomeCardShape)
                                    .then(chosenModifier)
                                    .pressAction { onSelectProvider(provider) }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (provider.value.equals("mome", true) || provider.value.equals("airflix", true) || provider.value.equals("sadify", true)) {
                                    SadifyAppBadge(size = 25.dp, cornerRadius = 6.dp)
                                } else if (provider.icon.isNotBlank()) {
                                    AsyncImage(provider.icon, provider.displayName, Modifier.size(25.dp).clip(RoundedCornerShape(6.dp)))
                                } else {
                                    MomeIcon("play", Modifier.size(24.dp), size = 21.dp, color = if (chosen) MomeOnSurface else MomeMuted)
                                }
                                Text(
                                    provider.displayName,
                                    Modifier.weight(1f).padding(start = 12.dp),
                                    color = if (chosen) MomeOnSurface else MomeOnSurface.copy(alpha = 0.82f),
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (chosen) MomeIcon("check", size = 18.dp, color = MomeOnSurface)
                            }
                        }
                        if (providers.isEmpty()) {
                            item {
                                Text(
                                    "No providers installed",
                                    Modifier.padding(20.dp),
                                    color = MomeMuted,
                                )
                            }
                        }
                        item(key = "add-new-source") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clip(MomeCardShape)
                                    .border(0.6.dp, MomeEdge, MomeCardShape)
                                    .pressAction(onClick = onManageProviders)
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(25.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MomeRaised),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.provider_add),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MomeOnSurface,
                                    )
                                }
                                Text(
                                    "+ Add new source",
                                    Modifier.weight(1f).padding(start = 12.dp),
                                    color = MomeOnSurface,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MomeEdge)
                    DrawerAction(
                        title = if (lightMode) "Switch to Dark Mode" else "Switch to Light Mode",
                        icon = if (lightMode) "moon" else "sun",
                        onClick = onToggleTheme,
                    )
                    DrawerAction("Cast to Device", "cast", onOpenCast)
                    DrawerAction("Downloads", "download", onSelectDownloads)
                    DrawerAction("Provider Manager", "play", onManageProviders)
                    DrawerAction("Settings", "settings", onSelectSettings)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun DrawerAction(title: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressAction(tiltDeg = 4.5f, onClick = onClick)
            .clip(MomeCardShape)
            .padding(horizontal = 21.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MomeIcon(icon, size = 22.dp, color = MomeMuted)
        Text(title, Modifier.padding(start = 17.dp), color = MomeOnSurface, fontSize = 16.sp)
    }
}

@Composable
internal fun HomeGlassAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    active: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val haptics = rememberMomeHaptics()
    val tintColor = if (active) Color(0xFF0A84FF).copy(alpha = 0.45f) else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.76f)
    Box(
        modifier = modifier
            .size(size)
            .press3DTouchLamp(maxTilt = 6f, pressedScale = 0.93f, lampStrength = 0.24f)
            .clip(CircleShape)
            .background(tintColor, CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.12f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.18f),
                    ),
                ),
                CircleShape,
            )
            .frostGrainOverlay()
            .chromeHairline(
                cornerRadiusDp = -1f,
                color = if (active) Color(0xFF70B8FF).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f),
            )
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.play(MomeHapticCue.TAP)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(iconSize),
            tint = if (active) Color(0xFF9AD0FF) else Color.White,
        )
    }
}

@Composable
internal fun HomeActions(
    openMenu: () -> Unit,
    openSearch: () -> Unit,
    openCast: (() -> Unit)? = null,
    isCasting: Boolean = false,
    scrollFraction: () -> Float = { 0f },
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
) {
    val barWash = palette?.wash ?: MomeChromeTokens.DarkChromeTint
    val showBackdropBlur by remember { derivedStateOf { scrollFraction() > 0.01f } }
    Box(Modifier.fillMaxWidth()) {
        // Scroll-coupled BarGlass backdrop (grows smoothly as content scrolls under top chrome)
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val f = scrollFraction().coerceIn(0f, 1f)
                    alpha = (f / 0.18f).coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithCache {
                    val mask = Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0.72f, 1f, 1f, steps = 8, invert = true))
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                },
        ) {
            if (backdrop != null && showBackdropBlur) {
                BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = false)
            }
            Box(
                Modifier
                    .matchParentSize()
                    .background(barWash.copy(alpha = if (backdrop == null) 0.94f else MomeChromeTokens.FrostTintAlpha))
                    .frostGrainOverlay(),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            HomeGlassAction(
                icon = R.drawable.menu_lines,
                label = "Open menu",
                onClick = openMenu,
                modifier = Modifier.align(Alignment.CenterStart),
                size = 44.dp,
                iconSize = 22.dp,
            )
            SadifyBrandLogo(
                height = 30.dp,
                modifier = Modifier.align(Alignment.Center),
            )
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (openCast != null) {
                    HomeGlassAction(
                        icon = R.drawable.ic_cast,
                        label = if (isCasting) "Cast Controller (Connected)" else "Cast to device",
                        onClick = openCast,
                        size = 44.dp,
                        iconSize = 20.dp,
                        active = isCasting,
                    )
                }
                HomeGlassAction(R.drawable.provider_search, "Search titles", openSearch, size = 44.dp, iconSize = 22.dp)
            }
        }
    }
}

@Composable
internal fun ProviderHero(
    image: String,
    title: String,
    genres: List<String>,
    logo: String?,
    imdbId: String?,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = false,
    onSelect: () -> Unit,
) {
    val haptics = rememberMomeHaptics()
    var loadingArtwork by remember(image) { mutableStateOf(image.isNotBlank()) }
    val heroBg = if (dynamicBg && palette != null) palette.wash else MomeSurface
    val heroShape = if (dynamicBg) RectangleShape else HomeHeroShape
    val washTarget = if (dynamicBg && palette != null) palette.wash else MomeBlack
    Box(Modifier.fillMaxWidth().height(HomeHeroHeight).clip(heroShape).background(heroBg)) {
        if (loadingArtwork) HomeArtworkSkeleton(Modifier.matchParentSize())
        val imgModifier = if (dynamicBg && Build.VERSION.SDK_INT >= 33 && image.isNotBlank()) {
            Modifier.matchParentSize().progressiveVerticalBlur(maxRadiusDp = 20f, growDown = true, startFrac = 0.48f, ramp = 0.46f)
        } else {
            Modifier.matchParentSize()
        }
        AsyncImage(
            model = image,
            contentDescription = null,
            modifier = imgModifier,
            contentScale = ContentScale.Crop,
            onSuccess = { loadingArtwork = false },
            onError = { loadingArtwork = false },
        )
        if (dynamicBg && palette != null && Build.VERSION.SDK_INT in Build.VERSION_CODES.S until 33 && image.isNotBlank()) {
            Box(
                Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                    val mask = Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0.48f, 0.88f, 1f, steps = 9))
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                },
            ) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize().blur(24.dp, BlurredEdgeTreatment.Rectangle),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        // Glare-adaptive top vignette + 12-stop smoothstep CoverMelt bottom transition
        val topShadeStrength = palette?.topShade?.coerceIn(0.18f, 0.42f) ?: 0.26f
        Box(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(
                    Brush.verticalGradient(*smoothstepColorStops(Color.Black, 0f, 1f, topShadeStrength, steps = 8, invert = true)),
                ),
        )
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(*smoothstepColorStops(washTarget, startFrac = 0.48f, fullFrac = 0.98f, peakAlpha = 1f, steps = 12)),
                ),
        )
        Column(
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SynopsisTitle(title, logo, imdbId, centered = true)
            if (genres.isNotEmpty()) Text(
                genres.take(3).joinToString("  ·  "),
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.86f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val btnContainer = MomeButtonTint
            val isLight = btnContainer.luminance() > 0.5f
            val btnContent = MomeButtonActiveText
            Row(
                modifier = Modifier
                    .padding(top = 16.dp)
                    .height(46.dp)
                    .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.95f, lampStrength = 0.22f)
                    .clip(CircleShape)
                    .background(btnContainer)
                    .chromeHairline(-1f, color = Color.White.copy(alpha = if (isLight) 0.22f else 0.14f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = {
                            haptics.play(MomeHapticCue.PLAY)
                            onSelect()
                        },
                    )
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Icon(painterResource(R.drawable.flow_play), null, Modifier.size(16.dp), tint = btnContent)
                Text(
                    "Watch now",
                    color = btnContent,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

internal val HomeHeroShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
internal val HomeHeroHeight = 468.dp
internal val HomeHeroScrim = Brush.verticalGradient(
    *smoothstepColorStops(MomeBlack, startFrac = 0.44f, fullFrac = 1f, peakAlpha = 1f, steps = 12),
)
