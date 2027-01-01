package dev.mome.nativeapp.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.ui.AspectRatioFrameLayout
import dev.mome.nativeapp.BuildConfig
import dev.mome.nativeapp.NativeProviderManager
import dev.mome.nativeapp.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private enum class Page(val title: String, val detail: String, @param:DrawableRes val icon: Int) {
    Appearance("Appearance", "Theme, glow and typography", R.drawable.ic_settings_liquid_glass),
    Extensions("Provider Manager", "Install, update and test sources", R.drawable.ic_settings_proxy),
    Player("Player", "Speed, aspect ratio and screen", R.drawable.ic_settings_streaming_quality),
    Subtitles("Subtitle Style", "Caption size, opacity and lift", R.drawable.ic_settings_lyrics),
    Preferences("Preferences", "Navbar, gestures and downloads", R.drawable.ic_settings_equalizer),
    About("About Sadify", "Version, build and license", R.drawable.ic_settings_about),
}

private data class SettingsSearchEntry(
    val title: String,
    val pageLabel: String,
    val keywords: String,
    @DrawableRes val icon: Int,
    val targetPage: Page,
)

private val SettingsSearchCatalog = listOf(
    SettingsSearchEntry("Dark & Light Mode", "Theme", "theme dark light mode palette", R.drawable.ic_settings_liquid_glass, Page.Appearance),
    SettingsSearchEntry("Dynamic Home screen", "Appearance", "home backdrop blur color wash glow", R.drawable.ic_settings_liquid_glass, Page.Appearance),
    SettingsSearchEntry("Splash animation", "Appearance", "launch intro splash animation", R.drawable.ic_settings_animated_art, Page.Appearance),
    SettingsSearchEntry("AMOLED pure black", "Appearance", "amoled black dark oled", R.drawable.ic_settings_offline, Page.Appearance),
    SettingsSearchEntry("Linotee font", "Appearance", "font typography linotee sans", R.drawable.ic_settings_content_language, Page.Appearance),
    SettingsSearchEntry("Provider Manager", "Media", "providers extensions repo install update", R.drawable.ic_settings_proxy, Page.Extensions),
    SettingsSearchEntry("Default playback speed", "Player", "speed 1x 2x playback", R.drawable.ic_settings_streaming_quality, Page.Player),
    SettingsSearchEntry("Default aspect ratio", "Player", "fit zoom fill aspect ratio screen", R.drawable.watch_fullscreen, Page.Player),
    SettingsSearchEntry("Keep screen on", "Player", "screen awake display keep on", R.drawable.ic_settings_dynamic_island, Page.Player),
    SettingsSearchEntry("Font size & opacity", "Subtitle Style", "captions subtitles size opacity elevation", R.drawable.ic_settings_lyrics, Page.Subtitles),
    SettingsSearchEntry("Tab bar labels", "Preferences", "navbar bottom labels icons", R.drawable.ic_settings_content_language, Page.Preferences),
    SettingsSearchEntry("Hide downloads tab", "Preferences", "downloads tab navbar", R.drawable.ic_settings_downloads, Page.Preferences),
    SettingsSearchEntry("Haptic feedback", "Preferences", "vibration touch haptics lra", R.drawable.ic_settings_haptics, Page.Preferences),
    SettingsSearchEntry("External player", "Preferences", "mx vlc external player", R.drawable.ic_settings_streaming_quality, Page.Preferences),
    SettingsSearchEntry("Parallel downloads", "Downloads & Network", "download concurrency queue parallel", R.drawable.ic_settings_downloads, Page.Preferences),
    SettingsSearchEntry("DNS over HTTPS", "Downloads & Network", "doh dns network privacy", R.drawable.ic_settings_wifi, Page.Preferences),
    SettingsSearchEntry("About Sadify", "About", "version build license package", R.drawable.ic_settings_about, Page.About),
)

private val SettingsGridShape = RoundedCornerShape(20.dp)
private val SettingsGroupShape = RoundedCornerShape(26.dp)
private val SettingsGridCardDark = Color(0xFF171719)
private val SettingsSectionLabelDark = Color(0xFFAEAEB2)

private val secondary: Color
    get() = MomeMuted

@Composable
private fun settingsCardBg(): Color =
    if (isMomeLightMode) settingsCard else SettingsGridCardDark

@Composable
private fun settingsSurfaceBg(amoled: Boolean): Color =
    when {
        isMomeLightMode -> MaterialTheme.colorScheme.background
        amoled -> MomeBlack
        else -> MomeBlack
    }

