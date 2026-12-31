package dev.mome.nativeapp.ui.screens

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.*
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.common.images.WebImage
import dev.mome.nativeapp.DEFAULT_AUDIO_LANGUAGE
import dev.mome.nativeapp.R
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.WebAudioTrackOption
import dev.mome.nativeapp.effectiveLanguage
import dev.mome.nativeapp.effectiveQuality
import dev.mome.nativeapp.languageDisplayName
import dev.mome.nativeapp.languageToIsoCodes
import dev.mome.nativeapp.parseLanguageFromText
import kotlinx.coroutines.delay

internal enum class WatchMenu(val title: String) {
    SETTINGS("Player settings"),
    SOURCES("Stream servers"),
    QUALITY("Video quality"),
    CAPTIONS("Captions & sync"),
    CAPTION_STYLE("Subtitle appearance"),
    AUDIO("Language & audio"),
    AUDIO_BOOST("Dialogue boost"),
    SPEED("Playback speed"),
    SEEK_STEP("Double-tap seek"),
    RESIZE("Video size"),
    SLEEP("Sleep timer"),
    QUEUE("Up next"),
    STATS("Playback stats"),
}

@Composable
private fun Option(
    label: String,
    selected: Boolean = false,
    hasSubmenu: Boolean = false,
    @DrawableRes icon: Int? = null,
    palette: SynopsisPalette? = null,
    click: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // Bouncy elastic spring on tap matching iTune micro-interactions
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.955f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "optionScale",
    )

    val optionBg = when {
        selected -> Color.White.copy(alpha = 0.14f)
        isPressed -> Color.White.copy(alpha = 0.08f)
        else -> null
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (optionBg != null) {
                    Modifier
                        .background(optionBg)
                        .then(
                            if (selected) {
                                Modifier.border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            } else Modifier
                        )
                } else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = click,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
            )
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.90f),
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check_simple),
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
                tint = Color.White,
            )
        } else if (hasSubmenu) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = Color.White.copy(alpha = 0.38f),
            )
        }
    }
}

/**
 * Apple-style Liquid Glass Popover Dialog with Water Drop Pop Animation
 * Uses matching dynamic liquid glass / morph-blur styling from nav bar and side panel
 */
