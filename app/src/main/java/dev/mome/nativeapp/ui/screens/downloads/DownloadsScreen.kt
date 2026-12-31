package dev.mome.nativeapp.ui.screens

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.mome.nativeapp.NativeDownloadRecord
import dev.mome.nativeapp.NativeDownloadRepository
import dev.mome.nativeapp.NativeDownloadStatus
import dev.mome.nativeapp.R
import dev.mome.nativeapp.Source
import dev.mome.nativeapp.progressFraction
import dev.mome.nativeapp.searchMovies
import dev.mome.nativeapp.statusText
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun NativeDownloadsScreen() {
    val context = LocalContext.current
    val repository = remember(context) { NativeDownloadRepository(context) }
    val downloads by remember(repository) { repository.observe() }.collectAsState(initial = remember(repository) { repository.list() })
    var playing by remember { mutableStateOf<NativeDownloadRecord?>(null) }
    var inspectingArchive by remember { mutableStateOf<NativeDownloadRecord?>(null) }
    var archiveSummary by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var extractingArchive by remember { mutableStateOf(false) }
    var missingVideo by rememberSaveable { mutableStateOf(false) }
    var showLocal by rememberSaveable { mutableStateOf(false) }
    val archiveScope = rememberCoroutineScope()
    LaunchedEffect(inspectingArchive?.id) {
        val target = inspectingArchive ?: return@LaunchedEffect
        archiveSummary = null
        archiveSummary = repository.inspectZipVideos(target.localPath)
    }
    BackHandler(showLocal) { showLocal = false }
    AnimatedContent(
        targetState = showLocal,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally(tween(300, easing = MomeMotion.FastOutCubic)) { it / 4 } +
                    scaleIn(initialScale = 0.95f, animationSpec = tween(300, easing = MomeMotion.FastOutCubic)) +
                    fadeIn(tween(220)))
                    .togetherWith(
                        scaleOut(targetScale = 0.95f, animationSpec = tween(220, easing = MomeMotion.FastOutCubic)) +
                            fadeOut(tween(180)),
                    )
            } else {
                (scaleIn(initialScale = 0.95f, animationSpec = tween(280, easing = MomeMotion.FastOutCubic)) +
                    fadeIn(tween(220)))
                    .togetherWith(
                        slideOutHorizontally(tween(260, easing = MomeMotion.FastOutCubic)) { it / 4 } +
                            scaleOut(targetScale = 0.92f, animationSpec = tween(260, easing = MomeMotion.FastOutCubic)) +
                            fadeOut(tween(190)),
                    )
            }
        },
        label = "downloadsLocalToggle",
    ) { showingLocal ->
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (showingLocal) {
                PageHeader("Local videos", back = { showLocal = false })
                LocalLibrary()
            } else {
                PageHeader("Downloads") {
                    TextButton(onClick = { showLocal = true }) { Text("Local videos") }
                }
                if (downloads.isEmpty()) {
                    LibraryEmptyState(
                        R.drawable.ic_download, "No downloads yet",
                        "Download a video from the player or an episode list.", Modifier.fillMaxSize(),
                    )
                } else {
                    val (completed, transfers) = downloads.partition { it.status == NativeDownloadStatus.COMPLETED }
                    LazyColumn(
                        Modifier.springEdge().fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for ((heading, records) in listOf("Transfers" to transfers, "Downloaded videos" to completed)) {
                            if (records.isEmpty()) continue
                            item(key = heading) {
                                Text(heading, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
                            }
                            items(records, key = { it.id }) { record ->
                                Box(Modifier.animateItem()) {
                                    DownloadCard(record, repository) {
                                        val file = File(record.localPath)
                                        when {
                                            !file.isFile -> missingVideo = true
                                            file.extension.equals("zip", true) -> inspectingArchive = record
                                            else -> playing = record
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    playing?.let { record ->
        val source = Source(record.displayTitle, Uri.fromFile(File(record.localPath)).toString())
        NativePlayerDialog(source, onClose = { playing = null }, art = record.artwork)
    }
    inspectingArchive?.let { zipRecord ->
        val summary = archiveSummary
        val mbText = summary?.let { (_, bytes) ->
            if (bytes > 0L) " · ${"%.1f MB".format(bytes / 1_000_000.0)}" else ""
        }.orEmpty()
        MomeAlert(
            onDismissRequest = { if (!extractingArchive) inspectingArchive = null },
            title = { Text("Season Pack (.zip)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(zipRecord.displayTitle, style = MaterialTheme.typography.titleSmall)
                    Text(
                        when {
                            extractingArchive -> "Extracting episodes into Downloads…"
                            summary == null -> "Scanning archive contents…"
                            summary.first == 0 -> "Archive contains no direct video files (.mp4/.mkv)."
                            else -> "${summary.first} playable video${if (summary.first == 1) "" else "s"} ready$mbText"
                        },
                        color = MomeMuted,
                    )
                }
            },
            confirmButton = {
                val canExtract = !extractingArchive && (summary?.first ?: 0) > 0
                TextButton(
                    enabled = canExtract,
                    onClick = {
                        extractingArchive = true
                        archiveScope.launch {
                            runCatching { repository.extractZipArchive(zipRecord) }
                                .onSuccess { created ->
                                    Toast.makeText(
                                        context,
                                        "Extracted ${created.size} video${if (created.size == 1) "" else "s"} to Downloads",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    inspectingArchive = null
                                }
                                .onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        err.localizedMessage ?: "Failed to extract archive",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            extractingArchive = false
                        }
                    },
                ) { Text(if (extractingArchive) "Extracting…" else "Extract Episodes") }
            },
            dismissButton = {
                TextButton(
                    enabled = !extractingArchive,
                    onClick = { inspectingArchive = null },
                ) { Text("Close") }
            },
        )
    }
    if (missingVideo) {
        MomeAlert(
            onDismissRequest = { missingVideo = false },
            title = { Text("Video file is missing") },
            text = { Text("The file may have been moved or deleted. Download it again to play it.") },
            confirmButton = { TextButton(onClick = { missingVideo = false }) { Text("Close") } },
        )
    }
}

private val episodeNumber = Regex("""\b(?:S\d{1,3}\s*E\d{1,4}|(?:Episode|Ep\.?)[\s.-]*\d{1,4})\b""", RegexOption.IGNORE_CASE)
private val titleYear = Regex("""\s*\((\d{4})\)\s*$""")

internal val NativeDownloadRecord.displayTitle: String
    get() {
        val titleParts = title.split(" · ", limit = 2)
        val main = titleParts.first().trim().ifEmpty { "Downloaded video" }
        val episode = titleParts.getOrNull(1)?.let { episodeNumber.find(it)?.value }
        return if (episode != null && !main.contains(episode, ignoreCase = true)) "$main · $episode" else main
    }

@Composable
private fun DownloadCard(record: NativeDownloadRecord, repository: NativeDownloadRepository, play: () -> Unit) {
    var options by remember { mutableStateOf(false) }
    val active = record.status == NativeDownloadStatus.DOWNLOADING || record.status == NativeDownloadStatus.QUEUED
    val fill = if (isMomeLightMode) MomeSurface else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.86f)
    Box(
        Modifier
            .fillMaxWidth()
            .press3DTouchLamp(maxTilt = 4f, pressedScale = 0.985f, lampStrength = 0.12f)
            .clip(MomeCardShape)
            .background(fill)
            .frostGrainOverlay()
            .chromeHairline(18f),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DownloadArtwork(record)
                Text(
                    record.displayTitle,
                    Modifier.weight(1f).padding(start = 10.dp, end = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                when (record.status) {
                    NativeDownloadStatus.COMPLETED -> {
                        val isZip = record.localPath.endsWith(".zip", true)
                        DownloadAction(
                            if (isZip) R.drawable.ic_download else R.drawable.flow_play,
                            if (isZip) "Inspect & extract archive" else "Play",
                            play,
                        )
                    }
                    NativeDownloadStatus.QUEUED, NativeDownloadStatus.DOWNLOADING ->
                        DownloadAction(R.drawable.flow_pause, "Pause") { repository.pause(record.id) }
                    NativeDownloadStatus.PAUSED ->
                        DownloadAction(R.drawable.flow_play, "Resume") { repository.resume(record.id) }
                    else -> DownloadAction(R.drawable.replay, "Retry") { repository.resume(record.id) }
                }
                Box {
                    IconButton(onClick = { options = true }, modifier = Modifier.size(38.dp)) {
                        Icon(painterResource(R.drawable.ic_more_vert), "Options for ${record.displayTitle}", Modifier.size(19.dp))
                    }
                    MomeMenu(options, { options = false }) {
                        if (active || record.status == NativeDownloadStatus.PAUSED) {
                            DropdownMenuItem(text = { Text("Cancel transfer") }, onClick = {
                                options = false
                                repository.cancel(record.id)
                            })
                        }
                        DropdownMenuItem(text = { Text("Remove") }, onClick = {
                            options = false
                            repository.remove(record.id)
                        })
                    }
                }
            }
            Text(
                record.statusText,
                Modifier.fillMaxWidth().padding(top = 8.dp),
                color = MomeMuted, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val progress = record.progressFraction
                linearProgressIndicatorBlock(active, progress)
        }
    }
}

@Composable
private fun linearProgressIndicatorBlock(active: Boolean, progress: Float?) {
    if (progress != null && (active || progress > 0f)) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(MomeRaised)
                .progressSemantics(progress),
        ) {
            if (progress > 0f) Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MomeOnSurface, CircleShape))
        }
    } else if (active) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape),
            color = MomeOnSurface,
            trackColor = MomeRaised,
        )
    }
}

@Composable
private fun DownloadAction(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(44.dp)) {
        Box(Modifier.size(34.dp).background(MomeRaised, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(19.dp), tint = MomeOnSurface)
        }
    }
}

@Composable
private fun DownloadArtwork(record: NativeDownloadRecord) {
    val completed = record.status == NativeDownloadStatus.COMPLETED
    val image by produceState<Any?>(record.artwork.ifBlank { null }, record.id, record.artwork, completed) {
        value = record.artwork.ifBlank { null }
        if (value != null) return@produceState
        value = lookupDownloadPoster(record.title.substringBefore(" · ").trim())
            ?: if (completed) downloadVideoFrame(record.localPath) else null
    }
    Box(Modifier.size(44.dp, 64.dp).clip(MomeArtShape).background(MomeRaised), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_download), null, Modifier.size(20.dp), tint = MomeMuted)
        AsyncImage(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

private suspend fun lookupDownloadPoster(label: String): String? = coroutineScope {
    val year = titleYear.find(label)?.groupValues?.get(1)
    val title = label.replace(titleYear, "").trim()
    if (title.isEmpty()) return@coroutineScope null
    val endpoints = listOf("movie", "series").map { type ->
        async {
            try {
                searchMovies(title, type, sortByRating = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    endpoints.flatMap { it.await() }
        .filter { item -> item.title.equals(title, ignoreCase = true) && item.poster.isNotBlank() && item.poster != "null" }
        .filter { year == null || it.year.startsWith(year) }
        .maxByOrNull { it.year.take(4).toIntOrNull() ?: 0 }
        ?.poster
}

private suspend fun downloadVideoFrame(path: String) = withContext(Dispatchers.IO) {
    if (!File(path).isFile || path.endsWith(".zip", true) || path.endsWith(".rar", true) || path.endsWith(".7z", true)) {
        return@withContext null
    }
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                retriever.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 120, 180)
            }
            else retriever.frameAtTime
        } finally {
            retriever.release()
        }
    }.getOrNull()
}