@Composable
internal fun NativeSettings(
    manager: NativeProviderManager,
    showContinueWatching: Boolean,
    setContinueWatching: (Boolean) -> Unit,
    refresh: () -> Unit,
    openProviderManager: Boolean = false,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val haptics = rememberMomeHaptics()
    val style = remember(context) { context.getSharedPreferences("style", 0) }
    val player = remember(context) { context.getSharedPreferences("player-preferences", 0) }
    val amoled = remember(style) { style.getBoolean("amoled", false) }

    var page by rememberSaveable(openProviderManager) {
        mutableStateOf(if (openProviderManager) Page.Extensions else null)
    }
    var isGridView by remember(style) {
        mutableStateOf(style.getBoolean("settingsGridView", true))
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val isSearching = searchQuery.isNotBlank()

    val back = { page = null }
    BackHandler(page != null || isSearching) {
        when {
            page != null -> page = null
            isSearching -> {
                searchQuery = ""
                focusManager.clearFocus()
            }
        }
    }

    val setGridView: (Boolean) -> Unit = { wantGrid ->
        haptics.play(MomeHapticCue.TICK)
        isGridView = wantGrid
        style.edit().putBoolean("settingsGridView", wantGrid).apply()
    }

    val lightMode = isMomeLightMode
    val setLightMode: (Boolean) -> Unit = { enabled ->
        isMomeLightMode = enabled
        style.edit().putBoolean("lightMode", enabled).apply()
    }

    AnimatedContent(
        targetState = page,
        transitionSpec = {
            if (targetState != null && initialState == null) {
                (slideInHorizontally(tween(300, easing = MomeMotion.FastOutCubic)) { it / 4 } +
                    scaleIn(initialScale = 0.95f, animationSpec = tween(300, easing = MomeMotion.FastOutCubic)) +
                    fadeIn(tween(220)))
                    .togetherWith(
                        scaleOut(targetScale = 0.95f, animationSpec = tween(240, easing = MomeMotion.FastOutCubic)) +
                            fadeOut(tween(180)),
                    )
            } else if (targetState == null && initialState != null) {
                (scaleIn(initialScale = 0.95f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                    fadeIn(tween(240)))
                    .togetherWith(
                        slideOutHorizontally(tween(260, easing = MomeMotion.FastOutCubic)) { it / 4 } +
                            scaleOut(targetScale = 0.91f, animationSpec = tween(260, easing = MomeMotion.FastOutCubic)) +
                            fadeOut(tween(190)),
                    )
            } else {
                fadeIn(tween(200)) togetherWith fadeOut(tween(160))
            }
        },
        label = "mochySettingsNav",
    ) { activePage ->
        if (activePage == Page.Extensions) {
            MochySwipeDismissContainer(onDismiss = back) {
                ProviderManagerScreen(manager, onBack = back)
            }
        } else if (activePage != null) {
            MochySwipeDismissContainer(onDismiss = back) {
                MochySubSettingsScreen(
                    page = activePage,
                    amoled = amoled,
                    onBack = back,
                    lightMode = lightMode,
                    onSetLightMode = setLightMode,
                    stylePrefs = style,
                    playerPrefs = player,
                    refresh = refresh,
                    context = context,
                )
            }
        } else {
            MochyMainSettingsScreen(
                amoled = amoled,
                isGridView = isGridView,
                onSetGridView = setGridView,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                lightMode = lightMode,
                onSetLightMode = setLightMode,
                showContinueWatching = showContinueWatching,
                onToggleContinueWatching = setContinueWatching,
                onOpenPage = {
                    focusManager.clearFocus()
                    page = it
                },
            )
        }
    }
}

@Composable
private fun MochyMainSettingsScreen(
    amoled: Boolean,
    isGridView: Boolean,
    onSetGridView: (Boolean) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    lightMode: Boolean,
    onSetLightMode: (Boolean) -> Unit,
    showContinueWatching: Boolean,
    onToggleContinueWatching: (Boolean) -> Unit,
    onOpenPage: (Page) -> Unit,
) {
    val scrollState = rememberScrollState()
    val filteredEntries = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else SettingsSearchCatalog.filter {
            it.title.contains(q, true) || it.pageLabel.contains(q, true) || it.keywords.contains(q, true)
        }
    }
    val hasSearch = searchQuery.isNotBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(settingsSurfaceBg(amoled)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .springEdge(anchorTop = true)
                .verticalScroll(scrollState)
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    SadifyBrandLogo(height = 24.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                        color = MomeOnSurface,
                    )
                }
                SadifyAppBadge(size = 44.dp, cornerRadius = 13.dp)
            }
            Spacer(Modifier.height(16.dp))

            SettingsSearchPill(
                query = searchQuery,
                onQueryChange = onSearchChange,
            )
            Spacer(Modifier.height(20.dp))

            AnimatedVisibility(
                visible = hasSearch,
                enter = fadeIn(tween(160)) + slideInVertically(tween(160)) { 16 },
                exit = fadeOut(tween(120)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (filteredEntries.isEmpty()) {
                        Text(
                            text = "Nothing matching \"${searchQuery.trim()}\"",
                            color = secondary,
                            fontSize = 14.5.sp,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp),
                        )
                    } else {
                        filteredEntries.forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.97f, lampStrength = 0.14f)
                                    .clip(SettingsGridShape)
                                    .background(settingsCardBg())
                                    .chromeHairline(20f)
                                    .clickable {
                                        onSearchChange("")
                                        onOpenPage(entry.targetPage)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (isMomeLightMode) MomeRaised else Color(0xFF2D2E33)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(entry.icon),
                                        contentDescription = null,
                                        tint = MomeOnSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title,
                                        color = MomeOnSurface,
                                        fontSize = 15.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = entry.pageLabel,
                                        color = secondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                Icon(
                                    painter = painterResource(R.drawable.ic_chevron_right),
                                    contentDescription = null,
                                    tint = secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (!hasSearch) {
                // Quick controls card cleanly accessible in one tap
                Group("Quick Controls") {
                    ThemeModeSelector(lightMode = lightMode, onSelectLightMode = onSetLightMode)
                    Entry(
                        title = "Continue watching on Home",
                        icon = R.drawable.ic_settings_history,
                        detail = "Turning off clears saved watch progress",
                        checked = showContinueWatching,
                        showDivider = false,
                    ) { onToggleContinueWatching(!showContinueWatching) }
                }

                AnimatedContent(
                    targetState = isGridView,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(130))
                    },
                    label = "settingsGridOrList",
                ) { grid ->
                    if (grid) {
                        MochySettingsGridContent(onOpenPage = onOpenPage)
                    } else {
                        MochySettingsListContent(onOpenPage = onOpenPage)
                    }
                }

                MochySettingsViewSwitcher(
                    isGridView = isGridView,
                    onSelectGrid = onSetGridView,
                )
            }

            Spacer(Modifier.height(126.dp))
        }
    }
}