@Composable
internal fun AppleGlassDialog(
    title: String,
    palette: SynopsisPalette? = null,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var visible by remember { mutableStateOf(false) }

    fun closeWithAnimation() {
        visible = false
    }

    LaunchedEffect(Unit) {
        visible = true
    }

    LaunchedEffect(visible) {
        if (!visible) {
            delay(160)
            onClose()
        }
    }

    Dialog(
        onDismissRequest = { closeWithAnimation() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setDimAmount(0f)
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { closeWithAnimation() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(
                    initialScale = 0.45f,
                    animationSpec = spring(
                        dampingRatio = 0.62f,
                        stiffness = 420f,
                    ),
                ) + fadeIn(tween(180)),
                exit = scaleOut(
                    targetScale = 0.65f,
                    animationSpec = tween(150),
                ) + fadeOut(tween(140)),
            ) {
                val cardShape = RoundedCornerShape(26.dp)
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth(0.90f)
                        .heightIn(max = 520.dp)
                        .padding(vertical = 24.dp)
                        .shadow(
                            elevation = 28.dp,
                            shape = cardShape,
                            ambientColor = Color.Black,
                            spotColor = Color.Black,
                        )
                        .clip(cardShape)
                        .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.90f))
                        .frostGrainOverlay()
                        .chromeHairline(26f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    // Apple-style Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBack != null) {
                            val backSource = remember { MutableInteractionSource() }
                            val backPressed by backSource.collectIsPressedAsState()
                            val backScale by animateFloatAsState(
                                if (backPressed) 0.90f else 1f,
                                animationSpec = MomeMotion.Snappy,
                                label = "backScale",
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .graphicsLayer { scaleX = backScale; scaleY = backScale }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .frostGrainOverlay()
                                    .chromeHairline(-1f)
                                    .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.92f)
                                    .clickable(
                                        interactionSource = backSource,
                                        indication = null,
                                        onClick = onBack,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.provider_back),
                                    contentDescription = "Back",
                                    modifier = Modifier.size(16.dp),
                                    tint = Color.White,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = title,
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val closeSource = remember { MutableInteractionSource() }
                        val closePressed by closeSource.collectIsPressedAsState()
                        val closeScale by animateFloatAsState(
                            if (closePressed) 0.90f else 1f,
                            animationSpec = MomeMotion.Snappy,
                            label = "closeScale",
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .graphicsLayer { scaleX = closeScale; scaleY = closeScale }
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .frostGrainOverlay()
                                .chromeHairline(-1f)
                                .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.92f)
                                .clickable(
                                    interactionSource = closeSource,
                                    indication = null,
                                    onClick = { closeWithAnimation() },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.provider_close),
                                contentDescription = "Close",
                                modifier = Modifier.size(14.dp),
                                tint = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.065f),
                        thickness = 0.5.dp,
                    )

                    // Scrollable Content
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackOptions(
    player: Player?,
    type: Int,
    source: Source? = null,
    sourceChoice: ((Source) -> Unit)? = null,
    webAudioTracks: List<WebAudioTrackOption> = emptyList(),
    onSelectWebAudio: ((WebAudioTrackOption) -> Unit)? = null,
    preferredAudioLang: String = DEFAULT_AUDIO_LANGUAGE,
    onSelectPreferredLanguage: (String) -> Unit = {},
    subtitleOffsetMs: Long = 0L,
    onSetSubtitleOffset: (Long) -> Unit = {},
    onOpenCaptionStyle: (() -> Unit)? = null,
    palette: SynopsisPalette? = null,
    close: () -> Unit,
) {
    var tracks by remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(newTracks: Tracks) {
                    tracks = newTracks
                }
            }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val resources = LocalContext.current.resources
    val names = remember(resources) { DefaultTrackNameProvider(resources) }
    val groups = tracks.groups.filter { it.type == type && it.isSupported }
    val dubAlternatives = remember(source, type) {
        if (type != C.TRACK_TYPE_AUDIO || source == null) emptyList()
        else {
            source.alternatives
                .filter { !it.type.equals("embed", true) && it.effectiveLanguage().isNotBlank() }
                .distinctBy { it.effectiveLanguage() }
        }
    }
    val qualityAlternatives = remember(source, type) {
        if (type != C.TRACK_TYPE_VIDEO || source == null) emptyList()
        else {
            source.alternatives
                .filter { !it.type.equals("embed", true) && it.effectiveQuality().isNotBlank() }
                .distinctBy { it.effectiveQuality() }
        }
    }
    val parameters = player?.trackSelectionParameters
    fun resolveTrackLanguageName(format: Format): String {
        val fromIso = format.language?.takeIf { it.isNotBlank() && !it.equals("und", true) }
            ?.let(::languageDisplayName)
            ?.takeIf { it != "Default" }
        val fromLabel = format.label?.let(::parseLanguageFromText)?.takeIf { it.isNotBlank() }
        return fromIso ?: fromLabel ?: ""
    }
    fun apply(
        disabled: Boolean = false,
        override: TrackSelectionOverride? = null,
        pickedLang: String = "",
        rawFormatLang: String = "",
    ) {
        val nextLang = pickedLang.ifBlank { DEFAULT_AUDIO_LANGUAGE }
        if (player == null) {
            if (type == C.TRACK_TYPE_AUDIO) {
                onSelectPreferredLanguage(nextLang)
                onSelectWebAudio?.invoke(
                    WebAudioTrackOption(
                        id = "",
                        label = nextLang,
                        language = nextLang,
                        selected = true,
                    ),
                )
                close()
            }
            return
        }
        val builder = parameters!!
            .buildUpon()
            .clearOverridesOfType(type)
            .setTrackTypeDisabled(type, disabled)
            .apply {
                if (type == C.TRACK_TYPE_AUDIO && pickedLang.isNotBlank()) {
                    val isoList = (listOfNotNull(rawFormatLang.takeIf { it.isNotBlank() && !it.equals("und", true) }) +
                        languageToIsoCodes(pickedLang)).distinct()
                    if (isoList.isNotEmpty()) setPreferredAudioLanguages(*isoList.toTypedArray())
                    var appliedMulti = false
                    groups.forEach { g ->
                        for (i in 0 until g.length) {
                            if (!g.isTrackSupported(i)) continue
                            val f = g.getTrackFormat(i)
                            if (resolveTrackLanguageName(f).equals(pickedLang, ignoreCase = true)) {
                                addOverride(TrackSelectionOverride(g.mediaTrackGroup, i))
                                appliedMulti = true
                                break
                            }
                        }
                    }
                    if (!appliedMulti) override?.let(::addOverride)
                } else {
                    if (type == C.TRACK_TYPE_AUDIO) {
                        val defIso = languageToIsoCodes(DEFAULT_AUDIO_LANGUAGE)
                        if (defIso.isNotEmpty()) setPreferredAudioLanguages(*defIso.toTypedArray())
                    }
                    override?.let(::addOverride)
                }
            }
        player.trackSelectionParameters = builder.build()
        if (type == C.TRACK_TYPE_AUDIO) {
            onSelectPreferredLanguage(nextLang)
        }
        close()
    }
    val disabled = parameters != null && type in parameters.disabledTrackTypes
    val trackIcon = when (type) {
        C.TRACK_TYPE_TEXT -> R.drawable.settings_captions
        C.TRACK_TYPE_AUDIO -> R.drawable.ic_settings_content_language
        else -> R.drawable.ic_settings_streaming_quality
    }

    if (type == C.TRACK_TYPE_AUDIO && dubAlternatives.isNotEmpty()) {
        SectionMiniHeader("Dubbed languages")
        dubAlternatives.forEach { alt ->
            val lang = alt.effectiveLanguage()
            val selected = source != null && alt.url == source.url && alt.headers == source.headers
            Option(
                label = if (alt.effectiveQuality().isNotBlank()) "$lang · ${alt.effectiveQuality()}" else lang,
                selected = selected,
                icon = trackIcon,
                palette = palette,
            ) {
                onSelectPreferredLanguage(lang)
                if (selected) close() else sourceChoice?.invoke(alt)
            }
        }
        if (groups.isNotEmpty() && player != null) {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 6.dp))
            SectionMiniHeader("Stream audio tracks")
        }
    }

    if (type == C.TRACK_TYPE_AUDIO && webAudioTracks.isNotEmpty() &&
        (player == null || groups.isEmpty() || webAudioTracks.size > 1)
    ) {
        SectionMiniHeader(if (player == null) "Embed player audio" else "Available stream languages")
        webAudioTracks.forEach { track ->
            val trackLang = track.language.ifBlank { track.label }
            val isPrefSelected = track.selected || (
                preferredAudioLang.isNotBlank() &&
                    parseLanguageFromText("$trackLang ${track.label}").equals(preferredAudioLang, ignoreCase = true)
                )
            Option(
                label = track.label,
                selected = isPrefSelected,
                icon = trackIcon,
                palette = palette,
            ) {
                onSelectPreferredLanguage(trackLang)
                onSelectWebAudio?.invoke(track)
                close()
            }
        }
        if (groups.isEmpty() || player == null) return
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 6.dp))
        SectionMiniHeader("Current stream tracks")
    }

    if (type == C.TRACK_TYPE_VIDEO && groups.isEmpty() && qualityAlternatives.isNotEmpty()) {
        SectionMiniHeader("Available resolutions")
        qualityAlternatives.forEach { alt ->
            val q = alt.effectiveQuality()
            val selected = source != null && alt.url == source.url && alt.headers == source.headers
            Option(
                label = if (alt.effectiveLanguage().isNotBlank()) "$q · ${alt.effectiveLanguage()}" else q,
                selected = selected,
                icon = trackIcon,
                palette = palette,
            ) {
                if (selected) close() else sourceChoice?.invoke(alt)
            }
        }
    } else if (groups.isEmpty() || player == null) {
        if (dubAlternatives.isEmpty() && (type != C.TRACK_TYPE_AUDIO || webAudioTracks.isEmpty())) {
            Text(
                if (type == C.TRACK_TYPE_TEXT) "No subtitles available for this stream."
                else "No alternate tracks available for this stream.",
                Modifier.padding(22.dp),
                color = Color.LightGray,
                fontSize = 14.sp,
            )
        }
    } else {
        if (type == C.TRACK_TYPE_TEXT) {
            Option("Off", selected = disabled, icon = trackIcon, palette = palette) { apply(disabled = true) }
        }
        val autoLabel = if (type == C.TRACK_TYPE_AUDIO) "Automatic ($DEFAULT_AUDIO_LANGUAGE)" else "Automatic"
        Option(autoLabel, selected = !disabled && parameters?.overrides?.values?.none { it.type == type } == true, icon = trackIcon, palette = palette) {
            apply(pickedLang = if (type == C.TRACK_TYPE_AUDIO) DEFAULT_AUDIO_LANGUAGE else "")
        }
        groups.forEach { group ->
            for (index in 0 until group.length) {
                if (!group.isTrackSupported(index)) continue
                val format = group.getTrackFormat(index)
                val langDisplay = resolveTrackLanguageName(format).takeIf { it.isNotBlank() }
                val cleanLbl = format.label?.trim().orEmpty()
                val label = when {
                    type == C.TRACK_TYPE_VIDEO && format.height > 0 -> {
                        val mbps = if (format.bitrate > 0) " · ${"%.1f".format(format.bitrate / 1_000_000f)} Mbps" else ""
                        "${format.height}p$mbps"
                    }
                    type == C.TRACK_TYPE_AUDIO -> {
                        val ch = if (format.channelCount >= 6) " · 5.1" else if (format.channelCount > 2) " · ${format.channelCount}ch" else ""
                        val base = when {
                            cleanLbl.isNotBlank() && langDisplay != null && !cleanLbl.contains(langDisplay, true) -> "$langDisplay ($cleanLbl)"
                            cleanLbl.isNotBlank() -> cleanLbl
                            langDisplay != null -> langDisplay
                            else -> names.getTrackName(format)
                        }
                        "$base$ch"
                    }
                    cleanLbl.isNotBlank() && langDisplay != null && !cleanLbl.contains(langDisplay, true) -> "$langDisplay · $cleanLbl"
                    cleanLbl.isNotBlank() -> cleanLbl
                    langDisplay != null -> langDisplay
                    else -> names.getTrackName(format)
                }
                val override = parameters?.overrides?.get(group.mediaTrackGroup)
                val selected = !disabled && (
                    override?.trackIndices?.contains(index) == true ||
                        (override == null && group.isTrackSelected(index))
                    )
                Option(
                    label = label,
                    selected = selected,
                    icon = trackIcon,
                    palette = palette,
                ) {
                    apply(
                        override = TrackSelectionOverride(group.mediaTrackGroup, index),
                        pickedLang = langDisplay.orEmpty(),
                        rawFormatLang = format.language.orEmpty(),
                    )
                }
            }
        }
    }

    if (type == C.TRACK_TYPE_TEXT) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), modifier = Modifier.padding(vertical = 8.dp))
        if (source != null && source.subtitles.isNotEmpty()) {
            SectionMiniHeader("Subtitle sync offset")
            val secText = if (subtitleOffsetMs == 0L) "0.0s" else "%+.1fs".format(subtitleOffsetMs / 1000f)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SyncStepButton("−0.5s") {
                    onSetSubtitleOffset((subtitleOffsetMs - 500L).coerceIn(-15_000L, 15_000L))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(secText, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                SyncStepButton("Reset", active = subtitleOffsetMs == 0L) {
                    onSetSubtitleOffset(0L)
                }
                SyncStepButton("+0.5s") {
                    onSetSubtitleOffset((subtitleOffsetMs + 500L).coerceIn(-15_000L, 15_000L))
                }
            }
        }
        onOpenCaptionStyle?.let { openStyle ->
            Option("Subtitle appearance", hasSubmenu = true, icon = R.drawable.ic_settings_nav, palette = palette) {
                openStyle()
            }
        }
    }
}

