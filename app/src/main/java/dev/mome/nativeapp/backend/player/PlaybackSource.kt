package dev.mome.nativeapp

import android.net.Uri
import java.util.Locale

internal const val DEFAULT_AUDIO_LANGUAGE = "Hindi"

internal data class SkipSegment(
    val type: String,
    val startMs: Long,
    val endMs: Long,
)

internal data class WebAudioTrackOption(
    val id: String,
    val label: String,
    val language: String,
    val selected: Boolean,
)

internal data class Source(
    val label: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SourceSubtitle> = emptyList(),
    val type: String = "",
    val torrentHash: String? = null,
    val originalUrl: String = url,
    val resumeKey: String = url,
    val mediaTitle: String = label,
    val alternatives: List<Source> = emptyList(),
    val language: String = "",
    val qualityTag: String = "",
    val skipSegments: List<SkipSegment> = emptyList(),
    val isMasterManifest: Boolean = false,
)

internal data class SourceSubtitle(
    val title: String,
    val language: String,
    val mimeType: String,
    val url: String,
)

private val HEADLESS_EMBED_HOST_REGEX = Regex(
    """(?:^|\.)(?:7movies\.(?:la|ac|ws|mn|ch|cc|to)|vidrift\.(?:net|in)|cinezo\.live|vidqueen\.st|atlantic\.st|vidy\.st|vidly\.pro|vidbolt\.xyz)$""",
    RegexOption.IGNORE_CASE,
)

internal fun Source.isHeadlessHiddenEmbed(): Boolean {
    if (!type.equals("embed", ignoreCase = true)) return false
    val host = runCatching { Uri.parse(url).host.orEmpty().lowercase(Locale.US) }.getOrDefault("")
    return host.isNotBlank() && HEADLESS_EMBED_HOST_REGEX.containsMatchIn(host)
}

private val LANG_PATTERNS = listOf(
    Regex("""\bhindi\b""", RegexOption.IGNORE_CASE) to "Hindi",
    Regex("""\benglish\b""", RegexOption.IGNORE_CASE) to "English",
    Regex("""\btamil\b""", RegexOption.IGNORE_CASE) to "Tamil",
    Regex("""\btelugu\b""", RegexOption.IGNORE_CASE) to "Telugu",
    Regex("""\bmalayalam\b""", RegexOption.IGNORE_CASE) to "Malayalam",
    Regex("""\bkannada\b""", RegexOption.IGNORE_CASE) to "Kannada",
    Regex("""\bbengali\b""", RegexOption.IGNORE_CASE) to "Bengali",
    Regex("""\bmarathi\b""", RegexOption.IGNORE_CASE) to "Marathi",
    Regex("""\bpunjabi\b""", RegexOption.IGNORE_CASE) to "Punjabi",
    Regex("""\bgujarati\b""", RegexOption.IGNORE_CASE) to "Gujarati",
    Regex("""\bjapanese\b""", RegexOption.IGNORE_CASE) to "Japanese",
    Regex("""\bkorean\b""", RegexOption.IGNORE_CASE) to "Korean",
    Regex("""\bchinese\b""", RegexOption.IGNORE_CASE) to "Chinese",
    Regex("""\bspanish\b""", RegexOption.IGNORE_CASE) to "Spanish",
    Regex("""\bfrench\b""", RegexOption.IGNORE_CASE) to "French",
    Regex("""\bgerman\b""", RegexOption.IGNORE_CASE) to "German",
    Regex("""\bitalian\b""", RegexOption.IGNORE_CASE) to "Italian",
    Regex("""\barabic\b""", RegexOption.IGNORE_CASE) to "Arabic",
    Regex("""\bportuguese\b""", RegexOption.IGNORE_CASE) to "Portuguese",
    Regex("""\bthai\b""", RegexOption.IGNORE_CASE) to "Thai",
    Regex("""\bindonesian\b""", RegexOption.IGNORE_CASE) to "Indonesian",
    Regex("""\bturkish\b""", RegexOption.IGNORE_CASE) to "Turkish",
    Regex("""\brussian\b""", RegexOption.IGNORE_CASE) to "Russian",
    Regex("""\bdual\s*audio\b""", RegexOption.IGNORE_CASE) to "Dual Audio",
    Regex("""\bmulti\s*audio\b""", RegexOption.IGNORE_CASE) to "Multi Audio",
)

