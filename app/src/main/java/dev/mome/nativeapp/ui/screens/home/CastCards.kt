package dev.mome.nativeapp.ui.screens

import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.mome.nativeapp.MomeFastCache
import dev.mome.nativeapp.fetchJsonArray
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class CastMember(
    val name: String,
    val portrait: String? = null,
    val role: String? = null,
)

private fun String.nameKey() =
    Normalizer.normalize(trim(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .lowercase(Locale.ROOT)

private fun Any?.photoUrl(): String? =
    (this as? String)?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

internal fun providerCast(raw: Any?): List<CastMember> =
    (raw as? List<*>)
        .orEmpty()
        .mapNotNull { value ->
            when (value) {
                is String -> value.trim().takeIf(String::isNotEmpty)?.let { CastMember(it) }
                is Map<*, *> -> {
                    val name =
                        listOf("name", "title", "value").firstNotNullOfOrNull {
                            (value[it] as? String)?.trim()?.takeIf(String::isNotEmpty)
                        } ?: return@mapNotNull null
                    val photo =
                        listOf("image", "photo", "thumbnail", "profile").firstNotNullOfOrNull { key
                            ->
                            when (val image = value[key]) {
                                is Map<*, *> ->
                                    image["medium"].photoUrl() ?: image["original"].photoUrl()
                                else -> image.photoUrl()
                            }
                        }
                    CastMember(
                        name,
                        photo,
                        (value["character"] as? String) ?: value["role"] as? String,
                    )
                }
                else -> null
            }
        }
        .distinctBy { it.name.nameKey() }

private object CastPortraits {
    // Empty entries are confirmed misses. Network failures can be retried on the next visit.
    private val cache = LruCache<String, String>(512)
    private val requests = Semaphore(6)

    fun cachedImmediate(name: String): String? {
        val key = name.nameKey()
        cache.get(key)?.let { return it.ifEmpty { null } }
        if (MomeFastCache.hasPortraitEntry(key)) {
            val disk = MomeFastCache.getPortrait(key)
            cache.put(key, disk.orEmpty())
            return disk
        }
        return null
    }

    suspend fun find(name: String): String? {
        val key = name.nameKey()
        cache.get(key)?.let { return it.ifEmpty { null } }
        if (MomeFastCache.hasPortraitEntry(key)) {
            val disk = MomeFastCache.getPortrait(key)
            cache.put(key, disk.orEmpty())
            return disk
        }
        return requests.withPermit {
            cache.get(key)?.let {
                return@withPermit it.ifEmpty { null }
            }
            val matches =
                fetchJsonArray("https://api.tvmaze.com/search/people?q=${Uri.encode(name)}")
            val person =
                (0 until matches.length())
                    .mapNotNull { matches.optJSONObject(it)?.optJSONObject("person") }
                    .filter { it.optString("name").nameKey() == key }
                    .distinctBy { it.optLong("id") }
                    .singleOrNull()
            val images = person?.optJSONObject("image")
            val portrait =
                images?.optString("medium").photoUrl() ?: images?.optString("original").photoUrl()
            cache.put(key, portrait.orEmpty())
            MomeFastCache.putPortrait(key, portrait.orEmpty())
            portrait
        }
    }
}

private data class CastSpotlightInfo(
    val name: String,
    val country: String = "",
    val birthday: String = "",
    val portraitUrl: String? = null,
    val tvMazeUrl: String = "",
    val knownFor: List<String> = emptyList(),
)

private object CastSpotlights {
    private val cache = LruCache<String, CastSpotlightInfo>(128)

    suspend fun load(name: String): CastSpotlightInfo? {
        val key = name.nameKey()
        cache.get(key)?.let { return it }
        val matches = runCatching {
            fetchJsonArray("https://api.tvmaze.com/search/people?q=${Uri.encode(name)}")
        }.getOrNull() ?: return null
        val person = (0 until matches.length())
            .mapNotNull { matches.optJSONObject(it)?.optJSONObject("person") }
            .firstOrNull { it.optString("name").nameKey() == key }
            ?: (0 until matches.length()).mapNotNull { matches.optJSONObject(it)?.optJSONObject("person") }.firstOrNull()
            ?: return null
        val id = person.optLong("id", 0L)
        val country = person.optJSONObject("country")?.optString("name").orEmpty()
        val birthday = person.optString("birthday").orEmpty()
        val url = person.optString("url").orEmpty()
        val imgs = person.optJSONObject("image")
        val hiRes = imgs?.optString("original").photoUrl() ?: imgs?.optString("medium").photoUrl()
        val knownFor = if (id > 0L) {
            runCatching {
                val credits = fetchJsonArray("https://api.tvmaze.com/people/$id/castcredits?embed=show")
                (0 until credits.length()).mapNotNull { idx ->
                    val show = credits.optJSONObject(idx)?.optJSONObject("_embedded")?.optJSONObject("show")
                    val title = show?.optString("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val year = show.optString("premiered").take(4).takeIf { it.length == 4 }
                    if (year != null) "$title ($year)" else title
                }.distinct().take(6)
            }.getOrDefault(emptyList())
        } else emptyList()
        val info = CastSpotlightInfo(
            name = person.optString("name").ifBlank { name },
            country = country,
            birthday = birthday,
            portraitUrl = hiRes,
            tvMazeUrl = url,
            knownFor = knownFor,
        )
        cache.put(key, info)
        return info
    }
}

@Composable
internal fun CastCards(cast: List<CastMember>) {
    if (cast.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    val haptics = rememberMomeHaptics()
    val density = LocalDensity.current
    val rowState = rememberLazyListState()
    val bankDeg = remember { Animatable(0f) }
    var inspectedMember by remember { mutableStateOf<CastMember?>(null) }

    LaunchedEffect(rowState) {
        var lastIdx = rowState.firstVisibleItemIndex
        var lastOff = rowState.firstVisibleItemScrollOffset
        val slotPx = with(density) { 106.dp.toPx() }
        var settleJob: Job? = null
        snapshotFlow { rowState.firstVisibleItemIndex to rowState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                val deltaPx = ((idx - lastIdx) * slotPx) + (off - lastOff)
                lastIdx = idx
                lastOff = off
                if (deltaPx != 0f) {
                    val targetTilt = (-deltaPx * 0.10f).coerceIn(-4.2f, 4.2f)
                    settleJob?.cancel()
                    bankDeg.snapTo(lerp(bankDeg.value, targetTilt, 0.35f))
                    settleJob = launch {
                        delay(55)
                        bankDeg.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 240f))
                    }
                }
            }
    }

    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Cast",
                Modifier.weight(1f),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            if (cast.any { it.portrait == null }) {
                TextButton(onClick = { uriHandler.openUri("https://www.tvmaze.com/") }) {
                    Text("Photos · TVmaze", color = MomeMuted, fontSize = 12.sp)
                }
            }
        }
        LazyRow(
            state = rowState,
            modifier = Modifier
                .springEdge(horizontal = true, startFadeDp = 0.dp, endFadeDp = 22.dp)
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cast, key = { it.name }) { member ->
                CastCard(
                    member = member,
                    bankAngle = { bankDeg.value },
                    onClick = {
                        haptics.play(MomeHapticCue.TICK)
                        inspectedMember = member
                    },
                )
            }
        }
    }

    inspectedMember?.let { member ->
        CastSpotlightDialog(
            member = member,
            onDismiss = { inspectedMember = null },
        )
    }
}