@Composable
private fun SectionMiniHeader(text: String) {
    Text(
        text = text.uppercase(),
        color = Color.White.copy(alpha = 0.50f),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun SyncStepButton(text: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun WatchOptions(
    page: WatchMenu,
    player: Player?,
    source: Source,
    speed: Float,
    resize: Int,
    muted: Boolean,
    audioOnly: Boolean,
    repeat: Boolean,
    autoplay: Boolean,
    sleepUntil: Long,
    choices: List<StreamTarget>,
    current: StreamTarget?,
    select: (StreamTarget) -> Unit,
    open: (WatchMenu) -> Unit,
    close: () -> Unit,
    sourceChoice: (Source) -> Unit,
    setSpeed: (Float) -> Unit,
    setResize: (Int) -> Unit,
    toggleMute: () -> Unit,
    toggleAudioOnly: () -> Unit,
    toggleRepeat: () -> Unit,
    toggleAutoplay: () -> Unit,
    setSleep: (Int) -> Unit,
    audioBoostGainMb: Int = 0,
    onSetAudioBoost: (Int) -> Unit = {},
    seekStepSec: Int = 10,
    onSetSeekStep: (Int) -> Unit = {},
    preferredAudioLang: String = DEFAULT_AUDIO_LANGUAGE,
    onSelectPreferredLanguage: (String) -> Unit = {},
    webAudioTracks: List<WebAudioTrackOption> = emptyList(),
    onSelectWebAudio: ((WebAudioTrackOption) -> Unit)? = null,
    subtitleOffsetMs: Long = 0L,
    onSetSubtitleOffset: (Long) -> Unit = {},
    captionSize: Float = 16f,
    captionOpacity: Float = 1f,
    captionBottomPadding: Float = 10f,
    onSetCaptionStyle: (Float, Float, Float) -> Unit = { _, _, _ -> },
    showStats: Boolean = false,
    onToggleStats: () -> Unit = {},
    onOpenCast: (() -> Unit)? = null,
    palette: SynopsisPalette? = null,
) {
    val canGoBack = page != WatchMenu.SETTINGS && page != WatchMenu.QUEUE
    val onBack: (() -> Unit)? = when {
        page == WatchMenu.CAPTION_STYLE -> { { open(WatchMenu.CAPTIONS) } }
        canGoBack -> { { open(WatchMenu.SETTINGS) } }
        else -> null
    }
    val boostLabel = when {
        audioBoostGainMb >= 1600 -> "3×"
        audioBoostGainMb >= 1000 -> "2×"
        audioBoostGainMb >= 400 -> "1.5×"
        else -> "Off"
    }

    AppleGlassDialog(
        title = page.title,
        palette = palette,
        onClose = close,
        onBack = onBack,
    ) {
        when (page) {
            WatchMenu.SETTINGS -> {
                if (onOpenCast != null) {
                    Option("Cast to device", hasSubmenu = true, icon = R.drawable.ic_cast, palette = palette) {
                        close()
                        onOpenCast()
                    }
                }
                Option(WatchMenu.AUDIO.title, hasSubmenu = true, icon = R.drawable.ic_settings_content_language, palette = palette) { open(WatchMenu.AUDIO) }
                Option(WatchMenu.CAPTIONS.title, hasSubmenu = true, icon = R.drawable.settings_captions, palette = palette) { open(WatchMenu.CAPTIONS) }
                Option(WatchMenu.QUALITY.title, hasSubmenu = true, icon = R.drawable.ic_settings_streaming_quality, palette = palette) { open(WatchMenu.QUALITY) }
                Option(WatchMenu.SOURCES.title, hasSubmenu = true, icon = R.drawable.provider_sources, palette = palette) { open(WatchMenu.SOURCES) }
                Option("${WatchMenu.SPEED.title} (${speed}×)", hasSubmenu = true, icon = R.drawable.flow_play, palette = palette) { open(WatchMenu.SPEED) }
                Option("${WatchMenu.AUDIO_BOOST.title} ($boostLabel)", hasSubmenu = true, icon = R.drawable.ic_settings_equalizer, palette = palette) { open(WatchMenu.AUDIO_BOOST) }
                Option(WatchMenu.RESIZE.title, hasSubmenu = true, icon = R.drawable.ic_aspect_ratio, palette = palette) { open(WatchMenu.RESIZE) }
                Option("${WatchMenu.SEEK_STEP.title} (${seekStepSec}s)", hasSubmenu = true, icon = R.drawable.replay, palette = palette) { open(WatchMenu.SEEK_STEP) }
                Option(WatchMenu.SLEEP.title, hasSubmenu = true, icon = R.drawable.ic_sleep_timer, palette = palette) { open(WatchMenu.SLEEP) }
                if (choices.isNotEmpty()) {
                    Option("Up next", hasSubmenu = true, icon = R.drawable.queue_music, palette = palette) { open(WatchMenu.QUEUE) }
                }
                Option(
                    label = "Audio only",
                    selected = audioOnly,
                    icon = R.drawable.watch_headphones,
                    palette = palette,
                    click = toggleAudioOnly,
                )
                Option(
                    label = "Mute",
                    selected = muted,
                    icon = if (muted) R.drawable.volume_off else R.drawable.volume_up,
                    palette = palette,
                    click = toggleMute,
                )
                Option(
                    label = "Repeat",
                    selected = repeat,
                    icon = R.drawable.replay,
                    palette = palette,
                    click = toggleRepeat,
                )
                Option(
                    label = "Play next automatically",
                    selected = autoplay,
                    icon = R.drawable.play,
                    palette = palette,
                    click = toggleAutoplay,
                )
                Option(
                    label = "Stats for nerds",
                    selected = showStats,
                    icon = R.drawable.ic_settings_about,
                    palette = palette,
                    click = {
                        onToggleStats()
                        close()
                    },
                )
            }
            WatchMenu.QUEUE ->
                choices.forEach { choice ->
                    Option(
                        label = listOf(choice.group, choice.title)
                            .distinct()
                            .filter(String::isNotBlank)
                            .joinToString(" · "),
                        selected = current?.link == choice.link,
                        icon = R.drawable.queue_music,
                        palette = palette,
                    ) {
                        close()
                        if (choice.link != current?.link) select(choice)
                    }
                }
            WatchMenu.SOURCES -> {
                if (source.url.isBlank()) {
                    Text(
                        "Finding stream servers…",
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = Color.LightGray,
                        fontSize = 14.sp,
                    )
                } else {
                    source.alternatives
                        .ifEmpty { listOf(source) }
                        .forEach { item ->
                            val selected = item.url == source.url && item.headers == source.headers
                            Option(
                                label = item.label,
                                selected = selected,
                                icon = R.drawable.provider_sources,
                                palette = palette,
                            ) {
                                if (selected) close() else sourceChoice(item)
                            }
                        }
                }
            }
            WatchMenu.QUALITY -> TrackOptions(
                player = player,
                type = C.TRACK_TYPE_VIDEO,
                source = source,
                sourceChoice = sourceChoice,
                palette = palette,
                close = close,
            )
            WatchMenu.AUDIO -> TrackOptions(
                player = player,
                type = C.TRACK_TYPE_AUDIO,
                source = source,
                sourceChoice = sourceChoice,
                webAudioTracks = webAudioTracks,
                onSelectWebAudio = onSelectWebAudio,
                preferredAudioLang = preferredAudioLang,
                onSelectPreferredLanguage = onSelectPreferredLanguage,
                palette = palette,
                close = close,
            )
            WatchMenu.CAPTIONS -> TrackOptions(
                player = player,
                type = C.TRACK_TYPE_TEXT,
                source = source,
                subtitleOffsetMs = subtitleOffsetMs,
                onSetSubtitleOffset = onSetSubtitleOffset,
                onOpenCaptionStyle = { open(WatchMenu.CAPTION_STYLE) },
                palette = palette,
                close = close,
            )
            WatchMenu.CAPTION_STYLE -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Font size · ${captionSize.toInt()} sp", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = captionSize,
                        onValueChange = { onSetCaptionStyle(it, captionOpacity, captionBottomPadding) },
                        valueRange = 12f..32f,
                    )
                    Text("Opacity · ${(captionOpacity * 100).toInt()}%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = captionOpacity,
                        onValueChange = { onSetCaptionStyle(captionSize, it, captionBottomPadding) },
                        valueRange = 0.3f..1f,
                    )
                    Text("Bottom offset · ${captionBottomPadding.toInt()}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Slider(
                        value = captionBottomPadding,
                        onValueChange = { onSetCaptionStyle(captionSize, captionOpacity, it) },
                        valueRange = 0f..24f,
                    )
                    Option("Reset to default", icon = R.drawable.replay, palette = palette) {
                        onSetCaptionStyle(16f, 1f, 10f)
                    }
                }
            }
            WatchMenu.AUDIO_BOOST -> {
                listOf(
                    "Off (1×)" to 0,
                    "1.5× (+6 dB)" to 600,
                    "2× (+12 dB)" to 1200,
                    "3× (+18 dB)" to 1800,
                ).forEach { (lbl, gain) ->
                    Option(
                        label = lbl,
                        selected = audioBoostGainMb == gain,
                        icon = R.drawable.ic_settings_equalizer,
                        palette = palette,
                    ) {
                        onSetAudioBoost(gain)
                        close()
                    }
                }
            }
            WatchMenu.SPEED ->
                listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).forEach { s ->
                    Option(
                        label = "${s}×",
                        selected = s == speed,
                        icon = R.drawable.flow_play,
                        palette = palette,
                    ) {
                        setSpeed(s)
                        close()
                    }
                }
            WatchMenu.SEEK_STEP ->
                listOf(5, 10, 15, 30).forEach { sec ->
                    Option(
                        label = "${sec} seconds",
                        selected = sec == seekStepSec,
                        icon = R.drawable.replay,
                        palette = palette,
                    ) {
                        onSetSeekStep(sec)
                        close()
                    }
                }
            WatchMenu.RESIZE ->
                listOf(
                    "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
                    "Zoom" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
                ).forEach { (title, mode) ->
                    Option(
                        label = title,
                        selected = mode == resize,
                        icon = R.drawable.ic_aspect_ratio,
                        palette = palette,
                    ) {
                        setResize(mode)
                        close()
                    }
                }
            WatchMenu.SLEEP -> {
                if (sleepUntil > 0)
                    Text(
                        "Pauses in ${(sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 60000 + 1} min",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                    )
                listOf(0, 5, 15, 30, 45, 60, 90).forEach { minutes ->
                    Option(
                        label = if (minutes == 0) "Off" else "$minutes min",
                        selected = if (minutes == 0) sleepUntil == 0L else (sleepUntil > 0L && (sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 60000 + 1 in (minutes - 4)..minutes),
                        icon = R.drawable.ic_sleep_timer,
                        palette = palette,
                    ) {
                        setSleep(minutes)
                        close()
                    }
                }
            }
            WatchMenu.STATS -> {
                val vid = (player as? androidx.media3.exoplayer.ExoPlayer)?.videoFormat
                val aud = (player as? androidx.media3.exoplayer.ExoPlayer)?.audioFormat
                val rows = listOf(
                    "Resolution" to if (vid != null && vid.height > 0) "${vid.width}×${vid.height}" else "Auto",
                    "Video codec" to (vid?.codecs ?: vid?.sampleMimeType ?: "—"),
                    "Audio" to "${aud?.language ?: "—"} · ${aud?.channelCount ?: 0}ch (${aud?.codecs ?: aud?.sampleMimeType ?: "—"})",
                    "Bitrate" to if ((vid?.bitrate ?: 0) > 0) "${"%.2f".format(vid!!.bitrate / 1_000_000f)} Mbps" else "—",
                    "Dialogue boost" to boostLabel,
                    "Speed" to "${speed}×",
                )
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                            Text(v, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WatchCastSheet(
    title: String,
    subtitle: String = "",
    sourceUrl: String,
    streamType: String = "",
    subtitles: List<dev.mome.nativeapp.SourceSubtitle> = emptyList(),
    artUrl: String,
    positionMs: Long,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    onTransferToPhone: ((Long) -> Unit)? = null,
    onClose: () -> Unit,
    palette: SynopsisPalette? = null,
) {
    val castState = LocalMomeCastState.current ?: rememberMomeCastState()
    val mediaRequest = remember(title, subtitle, sourceUrl, artUrl, streamType, positionMs, subtitles) {
        if (sourceUrl.isBlank()) null
        else CastMediaRequest(
            title = title,
            subtitle = subtitle,
            url = sourceUrl,
            artworkUrl = artUrl,
            streamType = streamType,
            startPositionMs = positionMs,
            subtitles = subtitles,
        )
    }
    MomeCastControllerSheet(
        castState = castState,
        currentMediaRequest = mediaRequest,
        onPrevious = onPrevious,
        onNext = onNext,
        onTransferToPhone = onTransferToPhone,
        onClose = onClose,
        palette = palette,
    )
}