internal fun parseLanguageFromText(raw: String): String {
    if (raw.isBlank()) return ""
    val found = LANG_PATTERNS.mapNotNull { (re, name) -> if (re.containsMatchIn(raw)) name else null }
    if (found.isNotEmpty()) return found.take(2).joinToString(" + ")
    val codeMatch = Regex("""(?:^|[\s·|\[(])(en|hi|ur|ta|te|ml|kn|ja|ko|zh|th|es|fr|de|it|ar|pt|ru)(?:$|[\s·|\])])""", RegexOption.IGNORE_CASE).find(raw)
    return when (codeMatch?.groupValues?.getOrNull(1)?.lowercase(Locale.US)) {
        "en" -> "English"
        "hi", "ur" -> "Hindi"
        "ta" -> "Tamil"
        "te" -> "Telugu"
        "ml" -> "Malayalam"
        "kn" -> "Kannada"
        "ja" -> "Japanese"
        "ko" -> "Korean"
        "zh" -> "Chinese"
        "th" -> "Thai"
        "es" -> "Spanish"
        "fr" -> "French"
        "de" -> "German"
        "it" -> "Italian"
        "ar" -> "Arabic"
        "pt" -> "Portuguese"
        "ru" -> "Russian"
        else -> ""
    }
}

internal fun parseQualityFromText(raw: String): String {
    val s = raw.lowercase(Locale.US)
    return when {
        Regex("""\b(2160p|4k|uhd)\b""").containsMatchIn(s) -> "4K"
        Regex("""\b(1080p|fhd|full\s*hd)\b""").containsMatchIn(s) -> "1080p"
        Regex("""\b720p\b""").containsMatchIn(s) -> "720p"
        Regex("""\b480p\b""").containsMatchIn(s) -> "480p"
        Regex("""\b360p\b""").containsMatchIn(s) -> "360p"
        else -> ""
    }
}

internal fun Source.effectiveLanguage(): String =
    language.ifBlank { parseLanguageFromText(label) }

internal fun Source.effectiveQuality(): String =
    qualityTag.ifBlank { parseQualityFromText(label) }

internal fun languageDisplayName(codeOrLabel: String): String {
    val trimmed = codeOrLabel.trim()
    if (trimmed.isBlank() || trimmed.equals("und", true)) return "Default"
    val normalized = parseLanguageFromText(trimmed)
    if (normalized.isNotBlank()) return normalized
    val loc = Locale.forLanguageTag(trimmed)
    val display = loc.getDisplayLanguage(Locale.ENGLISH)
    return if (display.isNotBlank() && !display.equals(trimmed, true)) {
        display.replaceFirstChar { it.uppercase(Locale.ENGLISH) }
    } else trimmed
}

internal fun languageToIsoCodes(langName: String): List<String> {
    val lower = langName.lowercase(Locale.US)
    return when {
        "hindi" in lower || "urdu" in lower -> listOf("hi", "hin", "ur", "urd")
        "english" in lower -> listOf("en", "eng")
        "tamil" in lower -> listOf("ta", "tam")
        "telugu" in lower -> listOf("te", "tel")
        "malayalam" in lower -> listOf("ml", "mal")
        "kannada" in lower -> listOf("kn", "kan")
        "bengali" in lower -> listOf("bn", "ben")
        "marathi" in lower -> listOf("mr", "mar")
        "punjabi" in lower -> listOf("pa", "pan")
        "japanese" in lower -> listOf("ja", "jpn")
        "korean" in lower -> listOf("ko", "kor")
        "chinese" in lower -> listOf("zh", "chi", "zho", "cmn")
        "thai" in lower -> listOf("th", "tha")
        "spanish" in lower -> listOf("es", "spa")
        "french" in lower -> listOf("fr", "fra", "fre")
        "german" in lower -> listOf("de", "deu", "ger")
        else -> emptyList()
    }
}

internal fun appendPlay4uLanguageParam(
    url: String,
    preferredLang: String = DEFAULT_AUDIO_LANGUAGE,
    replaceExisting: Boolean = false,
): String {
    if (url.isBlank()) return url
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return url
    val host = uri.host.orEmpty().lowercase(Locale.US)
    if (!host.endsWith("play4u.org")) return url
    val iso = languageToIsoCodes(preferredLang.ifBlank { DEFAULT_AUDIO_LANGUAGE }).firstOrNull() ?: return url
    val currentLang = uri.getQueryParameter("lang").orEmpty()
    if (!replaceExisting && currentLang.isNotBlank()) return url
    if (currentLang.equals(iso, ignoreCase = true)) return url
    val builder = uri.buildUpon().clearQuery()
    uri.queryParameterNames
        .filterNot { it.equals("lang", ignoreCase = true) }
        .forEach { key ->
            uri.getQueryParameters(key).forEach { value ->
                builder.appendQueryParameter(key, value)
            }
        }
    return builder.appendQueryParameter("lang", iso).build().toString()
}