@Composable
private fun CastCard(
    member: CastMember,
    bankAngle: () -> Float,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var portrait by remember(member) { mutableStateOf(member.portrait ?: CastPortraits.cachedImmediate(member.name)) }
    var imageReady by remember(portrait) { mutableStateOf(false) }
    val irisReveal by animateFloatAsState(
        targetValue = if (imageReady) 1f else 0f,
        animationSpec = MomeMotion.Morph,
        label = "castIrisFocus",
    )
    LaunchedEffect(member) {
        if (portrait == null) {
            try {
                portrait = CastPortraits.find(member.name)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep the named card visible when the portrait service is unavailable.
            }
        }
    }
    Column(
        modifier = Modifier
            .width(96.dp)
            .graphicsLayer {
                val tilt = bankAngle()
                if (kotlin.math.abs(tilt) > 0.05f) {
                    rotationY = tilt
                    cameraDistance = 14f * density
                }
            }
            .press3DTouchLamp(maxTilt = 5.5f, pressedScale = 0.96f, lampStrength = 0f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(84.dp)
                .press3DTouchLamp(maxTilt = 0f, pressedScale = 1f, hoverLiftScale = 1f, lampStrength = 0.18f)
                .clip(CircleShape)
                .background(MomeRaised)
                .chromeHairline(-1f, color = Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            val initials =
                member.name.split(' ').filter(String::isNotBlank).let { words ->
                    listOfNotNull(words.firstOrNull(), words.lastOrNull().takeIf { words.size > 1 })
                        .joinToString("") { word -> word.take(1).uppercase() }
                }
            Text(
                initials,
                Modifier.clearAndSetSemantics {},
                color = Color(0xffd7d7d9),
                style = MaterialTheme.typography.titleLarge,
            )
            portrait?.let { url ->
                val request = remember(url, context) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .crossfade(220)
                        .build()
                }
                AsyncImage(
                    request,
                    null,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val s = lerp(1.10f, 1f, irisReveal)
                            scaleX = s
                            scaleY = s
                            alpha = lerp(0.45f, 1f, irisReveal)
                        },
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    onSuccess = { imageReady = true },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            member.name,
            fontSize = 13.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.94f),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        member.role?.takeIf(String::isNotBlank)?.let {
            Spacer(Modifier.height(2.dp))
            Text(
                it,
                color = MomeMuted,
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CastSpotlightDialog(
    member: CastMember,
    onDismiss: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var info by remember(member.name) { mutableStateOf<CastSpotlightInfo?>(null) }
    var loading by remember(member.name) { mutableStateOf(true) }

    LaunchedEffect(member.name) {
        loading = true
        info = try {
            CastSpotlights.load(member.name)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        loading = false
    }

    val photoUrl = info?.portraitUrl ?: member.portrait ?: CastPortraits.cachedImmediate(member.name)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MomeChromeTokens.DarkChromeTint.copy(alpha = 0.94f))
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
                    ),
                )
                .frostGrainOverlay()
                .chromeHairline(cornerRadiusDp = 24f, color = Color.White.copy(alpha = 0.16f))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MomeRaised)
                        .chromeHairline(-1f, color = Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!photoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = member.name,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            member.name.take(1).uppercase(),
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        member.name,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    member.role?.takeIf(String::isNotBlank)?.let { role ->
                        Text(
                            "as $role",
                            color = MomeButtonTint,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val meta = listOfNotNull(
                        info?.country?.takeIf(String::isNotBlank),
                        info?.birthday?.takeIf(String::isNotBlank)?.let { "b. $it" },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, color = MomeMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MomeButtonTint)
                    Text("Loading credits…", color = MomeMuted, fontSize = 12.sp)
                }
            } else if (!info?.knownFor.isNullOrEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Known For",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    info!!.knownFor.forEach { credit ->
                        Text(
                            "• $credit",
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val targetUrl = info?.tvMazeUrl?.takeIf(String::isNotBlank)
                    ?: "https://www.themoviedb.org/search?query=${Uri.encode(member.name)}"
                TextButton(onClick = { uriHandler.openUri(targetUrl) }) {
                    Text("Profile", color = MomeButtonTint)
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = Color.White)
                }
            }
        }
    }
}