@Composable
private fun SettingsSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val bg = if (isMomeLightMode) settingsCard else Color(0xFF1A1A1D)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(CircleShape)
            .background(bg)
            .frostGrainOverlay()
            .chromeHairline(-1f)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.provider_search),
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = "Search settings…",
                    color = secondary,
                    fontSize = 15.sp,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MomeOnSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(MomeOnSurface),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.provider_close),
                    contentDescription = "Clear",
                    tint = secondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun MochySettingsGridContent(
    onOpenPage: (Page) -> Unit,
) {
    val cardColor = settingsCardBg()
    Column(Modifier.fillMaxWidth()) {
        SettingsGridSectionLabel("Looks & Behaviour", topPadding = 4.dp)
        SettingsGridCard(
            title = Page.Appearance.title,
            subtitle = Page.Appearance.detail,
            iconRes = Page.Appearance.icon,
            cardColor = cardColor,
            onClick = { onOpenPage(Page.Appearance) },
            modifier = Modifier.fillMaxWidth(),
            artwork = { AppearanceGridArtwork(cardColor) },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsGridCard(
                title = Page.Subtitles.title,
                subtitle = "Size & opacity",
                iconRes = Page.Subtitles.icon,
                cardColor = cardColor,
                onClick = { onOpenPage(Page.Subtitles) },
                modifier = Modifier.weight(1f),
                artwork = { SubtitlesGridArtwork() },
            )
            SettingsGridCard(
                title = Page.Preferences.title,
                subtitle = "UI & downloads",
                iconRes = Page.Preferences.icon,
                cardColor = cardColor,
                onClick = { onOpenPage(Page.Preferences) },
                modifier = Modifier.weight(1f),
                artwork = { PreferencesGridArtwork(cardColor) },
            )
        }

        SettingsGridSectionLabel("Providers & Playback", topPadding = 20.dp)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsGridCard(
                title = "Providers",
                subtitle = "Extensions",
                iconRes = Page.Extensions.icon,
                cardColor = cardColor,
                onClick = { onOpenPage(Page.Extensions) },
                modifier = Modifier.weight(1f),
                artwork = { ProvidersGridArtwork(cardColor) },
            )
            SettingsGridCard(
                title = Page.Player.title,
                subtitle = "Speed & aspect",
                iconRes = Page.Player.icon,
                cardColor = cardColor,
                onClick = { onOpenPage(Page.Player) },
                modifier = Modifier.weight(1f),
                artwork = { PlayerGridArtwork() },
            )
        }

        SettingsGridSectionLabel("Application", topPadding = 20.dp)
        SettingsGridCard(
            title = Page.About.title,
            subtitle = "v${BuildConfig.VERSION_NAME} · Build #${BuildConfig.VERSION_CODE}",
            iconRes = Page.About.icon,
            cardColor = cardColor,
            onClick = { onOpenPage(Page.About) },
            modifier = Modifier.fillMaxWidth(),
            artwork = { AboutGridArtwork(cardColor) },
        )
    }
}

