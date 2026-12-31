package dev.mome.nativeapp.ui.screens

import android.annotation.SuppressLint
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.PixelCopy
import android.view.TextureView
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.webkit.ScriptHandler
import dev.mome.nativeapp.DEFAULT_AUDIO_LANGUAGE
import dev.mome.nativeapp.R
import dev.mome.nativeapp.SkipAndSubtitleHelper
import dev.mome.nativeapp.SkipSegment
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.SourceSubtitle
import dev.mome.nativeapp.WebAudioTrackOption
import dev.mome.nativeapp.appendPlay4uLanguageParam
import dev.mome.nativeapp.languageToIsoCodes
import dev.mome.nativeapp.parseLanguageFromText
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Native stream playback with provider-supplied request headers. */
@Composable
internal fun NativeStreamPlayer(
    url: String,
    headers: Map<String, String> = emptyMap(),
    subtitles: List<SourceSubtitle> = emptyList(),
    streamType: String = "",
    externalPlayer: Player? = null,
    startPositionMs: Long = 0,
    onReleasePosition: (Long, Long) -> Unit = { _, _ -> },
    playbackSpeed: Float = 1f,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    subtitleFontSizeSp: Float = 20f,
    subtitleOpacity: Float = 1f,
    subtitleBottomPadding: Float = 0.05f,
    subtitleOffsetMs: Long = 0L,
    audioBoostGainMb: Int = 0,
    preferredAudioLanguage: String = "",
    showController: Boolean = true,
    modifier: Modifier = Modifier,
    onPlayerReady: (Player?) -> Unit = {},
    onLoadingChanged: (Boolean) -> Unit = {},
    onPlayingChanged: (Boolean) -> Unit = {},
    onError: (String) -> Unit = {},
    onAmbientFrame: ((ImageBitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val savePosition = rememberUpdatedState(onReleasePosition)
    val currentOnLoadingChanged = rememberUpdatedState(onLoadingChanged)
    val currentOnPlayingChanged = rememberUpdatedState(onPlayingChanged)
    val currentOnError = rememberUpdatedState(onError)
    val currentOnPlayerReady = rememberUpdatedState(onPlayerReady)
    val normalizedHeaders = remember(headers) { headers.toMap() }
    val subtitleTracks = remember(subtitles) { subtitles.toList() }
    val requestedResizeMode = resizeMode

    fun buildMediaItemWithSubs(subs: List<SourceSubtitle>): MediaItem {
        val uri = Uri.parse(url)
        val builder = MediaItem.Builder()
            .setUri(uri)
            .apply {
                if (streamType.equals("m3u8", ignoreCase = true) ||
                    streamType.equals("hls", ignoreCase = true) ||
                    uri.lastPathSegment.orEmpty().substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                ) {
                    setMimeType(MimeTypes.APPLICATION_M3U8)
                } else if (streamType.equals("dash", true) || streamType.equals("mpd", true)) {
                    setMimeType(MimeTypes.APPLICATION_MPD)
                }
            }
        if (subs.isNotEmpty()) {
            builder.setSubtitleConfigurations(
                subs.map { track ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                        .setMimeType(track.mimeType.ifBlank { MimeTypes.TEXT_VTT })
                        .setLanguage(track.language)
                        .setLabel(track.title)
                        .build()
                },
            )
        }
        return builder.build()
    }

    val player = remember(context, url, normalizedHeaders, subtitleTracks, streamType, externalPlayer) {
        if (externalPlayer != null) return@remember externalPlayer
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(6_000)
            .setReadTimeoutMs(10_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(normalizedHeaders)
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context, httpDataSourceFactory),
        )
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 35_000, 600, 1_200)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val trackSelector = DefaultTrackSelector(context).apply {
            val langForBoot = preferredAudioLanguage.ifBlank { DEFAULT_AUDIO_LANGUAGE }
            val isoCodes = languageToIsoCodes(langForBoot)
            parameters = buildUponParameters()
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedSampleRateAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
                .apply {
                    if (isoCodes.isNotEmpty()) {
                        setPreferredAudioLanguages(*isoCodes.toTypedArray())
                    }
                }
                .build()
        }
        ExoPlayer.Builder(context, renderersFactory)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                volume = 1f
                setMediaItem(buildMediaItemWithSubs(subtitleTracks), startPositionMs)
                playWhenReady = true
                prepare()
            }
    }

    LaunchedEffect(player, preferredAudioLanguage) {
        if (externalPlayer != null) return@LaunchedEffect
        val wantLang = preferredAudioLanguage.ifBlank { DEFAULT_AUDIO_LANGUAGE }
        applyPreferredAudioTrack(player, wantLang, forceSelect = true)
    }

    var appliedSubtitleOffsetMs by remember(player, url, subtitleTracks) { mutableLongStateOf(0L) }
    LaunchedEffect(player, url, subtitleTracks, normalizedHeaders, subtitleOffsetMs) {
        if (subtitleTracks.isEmpty() || subtitleOffsetMs == appliedSubtitleOffsetMs || externalPlayer != null) {
            return@LaunchedEffect
        }
        val activeSubs = if (subtitleOffsetMs == 0L) {
            subtitleTracks
        } else {
            SkipAndSubtitleHelper.shiftExternalSubtitles(context, subtitleTracks, normalizedHeaders, subtitleOffsetMs)
        }
        appliedSubtitleOffsetMs = subtitleOffsetMs
        val pos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.playWhenReady
        player.setMediaItem(buildMediaItemWithSubs(activeSubs), pos)
        player.playWhenReady = wasPlaying
        player.prepare()
    }

    var audioSessionId by remember(player) {
        mutableIntStateOf((player as? ExoPlayer)?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET)
    }

    DisposableEffect(player, externalPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                currentOnLoadingChanged.value(playbackState == Player.STATE_BUFFERING)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                currentOnPlayingChanged.value(isPlaying)
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (externalPlayer == null) {
                    val wantLang = preferredAudioLanguage.ifBlank { DEFAULT_AUDIO_LANGUAGE }
                    applyPreferredAudioTrack(player, wantLang, forceSelect = false)
                }
            }

            override fun onAudioSessionIdChanged(newSessionId: Int) {
                audioSessionId = newSessionId
            }

            override fun onPlayerError(error: PlaybackException) {
                currentOnLoadingChanged.value(false)
                currentOnError.value(error.localizedMessage ?: "Stream playback failed")
            }
        }
        player.addListener(listener)
        currentOnLoadingChanged.value(player.playbackState == Player.STATE_BUFFERING)
        currentOnPlayingChanged.value(player.isPlaying)
        currentOnPlayerReady.value(player)
        onDispose {
            player.removeListener(listener)
            savePosition.value(player.currentPosition, player.duration)
            currentOnPlayerReady.value(null)
            if (externalPlayer == null) (player as? ExoPlayer)?.release()
        }
    }

    DisposableEffect(audioSessionId, audioBoostGainMb) {
        val enhancer = if (audioBoostGainMb > 0 && audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
            runCatching {
                LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(audioBoostGainMb.coerceIn(0, 1800))
                    enabled = true
                }
            }.getOrNull()
        } else null
        onDispose {
            runCatching {
                enhancer?.enabled = false
                enhancer?.release()
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(player, playbackSpeed) {
        player.setPlaybackParameters(PlaybackParameters(playbackSpeed))
    }

    var videoView by remember { mutableStateOf<TextureView?>(null) }
    val ambientCallback by rememberUpdatedState(onAmbientFrame)
    LaunchedEffect(videoView, player, onAmbientFrame != null) {
        val texture = videoView ?: return@LaunchedEffect
        if (ambientCallback == null) return@LaunchedEffect
        var lastFrameTime: Long? = null
        while (true) {
            // A paused seek updates the playback position before the new frame reaches the texture.
            val frameTime = texture.surfaceTexture?.timestamp
            if (frameTime != null && frameTime != lastFrameTime && player.videoSize.width > 0) {
                texture.getBitmap(12, 7)?.let { frame ->
                    ambientCallback?.invoke(frame.asImageBitmap())
                    lastFrameTime = frameTime
                }
            }
            delay(220)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            (LayoutInflater.from(viewContext).inflate(R.layout.watch_video_surface, null) as PlayerView).apply {
                videoView = videoSurfaceView as? TextureView
                this.player = player
                this.resizeMode = requestedResizeMode
                applySubtitleStyle(subtitleFontSizeSp, subtitleOpacity, subtitleBottomPadding)
                useController = showController
            }
        },
        update = {
            it.player = player
            it.resizeMode = requestedResizeMode
            it.useController = showController
            it.applySubtitleStyle(subtitleFontSizeSp, subtitleOpacity, subtitleBottomPadding)
        },
        onRelease = { it.player = null },
    )
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
internal fun NativeEmbedPlayer(
    url: String,
    headers: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    enableStreamSniff: Boolean = true,
    preferredAudioLanguage: String = DEFAULT_AUDIO_LANGUAGE,
    webAudioRequest: Pair<Long, WebAudioTrackOption>? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    onFullscreenToggle: (Boolean) -> Unit = {},
    onStreamExtracted: (Source) -> Unit = {},
    onWebAudioTracksChanged: (List<WebAudioTrackOption>) -> Unit = {},
    onSkipSegmentsExtracted: (List<SkipSegment>) -> Unit = {},
    onEmbedNeedsInteractiveUi: () -> Unit = {},
    onError: (String) -> Unit = {},
) {
    val activity = LocalActivity.current as? ComponentActivity
    val latestLoading = rememberUpdatedState(onLoadingChanged)
    val latestFullscreen = rememberUpdatedState(onFullscreenToggle)
    val latestError = rememberUpdatedState(onError)
    val latestExtracted = rememberUpdatedState(onStreamExtracted)
    val latestWebAudio = rememberUpdatedState(onWebAudioTracksChanged)
    val latestSkipExtracted = rememberUpdatedState(onSkipSegmentsExtracted)
    val latestInteractiveUi = rememberUpdatedState(onEmbedNeedsInteractiveUi)
    val latestSniffEnabled = rememberUpdatedState(enableStreamSniff)
    val effectiveUrl = remember(url) {
        appendPlay4uLanguageParam(url, preferredAudioLanguage)
    }
    val normalizedHeaders = remember(headers) { headers.toMap() }
    val primaryHost = remember(effectiveUrl) { runCatching { Uri.parse(effectiveUrl).host.orEmpty().lowercase() }.getOrDefault("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val activeEmbedUrlRef = remember { AtomicReference(effectiveUrl) }
    val pendingChallengeHttpStatus = remember { AtomicInteger(0) }
    val scriptHandlerRef = remember { AtomicReference<ScriptHandler?>(null) }
    val sniffedMasterLock = remember { AtomicBoolean(false) }
    val sniffedFallbackLock = remember { AtomicBoolean(false) }
    val attemptedCandidates = remember { Collections.synchronizedSet(mutableSetOf<String>()) }
    val attemptedBridgePayloads = remember { Collections.synchronizedSet(mutableSetOf<String>()) }
    val probeCount = remember { AtomicInteger(0) }
    val sniffScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    LaunchedEffect(webAudioRequest, webViewRef) {
        val req = webAudioRequest ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        val opt = req.second
        val safeId = org.json.JSONObject.quote(opt.id)
        val safeLang = org.json.JSONObject.quote(opt.language.ifBlank { opt.label })
        wv.evaluateJavascript("window.__sadifySetAudio ? window.__sadifySetAudio($safeId, $safeLang) : 'NONE'") { result ->
            val cleaned = result?.trim('"').orEmpty()
            if (cleaned.startsWith("RELOAD:")) {
                val langCode = cleaned.removePrefix("RELOAD:").trim()
                if (langCode.isNotBlank()) {
                    val currentU = activeEmbedUrlRef.get()
                    val rebuilt = runCatching {
                        val u = Uri.parse(currentU).buildUpon().clearQuery()
                        Uri.parse(currentU).queryParameterNames
                            .filterNot { it == "lang" }
                            .forEach { k -> u.appendQueryParameter(k, Uri.parse(currentU).getQueryParameter(k)) }
                        u.appendQueryParameter("lang", langCode).build().toString()
                    }.getOrDefault(currentU)
                    if (rebuilt.isNotBlank() && rebuilt != currentU) {
                        activeEmbedUrlRef.set(rebuilt)
                        if (normalizedHeaders.isNotEmpty()) wv.loadUrl(rebuilt, normalizedHeaders) else wv.loadUrl(rebuilt)
                    }
                }
            }
        }
    }

    val streamBridge = remember {
        object {
            @JavascriptInterface
            fun post(payloadJson: String) {
                if (payloadJson.isBlank() || payloadJson.length > 200_000) return
                val currentEmbed = activeEmbedUrlRef.get()
                val webTracks = EmbedAdShield.parseWebAudioTracks(payloadJson)
                if (webTracks.isNotEmpty()) {
                    sniffScope.launch(Dispatchers.Main) {
                        if (activeEmbedUrlRef.get() == currentEmbed) {
                            latestWebAudio.value(webTracks)
                        }
                    }
                }
                val dedupKey = "${payloadJson.take(180)}:${payloadJson.length}"
                if (!attemptedBridgePayloads.add(dedupKey)) return
                sniffScope.launch {
                    val (extracted, skips) = EmbedAdShield.processBridgePayload(payloadJson, currentEmbed)
                    if (skips.isNotEmpty()) {
                        withContext(Dispatchers.Main) {
                            if (activeEmbedUrlRef.get() == currentEmbed) {
                                latestSkipExtracted.value(skips)
                            }
                        }
                    }
                    if (extracted != null &&
                        latestSniffEnabled.value &&
                        activeEmbedUrlRef.get() == currentEmbed
                    ) {
                        val shouldEmit = if (extracted.isMasterManifest) {
                            sniffedMasterLock.compareAndSet(false, true)
                        } else {
                            !sniffedMasterLock.get() && sniffedFallbackLock.compareAndSet(false, true)
                        }
                        if (shouldEmit) {
                            withContext(Dispatchers.Main) {
                                if (activeEmbedUrlRef.get() == currentEmbed && latestSniffEnabled.value) {
                                    latestExtracted.value(extracted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { sniffScope.cancel() }
    }

    DisposableEffect(activity, webViewRef) {
        val wv = webViewRef
        val observer = if (activity != null && wv != null) {
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> wv.onPause()
                    Lifecycle.Event.ON_RESUME -> wv.onResume()
                    else -> Unit
                }
            }.also { activity.lifecycle.addObserver(it) }
        } else null
        onDispose {
            if (activity != null && observer != null) activity.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            val container = FrameLayout(viewContext).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            var customView: View? = null
            var customCallback: WebChromeClient.CustomViewCallback? = null

            val webView = WebView(viewContext).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                isHorizontalScrollBarEnabled = false
                isVerticalScrollBarEnabled = false
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString =
                        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                }
                addJavascriptInterface(streamBridge, "SadifyStreamBridge")
                scriptHandlerRef.getAndSet(EmbedAdShield.attach(this))?.remove()
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        if (newProgress >= 45) latestLoading.value(false)
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: Message?,
                    ): Boolean = false

                    override fun getDefaultVideoPoster(): Bitmap =
                        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                        if (view == null) return
                        if (customView != null) {
                            callback?.onCustomViewHidden()
                            return
                        }
                        customView = view
                        customCallback = callback
                        visibility = View.GONE
                        container.addView(
                            view,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                        latestFullscreen.value(true)
                    }

                    override fun onHideCustomView() {
                        val active = customView ?: return
                        container.removeView(active)
                        customView = null
                        customCallback?.onCustomViewHidden()
                        customCallback = null
                        visibility = View.VISIBLE
                        latestFullscreen.value(false)
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        if (request != null) {
                            val currentEmbed = activeEmbedUrlRef.get()
                            val activeHost = runCatching { Uri.parse(currentEmbed).host.orEmpty().lowercase() }
                                .getOrDefault(primaryHost)
                            val verdict = EmbedAdShield.classifyRequest(request, activeHost)
                            if (verdict != EmbedRequestVerdict.ALLOW) {
                                return EmbedAdShield.blockedResponse(verdict)
                            }
                            if (latestSniffEnabled.value && !sniffedMasterLock.get()) {
                                val candidate = EmbedAdShield.extractMediaCandidate(request, currentEmbed)
                                if (candidate != null &&
                                    attemptedCandidates.add(candidate.url) &&
                                    probeCount.incrementAndGet() <= 24
                                ) {
                                    sniffScope.launch {
                                        val verified = EmbedAdShield.verifyPlayableStream(candidate)
                                        if (verified != null &&
                                            latestSniffEnabled.value &&
                                            activeEmbedUrlRef.get() == currentEmbed
                                        ) {
                                            if (verified.isMasterManifest) {
                                                if (sniffedMasterLock.compareAndSet(false, true)) {
                                                    sniffedFallbackLock.set(true)
                                                    withContext(Dispatchers.Main) {
                                                        if (activeEmbedUrlRef.get() == currentEmbed && latestSniffEnabled.value) {
                                                            latestExtracted.value(verified)
                                                        }
                                                    }
                                                }
                                            } else {
                                                // Let Hls.loadSource master manifest probe win first so multi-audio tracks are never lost
                                                if (verified.type.equals("hls", true)) delay(1400L)
                                                if (!sniffedMasterLock.get() &&
                                                    activeEmbedUrlRef.get() == currentEmbed &&
                                                    sniffedFallbackLock.compareAndSet(false, true)
                                                ) {
                                                    withContext(Dispatchers.Main) {
                                                        if (activeEmbedUrlRef.get() == currentEmbed &&
                                                            latestSniffEnabled.value &&
                                                            !sniffedMasterLock.get()
                                                        ) {
                                                            latestExtracted.value(verified)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val target = request?.url ?: return false
                        val scheme = target.scheme.orEmpty().lowercase()
                        if (scheme !in setOf("http", "https")) return true
                        val activeHost = runCatching { Uri.parse(activeEmbedUrlRef.get()).host.orEmpty().lowercase() }
                            .getOrDefault(primaryHost)
                        if (EmbedAdShield.isBlockedUrl(target.toString(), activeHost)) return true
                        if (!request.isForMainFrame) return false
                        val host = target.host.orEmpty().lowercase()
                        val allowed = activeHost.isNotBlank() && (
                            host == activeHost ||
                                host.endsWith(".$activeHost") ||
                                activeHost.endsWith(".$host")
                            )
                        return !allowed
                    }

                    override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                        pendingChallengeHttpStatus.set(0)
                        latestLoading.value(true)
                    }

                    override fun onPageCommitVisible(view: WebView?, pageUrl: String?) {
                        if (pendingChallengeHttpStatus.get() == 0) {
                            latestLoading.value(false)
                        }
                        EmbedAdShield.injectFallback(view)
                    }

                    override fun onPageFinished(view: WebView?, pageUrl: String?) {
                        EmbedAdShield.injectFallback(view)
                        view?.evaluateJavascript(
                            "(function(){try{var h=document.documentElement?document.documentElement.innerHTML:'';var t=(document.title||'').toLowerCase();var b=(document.body&&document.body.innerText||'').trim();if(/just a moment|checking your browser|verify you are human/i.test(t+' '+b)||/challenges\\.cloudflare\\.com|cf-turnstile|cf-challenge|challenge-form/i.test(h))return 'CHALLENGE';if(b.length<450&&/(404\\s*(?:error|not\\s*found)|403\\s*forbidden|nginx|file\\s*(?:was|has\\s*been)\\s*deleted|video\\s*(?:not\\s*found|unavailable)|media\\s*(?:not\\s*found|unavailable)|no\\s*playable|this\\s*video\\s*cannot\\s*be\\s*played)/i.test(t+' '+b))return 'DEAD';}catch(e){}return 'OK';})()",
                        ) { result ->
                            when {
                                result?.contains("CHALLENGE") == true -> {
                                    // Cloudflare / Turnstile gate requires visible WebView interaction instead of dying at 1dp
                                    latestLoading.value(false)
                                    latestInteractiveUi.value()
                                }
                                result?.contains("DEAD") == true -> {
                                    latestLoading.value(false)
                                    latestError.value("Embed media unavailable")
                                }
                                pendingChallengeHttpStatus.get() != 0 -> {
                                    pendingChallengeHttpStatus.set(0)
                                    latestLoading.value(false)
                                    latestInteractiveUi.value()
                                }
                                else -> latestLoading.value(false)
                            }
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            latestLoading.value(false)
                            latestError.value(
                                error?.description?.toString().orEmpty().ifBlank { "Embed player unavailable" },
                            )
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        val status = errorResponse?.statusCode ?: 0
                        if (request?.isForMainFrame == true && status >= 400) {
                            // HTTP 403/503 is often Cloudflare Turnstile/JS challenge; let onPageFinished inspect DOM before failing
                            if (status == 403 || status == 503) {
                                pendingChallengeHttpStatus.set(status)
                            } else {
                                latestLoading.value(false)
                                latestError.value("Embed returned HTTP $status")
                            }
                        }
                    }
                }
                tag = effectiveUrl to normalizedHeaders
                if (normalizedHeaders.isNotEmpty()) loadUrl(effectiveUrl, normalizedHeaders) else loadUrl(effectiveUrl)
            }
            webViewRef = webView
            container.tag = webView
            container.addView(
                webView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            container
        },
        update = { container ->
            val webView = container.tag as? WebView ?: return@AndroidView
            val targetKey = effectiveUrl to normalizedHeaders
            if (webView.tag != targetKey) {
                activeEmbedUrlRef.set(effectiveUrl)
                sniffedMasterLock.set(false)
                sniffedFallbackLock.set(false)
                attemptedCandidates.clear()
                attemptedBridgePayloads.clear()
                probeCount.set(0)
                webView.tag = targetKey
                if (normalizedHeaders.isNotEmpty()) webView.loadUrl(effectiveUrl, normalizedHeaders)
                else webView.loadUrl(effectiveUrl)
            }
        },
        onRelease = { container ->
            sniffScope.cancel()
            scriptHandlerRef.getAndSet(null)?.remove()
            val webView = container.tag as? WebView
            if (webViewRef === webView) webViewRef = null
            if (webView != null) {
                runCatching { webView.removeJavascriptInterface("SadifyStreamBridge") }
                webView.stopLoading()
                webView.webChromeClient = null
                webView.loadUrl("about:blank")
                container.removeAllViews()
                webView.destroy()
            } else {
                container.removeAllViews()
            }
        },
    )
}

private fun PlayerView.applySubtitleStyle(sizeSp: Float, opacity: Float, bottomPadding: Float) {
    subtitleView?.apply {
        setApplyEmbeddedStyles(false)
        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setBottomPaddingFraction(bottomPadding.coerceIn(0f, 0.2f))
        val alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
        setStyle(
            androidx.media3.ui.CaptionStyleCompat(
                android.graphics.Color.argb(alpha, 255, 255, 255),
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
                null,
            ),
        )
    }
}

private fun formatMatchesLanguage(format: androidx.media3.common.Format, wantLang: String): Boolean {
    val isoCodes = languageToIsoCodes(wantLang).map { it.lowercase() }.toSet()
    val rawCode = format.language.orEmpty().trim().lowercase()
    val baseCode = rawCode.substringBefore('-').substringBefore('_')
    if (rawCode.isNotBlank() && rawCode != "und" && (rawCode in isoCodes || baseCode in isoCodes)) {
        return true
    }
    val parsed = parseLanguageFromText("${format.language.orEmpty()} ${format.label.orEmpty()}")
    return parsed.isNotBlank() && (
        parsed.equals(wantLang, ignoreCase = true) ||
            wantLang.contains(parsed, ignoreCase = true) ||
            parsed.contains(wantLang, ignoreCase = true)
        )
}

internal fun playerHasAudioLanguage(player: Player?, wantLang: String): Boolean {
    val active = player ?: return false
    val cleanWant = wantLang.trim()
    if (cleanWant.isBlank()) return false
    return active.currentTracks.groups.any { group ->
        group.type == C.TRACK_TYPE_AUDIO &&
            group.isSupported &&
            (0 until group.length).any { idx ->
                group.isTrackSupported(idx) && formatMatchesLanguage(group.getTrackFormat(idx), cleanWant)
            }
    }
}

internal fun applyPreferredAudioTrack(player: Player, wantLang: String, forceSelect: Boolean): Boolean {
    val cleanWant = wantLang.trim().ifBlank { DEFAULT_AUDIO_LANGUAGE }
    val currentParams = player.trackSelectionParameters
    val hasManualAudioOverride = currentParams.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
    if (hasManualAudioOverride && !forceSelect) return true

    val isoCodes = languageToIsoCodes(cleanWant)
    val builder = currentParams.buildUpon()
    if (forceSelect) {
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
    }
    if (isoCodes.isNotEmpty()) {
        builder.setPreferredAudioLanguages(*isoCodes.toTypedArray())
    }

    var matched = false
    for (group in player.currentTracks.groups) {
        if (group.type != C.TRACK_TYPE_AUDIO || !group.isSupported) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            if (formatMatchesLanguage(group.getTrackFormat(i), cleanWant)) {
                builder.addOverride(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i))
                matched = true
                break
            }
        }
    }
    player.trackSelectionParameters = builder.build()
    return matched
}
