package dev.mome.nativeapp.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.mome.nativeapp.Movie
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.ProviderContentRef
import dev.mome.nativeapp.R

@Composable
internal fun StreamPicker(
    movie: Movie,
    manager: NativeProviderManager,
    onProviderSelect: (ProviderContentRef) -> Unit,
    palette: SynopsisPalette? = null,
    preferredProviderValue: String? = null,
) {
    var searchOpen by remember(movie.id) { mutableStateOf(false) }
    var selectedProviderFilter by remember(movie.id, preferredProviderValue) { mutableStateOf<String?>(preferredProviderValue) }
    val providers = remember(manager) { manager.repository.installedProviders() }
    val haptics = rememberMomeHaptics()

    val cardShape = RoundedCornerShape(20.dp)
    val glassBg = if (isMomeLightMode) {
        Color.White
    } else {
        Color(0xFF14151B).copy(alpha = 0.88f)
            .compositeOver(palette?.wash?.copy(alpha = 0.20f) ?: Color.Transparent)
    }
    val borderColor = if (isMomeLightMode) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.11f)

    // Subtle chevron nudge so the provider hub reads clearly as interactive
    val arrowPulseTransition = rememberInfiniteTransition(label = "streamPickerArrow")
    val arrowNudgeX by arrowPulseTransition.animateFloat(
        initialValue = -1.5f,
        targetValue = 2.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "streamPickerArrowX",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .press3DTouchLamp(maxTilt = 4.2f, pressedScale = 0.98f, lampStrength = 0.14f)
                .clip(cardShape)
                .background(glassBg, cardShape)
                .frostGrainOverlay()
                .chromeHairline(20f, color = borderColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                ) {
                    haptics.play(MomeHapticCue.PLAY)
                    selectedProviderFilter = null
                    searchOpen = true
                }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MomeButtonTint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.provider_search),
                    contentDescription = null,
                    tint = MomeButtonActiveText,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = if (providers.isNotEmpty()) {
                        "${providers.size} PROVIDERS READY  ·  DIRECT & MIRRORS"
                    } else {
                        "STREAM SOURCES & DOWNLOADS"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp,
                        fontSize = 10.sp,
                    ),
                    color = MomeMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Find Direct Streams & Downloads",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                    ),
                    color = MomeOnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "4K  /  1080p HEVC  /  Dual Audio  /  Zip Packs",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = MomeMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MomeButtonChipFill, CircleShape)
                    .chromeHairline(-1f, color = MomeButtonChipBorder),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.expand_more),
                    contentDescription = "Search providers",
                    tint = MomeButtonTint,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { translationX = arrowNudgeX }
                        .rotate(-90f),
                )
            }
        }

        if (providers.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .springEdge(horizontal = true),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(providers, key = { it.value }) { provider ->
                    val chipBg = if (isMomeLightMode) Color.White else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f)
                    val chipBorder = if (isMomeLightMode) Color.Black.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.10f)
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.94f, lampStrength = 0.14f)
                            .clip(CircleShape)
                            .background(chipBg, CircleShape)
                            .chromeHairline(-1f, color = chipBorder)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                            ) {
                                haptics.play(MomeHapticCue.TICK)
                                selectedProviderFilter = provider.value
                                searchOpen = true
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.provider_sources),
                            contentDescription = null,
                            tint = MomeButtonTint,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = provider.displayName.ifBlank { provider.value },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MomeOnSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    if (searchOpen) {
        ProviderLookupDialog(
            title = movie.title,
            manager = manager,
            initialProviderValue = selectedProviderFilter,
            onSelect = { item ->
                searchOpen = false
                onProviderSelect(item)
            },
            onDismiss = { searchOpen = false },
        )
    }
}

@Composable
internal fun ProviderLookupDialog(
    title: String,
    manager: NativeProviderManager,
    initialProviderValue: String? = null,
    onSelect: (ProviderContentRef) -> Unit,
    onDismiss: () -> Unit,
) {
    val providers = remember(manager) { manager.repository.installedProviders() }
    var activeFilter by remember(title, initialProviderValue) { mutableStateOf(initialProviderValue) }
    val haptics = rememberMomeHaptics()
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    fun dismissAnimated() {
        scope.launch {
            visible = false
            delay(180)
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = ::dismissAnimated,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(280, easing = MomeMotion.FastOutCubic)) { it / 10 } +
                scaleIn(initialScale = 0.94f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                fadeIn(tween(220)),
            exit = slideOutVertically(tween(200, easing = MomeMotion.FastOutCubic)) { it / 10 } +
                scaleOut(targetScale = 0.94f, animationSpec = tween(200, easing = MomeMotion.FastOutCubic)) +
                fadeOut(tween(160)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp),
            ) {
                PageHeader("$title · Sources", back = ::dismissAnimated)

                if (providers.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .springEdge(horizontal = true),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "all-providers") {
                            val isAll = activeFilter == null
                            ProviderFilterChip(
                                label = "All (${providers.size})",
                                selected = isAll,
                                onClick = {
                                    haptics.play(MomeHapticCue.TICK)
                                    activeFilter = null
                                },
                            )
                        }
                        items(providers, key = { it.value }) { provider ->
                            val selected = activeFilter == provider.value
                            ProviderFilterChip(
                                label = provider.displayName.ifBlank { provider.value },
                                selected = selected,
                                onClick = {
                                    haptics.play(MomeHapticCue.TICK)
                                    activeFilter = provider.value
                                },
                            )
                        }
                    }
                }

                AnimatedContent(
                    targetState = activeFilter,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                    },
                    modifier = Modifier.weight(1f),
                    label = "providerFilterResults",
                ) { filterValue ->
                    ProviderSearchResults(
                        query = title,
                        manager = manager,
                        providerValue = filterValue,
                        onSelect = { item ->
                            scope.launch {
                                visible = false
                                delay(160)
                                onSelect(item)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) MomeButtonTint else {
            if (isMomeLightMode) Color(0xFFEAECEF) else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.80f)
        },
        animationSpec = MomeMotion.quickTween(180),
        label = "dlgFilterBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) MomeButtonActiveText else MomeOnSurface.copy(alpha = 0.84f),
        animationSpec = MomeMotion.quickTween(180),
        label = "dlgFilterFg",
    )
    val borderColor = if (selected) MomeButtonTint.copy(alpha = 0.45f)
    else if (isMomeLightMode) Color.Black.copy(alpha = 0.08f)
    else Color.White.copy(alpha = 0.10f)

    Box(
        modifier = Modifier
            .height(33.dp)
            .press3DTouchLamp(maxTilt = 3.5f, pressedScale = 0.94f, lampStrength = 0.14f)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .chromeHairline(-1f, color = borderColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}