@Composable
private fun MochySettingsListContent(
    onOpenPage: (Page) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        SettingsGridSectionLabel("Categories", topPadding = 4.dp)
        Page.entries.forEach { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .press3DTouchLamp(maxTilt = 4.5f, pressedScale = 0.97f, lampStrength = 0.14f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(settingsCardBg())
                    .frostGrainOverlay()
                    .chromeHairline(22f)
                    .clickable { onOpenPage(entry) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (isMomeLightMode) MomeRaised else Color(0xFF2D2E33)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(entry.icon),
                        contentDescription = null,
                        tint = MomeOnSurface,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        color = MomeOnSurface,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = entry.detail,
                        color = secondary,
                        fontSize = 12.sp,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsGridSectionLabel(
    text: String,
    topPadding: androidx.compose.ui.unit.Dp = 18.dp,
) {
    Text(
        text = text,
        color = if (isMomeLightMode) MomeMuted else SettingsSectionLabelDark,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = topPadding, bottom = 10.dp),
    )
}

@Composable
private fun SettingsGridCard(
    title: String,
    subtitle: String,
    @DrawableRes iconRes: Int,
    cardColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    artwork: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .height(112.dp)
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.96f, lampStrength = 0.16f)
            .clip(SettingsGridShape)
            .background(cardColor)
            .frostGrainOverlay()
            .chromeHairline(20f)
            .clickable(onClick = onClick),
    ) {
        artwork()
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 15.dp, end = 15.dp, bottom = 14.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MomeOnSurface,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.height(7.dp))
            Text(
                text = title,
                color = MomeOnSurface,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = secondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MochySettingsViewSwitcher(
    isGridView: Boolean,
    onSelectGrid: (Boolean) -> Unit,
) {
    val pillW = 116.dp
    val pillH = 42.dp
    val pad = 4.dp
    val segW = (pillW - pad * 2) / 2
    val slideFraction by animateFloatAsState(
        targetValue = if (isGridView) 0f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "viewPillSlide",
    )
    val trackColor = if (isMomeLightMode) Color(0xFFE6E8EE) else Color(0xFF232325)
    val thumbColor = if (isMomeLightMode) Color.White else Color(0xFF3E3E42)

    Column(Modifier.fillMaxWidth()) {
        SettingsGridSectionLabel("View", topPadding = 22.dp)
        Box(
            modifier = Modifier
                .size(width = pillW, height = pillH)
                .clip(RoundedCornerShape(21.dp))
                .background(trackColor)
                .chromeHairline(-1f),
        ) {
            Box(
                modifier = Modifier
                    .padding(pad)
                    .size(width = segW, height = pillH - pad * 2)
                    .graphicsLayer { translationX = slideFraction * size.width }
                    .clip(RoundedCornerShape(17.dp))
                    .background(thumbColor),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(1.dp)
                    .height(16.dp)
                    .background(MomeOnSurface.copy(alpha = 0.16f)),
            )
            Row(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { contentDescription = "Grid view"; selected = isGridView }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            onSelectGrid(true)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = MomeOnSurface.copy(alpha = if (isGridView) 0.95f else 0.45f)
                    Canvas(Modifier.size(16.dp)) {
                        val s = size.width * 0.42f
                        val g = size.width * 0.58f
                        val r = CornerRadius(2.dp.toPx())
                        drawRoundRect(tint, Offset(0f, 0f), Size(s, s), r)
                        drawRoundRect(tint, Offset(g, 0f), Size(s, s), r)
                        drawRoundRect(tint, Offset(0f, g), Size(s, s), r)
                        drawRoundRect(tint, Offset(g, g), Size(s, s), r)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { contentDescription = "List view"; selected = !isGridView }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            onSelectGrid(false)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = MomeOnSurface.copy(alpha = if (!isGridView) 0.95f else 0.45f)
                    Canvas(Modifier.size(16.dp)) {
                        val h = 2.2.dp.toPx()
                        val r = CornerRadius(1.5.dp.toPx())
                        listOf(0.18f, 0.50f, 0.82f).forEach { y ->
                            drawRoundRect(tint, Offset(0f, size.height * y - h / 2f), Size(size.width, h), r)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Mochy Sub-Settings Page (Animated Header + Grouped Cards)
// ---------------------------------------------------------------------------

@Composable
private fun MochySubSettingsScreen(
    page: Page,
    amoled: Boolean,
    onBack: () -> Unit,
    lightMode: Boolean,
    onSetLightMode: (Boolean) -> Unit,
    stylePrefs: android.content.SharedPreferences,
    playerPrefs: android.content.SharedPreferences,
    refresh: () -> Unit,
    context: Context,
) {
    val scrollState = rememberScrollState()
    val collapseFraction by remember {
        derivedStateOf { (scrollState.value / 140f).coerceIn(0f, 1f) }
    }
    val barBg = settingsSurfaceBg(amoled)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(barBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .springEdge(anchorTop = true)
                .verticalScroll(scrollState)
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(64.dp))
            Text(
                text = page.title,
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = MomeOnSurface,
                modifier = Modifier.padding(bottom = 18.dp),
            )

            when (page) {
                Page.Appearance -> {
                    Group("Theme Mode") {
                        ThemeModeSelector(lightMode = lightMode, onSelectLightMode = onSetLightMode)
                        Entry(
                            title = "Light Mode",
                            icon = R.drawable.ic_settings_liquid_glass,
                            detail = "Use a bright interface palette",
                            checked = lightMode,
                            showDivider = false,
                        ) { onSetLightMode(!lightMode) }
                    }
                    Group("Display") {
                        Toggle("Dynamic Home screen", R.drawable.ic_settings_liquid_glass, "dynamicHomeScreen", true)
                        Toggle("Splash animation", R.drawable.ic_settings_animated_art, "splashScreenEnabled", true)
                        Toggle("AMOLED pure black", R.drawable.ic_settings_offline, "amoled", false)
                        Toggle("Linotee font", R.drawable.ic_settings_content_language, "useLinoteeFont", false, showDivider = false)
                    }
                }
                Page.Preferences -> {
                    Group("Experience") {
                        Toggle("Tab bar labels", R.drawable.ic_settings_content_language, "labels", true)
                        Toggle("Hide downloads tab", R.drawable.ic_settings_downloads, "hideDownloadsTab", true)
                        Toggle("Hamburger menu", R.drawable.ic_settings_dynamic_island, "showHamburgerMenu", false)
                        Toggle("Disable drawer gestures", R.drawable.ic_settings_dynamic_island, "disableDrawer", false)
                        Toggle("Haptic feedback", R.drawable.ic_settings_haptics, "hapticFeedback", true, showDivider = false)
                    }
                    Group("Playback") {
                        Toggle("External player", Page.Player.icon, "externalPlayer", false)
                        Toggle("Show media controls", Page.Preferences.icon, "showMediaControls", true)
                        Toggle("Hide seek buttons", R.drawable.ic_settings_history, "hideSeekButtons", false)
                        Toggle("Swipe gestures", R.drawable.ic_settings_haptics, "enableSwipeGesture", true, showDivider = false)
                    }
                    Group("Privacy") {
                        Toggle("Usage and crash reports", R.drawable.ic_settings_notifications, "telemetryOptIn", false, showDivider = false)
                    }
                    Group("Downloads & Network") {
                        var count by remember { mutableIntStateOf(stylePrefs.getInt("downloadConcurrency", 3)) }
                        Choice("Parallel downloads", R.drawable.ic_settings_downloads, count, (1..8).map { it to it.toString() }) {
                            count = it
                            stylePrefs.edit().putInt("downloadConcurrency", it).apply()
                        }
                        Toggle("DNS over HTTPS", R.drawable.ic_settings_wifi, "dohEnabled", false)
                        Entry("Refresh catalog", R.drawable.ic_settings_sync_library, "Reload the Home screen", showDivider = false, onClick = refresh)
                    }
                }
                Page.Player -> {
                    var speed by remember { mutableFloatStateOf(playerPrefs.getFloat("defaultSpeed", 1f)) }
                    var resize by remember { mutableIntStateOf(playerPrefs.getInt("resizeMode", 0)) }
                    Group("Playback") {
                        Choice("Default playback speed", Page.Player.icon, speed, listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f).map { it to "${it}×" }) {
                            speed = it
                            playerPrefs.edit().putFloat("defaultSpeed", it).apply()
                        }
                        Choice(
                            "Default aspect ratio",
                            R.drawable.watch_fullscreen,
                            resize,
                            listOf(
                                AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
                                AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill",
                            ),
                        ) {
                            resize = it
                            playerPrefs.edit().putInt("resizeMode", it).apply()
                        }
                        Toggle("Keep screen on", R.drawable.ic_settings_dynamic_island, "keepScreenOn", true, "player-preferences", showDivider = false)
                    }
                }
                Page.Subtitles -> SubtitleSettings(context)
                Page.About -> {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SadifyAppBadge(size = 84.dp, cornerRadius = 22.dp)
                        Spacer(Modifier.height(14.dp))
                        SadifyBrandLogo(height = 34.dp)
                    }
                    Group("Project") {
                        Entry("Sadify", Page.About.icon, "Native Android · v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        Entry("Package", R.drawable.ic_settings_ishare, BuildConfig.APPLICATION_ID)
                        Entry("License", R.drawable.ic_settings_about, "MIT License — Free to copy and modify", showDivider = false)
                    }
                }
                else -> Unit
            }
            Spacer(Modifier.height(110.dp))
        }

        // Mochy floating sub-header bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBg.copy(alpha = collapseFraction * 0.92f))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AirAction(R.drawable.provider_back, "Back", onBack)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = page.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MomeOnSurface.copy(alpha = collapseFraction),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Mochy Grouped Cards, Switches, Choice & Subtitles
// ---------------------------------------------------------------------------

@Composable
private fun ThemeModeSelector(
    lightMode: Boolean,
    onSelectLightMode: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        listOf(false to "Dark Mode", true to "Light Mode").forEach { (isLight, label) ->
            val selected = lightMode == isLight
            val containerBg = if (selected) MomeOnSurface else MomeRaised
            val contentTint = if (selected) (if (isMomeLightMode) Color.White else Color.Black) else MomeOnSurface
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .pressAction(tiltDeg = 4.5f) { onSelectLightMode(isLight) }
                    .clip(RoundedCornerShape(12.dp))
                    .background(containerBg)
                    .border(
                        0.6.dp,
                        if (selected) MomeOnSurface.copy(alpha = 0.25f) else MomeEdge,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MomeIcon(
                    name = if (isLight) "sun" else "moon",
                    size = 18.dp,
                    color = contentTint,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = label,
                    color = contentTint,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 15.dp), thickness = .5.dp, color = MomeEdge)
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    val fill = settingsCardBg()
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(
            title,
            Modifier.padding(start = 4.dp, bottom = 8.dp),
            color = if (isMomeLightMode) MomeMuted else SettingsSectionLabelDark,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize()
                .clip(SettingsGroupShape)
                .background(fill)
                .frostGrainOverlay()
                .chromeHairline(cornerRadiusDp = 26f),
            content = content,
        )
    }
}

@Composable
private fun Entry(
    title: String,
    @DrawableRes icon: Int,
    detail: String = "",
    value: String = "",
    checked: Boolean? = null,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberMomeHaptics()
    val interaction = when {
        onClick == null -> Modifier
        checked != null -> Modifier.toggleable(checked, interactionSource = interactionSource, indication = null, role = Role.Switch) {
            haptics.play(if (!checked) MomeHapticCue.TOGGLE_ON else MomeHapticCue.TOGGLE_OFF)
            onClick()
        }
        else -> Modifier.clickable(interactionSource = interactionSource, indication = null, role = Role.Button) {
            haptics.play(MomeHapticCue.TAP)
            onClick()
        }
    }
    val onSurface = MomeOnSurface
    Row(
        Modifier
            .fillMaxWidth()
            .pressFeedback(interactionSource)
            .then(interaction)
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (isMomeLightMode) MomeRaised else Color(0xFF2D2E33)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = onSurface)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title, color = onSurface, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Text(detail, color = secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (checked != null) {
            MomeLookSwitch(
                checked = checked,
                onCheckedChange = { if (it != checked) onClick?.invoke() },
            )
        } else {
            if (value.isNotBlank()) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(if (isMomeLightMode) MomeRaised else Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(value, color = onSurface.copy(alpha = 0.88f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(17.dp), tint = secondary)
            }
        }
    }
    if (showDivider) {
        HorizontalDivider(Modifier.padding(start = 66.dp), thickness = .5.dp, color = MomeEdge)
    }
}

@Composable
private fun Toggle(
    title: String,
    @DrawableRes icon: Int,
    key: String,
    default: Boolean,
    file: String = "style",
    showDivider: Boolean = true,
) {
    val prefs = LocalContext.current.getSharedPreferences(file, 0)
    var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    Entry(title, icon, checked = checked, showDivider = showDivider) {
        checked = !checked
        prefs.edit().putBoolean(key, checked).apply()
    }
}

@Composable
private fun <T> Choice(
    title: String,
    @DrawableRes icon: Int,
    selected: T,
    options: List<Pair<T, String>>,
    showDivider: Boolean = true,
    change: (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Entry(title, icon, value = options.firstOrNull { it.first == selected }?.second.orEmpty(), showDivider = showDivider) {
            open = true
        }
        MomeMenu(open, { open = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(
                    text = { Text(label, fontSize = 14.sp, color = MomeOnSurface) },
                    trailingIcon = {
                        if (selected == key) MomeIcon("check", size = 16.dp, color = MomeOnSurface)
                    },
                    onClick = { change(key); open = false },
                )
            }
        }
    }
}

@Composable
private fun SubtitleSettings(context: Context) {
    val prefs = remember(context) { context.getSharedPreferences("player-preferences", 0) }
    var size by remember { mutableFloatStateOf(prefs.getFloat("captionSize", 16f)) }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("captionOpacity", 1f)) }
    var bottom by remember { mutableFloatStateOf(prefs.getFloat("captionBottomPadding", 10f)) }
    var edit by rememberSaveable { mutableStateOf("") }
    Group("Captions") {
        Entry("Font size", Page.Subtitles.icon, value = "${size.toInt()} sp") { edit = "Font size" }
        Entry("Opacity", Page.Appearance.icon, value = "${(opacity * 100).toInt()}%") { edit = "Opacity" }
        Entry("Bottom elevation", R.drawable.ic_settings_dynamic_island, value = "${bottom.toInt()} dp") { edit = "Bottom elevation" }
        Box(
            Modifier
                .fillMaxWidth()
                .height(108.dp)
                .background(Color.Black.copy(alpha = 0.35f)),
            Alignment.BottomCenter,
        ) {
            Text(
                "Subtitle preview",
                Modifier.padding(bottom = bottom.dp),
                color = Color.White.copy(alpha = opacity),
                fontSize = size.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
    Group("Options") {
        Entry("System caption settings", Page.Preferences.icon) {
            runCatching { context.startActivity(Intent(Settings.ACTION_CAPTIONING_SETTINGS)) }.onFailure {
                android.widget.Toast.makeText(context, "Caption settings unavailable", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Entry("Reset to defaults", R.drawable.ic_settings_sync_library, showDivider = false) {
            size = 16f
            opacity = 1f
            bottom = 10f
            prefs.edit().putFloat("captionSize", size).putFloat("captionOpacity", opacity).putFloat("captionBottomPadding", bottom).apply()
        }
    }
    if (edit.isNotEmpty()) {
        val initial = when (edit) { "Font size" -> size; "Opacity" -> opacity; else -> bottom }
        var draft by rememberSaveable(edit) { mutableFloatStateOf(initial) }
        MomeAlert(
            { edit = "" },
            { Text(edit) },
            {
                Column {
                    Text(when (edit) { "Font size" -> "${draft.toInt()} sp"; "Opacity" -> "${(draft * 100).toInt()}%"; else -> "${draft.toInt()} dp" })
                    Slider(draft, { draft = it }, valueRange = when (edit) { "Font size" -> 10f..36f; "Opacity" -> .1f..1f; else -> 0f..48f })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (edit) {
                        "Font size" -> { size = draft; prefs.edit().putFloat("captionSize", draft).apply() }
                        "Opacity" -> { opacity = draft; prefs.edit().putFloat("captionOpacity", draft).apply() }
                        else -> { bottom = draft; prefs.edit().putFloat("captionBottomPadding", draft).apply() }
                    }
                    edit = ""
                }) { Text("Done") }
            },
            dismissButton = { TextButton(onClick = { edit = "" }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------------------
// Mochy Procedural Grid Card Artworks (Zero Per-Frame Allocations)
// ---------------------------------------------------------------------------

@Composable
private fun BoxScope.AppearanceGridArtwork(cardBg: Color) {
    val alphaMul = if (isMomeLightMode) 0.24f else 1f
    Box(
        Modifier.matchParentSize().drawWithCache {
            val disc = Color(0xFF23252C).copy(alpha = alphaMul)
            val wash = Color(0xFF243B27).copy(alpha = alphaMul)
            val redDot = Color(0xFF7B4145).copy(alpha = if (isMomeLightMode) 0.5f else 1f)
            val greenDot = Color(0xFF396C3B).copy(alpha = if (isMomeLightMode) 0.5f else 1f)
            val blueDot = Color(0xFF34357A).copy(alpha = if (isMomeLightMode) 0.5f else 1f)
            val w = size.width; val h = size.height
            onDrawBehind {
                drawCircle(disc, h * 0.84f, Offset(w * 0.84f, h * 0.34f))
                drawCircle(wash, h * 0.42f, Offset(w * 0.90f, h * 0.06f))
                val r = 11.dp.toPx()
                drawCircle(redDot, r, Offset(w * 0.72f, h * 0.35f))
                drawCircle(greenDot, r, Offset(w * 0.80f, h * 0.62f))
                drawCircle(blueDot, r, Offset(w * 0.91f, h * 0.65f))
            }
        },
    )
}

@Composable
private fun BoxScope.SubtitlesGridArtwork() {
    val tint = if (isMomeLightMode) Color(0xFF1A5056).copy(alpha = 0.16f) else Color(0xFF1A5056)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val boxSz = 80.dp.toPx()
            val rad = CornerRadius(18.dp.toPx(), 18.dp.toPx())
            val tl = Offset(size.width * 0.62f, -18.dp.toPx())
            val pivot = Offset(tl.x + boxSz / 2f, tl.y + boxSz / 2f)
            onDrawBehind {
                rotate(12f, pivot) {
                    drawRoundRect(tint, tl, Size(boxSz, boxSz), rad)
                }
            }
        },
    )
}

@Composable
private fun BoxScope.PreferencesGridArtwork(cardBg: Color) {
    val color = if (isMomeLightMode) Color(0xFF33394E).copy(alpha = 0.18f) else Color(0xFF33394E)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val center = Offset(size.width * 0.88f, size.height * 0.16f)
            val outerR = 44.dp.toPx()
            val innerR = 34.dp.toPx()
            val holeR = 15.dp.toPx()
            val teeth = 8
            val gear = Path().apply {
                val step = (2.0 * PI / teeth).toFloat()
                for (i in 0 until teeth) {
                    val a0 = i * step; val a1 = a0 + step * 0.18f
                    val a2 = a0 + step * 0.48f; val a3 = a0 + step * 0.66f
                    val p0 = Offset(center.x + innerR * cos(a0), center.y + innerR * sin(a0))
                    val p1 = Offset(center.x + outerR * cos(a1), center.y + outerR * sin(a1))
                    val p2 = Offset(center.x + outerR * cos(a2), center.y + outerR * sin(a2))
                    val p3 = Offset(center.x + innerR * cos(a3), center.y + innerR * sin(a3))
                    if (i == 0) moveTo(p0.x, p0.y) else lineTo(p0.x, p0.y)
                    lineTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y)
                }
                close()
            }
            onDrawBehind {
                drawPath(gear, color)
                drawCircle(cardBg, holeR, center)
            }
        },
    )
}

@Composable
private fun BoxScope.ProvidersGridArtwork(cardBg: Color) {
    val color = if (isMomeLightMode) Color(0xFF474952).copy(alpha = 0.20f) else Color(0xFF474952)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val cx = size.width * 0.74f; val cy = size.height * 0.28f
            val r = 20.dp.toPx(); val dx = r * 0.88f; val dy = r * 0.50f
            val topF = Path().apply {
                moveTo(cx, cy - r); lineTo(cx + dx, cy - dy); lineTo(cx, cy); lineTo(cx - dx, cy - dy); close()
            }
            val leftF = Path().apply {
                moveTo(cx - dx, cy - dy); lineTo(cx, cy); lineTo(cx, cy + r); lineTo(cx - dx, cy + dy); close()
            }
            val rightF = Path().apply {
                moveTo(cx + dx, cy - dy); lineTo(cx, cy); lineTo(cx, cy + r); lineTo(cx + dx, cy + dy); close()
            }
            val seam = 2.4.dp.toPx()
            onDrawBehind {
                drawPath(topF, color); drawPath(leftF, color); drawPath(rightF, color)
                drawLine(cardBg, Offset(cx - dx, cy - dy), Offset(cx, cy), seam)
                drawLine(cardBg, Offset(cx + dx, cy - dy), Offset(cx, cy), seam)
                drawLine(cardBg, Offset(cx, cy), Offset(cx, cy + r), seam)
            }
        },
    )
}

@Composable
private fun BoxScope.PlayerGridArtwork() {
    val color = if (isMomeLightMode) Color(0xFF342E42).copy(alpha = 0.22f) else Color(0xFF342E42)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val w = size.width; val h = size.height
            val pts = listOf(Offset(w * 0.62f, h * 0.30f), Offset(w * 1.10f, h * 0.34f), Offset(w * 0.80f, h * 1.12f))
            val radius = 14.dp.toPx()
            val path = Path().apply {
                for (i in 0..2) {
                    val prev = pts[(i + 2) % 3]; val curr = pts[i]; val next = pts[(i + 1) % 3]
                    val vp = prev - curr; val vn = next - curr
                    val lp = hypot(vp.x.toDouble(), vp.y.toDouble()).toFloat().coerceAtLeast(1f)
                    val ln = hypot(vn.x.toDouble(), vn.y.toDouble()).toFloat().coerceAtLeast(1f)
                    val start = curr + Offset(vp.x / lp, vp.y / lp) * radius
                    val end = curr + Offset(vn.x / ln, vn.y / ln) * radius
                    if (i == 0) moveTo(start.x, start.y) else lineTo(start.x, start.y)
                    quadraticTo(curr.x, curr.y, end.x, end.y)
                }
                close()
            }
            onDrawBehind { drawPath(path, color) }
        },
    )
}

@Composable
private fun BoxScope.AboutGridArtwork(cardBg: Color) {
    val slab = if (isMomeLightMode) Color(0xFF617188).copy(alpha = 0.22f) else Color(0xFF617188)
    val topSlab = if (isMomeLightMode) Color(0xFF56657A).copy(alpha = 0.18f) else Color(0xFF56657A)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val w = size.width; val h = size.height
            val sw = 104.dp.toPx(); val sh = 18.dp.toPx()
            val cr = CornerRadius(5.dp.toPx(), 5.dp.toPx())
            val x = w - 76.dp.toPx()
            val pivot = Offset(w * 0.86f, h * 0.50f)
            onDrawBehind {
                rotate(12f, pivot) {
                    drawRoundRect(topSlab, Offset(x + 4.dp.toPx(), -10.dp.toPx()), Size(sw, 24.dp.toPx()), cr)
                    for (i in 0..2) {
                        val y = 20.dp.toPx() + i * 24.dp.toPx()
                        drawRoundRect(slab, Offset(x, y), Size(sw, sh), cr)
                        drawCircle(cardBg, 2.4.dp.toPx(), Offset(x + 64.dp.toPx(), y + sh / 2f))
                    }
                }
            }
        },
    )
}
