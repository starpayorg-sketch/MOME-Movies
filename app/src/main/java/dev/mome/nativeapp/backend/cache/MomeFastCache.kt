package dev.mome.nativeapp

import android.app.ActivityManager
import android.content.Context
import android.util.LruCache
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared Mochy-style fast cache layer:
 * - HTTP/2 pooled OkHttpClient shared across metadata, catalog, and Coil cover loading
 * - Persistent 256 MB Coil DiskCache under noBackupFilesDir + RAM-scaled MemoryCache
 * - Lock-free in-memory LruCache + atomic disk JSON files under noBackupFilesDir/fast_feed
 */
internal object MomeFastCache {
    private const val META_FRESH_MS = 15L * 60L * 1000L
    private const val META_STALE_MS = 24L * 60L * 60L * 1000L
    private const val EPISODES_FRESH_MS = 15L * 60L * 1000L
    private const val STREAMS_FRESH_MS = 5L * 60L * 1000L
    private const val CATALOG_FRESH_MS = 30L * 60L * 1000L
    private const val EXTENDED_FRESH_MS = 24L * 60L * 60L * 1000L
    private const val DISK_COIL_MB = 256L

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var feedDir: File? = null

    val sharedHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 12
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private data class TimedValue<T>(val value: T, val savedAt: Long)

    private val metaMem = LruCache<String, TimedValue<Map<String, Any?>>>(128)
    private val episodesMem = LruCache<String, TimedValue<List<Map<String, Any?>>>>(96)
    private val streamsMem = LruCache<String, TimedValue<List<Map<String, Any?>>>>(64)
    private val catalogMem = LruCache<String, TimedValue<List<Map<String, Any?>>>>(48)
    private val homeMem = ConcurrentHashMap<String, JSONObject>()
    private val extendedMem = LruCache<String, TimedValue<String>>(128)
    private val portraitMap = ConcurrentHashMap<String, String>()
    private val popularMem = LruCache<String, TimedValue<String>>(32)

    @Volatile
    private var portraitsLoaded = false

    fun init(context: Context) {
        val app = context.applicationContext
        if (appContext != null) return
        appContext = app
        feedDir = File(app.noBackupFilesDir, "fast_feed").apply { mkdirs() }
        bgScope.launch { loadPortraitsFromDisk() }
    }

    private fun rootDir(): File? {
        feedDir?.let { return it }
        val app = appContext ?: return null
        return File(app.noBackupFilesDir, "fast_feed").apply { mkdirs() }.also { feedDir = it }
    }

