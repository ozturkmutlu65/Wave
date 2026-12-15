package com.android.wave.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Finds station logos by name in the Radio Browser directory.
 */
class Logos(context: Context, private val client: OkHttpClient) {
    @Serializable
    private data class Entry(val url: String? = null, val time: Long = 0)

    private val file = File(context.filesDir, "logos.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache: MutableMap<String, Entry> by lazy {
        runCatching {
            json.decodeFromString<Map<String, Entry>>(file.readText()).toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    /**
     * Logo URL for a station called [name], or null when none is known.
     */
    suspend fun find(name: String, country: String): String? = withContext(Dispatchers.IO) {
        val key = normalize(name)
        if (key.length < 2) return@withContext null

        mutex.withLock {
            cache[key]?.let { entry ->
                val fresh = entry.url != null ||
                        System.currentTimeMillis() - entry.time < RETRY_AFTER_MS
                if (fresh) return@withContext entry.url
            }
        }

        val url = runCatching {
            search(name, country) ?: search(name, null)
        }.getOrElse { return@withContext null } // offline: try again later

        mutex.withLock {
            cache[key] = Entry(url, System.currentTimeMillis())
            runCatching {
                file.writeText(json.encodeToString(cache.toMap()))
            }
        }
        url
    }

    private fun search(name: String, country: String?): String? {
        val query = searchName(name)
        if (query.isEmpty()) return null

        var lastError: Exception? = null
        for (server in SERVERS) {
            try {
                val url = "https://$server/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("name", query)
                    .apply { if (country != null) addQueryParameter("countrycode", country) }
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("order", "clickcount")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("limit", "25")
                    .build()
                val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                val body = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    response.body?.string().orEmpty()
                }
                return best(query, body)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException()
    }

    private fun best(query: String, body: String): String? {
        val wanted = normalize(query)
        return Json.parseToJsonElement(body).jsonArray.mapNotNull { element ->
            val station = element.jsonObject
            val favicon = station["favicon"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (!favicon.startsWith("http")) return@mapNotNull null
            val name = normalize(station["name"]?.jsonPrimitive?.content.orEmpty())
            val score = when {
                name == wanted -> 3
                name.startsWith(wanted) -> 2
                wanted.length >= 4 && name.contains(wanted) -> 1
                else -> 0
            }
            (score to favicon).takeIf { score > 0 }
        }.maxByOrNull { it.first }?.second // stable: the most listened among equals
    }

    companion object {
        private val SERVERS = listOf(
            "de1.api.radio-browser.info",
            "de2.api.radio-browser.info",
            "fi1.api.radio-browser.info",
        )
        private const val USER_AGENT = "Wave/1.0"
        private val RETRY_AFTER_MS = TimeUnit.DAYS.toMillis(7)

        private val NOISE = Regex("""\b(fm|radyo|radio|r)\b""")

        /** The words to search for: "RADYO  FENOMEN" → "Fenomen" style, noise removed */
        fun searchName(name: String): String = name
            .lowercase(Locale.ROOT)
            .replace(Regex("""\d{2,3}[.,]\d"""), " ") // a frequency in the name
            .replace(NOISE, " ")
            .replace(Regex("""[^\p{L}\p{N} ]"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")

        /** For comparing names: lowercase ASCII letters and digits, noise words removed */
        fun normalize(name: String): String {
            val folded = Normalizer.normalize(
                name.lowercase(Locale.ROOT).replace('ı', 'i'),
                Normalizer.Form.NFD,
            ).replace(Regex("""\p{M}+"""), "")
            return folded.replace(NOISE, " ").replace(Regex("""[^a-z0-9]"""), "")
        }
    }
}