    fun createImageLoader(context: Context): ImageLoader {
        val app = context.applicationContext
        init(app)
        val am = app.getSystemService(ActivityManager::class.java)
        val lowRam = am?.isLowRamDevice == true
        val memPercent = when {
            lowRam -> 0.10
            (am?.memoryClass ?: 256) <= 256 -> 0.14
            else -> 0.18
        }
        val coverDir = File(app.noBackupFilesDir, "coil-covers").apply { mkdirs() }
        return ImageLoader.Builder(app)
            .okHttpClient { sharedHttpClient }
            .crossfade(160)
            .allowHardware(true)
            .respectCacheHeaders(false)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(app)
                    .maxSizePercent(memPercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(coverDir)
                    .maxSizeBytes(DISK_COIL_MB * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    fun prefetchImages(context: Context, urls: List<String>, maxCount: Int = 18) {
        val app = context.applicationContext
        val loader = coil.Coil.imageLoader(app)
        urls.asSequence()
            .map { it.trim() }
            .filter { it.startsWith("https://") || it.startsWith("http://") }
            .distinct()
            .take(maxCount)
            .forEach { url ->
                loader.enqueue(
                    ImageRequest.Builder(app)
                        .data(url)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build(),
                )
            }
    }

    // ---------- Home feed atomic file cache (replaces SharedPreferences UI-thread reads) ----------

    fun readHomeJsonSync(context: Context, cacheKey: String): JSONObject? {
        init(context)
        homeMem[cacheKey]?.let { return it }
        val file = File(rootDir() ?: return null, "home_${sha256(cacheKey).take(24)}.json")
        val parsed = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
        if (parsed != null) homeMem[cacheKey] = parsed
        return parsed
    }

    suspend fun readHomeJson(context: Context, cacheKey: String): JSONObject? = withContext(Dispatchers.IO) {
        readHomeJsonSync(context, cacheKey)
    }

    fun writeHomeJson(context: Context, cacheKey: String, payload: JSONObject) {
        init(context)
        homeMem[cacheKey] = payload
        bgScope.launch {
            val dir = rootDir() ?: return@launch
            writeAtomic(File(dir, "home_${sha256(cacheKey).take(24)}.json"), payload.toString())
        }
    }

    // ---------- Provider Meta / Episodes / Catalog RAM + Disk Cache ----------

    data class CacheHit<T>(val value: T, val isFresh: Boolean)

    fun getMetaImmediate(key: String): Map<String, Any?>? {
        val entry = metaMem.get(key) ?: return null
        return if (System.currentTimeMillis() - entry.savedAt <= META_STALE_MS) entry.value else null
    }

    fun getEpisodesImmediate(key: String): List<Map<String, Any?>>? {
        val entry = episodesMem.get(key) ?: return null
        return if (System.currentTimeMillis() - entry.savedAt <= META_STALE_MS) entry.value else null
    }

    fun getStreamsImmediate(key: String): List<Map<String, Any?>>? {
        val entry = streamsMem.get(key) ?: return null
        return if (System.currentTimeMillis() - entry.savedAt <= STREAMS_FRESH_MS) entry.value else null
    }

    fun putStreams(key: String, rows: List<Map<String, Any?>>) {
        streamsMem.put(key, TimedValue(rows, System.currentTimeMillis()))
    }

    suspend fun getMeta(key: String): CacheHit<Map<String, Any?>>? {
        val now = System.currentTimeMillis()
        metaMem.get(key)?.let { entry ->
            val age = now - entry.savedAt
            if (age <= META_STALE_MS) {
                return CacheHit(entry.value, age <= META_FRESH_MS)
            }
        }
        return withContext(Dispatchers.IO) {
            val dir = rootDir()?.let { File(it, "meta") } ?: return@withContext null
            val file = File(dir, "${sha256(key).take(32)}.json")
            val obj = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
                ?: return@withContext null
            val savedAt = obj.optLong("ts", 0L)
            val age = now - savedAt
            if (age > META_STALE_MS) return@withContext null
            val data = jsonToMap(obj.optJSONObject("data")) ?: return@withContext null
            metaMem.put(key, TimedValue(data, savedAt))
            CacheHit(data, age <= META_FRESH_MS)
        }
    }

    fun putMeta(key: String, value: Map<String, Any?>) {
        val now = System.currentTimeMillis()
        metaMem.put(key, TimedValue(value, now))
        bgScope.launch {
            val dir = rootDir()?.let { File(it, "meta").apply { mkdirs() } } ?: return@launch
            val payload = JSONObject().put("ts", now).put("data", toJsonObject(value))
            writeAtomic(File(dir, "${sha256(key).take(32)}.json"), payload.toString())
        }
    }

    suspend fun getEpisodes(key: String): CacheHit<List<Map<String, Any?>>>? {
        val now = System.currentTimeMillis()
        episodesMem.get(key)?.let { entry ->
            val age = now - entry.savedAt
            if (age <= META_STALE_MS) {
                return CacheHit(entry.value, age <= EPISODES_FRESH_MS)
            }
        }
        return withContext(Dispatchers.IO) {
            val dir = rootDir()?.let { File(it, "episodes") } ?: return@withContext null
            val file = File(dir, "${sha256(key).take(32)}.json")
            val obj = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
                ?: return@withContext null
            val savedAt = obj.optLong("ts", 0L)
            val age = now - savedAt
            if (age > META_STALE_MS) return@withContext null
            val rows = jsonToListOfMaps(obj.optJSONArray("data")) ?: return@withContext null
            episodesMem.put(key, TimedValue(rows, savedAt))
            CacheHit(rows, age <= EPISODES_FRESH_MS)
        }
    }

    fun putEpisodes(key: String, rows: List<Map<String, Any?>>) {
        val now = System.currentTimeMillis()
        episodesMem.put(key, TimedValue(rows, now))
        bgScope.launch {
            val dir = rootDir()?.let { File(it, "episodes").apply { mkdirs() } } ?: return@launch
            val arr = JSONArray().apply { rows.forEach { put(toJsonObject(it)) } }
            val payload = JSONObject().put("ts", now).put("data", arr)
            writeAtomic(File(dir, "${sha256(key).take(32)}.json"), payload.toString())
        }
    }

    suspend fun getCatalog(key: String): CacheHit<List<Map<String, Any?>>>? {
        val now = System.currentTimeMillis()
        catalogMem.get(key)?.let { entry ->
            val age = now - entry.savedAt
            if (age <= META_STALE_MS) {
                return CacheHit(entry.value, age <= CATALOG_FRESH_MS)
            }
        }
        return withContext(Dispatchers.IO) {
            val dir = rootDir()?.let { File(it, "catalog") } ?: return@withContext null
            val file = File(dir, "${sha256(key).take(32)}.json")
            val obj = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
                ?: return@withContext null
            val savedAt = obj.optLong("ts", 0L)
            val age = now - savedAt
            if (age > META_STALE_MS) return@withContext null
            val rows = jsonToListOfMaps(obj.optJSONArray("data")) ?: return@withContext null
            catalogMem.put(key, TimedValue(rows, savedAt))
            CacheHit(rows, age <= CATALOG_FRESH_MS)
        }
    }

    fun putCatalog(key: String, rows: List<Map<String, Any?>>) {
        val now = System.currentTimeMillis()
        catalogMem.put(key, TimedValue(rows, now))
        bgScope.launch {
            val dir = rootDir()?.let { File(it, "catalog").apply { mkdirs() } } ?: return@launch
            val arr = JSONArray().apply { rows.forEach { put(toJsonObject(it)) } }
            val payload = JSONObject().put("ts", now).put("data", arr)
            writeAtomic(File(dir, "${sha256(key).take(32)}.json"), payload.toString())
        }
    }

    // ---------- Cinemeta catalog / popular & extended metadata caches ----------

    fun getRawText(bucket: String, key: String, maxAgeMs: Long = CATALOG_FRESH_MS): String? {
        val now = System.currentTimeMillis()
        val memKey = "$bucket:$key"
        popularMem.get(memKey)?.let { entry ->
            if (now - entry.savedAt <= maxAgeMs) return entry.value
        }
        val dir = rootDir()?.let { File(it, bucket) } ?: return null
        val file = File(dir, "${sha256(key).take(32)}.json")
        val obj = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
            ?: return null
        val savedAt = obj.optLong("ts", 0L)
        if (now - savedAt > maxAgeMs) return null
        val body = obj.optString("body").takeIf { it.isNotBlank() } ?: return null
        popularMem.put(memKey, TimedValue(body, savedAt))
        return body
    }

    fun putRawText(bucket: String, key: String, body: String) {
        if (body.isBlank()) return
        val now = System.currentTimeMillis()
        popularMem.put("$bucket:$key", TimedValue(body, now))
        bgScope.launch {
            val dir = rootDir()?.let { File(it, bucket).apply { mkdirs() } } ?: return@launch
            val payload = JSONObject().put("ts", now).put("body", body)
            writeAtomic(File(dir, "${sha256(key).take(32)}.json"), payload.toString())
        }
    }

    fun getExtendedJson(key: String): String? {
        val now = System.currentTimeMillis()
        extendedMem.get(key)?.let { if (now - it.savedAt <= EXTENDED_FRESH_MS) return it.value }
        val dir = rootDir()?.let { File(it, "ext") } ?: return null
        val file = File(dir, "${sha256(key).take(32)}.json")
        val obj = runCatching { if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else null }.getOrNull()
            ?: return null
        if (now - obj.optLong("ts", 0L) > EXTENDED_FRESH_MS) return null
        val body = obj.optString("body").takeIf { it.isNotBlank() } ?: return null
        extendedMem.put(key, TimedValue(body, obj.optLong("ts", now)))
        return body
    }

    fun putExtendedJson(key: String, body: String) {
        val now = System.currentTimeMillis()
        extendedMem.put(key, TimedValue(body, now))
        bgScope.launch {
            val dir = rootDir()?.let { File(it, "ext").apply { mkdirs() } } ?: return@launch
            writeAtomic(File(dir, "${sha256(key).take(32)}.json"), JSONObject().put("ts", now).put("body", body).toString())
        }
    }

    // ---------- Persistent Cast Portrait Cache ----------

    fun getPortrait(nameKey: String): String? {
        if (!portraitsLoaded) loadPortraitsFromDisk()
        return portraitMap[nameKey]?.ifEmpty { null }
    }

    fun hasPortraitEntry(nameKey: String): Boolean {
        if (!portraitsLoaded) loadPortraitsFromDisk()
        return portraitMap.containsKey(nameKey)
    }

    fun putPortrait(nameKey: String, urlOrEmpty: String) {
        if (!portraitsLoaded) loadPortraitsFromDisk()
        if (portraitMap.size > 600) portraitMap.clear()
        portraitMap[nameKey] = urlOrEmpty
        bgScope.launch {
            val dir = rootDir() ?: return@launch
            val obj = JSONObject()
            portraitMap.entries.take(500).forEach { (k, v) -> obj.put(k, v) }
            writeAtomic(File(dir, "cast_portraits.json"), obj.toString())
        }
    }

    private fun loadPortraitsFromDisk() {
        if (portraitsLoaded) return
        synchronized(this) {
            if (portraitsLoaded) return
            runCatching {
                val file = File(rootDir() ?: return@runCatching, "cast_portraits.json")
                if (file.isFile) {
                    val obj = JSONObject(file.readText(Charsets.UTF_8))
                    val it = obj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        portraitMap[k] = obj.optString(k)
                    }
                }
            }
            portraitsLoaded = true
        }
    }

    fun clearProviderData(providerValue: String, sourceAuthor: String) {
        metaMem.evictAll()
        episodesMem.evictAll()
        streamsMem.evictAll()
        catalogMem.evictAll()
        val prefix = "$sourceAuthor:$providerValue:"
        homeMem.keys.filter { it.startsWith(prefix) }.forEach { homeMem.remove(it) }
    }

    private fun writeAtomic(target: File, content: String) {
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun toJsonObject(map: Map<*, *>): JSONObject = JSONObject().apply {
        for ((k, v) in map) {
            val key = k?.toString() ?: continue
            put(key, toJsonValue(v))
        }
    }

    private fun toJsonValue(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is JSONObject, is JSONArray, is String, is Number, is Boolean -> v
        is Map<*, *> -> toJsonObject(v)
        is Iterable<*> -> JSONArray().apply { v.forEach { put(toJsonValue(it)) } }
        is Array<*> -> JSONArray().apply { v.forEach { put(toJsonValue(it)) } }
        else -> v.toString()
    }

    private fun jsonToMap(obj: JSONObject?): Map<String, Any?>? {
        if (obj == null) return null
        return buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                put(k, jsonToAny(obj.opt(k)))
            }
        }
    }

    private fun jsonToListOfMaps(arr: JSONArray?): List<Map<String, Any?>>? {
        if (arr == null) return null
        return (0 until arr.length()).mapNotNull { idx -> jsonToMap(arr.optJSONObject(idx)) }
    }

    private fun jsonToAny(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> jsonToMap(v)
        is JSONArray -> (0 until v.length()).map { idx -> jsonToAny(v.opt(idx)) }
        else -> v
    }
}
